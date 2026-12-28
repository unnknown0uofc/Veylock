// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.SecretBox;
import com.unknownofc.veylock.core.crypto.Totp;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.StorageException;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.net.InetAddress;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class TwoFactorService {
    public enum Method {
        APP, DISCORD, EMAIL;

        public static Method parse(String s) {
            return switch (s.toLowerCase(Locale.ROOT)) {
                case "app", "totp", "authenticator" -> APP;
                case "discord" -> DISCORD;
                case "email", "mail" -> EMAIL;
                default -> null;
            };
        }
    }

    public interface Approver {
        boolean configured();

        boolean online();

        CompletableFuture<Boolean> ask(String discordId, String token, String player, String address);
    }

    @FunctionalInterface
    public interface Listener {
        void finished(AuthSession session, AuthResult result);
    }

    public record Status(boolean available, Set<Method> enabled, Set<Method> offered, int recoveryCodes) {
    }

    public record AppSetup(String secret, String uri) {
    }

    private record Approval(AuthSession session, long accountId, String discordId, long expires) {
    }

    public static final int RECOVERY_CODES = 8;
    static final String SECRET = "2s";
    static final String STEP = "2t";
    static final String CODES = "2r";
    static final String DISCORD = "2d";
    static final String EMAIL = "2e";
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final long SETUP_TTL = 900_000L;
    private static final long APPROVAL_TTL = 180_000L;

    private final AuthService auth;
    private final EmailService email;
    private final SecretBox box;
    private final SecureRandom random = new SecureRandom();
    private final ExpiringMap<Long, String> setups = new ExpiringMap<>(20_000);
    private final ExpiringMap<String, Approval> approvals = new ExpiringMap<>(20_000);
    private final ExpiringMap<Long, Long> approvalCooldown = new ExpiringMap<>(20_000);
    private volatile Approver approver;
    private volatile Listener listener = (s, r) -> { };

    public TwoFactorService(AuthService auth, EmailService email, SecretBox box) {
        this.auth = auth;
        this.email = email;
        this.box = box;
        auth.twoFactor(this);
    }

    public void approver(Approver a) {
        this.approver = a;
    }

    public void listener(Listener l) {
        this.listener = l == null ? (s, r) -> { } : l;
    }

    public void tick() {
        setups.cleanup();
        approvals.cleanup();
        approvalCooldown.cleanup();
    }

    private boolean discordConfigured() {
        Approver a = approver;
        return a != null && a.configured();
    }

    Set<Method> active(Account a) {
        Set<Method> out = EnumSet.noneOf(Method.class);
        if (!auth.settings().twoFactorEnabled) return out;
        if (a.extra(SECRET) != null) out.add(Method.APP);
        if (Boolean.TRUE.equals(a.extra(DISCORD)) && a.discordId != null && discordConfigured()) out.add(Method.DISCORD);
        if (Boolean.TRUE.equals(a.extra(EMAIL)) && a.email != null && email.enabled()) out.add(Method.EMAIL);
        return out;
    }

    public boolean on(Account a) {
        return !active(a).isEmpty();
    }

    boolean required(Account a, InetAddress ip, LoginMethod method) {
        if (method == LoginMethod.SESSION || method == LoginMethod.REGISTER || method == LoginMethod.ADMIN_FORCE) return false;
        if (method != LoginMethod.PASSWORD && method != LoginMethod.EMAIL_RECOVERY && !auth.settings().twoFactorAskVerified) return false;
        Set<Method> m = active(a);
        if (method == LoginMethod.EMAIL_RECOVERY && m.size() == 1 && m.contains(Method.EMAIL)) return false;
        return !m.isEmpty() && !auth.guard.secondFactorTrusted(a.id, ip);
    }

    public CompletableFuture<Status> status(AuthSession session) {
        Long id = session.accountId();
        if (id == null) return AuthService.done(new Status(false, Set.of(), Set.of(), 0));
        return auth.db(st -> {
            Account a = st.findById(id);
            if (a == null) return new Status(false, Set.of(), Set.of(), 0);
            Set<Method> offered = EnumSet.of(Method.APP);
            if (discordConfigured() && a.discordId != null) offered.add(Method.DISCORD);
            if (email.enabled() && a.email != null) offered.add(Method.EMAIL);
            return new Status(auth.settings().twoFactorEnabled, active(a), offered, hashes(a).size());
        });
    }

    public CompletableFuture<AuthResult> begin(AuthSession session) {
        Long id = session.accountId();
        if (id == null) return AuthService.done(AuthResult.fail("not-registered"));
        return auth.db(st -> st.findById(id)).thenCompose(a -> {
            if (a == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            Set<Method> m = active(a);
            if (m.contains(Method.DISCORD)) {
                return askDiscord(session, a).thenApply(sent -> m.contains(Method.APP) ? AuthResult.step(sent ? "2fa-prompt-both" : "2fa-prompt-app")
                        : sent ? AuthResult.step("2fa-prompt-discord") : AuthResult.fail("2fa-discord-failed"));
            }
            if (m.contains(Method.APP)) return AuthService.done(AuthResult.step("2fa-prompt-app"));
            if (m.contains(Method.EMAIL)) return email.sendLoginCode(session, a);
            return auth.db(st -> finish(st, session, id, null));
        }).exceptionally(t -> auth.failure(t, "two-factor"));
    }

    private CompletableFuture<Boolean> askDiscord(AuthSession session, Account a) {
        Approver ap = approver;
        if (ap == null || !ap.online()) return AuthService.done(false);
        Long last = approvalCooldown.get(a.id);
        if (last != null) return AuthService.done(false);
        approvalCooldown.put(a.id, System.currentTimeMillis(), 5_000);
        byte[] raw = new byte[16];
        random.nextBytes(raw);
        String token = HexFormat.of().formatHex(raw);
        approvals.put(token, new Approval(session, a.id, a.discordId, System.currentTimeMillis() + APPROVAL_TTL), APPROVAL_TTL);
        return ap.ask(a.discordId, token, a.name, SecurityGuard.key(session.ip)).exceptionally(t -> false).thenApply(ok -> {
            if (!Boolean.TRUE.equals(ok)) approvals.remove(token);
            return Boolean.TRUE.equals(ok);
        });
    }

    public CompletableFuture<DiscordLinkService.Reply> decide(String token, String discordId, boolean approve) {
        Approval p = token == null ? null : approvals.get(token);
        if (p == null || p.expires < System.currentTimeMillis() || !p.discordId.equals(discordId)) {
            return AuthService.done(DiscordLinkService.Reply.of("discord-approval-expired"));
        }
        approvals.remove(token);
        AuthSession session = p.session;
        String ip = SecurityGuard.key(session.ip);
        if (!approve) {
            auth.guard.recordKick(p.accountId, session.ip);
            auth.log.warning(session.name + " refused a login on Discord (" + ip + "): someone else may know the password");
            auth.notifyAdmins("notify-2fa-denied", "player", session.name, "ip", ip);
            if (session.state() == AuthState.NEED_SECOND_FACTOR) listener.finished(session, AuthResult.kick("kick-2fa-denied"));
            return AuthService.done(DiscordLinkService.Reply.of("discord-approval-denied", "player", session.name));
        }
        if (session.state() != AuthState.NEED_SECOND_FACTOR) return AuthService.done(DiscordLinkService.Reply.of("discord-approval-expired"));
        return auth.db(st -> {
            Account a = st.findById(p.accountId);
            if (a == null || !discordId.equals(a.discordId)) return AuthResult.kick("kick-account-gone");
            return finish(st, session, p.accountId, null);
        }).handle((r, err) -> {
            if (err != null) {
                auth.failure(err, "discord approval");
                return DiscordLinkService.Reply.of("discord-reply-error");
            }
            listener.finished(session, r);
            return DiscordLinkService.Reply.of(r.success() ? "discord-approval-done" : "discord-approval-expired", "player", session.name);
        });
    }

    private AuthResult finish(AccountStore st, AuthSession session, long id, java.util.function.Consumer<Account> change) throws StorageException {
        Account a = st.findById(id);
        if (a == null) return AuthResult.kick("kick-account-gone");
        LoginMethod method = session.pendingMethod() == null ? LoginMethod.PASSWORD : session.pendingMethod();
        if (change != null) change.accept(a);
        AuthResult r = auth.complete(st, session, a, method, "login-success");
        if (r.success()) {
            session.secondStepDone(true);
            auth.guard.trustSecondFactor(id, session.ip);
        }
        return r;
    }

    public CompletableFuture<AuthResult> verify(AuthSession session, String code) {
        if (session.state() != AuthState.NEED_SECOND_FACTOR) return AuthService.done(AuthResult.fail(session.isAuthenticated() ? "already-logged-in" : "not-logged-in"));
        Long id = session.accountId();
        if (id == null) return AuthService.done(AuthResult.fail("not-registered"));
        if (!session.busy.compareAndSet(false, true)) return AuthService.done(AuthResult.fail("please-wait"));
        Settings s = auth.settings();
        return auth.db(st -> {
            Account a = st.findById(id);
            if (a == null) return AuthResult.kick("kick-account-gone");
            long lock = auth.guard.lockMinutesLeft(a, session.ip);
            if (lock > 0) return AuthResult.kick("kick-locked", "minutes", lock);
            Proof proof = prove(a, code, session);
            if (proof != null) {
                AuthResult r = finish(st, session, id, proof.change());
                if (proof.recovery() && r.success()) {
                    int left = hashes(st.findById(id)).size();
                    auth.notifyAdmins("notify-2fa-recovery", "player", a.name, "ip", SecurityGuard.key(session.ip));
                    return AuthResult.authenticated("2fa-recovery-used", "left", left);
                }
                return r;
            }
            auth.guard.recordFailure(id, session.ip);
            int failed = session.incrementFailed();
            if (failed >= s.maxAttempts) {
                auth.guard.recordKick(id, session.ip);
                auth.log.info(session.name + " was kicked after " + failed + " wrong codes (" + SecurityGuard.key(session.ip) + ")");
                auth.notifyAdmins("notify-lockout", "player", session.name, "ip", SecurityGuard.key(session.ip), "attempts", failed);
                return AuthResult.kick("kick-wrong-code");
            }
            return AuthResult.fail("2fa-wrong-code", "left", s.maxAttempts - failed);
        }).exceptionally(t -> auth.failure(t, "two-factor")).whenComplete((r, t) -> session.busy.set(false));
    }

    private record Proof(java.util.function.Consumer<Account> change, boolean recovery) {
    }

    private Proof prove(Account a, String code, AuthSession session) {
        if (code == null || code.isBlank()) return null;
        String typed = code.trim();
        if (a.extra(SECRET) != null) {
            String secret = box.open(String.valueOf(a.extra(SECRET)));
            if (secret == null) {
                auth.log.severe("The two-factor secret of " + a.name + " cannot be read: data/secret.key was changed or lost. "
                        + "Restore it, or use /veylock 2fa " + a.name + " off.");
            } else {
                long last = a.extra(STEP) instanceof Number n ? n.longValue() : 0;
                long step = Totp.match(Totp.fromBase32(secret), typed, System.currentTimeMillis(), last);
                if (step > 0) return new Proof(x -> x.extra(STEP, step), false);
            }
        }
        if (session != null && email.takeLoginCode(a.id, session, typed)) return new Proof(null, false);
        String hash = box.fingerprint(normalize(typed));
        if (normalize(typed).length() == 10 && hashes(a).contains(hash)) {
            return new Proof(x -> {
                List<String> left = new ArrayList<>(hashes(x));
                left.remove(hash);
                x.extra(CODES, left.isEmpty() ? null : left);
            }, true);
        }
        return null;
    }

    static String normalize(String code) {
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < code.length() && sb.length() <= 10; i++) {
            char c = code.charAt(i);
            if (c != ' ' && c != '-') sb.append(Character.toUpperCase(c));
        }
        return sb.toString();
    }

    static List<String> hashes(Account a) {
        List<String> out = new ArrayList<>();
        if (a.extra(CODES) instanceof List<?> l) for (Object o : l) out.add(String.valueOf(o));
        return out;
    }

    private List<String> newCodes(Account a) {
        List<String> plain = new ArrayList<>();
        List<String> hashed = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            char[] c = new char[10];
            for (int j = 0; j < c.length; j++) c[j] = CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length()));
            String code = new String(c);
            hashed.add(box.fingerprint(code));
            plain.add(code.substring(0, 5) + "-" + code.substring(5));
        }
        a.extra(CODES, hashed);
        return plain;
    }

    private AuthResult unavailable(AuthSession session) {
        if (!auth.settings().twoFactorEnabled) return AuthResult.fail("2fa-disabled");
        boolean setup = session.state() == AuthState.NEED_SECOND_FACTOR_SETUP;
        if (!session.isAuthenticated() && !setup || session.accountId() == null) return AuthResult.fail("not-logged-in");
        return session.automatic() ? AuthResult.fail("confirm-first") : null;
    }

    public CompletableFuture<AppSetup> prepareApp(AuthSession session) {
        if (unavailable(session) != null) return AuthService.done(null);
        long id = session.accountId();
        return auth.db(st -> {
            Account a = st.findById(id);
            if (a == null || a.extra(SECRET) != null) return null;
            String secret = setups.get(id);
            if (secret == null) secret = Totp.newSecret();
            setups.put(id, secret, SETUP_TTL);
            return new AppSetup(secret, Totp.uri(auth.settings().twoFactorIssuer, a.name, secret));
        });
    }

    public CompletableFuture<AuthResult> setupApp(AuthSession session) {
        AuthResult no = unavailable(session);
        if (no != null) return AuthService.done(no);
        return prepareApp(session).thenApply(p -> p == null ? AuthResult.fail("2fa-app-already")
                : AuthResult.ok("2fa-app-setup", "secret", grouped(p.secret()), "raw", p.secret(), "uri", p.uri()))
                .exceptionally(t -> auth.failure(t, "two-factor setup"));
    }

    public static String grouped(String secret) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < secret.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append(' ');
            sb.append(secret.charAt(i));
        }
        return sb.toString();
    }

    public CompletableFuture<AuthResult> confirmApp(AuthSession session, String code) {
        AuthResult no = unavailable(session);
        if (no != null) return AuthService.done(no);
        long id = session.accountId();
        String secret = setups.get(id);
        if (secret == null) return AuthService.done(AuthResult.fail("2fa-setup-first"));
        long step = Totp.match(Totp.fromBase32(secret), code, System.currentTimeMillis(), 0);
        if (step <= 0) return AuthService.done(AuthResult.fail("2fa-setup-wrong"));
        return enable(session, a -> {
            a.extra(SECRET, box.seal(secret));
            a.extra(STEP, step);
        }, "2fa-app-on").whenComplete((r, t) -> {
            if (r != null && r.success()) setups.remove(id);
        });
    }

    private CompletableFuture<AuthResult> enable(AuthSession session, java.util.function.Consumer<Account> change, String key) {
        long id = session.accountId();
        return auth.db(st -> {
            Account a = st.findById(id);
            if (a == null) return AuthResult.kick("kick-account-gone");
            boolean first = active(a).isEmpty() || hashes(a).isEmpty();
            change.accept(a);
            List<String> codes = first ? newCodes(a) : List.of();
            st.update(a);
            session.secondFactor(true);
            session.secondStepDone(true);
            auth.guard.forgetTrust(id);
            auth.guard.trustSecondFactor(id, session.ip);
            boolean forced = session.state() == AuthState.NEED_SECOND_FACTOR_SETUP;
            if (forced) {
                LoginMethod m = session.pendingMethod() == null ? LoginMethod.PASSWORD : session.pendingMethod();
                session.authenticate(id, a.type, m);
            }
            auth.log.info(a.name + " turned two-factor login on");
            String shown = String.join("  ", codes);
            String k = first ? key + "-codes" : key;
            return forced ? AuthResult.authenticated(k, "codes", shown) : AuthResult.ok(k, "codes", shown);
        }).exceptionally(t -> auth.failure(t, "two-factor"));
    }

    private CompletableFuture<AuthResult> add(AuthSession session, Account a, String proof, java.util.function.Consumer<Account> change, String key) {
        if (!on(a) || session.secondStepDone()) return enable(session, change, key);
        return withProof(session, proof, x -> AuthResult.ok("ok")).thenCompose(r -> r.success() ? enable(session, change, key) : AuthService.done(r));
    }

    public CompletableFuture<AuthResult> enableDiscord(AuthSession session, String proof) {
        AuthResult no = unavailable(session);
        if (no != null) return AuthService.done(no);
        if (!discordConfigured()) return AuthService.done(AuthResult.fail("discord-disabled"));
        long id = session.accountId();
        return auth.db(st -> st.findById(id)).thenCompose(a -> {
            if (a == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            if (a.discordId == null) return AuthService.done(AuthResult.fail("discord-not-linked"));
            if (Boolean.TRUE.equals(a.extra(DISCORD))) return AuthService.done(AuthResult.fail("2fa-already-on"));
            return add(session, a, proof, x -> x.extra(DISCORD, true), "2fa-discord-on");
        }).exceptionally(t -> auth.failure(t, "two-factor"));
    }

    public CompletableFuture<AuthResult> enableEmail(AuthSession session, String proof) {
        AuthResult no = unavailable(session);
        if (no != null) return AuthService.done(no);
        if (!email.enabled()) return AuthService.done(AuthResult.fail("email-disabled"));
        long id = session.accountId();
        return auth.db(st -> st.findById(id)).thenCompose(a -> {
            if (a == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            if (a.email == null) return AuthService.done(AuthResult.fail("email-none"));
            if (Boolean.TRUE.equals(a.extra(EMAIL))) return AuthService.done(AuthResult.fail("2fa-already-on"));
            return add(session, a, proof, x -> x.extra(EMAIL, true), "2fa-email-on");
        }).exceptionally(t -> auth.failure(t, "two-factor"));
    }

    private CompletableFuture<AuthResult> withProof(AuthSession session, String proof, ProvenChange change) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        if (proof == null || proof.isBlank()) return AuthService.done(AuthResult.fail("2fa-proof-needed"));
        if (!session.busy.compareAndSet(false, true)) return AuthService.done(AuthResult.fail("please-wait"));
        long id = session.accountId();
        return auth.db(st -> st.findById(id)).thenCompose(a -> {
            if (a == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            Proof p = prove(a, proof, null);
            boolean app = a.extra(SECRET) != null && box.open(String.valueOf(a.extra(SECRET))) != null;
            CompletableFuture<Boolean> ok = p != null ? AuthService.done(true)
                    : a.hasPassword() && !app ? auth.verifyAsync(proof, a.passwordHash) : AuthService.done(false);
            return ok.thenCompose(good -> {
                if (!good) {
                    AuthResult r = auth.wrongPassword(session, id, app ? "2fa-wrong-proof-app" : "2fa-wrong-proof");
                    return AuthService.done(r.action() == AuthResult.Action.KICK ? AuthResult.kick("kick-wrong-code") : r);
                }
                if (p != null) session.secondStepDone(true);
                return auth.db(st -> {
                    Account cur = st.findById(id);
                    if (cur == null) return AuthResult.kick("kick-account-gone");
                    if (p != null && p.change() != null) p.change().accept(cur);
                    AuthResult r = change.apply(cur);
                    if (r.success()) st.update(cur);
                    return r;
                });
            });
        }).exceptionally(t -> auth.failure(t, "two-factor")).whenComplete((r, t) -> session.busy.set(false));
    }

    @FunctionalInterface
    private interface ProvenChange {
        AuthResult apply(Account a);
    }

    public CompletableFuture<AuthResult> disable(AuthSession session, Method method, String proof) {
        return withProof(session, proof, a -> {
            boolean had = method == null ? a.extra(SECRET) != null || a.extra(DISCORD) != null || a.extra(EMAIL) != null
                    : a.extra(key(method)) != null;
            if (!had) return AuthResult.fail("2fa-not-on");
            clear(a, method);
            session.secondFactor(on(a));
            auth.guard.forgetTrust(a.id);
            auth.log.info(a.name + " turned two-factor login " + (session.secondFactor() ? "method " + method + " " : "") + "off");
            return AuthResult.ok(session.secondFactor() ? "2fa-method-off" : "2fa-off");
        });
    }

    public CompletableFuture<AuthResult> newRecoveryCodes(AuthSession session, String proof) {
        return withProof(session, proof, a -> {
            if (!on(a)) return AuthResult.fail("2fa-not-on");
            return AuthResult.ok("2fa-new-codes", "codes", String.join("  ", newCodes(a)));
        });
    }

    private static String key(Method m) {
        return switch (m) {
            case APP -> SECRET;
            case DISCORD -> DISCORD;
            case EMAIL -> EMAIL;
        };
    }

    static void clear(Account a, Method method) {
        if (method == null || method == Method.APP) {
            a.extra(SECRET, null);
            a.extra(STEP, null);
        }
        if (method == null || method == Method.DISCORD) a.extra(DISCORD, null);
        if (method == null || method == Method.EMAIL) a.extra(EMAIL, null);
        if (a.extra(SECRET) == null && a.extra(DISCORD) == null && a.extra(EMAIL) == null) a.extra(CODES, null);
    }

    public String describe(Account a) {
        Set<Method> m = EnumSet.noneOf(Method.class);
        for (Method x : Method.values()) if (a.extra(key(x)) != null) m.add(x);
        return m.isEmpty() ? "-" : m.toString().toLowerCase(Locale.ROOT).replace("[", "").replace("]", "");
    }

    public CompletableFuture<AuthResult> adminReset(Account acc) {
        return auth.db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            clear(a, null);
            st.update(a);
            auth.guard.forgetTrust(a.id);
            AuthSession s = auth.session(a.serverUuid);
            if (s != null) s.secondFactor(false);
            return AuthResult.ok("admin-2fa-reset", "name", a.name);
        }).exceptionally(t -> {
            auth.log.log(Level.WARNING, "Could not reset two-factor login", t);
            return AuthResult.fail("error-storage");
        });
    }

    static boolean guarded(Account a, Method method) {
        return a.extra(key(method)) != null;
    }

    public boolean askedFor(AccountType type) {
        return type == AccountType.CRACKED || auth.settings().twoFactorAskVerified;
    }
}
