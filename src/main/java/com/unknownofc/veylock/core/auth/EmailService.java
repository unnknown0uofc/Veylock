// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.config.Messages;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.mail.SmtpMailer;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.logging.Level;

public final class EmailService {
    @FunctionalInterface
    public interface MailSender {
        void send(String to, String subject, String body) throws Exception;
    }

    public interface Templates {
        String subject(String kind);

        String body(String kind);
    }

    record Pending(long accountId, String email, String code, long expires, AtomicInteger tries) {
    }

    static final int MAX_TRIES = 5;
    static final long LINK_COOLDOWN_MS = 60_000;
    static final long RECOVER_COOLDOWN_MS = 120_000;
    static final int MAX_SENDS_PER_IP_PER_HOUR = 6;
    static final int MAX_RECOVERIES_PER_ACCOUNT_PER_HOUR = 3;
    static final int MAX_MAILS_PER_ADDRESS_PER_HOUR = 5;

    private final AuthService auth;
    private final Executor io;
    private volatile MailSender mailer;
    private volatile Templates templates;
    private final ExpiringMap<Long, Pending> links = new ExpiringMap<>(20_000);
    private final ExpiringMap<Long, Pending> recoveries = new ExpiringMap<>(20_000);
    private final ExpiringMap<String, Long> cooldowns = new ExpiringMap<>(50_000);
    private final ExpiringMap<String, AtomicInteger> hourly = new ExpiringMap<>(50_000);
    private final SecureRandom random = new SecureRandom();

    public EmailService(AuthService auth, Executor io) {
        this.auth = auth;
        this.io = io;
    }

    public void configure(MailSender mailer, Templates templates) {
        this.mailer = mailer;
        this.templates = templates;
    }

    public static MailSender smtp(Settings s) {
        SmtpMailer m = new SmtpMailer(new SmtpMailer.Config(s.smtpHost, s.smtpPort, SmtpMailer.Security.valueOf(s.smtpSecurity.name()),
                s.smtpUsername, s.smtpPassword, s.mailFromAddress, s.mailFromName, 15_000));
        return m::send;
    }

    public boolean enabled() {
        return mailer != null && templates != null;
    }

    public void tick() {
        links.cleanup();
        recoveries.cleanup();
        cooldowns.cleanup();
        hourly.cleanup();
    }

    public static boolean validEmail(String email) {
        return SmtpMailer.isSafeAddress(email);
    }

    public static String mask(String email) {
        if (email == null) return "-";
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        String l = local.length() <= 2 ? local.charAt(0) + "*" : local.charAt(0) + "***" + local.charAt(local.length() - 1);
        int dot = domain.lastIndexOf('.');
        String d = dot <= 0 ? "***" : domain.charAt(0) + "***" + domain.substring(dot);
        return l + "@" + d;
    }

    private String newCode() {
        return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
    }

    private static boolean sameCode(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.trim().getBytes(StandardCharsets.UTF_8));
    }

    private long cooldownLeft(String key) {
        Long until = cooldowns.get(key);
        long left = until == null ? 0 : until - System.currentTimeMillis();
        return left > 0 ? (left + 999) / 1000 : 0;
    }

    private boolean takeHourly(String key, int max) {
        AtomicInteger n = hourly.compute(key, 3_600_000, (k, v) -> v == null ? new AtomicInteger() : v);
        return n.incrementAndGet() <= max;
    }

    private CompletableFuture<Void> deliver(String to, String kind, Object... args) {
        MailSender m = mailer;
        Templates t = templates;
        if (m == null || t == null) return CompletableFuture.failedFuture(new IllegalStateException("email disabled"));
        String subject = fill(t.subject(kind), args);
        String body = fill(t.body(kind), args);
        try {
            return CompletableFuture.runAsync(() -> {
                try {
                    m.send(to, subject, body);
                } catch (Exception e) {
                    throw new java.util.concurrent.CompletionException(e);
                }
            }, io);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    static String fill(String template, Object... args) {
        return Messages.fill(template, UnaryOperator.identity(), args);
    }

    private Object[] mailArgs(String player, String code) {
        Settings s = auth.settings();
        return new Object[]{"player", player, "code", code, "minutes", s.emailCodeMinutes, "server", s.mailServerName};
    }

    public CompletableFuture<AuthResult> add(AuthSession session, String email) {
        if (!enabled()) return AuthService.done(AuthResult.fail("email-disabled"));
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        if (session.type() == AccountType.PREMIUM) return AuthService.done(AuthResult.fail("email-premium"));
        if (email == null || !validEmail(email)) return AuthService.done(AuthResult.fail("email-invalid"));
        String clean = email.trim();
        long id = session.accountId();
        long wait = cooldownLeft("a:" + id);
        if (wait > 0) return AuthService.done(AuthResult.fail("email-cooldown", "seconds", wait));
        Settings s = auth.settings();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            if (!acc.hasPassword()) return AuthResult.fail("no-password-set");
            if (acc.email != null && acc.email.equalsIgnoreCase(clean)) return AuthResult.fail("email-same");
            if (acc.email != null) return AuthResult.fail("email-already-linked", "email", mask(acc.email));
            if (st.countByEmail(clean) >= s.maxAccountsPerEmail) return AuthResult.fail("email-too-many-accounts", "max", s.maxAccountsPerEmail);
            return null;
        }).thenCompose(problem -> {
            if (problem != null) return AuthService.done(problem);
            if (!takeHourly("ip:" + SecurityGuard.key(session.ip), MAX_SENDS_PER_IP_PER_HOUR)
                    || !takeHourly("to:" + clean.toLowerCase(Locale.ROOT), MAX_MAILS_PER_ADDRESS_PER_HOUR)) {
                return AuthService.done(AuthResult.fail("email-cooldown", "seconds", 3600));
            }
            String code = newCode();
            long ttl = s.emailCodeMinutes * 60_000L;
            links.put(id, new Pending(id, clean, code, System.currentTimeMillis() + ttl, new AtomicInteger()), ttl);
            cooldowns.put("a:" + id, System.currentTimeMillis() + LINK_COOLDOWN_MS, LINK_COOLDOWN_MS);
            return deliver(clean, "verify", mailArgs(session.name, code)).handle((v, err) -> {
                if (err != null) {
                    links.remove(id);
                    auth.log.log(Level.WARNING, "Could not send the verification email for " + session.name + ": " + AuthService.unwrap(err).getMessage());
                    return AuthResult.fail("email-send-failed");
                }
                return AuthResult.ok("email-code-sent", "email", mask(clean), "minutes", s.emailCodeMinutes);
            });
        }).exceptionally(t -> auth.failure(t, "email add"));
    }

    public CompletableFuture<AuthResult> verify(AuthSession session, String code) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        long id = session.accountId();
        Pending p = links.get(id);
        if (p == null || p.expires() < System.currentTimeMillis()) {
            links.remove(id);
            return AuthService.done(AuthResult.fail("email-code-expired"));
        }
        if (!sameCode(p.code(), code)) {
            if (p.tries().incrementAndGet() >= MAX_TRIES) {
                links.remove(id);
                return AuthService.done(AuthResult.fail("email-code-expired"));
            }
            return AuthService.done(AuthResult.fail("email-code-wrong", "left", MAX_TRIES - p.tries().get()));
        }
        links.remove(id);
        Settings s = auth.settings();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            if (st.countByEmail(p.email()) >= s.maxAccountsPerEmail && (acc.email == null || !acc.email.equalsIgnoreCase(p.email()))) {
                return AuthResult.fail("email-too-many-accounts", "max", s.maxAccountsPerEmail);
            }
            acc.email = p.email();
            st.update(acc);
            auth.log.info("[Veylock] " + acc.name + " linked a verified email address");
            return AuthResult.ok("email-linked", "email", mask(p.email()));
        }).exceptionally(t -> auth.failure(t, "email verify"));
    }

    public CompletableFuture<AuthResult> remove(AuthSession session, String password) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        long id = session.accountId();
        return auth.db(st -> st.findById(id)).thenCompose(acc -> {
            if (acc == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            if (acc.email == null) return AuthService.done(AuthResult.fail("email-none"));
            if (!acc.hasPassword()) return AuthService.done(AuthResult.fail("no-password-set"));
            return auth.verifyAsync(password, acc.passwordHash).thenCompose(ok -> {
                if (!ok) return AuthService.done(AuthResult.fail("wrong-password-simple"));
                return auth.db(st -> {
                    Account a = st.findById(id);
                    if (a == null) return AuthResult.kick("kick-account-gone");
                    a.email = null;
                    st.update(a);
                    return AuthResult.ok("email-removed");
                });
            });
        }).exceptionally(t -> auth.failure(t, "email remove"));
    }

    public CompletableFuture<AuthResult> show(AuthSession session) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        long id = session.accountId();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            return acc.email == null ? AuthResult.ok("email-none") : AuthResult.ok("email-show", "email", mask(acc.email));
        }).exceptionally(t -> auth.failure(t, "email show"));
    }

    public CompletableFuture<AuthResult> recover(AuthSession session) {
        if (!enabled()) return AuthService.done(AuthResult.fail("email-disabled"));
        if (session.isAuthenticated()) return AuthService.done(AuthResult.fail("already-logged-in"));
        if (session.state() != AuthState.NEED_LOGIN || session.accountId() == null) return AuthService.done(AuthResult.fail("not-registered"));
        long id = session.accountId();
        long wait = cooldownLeft("r:" + id);
        if (wait > 0) return AuthService.done(AuthResult.fail("email-cooldown", "seconds", wait));
        Settings s = auth.settings();
        return auth.db(st -> st.findById(id)).thenCompose(acc -> {
            if (acc == null) return AuthService.done(AuthResult.kick("kick-account-gone"));
            if (acc.email == null) return AuthService.done(AuthResult.fail("email-recover-none"));
            if (!takeHourly("rh:" + id, MAX_RECOVERIES_PER_ACCOUNT_PER_HOUR)
                    || !takeHourly("ip:" + SecurityGuard.key(session.ip), MAX_SENDS_PER_IP_PER_HOUR)
                    || !takeHourly("to:" + acc.email.toLowerCase(Locale.ROOT), MAX_MAILS_PER_ADDRESS_PER_HOUR)) {
                return AuthService.done(AuthResult.fail("email-cooldown", "seconds", 3600));
            }
            String code = newCode();
            long ttl = s.emailCodeMinutes * 60_000L;
            recoveries.put(id, new Pending(id, acc.email, code, System.currentTimeMillis() + ttl, new AtomicInteger()), ttl);
            cooldowns.put("r:" + id, System.currentTimeMillis() + RECOVER_COOLDOWN_MS, RECOVER_COOLDOWN_MS);
            return deliver(acc.email, "recover", mailArgs(acc.name, code)).handle((v, err) -> {
                if (err != null) {
                    recoveries.remove(id);
                    auth.log.log(Level.WARNING, "Could not send the recovery email for " + acc.name + ": " + AuthService.unwrap(err).getMessage());
                    return AuthResult.fail("email-send-failed");
                }
                return AuthResult.ok("email-recover-sent", "email", mask(acc.email), "minutes", s.emailCodeMinutes);
            });
        }).exceptionally(t -> auth.failure(t, "email recover"));
    }

    public CompletableFuture<AuthResult> reset(AuthSession session, String code, String password, String confirm) {
        if (session.isAuthenticated()) return AuthService.done(AuthResult.fail("already-logged-in"));
        if (session.accountId() == null) return AuthService.done(AuthResult.fail("not-registered"));
        long id = session.accountId();
        Pending p = recoveries.get(id);
        if (p == null || p.expires() < System.currentTimeMillis()) {
            recoveries.remove(id);
            return AuthService.done(AuthResult.fail("email-code-expired"));
        }
        if (!sameCode(p.code(), code)) {
            if (p.tries().incrementAndGet() >= MAX_TRIES) {
                recoveries.remove(id);
                return AuthService.done(AuthResult.fail("email-code-expired"));
            }
            return AuthService.done(AuthResult.fail("email-code-wrong", "left", MAX_TRIES - p.tries().get()));
        }
        Settings s = auth.settings();
        if (s.confirmPassword && (confirm == null || !confirm.equals(password))) return AuthService.done(AuthResult.fail("password-mismatch"));
        String bad = auth.checkPassword(password, auth.baseName(session.name));
        if (bad != null) return AuthService.done(AuthResult.fail(bad, "min", s.minPasswordLength, "max", s.maxPasswordLength));
        recoveries.remove(id);
        if (!session.busy.compareAndSet(false, true)) return AuthService.done(AuthResult.fail("please-wait"));
        return auth.hashAsync(password).thenCompose(hash -> auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            acc.passwordHash = hash;
            acc.lastLoginAt = System.currentTimeMillis();
            acc.lastIp = SecurityGuard.key(session.ip);
            st.update(acc);
            auth.guard.unlock(acc.id);
            auth.guard.forgetSession(acc.id);
            auth.guard.recordSuccess(acc.id);
            session.authenticate(acc.id, acc.type, LoginMethod.EMAIL_RECOVERY);
            auth.guard.rememberSession(acc.id, session.ip);
            auth.log.info("[Veylock] " + acc.name + " reset their password by email (" + SecurityGuard.key(session.ip) + ")");
            auth.notifyAdmins("notify-password-recovered", "player", acc.name, "ip", SecurityGuard.key(session.ip));
            return AuthResult.authenticated("email-reset-success");
        })).exceptionally(t -> auth.failure(t, "email reset")).whenComplete((r, t) -> session.busy.set(false));
    }

    public CompletableFuture<AuthResult> adminSet(Account acc, String email) {
        boolean clear = email == null || email.equalsIgnoreCase("none") || email.equals("-");
        if (!clear && !validEmail(email)) return AuthService.done(AuthResult.fail("email-invalid"));
        return auth.db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            a.email = clear ? null : email.trim();
            st.update(a);
            return AuthResult.ok("admin-email-set", "name", a.name, "email", a.email == null ? "-" : a.email);
        }).exceptionally(t -> auth.failure(t, "admin email"));
    }
}
