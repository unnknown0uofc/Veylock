// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.PasswordHasher;
import com.unknownofc.veylock.core.mojang.MojangClient;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.DuplicateKeyException;
import com.unknownofc.veylock.core.storage.StorageException;
import com.unknownofc.veylock.core.util.ExpiringMap;
import com.unknownofc.veylock.core.util.NameSkeleton;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class AuthService {
    record Attempt(AttemptKind kind, boolean inProgress, long accountId) {
    }

    @FunctionalInterface
    interface StoreCall<T> {
        T run(AccountStore store) throws StorageException;
    }

    public enum OnlineState { NONE, AUTHENTICATED, UNAUTHENTICATED }

    private final AccountStore store;
    private final ExecutorService storageExecutor;
    private final ExecutorService hashExecutor;
    private final MojangClient mojang;
    final Logger log;
    final SecurityGuard guard;
    private final ExpiringMap<String, Attempt> attempts = new ExpiringMap<>(50_000);
    private final Map<UUID, AuthSession> sessions = new ConcurrentHashMap<>();
    private volatile Settings settings;
    private volatile PasswordHasher hasher;
    private volatile boolean standalone;
    private volatile Notifier notifier = (key, args) -> { };

    public AuthService(Settings settings, AccountStore store, ExecutorService storageExecutor, ExecutorService hashExecutor,
                       MojangClient mojang, Logger log) {
        this.settings = settings;
        this.store = store;
        this.storageExecutor = storageExecutor;
        this.hashExecutor = hashExecutor;
        this.mojang = mojang;
        this.log = log;
        this.guard = new SecurityGuard(settings);
        this.hasher = new PasswordHasher(settings.bcryptCost);
    }

    public void settings(Settings s) {
        this.settings = s;
        this.guard.settings(s);
        if (hasher.bcryptCost() != s.bcryptCost) this.hasher = new PasswordHasher(s.bcryptCost);
        mojang.setTtl(s.lookupCacheMinutes, s.negativeCacheMinutes);
    }

    public Settings settings() {
        return settings;
    }

    public void notifier(Notifier n) {
        this.notifier = n == null ? (key, args) -> { } : n;
    }

    void notifyAdmins(String key, Object... args) {
        try {
            notifier.notify(key, args);
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Notification failed", e);
        }
    }

    public boolean prefixMode() {
        return settings.offlinePrefixEnabled;
    }

    public String offlineName(String typed) {
        Settings s = settings;
        return s.offlinePrefixEnabled ? s.offlinePrefix + typed : typed;
    }

    public String baseName(String name) {
        Settings s = settings;
        if (name != null && s.offlinePrefixEnabled && name.startsWith(s.offlinePrefix)) return name.substring(s.offlinePrefix.length());
        return name;
    }

    public void standalone(boolean standalone) {
        this.standalone = standalone;
    }

    public AccountStore store() {
        return store;
    }

    public MojangClient mojang() {
        return mojang;
    }

    static String attemptKey(String nameLower, InetAddress ip) {
        return nameLower + "|" + SecurityGuard.key(ip);
    }

    public boolean allowJoin(InetAddress ip) {
        return guard.allowJoin(ip);
    }

    public boolean validName(String name) {
        return name != null && settings.nameRegex.matcher(name).matches();
    }

    public void tick() {
        attempts.cleanup();
        guard.cleanup();
        mojang.cleanup();
    }

    <T> CompletableFuture<T> db(StoreCall<T> call) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return call.run(store);
                } catch (StorageException e) {
                    throw new CompletionException(e);
                }
            }, storageExecutor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    CompletableFuture<String> hashAsync(String password) {
        PasswordHasher h = hasher;
        try {
            return CompletableFuture.supplyAsync(() -> h.hash(password), hashExecutor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    CompletableFuture<Boolean> verifyAsync(String password, String stored) {
        PasswordHasher h = hasher;
        try {
            return CompletableFuture.supplyAsync(() -> h.verify(password, stored), hashExecutor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    static Throwable unwrap(Throwable t) {
        while (t instanceof CompletionException && t.getCause() != null) t = t.getCause();
        return t;
    }

    AuthResult failure(Throwable t, String context) {
        Throwable e = unwrap(t);
        if (e instanceof RejectedExecutionException) return AuthResult.fail("error-busy");
        log.log(Level.WARNING, "Error during " + context + ": " + e, e instanceof StorageException ? null : e);
        return AuthResult.fail("error-storage");
    }

    public CompletableFuture<PreLoginDecision> decide(String typedName, UUID clientUuid, InetAddress ip, OnlineState online) {
        if (settings.offlinePrefixEnabled) return decidePrefixed(typedName, clientUuid, ip, online);
        LoginContext ctx = new LoginContext(typedName, ip);
        Settings s = settings;
        if (!validName(typedName)) return CompletableFuture.completedFuture(PreLoginDecision.deny(ctx, "kick-invalid-name"));
        if (!guard.allowJoin(ip)) return CompletableFuture.completedFuture(PreLoginDecision.deny(ctx, "kick-too-many-connections"));
        if (online == OnlineState.AUTHENTICATED) return CompletableFuture.completedFuture(PreLoginDecision.deny(ctx, "kick-already-online"));

        String key = ctx.attemptKey();
        return db(st -> st.findByName(ctx.nameLower)).thenCompose(account -> {
            long lock = guard.lockMinutesLeft(account == null ? null : account.id, ip);
            if (lock > 0) return done(PreLoginDecision.deny(ctx, "kick-locked", "minutes", lock));

            Attempt attempt = attempts.get(key);
            if (attempt != null) {
                if (attempt.inProgress()) {
                    attempts.remove(key);
                    switch (attempt.kind()) {
                        case CONVERSION:
                            ctx.notices.add("notice-premium-verify-failed");
                            return done(offlineOrDenyIfOnline(ctx, online));
                        case CLAIM:
                            ctx.notices.add("notice-claim-failed");
                            return done(offlineOrDenyIfOnline(ctx, online));
                        case UNKNOWN_PREMIUM:
                        default:
                            if (account == null) {
                                if (!s.allowCrackedOnPremiumNames) return done(PreLoginDecision.deny(ctx, "kick-premium-name"));
                                ctx.notices.add("notice-premium-name");
                                return done(offlineOrDenyIfOnline(ctx, online));
                            }
                            break;
                    }
                } else {
                    attempts.put(key, new Attempt(attempt.kind(), true, attempt.accountId()), s.secondAttemptSeconds * 1000L);
                    ctx.attempt = attempt.kind();
                    ctx.attemptAccountId = attempt.accountId();
                    return done(PreLoginDecision.online(ctx));
                }
            }

            if (account != null) {
                switch (account.type) {
                    case PREMIUM:
                        ctx.lookupUuid = account.premiumUuid;
                        return done(PreLoginDecision.online(ctx));
                    case BEDROCK:
                        return done(PreLoginDecision.deny(ctx, "kick-name-bedrock"));
                    case CRACKED:
                    default:
                        return done(offlineOrDenyIfOnline(ctx, online));
                }
            }

            if (!s.premiumAutoLogin) return done(offlineOrDenyIfOnline(ctx, online));

            return mojang.lookup(typedName).thenCompose(lookup -> {
                switch (lookup.status()) {
                    case NOT_PREMIUM:
                        return done(offlineOrDenyIfOnline(ctx, online));
                    case ERROR:
                        if (s.apiFailurePolicy == Settings.ApiFailurePolicy.DENY) return done(PreLoginDecision.deny(ctx, "kick-api-down"));
                        return done(offlineOrDenyIfOnline(ctx, online));
                    case PREMIUM:
                    default:
                        ctx.lookupUuid = lookup.uuid();
                        if (s.clientUuidHint && clientUuid != null && !clientUuid.equals(lookup.uuid())) {
                            if (!s.allowCrackedOnPremiumNames) return done(PreLoginDecision.deny(ctx, "kick-premium-name"));
                            ctx.notices.add("notice-premium-name");
                            return done(offlineOrDenyIfOnline(ctx, online));
                        }
                        attempts.put(key, new Attempt(AttemptKind.UNKNOWN_PREMIUM, true, -1), s.secondAttemptSeconds * 1000L);
                        ctx.attempt = AttemptKind.UNKNOWN_PREMIUM;
                        return done(PreLoginDecision.online(ctx));
                }
            });
        }).orTimeout(15, TimeUnit.SECONDS).exceptionally(t -> {
            Throwable e = unwrap(t);
            if (!(e instanceof java.util.concurrent.TimeoutException) && !(e instanceof RejectedExecutionException)) {
                log.log(Level.WARNING, "Pre-login check failed for " + typedName + ": " + e, e instanceof StorageException ? null : e);
            }
            return PreLoginDecision.deny(ctx, e instanceof StorageException ? "kick-storage" : "kick-busy");
        });
    }

    private CompletableFuture<PreLoginDecision> decidePrefixed(String typedName, UUID clientUuid, InetAddress ip, OnlineState online) {
        LoginContext ctx = new LoginContext(typedName, ip);
        Settings s = settings;
        if (!validName(typedName)) return done(PreLoginDecision.deny(ctx, "kick-invalid-name"));
        if (!guard.allowJoin(ip)) return done(PreLoginDecision.deny(ctx, "kick-too-many-connections"));
        String key = ctx.attemptKey();
        return db(st -> st.findByName(ctx.nameLower)).thenCompose(account -> {
            long lock = guard.lockMinutesLeft(account == null ? null : account.id, ip);
            if (lock > 0) return done(PreLoginDecision.deny(ctx, "kick-locked", "minutes", lock));
            boolean legacy = account != null && account.type == AccountType.CRACKED;
            boolean premiumAccount = account != null && account.type == AccountType.PREMIUM;
            Attempt attempt = attempts.get(key);
            if (attempt != null) {
                if (attempt.inProgress()) {
                    attempts.remove(key);
                    ctx.notices.add("notice-premium-verify-failed");
                    return done(offlinePrefixed(ctx, online, legacy));
                }
                if (premiumAccount && online == OnlineState.AUTHENTICATED) return done(PreLoginDecision.deny(ctx, "kick-already-online"));
                attempts.put(key, new Attempt(attempt.kind(), true, attempt.accountId()), s.secondAttemptSeconds * 1000L);
                ctx.attempt = attempt.kind();
                ctx.attemptAccountId = attempt.accountId();
                return done(PreLoginDecision.online(ctx));
            }
            if (premiumAccount) {
                if (s.clientUuidHint && clientUuid != null && account.premiumUuid != null && !clientUuid.equals(account.premiumUuid)) {
                    return done(offlinePrefixed(ctx, online, false));
                }
                if (online == OnlineState.AUTHENTICATED) return done(PreLoginDecision.deny(ctx, "kick-already-online"));
                ctx.lookupUuid = account.premiumUuid;
                return done(PreLoginDecision.online(ctx));
            }
            if (!s.premiumAutoLogin || account != null && account.type == AccountType.BEDROCK || legacy && clientUuid == null) {
                return done(offlinePrefixed(ctx, online, legacy));
            }
            return mojang.lookup(typedName).thenCompose(lookup -> {
                switch (lookup.status()) {
                    case NOT_PREMIUM:
                        return done(offlinePrefixed(ctx, online, legacy));
                    case ERROR:
                        if (s.apiFailurePolicy == Settings.ApiFailurePolicy.DENY) return done(PreLoginDecision.deny(ctx, "kick-api-down"));
                        return done(offlinePrefixed(ctx, online, legacy));
                    case PREMIUM:
                    default:
                        ctx.lookupUuid = lookup.uuid();
                        if (s.clientUuidHint && clientUuid != null && !clientUuid.equals(lookup.uuid())) {
                            return done(offlinePrefixed(ctx, online, legacy));
                        }
                        attempts.put(key, new Attempt(AttemptKind.UNKNOWN_PREMIUM, true, -1), s.secondAttemptSeconds * 1000L);
                        ctx.attempt = AttemptKind.UNKNOWN_PREMIUM;
                        return done(PreLoginDecision.online(ctx));
                }
            });
        }).orTimeout(15, TimeUnit.SECONDS).exceptionally(t -> {
            Throwable e = unwrap(t);
            if (!(e instanceof java.util.concurrent.TimeoutException) && !(e instanceof RejectedExecutionException)) {
                log.log(Level.WARNING, "Pre-login check failed for " + typedName + ": " + e, e instanceof StorageException ? null : e);
            }
            return PreLoginDecision.deny(ctx, e instanceof StorageException ? "kick-storage" : "kick-busy");
        });
    }

    private PreLoginDecision offlinePrefixed(LoginContext ctx, OnlineState typedOnline, boolean legacy) {
        Settings s = settings;
        int max = 16 - s.offlinePrefix.length();
        if (ctx.typedName.length() > max) return PreLoginDecision.deny(ctx, "kick-name-too-long", "max", max);
        if (onlineState(s.offlinePrefix + ctx.typedName) != OnlineState.NONE) return PreLoginDecision.deny(ctx, "kick-already-online");
        if (legacy && typedOnline != OnlineState.NONE) return PreLoginDecision.deny(ctx, "kick-already-online");
        return PreLoginDecision.offline(ctx);
    }

    private static PreLoginDecision offlineOrDenyIfOnline(LoginContext ctx, OnlineState online) {
        if (online != OnlineState.NONE) return PreLoginDecision.deny(ctx, "kick-already-online");
        return PreLoginDecision.offline(ctx);
    }

    static <T> CompletableFuture<T> done(T v) {
        return CompletableFuture.completedFuture(v);
    }

    public CompletableFuture<ProfileResolution> resolvePremium(LoginContext ctx, UUID mojangUuid, String mojangName, InetAddress ip) {
        String nameLower = mojangName.toLowerCase(Locale.ROOT);
        List<String> notices = new ArrayList<>();
        AttemptKind kind = null;
        long attemptAccount = -1;
        if (ctx != null) {
            attempts.remove(ctx.attemptKey());
            notices.addAll(ctx.notices);
            kind = ctx.attempt;
            attemptAccount = ctx.attemptAccountId;
        }
        mojang.remember(mojangName, mojangUuid);
        final AttemptKind fKind = kind;
        final long fAttemptAccount = attemptAccount;
        long now = System.currentTimeMillis();
        String ipStr = SecurityGuard.key(ip);

        return db(st -> {
            if (fKind == AttemptKind.CONVERSION) {
                Account acc = fAttemptAccount > 0 ? st.findById(fAttemptAccount) : st.findByName(nameLower);
                if (acc != null && acc.type == AccountType.CRACKED && acc.nameLower != null
                        && nameLower.equals(baseName(acc.nameLower).toLowerCase(Locale.ROOT))) {
                    Account other = st.findByPremiumUuid(mojangUuid);
                    if (other != null && other.id != acc.id) setAside(st, other, acc, mojangName);
                    Account holderOfName = st.findByName(nameLower);
                    if (holderOfName != null && holderOfName.id != acc.id) {
                        releaseOrMove(st, holderOfName, "taken over by its premium owner " + mojangName + " (" + mojangUuid + ")");
                    }
                    acc.nameLower = nameLower;
                    acc.type = AccountType.PREMIUM;
                    acc.premiumUuid = mojangUuid;
                    acc.name = mojangName;
                    acc.lastLoginAt = now;
                    acc.lastIp = ipStr;
                    st.update(acc);
                    log.info("[Veylock] " + mojangName + " converted their account to premium (data kept, uuid " + acc.serverUuid + ")");
                    notices.add("notice-premium-enabled");
                    return premiumResolution(acc, notices);
                }
            }

            Account acc = st.findByPremiumUuid(mojangUuid);
            Account holder = st.findByName(nameLower);
            if (holder != null && (acc == null || holder.id != acc.id)) {
                if (holder.type == AccountType.CRACKED && fKind == AttemptKind.CLAIM) {
                    notices.add("notice-claim-success");
                }
                releaseOrMove(st, holder, "claimed by its premium owner " + mojangName + " (" + mojangUuid + ")");
            }
            if (acc != null) {
                if (!nameLower.equals(acc.nameLower)) {
                    log.info("[Veylock] Premium player " + acc.name + " is now called " + mojangName + " (account and uuid kept)");
                }
                acc.name = mojangName;
                acc.nameLower = nameLower;
                if (acc.type != AccountType.PREMIUM) acc.type = AccountType.PREMIUM;
                acc.lastLoginAt = now;
                acc.lastIp = ipStr;
                st.update(acc);
                return premiumResolution(acc, notices);
            }
            Account fresh = new Account();
            fresh.type = AccountType.PREMIUM;
            fresh.name = mojangName;
            fresh.nameLower = nameLower;
            fresh.premiumUuid = mojangUuid;
            fresh.serverUuid = pickServerUuid(st, AccountType.PREMIUM, mojangName, mojangUuid);
            fresh.registeredAt = now;
            fresh.lastLoginAt = now;
            fresh.registerIp = ipStr;
            fresh.lastIp = ipStr;
            fresh = st.insert(fresh);
            log.info("[Veylock] New premium account " + mojangName + " -> server uuid " + fresh.serverUuid);
            if (settings.offlinePrefixEnabled) {
                Account twin = st.findByName(offlineName(mojangName).toLowerCase(Locale.ROOT));
                if (twin != null && twin.type == AccountType.CRACKED && twin.passwordHash != null) notices.add("notice-offline-twin");
            }
            return premiumResolution(fresh, notices);
        }).exceptionally(t -> {
            log.log(Level.WARNING, "Could not resolve premium profile for " + mojangName, unwrap(t));
            return ProfileResolution.deny("kick-storage");
        });
    }

    private ProfileResolution premiumResolution(Account acc, List<String> notices) {
        return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.AUTHENTICATED, acc.id,
                AccountType.PREMIUM, LoginMethod.PREMIUM_AUTO, false, notices);
    }

    public CompletableFuture<ProfileResolution> resolveCracked(LoginContext ctx, String typedName, InetAddress ip) {
        if (settings.offlinePrefixEnabled) return resolveCrackedPrefixed(ctx, typedName, ip);
        String nameLower = typedName.toLowerCase(Locale.ROOT);
        List<String> notices = ctx != null ? new ArrayList<>(ctx.notices) : new ArrayList<>();
        if (!validName(typedName)) return done(ProfileResolution.deny("kick-invalid-name"));
        Settings s = settings;
        return db(st -> {
            Account acc = st.findByName(nameLower);
            if (acc != null) {
                long lock = guard.lockMinutesLeft(acc.id, ip);
                if (lock > 0) return ProfileResolution.deny("kick-locked", "minutes", lock);
                if (acc.type == AccountType.BEDROCK) return ProfileResolution.deny("kick-name-bedrock");
                if (acc.type == AccountType.PREMIUM) {
                    if (!standalone) return ProfileResolution.deny("kick-premium-rejoin");
                    if (!acc.hasPassword()) return ProfileResolution.deny("kick-premium-needs-proxy");
                }
                if (s.strictNameCase && !acc.name.equals(typedName)) return ProfileResolution.deny("kick-name-case", "name", acc.name);
                guard.noteAccountOnIp(acc.id, ip);
                if (!acc.hasPassword()) {
                    return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.NEED_REGISTER, acc.id,
                            acc.type, null, false, notices);
                }
                if (guard.hasSession(acc.id, ip)) {
                    acc.lastLoginAt = System.currentTimeMillis();
                    st.update(acc);
                    return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.AUTHENTICATED, acc.id,
                            acc.type, LoginMethod.SESSION, false, notices);
                }
                return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.NEED_LOGIN, acc.id,
                        acc.type, null, false, notices);
            }
            if (s.blockLookalikeNames) {
                Account similar = findLookalike(st, typedName);
                if (similar != null) {
                    notifyAdmins("notify-lookalike", "player", typedName, "similar", similar.name);
                    return ProfileResolution.deny("kick-lookalike-name", "name", similar.name);
                }
            }
            if (s.maxAccountsPerIp > 0 && guard.trustworthy(ip) && st.countByRegisterIp(SecurityGuard.key(ip)) >= s.maxAccountsPerIp) {
                return ProfileResolution.deny("kick-too-many-accounts", "max", s.maxAccountsPerIp);
            }
            UUID uuid = pickServerUuid(st, AccountType.CRACKED, typedName, null);
            return new ProfileResolution(false, null, null, uuid, typedName, AuthState.NEED_REGISTER, null,
                    null, null, false, notices);
        }).exceptionally(t -> {
            log.log(Level.WARNING, "Could not resolve profile for " + typedName, unwrap(t));
            return ProfileResolution.deny("kick-storage");
        });
    }

    private CompletableFuture<ProfileResolution> resolveCrackedPrefixed(LoginContext ctx, String typedName, InetAddress ip) {
        Settings s = settings;
        List<String> notices = ctx != null ? new ArrayList<>(ctx.notices) : new ArrayList<>();
        if (!validName(typedName)) return done(ProfileResolution.deny("kick-invalid-name"));
        int max = 16 - s.offlinePrefix.length();
        if (typedName.length() > max) return done(ProfileResolution.deny("kick-name-too-long", "max", max));
        String stored = s.offlinePrefix + typedName;
        String storedLower = stored.toLowerCase(Locale.ROOT);
        return db(st -> {
            Account acc = st.findByName(storedLower);
            if (acc == null) {
                Account legacy = st.findByName(typedName.toLowerCase(Locale.ROOT));
                if (legacy != null && legacy.type == AccountType.CRACKED) {
                    acc = moveToPrefix(st, legacy);
                    if (acc != null) notices.add("notice-name-moved");
                }
            }
            if (acc != null) {
                long lock = guard.lockMinutesLeft(acc.id, ip);
                if (lock > 0) return ProfileResolution.deny("kick-locked", "minutes", lock);
                if (acc.type == AccountType.BEDROCK) return ProfileResolution.deny("kick-name-bedrock");
                if (acc.type == AccountType.PREMIUM) return ProfileResolution.deny("kick-premium-rejoin");
                if (s.strictNameCase && !acc.name.equals(stored)) return ProfileResolution.deny("kick-name-case", "name", baseName(acc.name));
                guard.noteAccountOnIp(acc.id, ip);
                if (!acc.hasPassword()) {
                    return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.NEED_REGISTER, acc.id,
                            acc.type, null, false, notices);
                }
                if (guard.hasSession(acc.id, ip)) {
                    acc.lastLoginAt = System.currentTimeMillis();
                    st.update(acc);
                    return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.AUTHENTICATED, acc.id,
                            acc.type, LoginMethod.SESSION, false, notices);
                }
                return new ProfileResolution(false, null, null, acc.serverUuid, acc.name, AuthState.NEED_LOGIN, acc.id,
                        acc.type, null, false, notices);
            }
            if (s.blockLookalikeNames) {
                Account similar = findLookalike(st, stored);
                if (similar != null) {
                    notifyAdmins("notify-lookalike", "player", stored, "similar", similar.name);
                    return ProfileResolution.deny("kick-lookalike-name", "name", similar.name);
                }
            }
            if (s.maxAccountsPerIp > 0 && guard.trustworthy(ip) && st.countByRegisterIp(SecurityGuard.key(ip)) >= s.maxAccountsPerIp) {
                return ProfileResolution.deny("kick-too-many-accounts", "max", s.maxAccountsPerIp);
            }
            UUID uuid = pickServerUuid(st, AccountType.CRACKED, stored, null);
            notices.add("notice-offline-name");
            return new ProfileResolution(false, null, null, uuid, stored, AuthState.NEED_REGISTER, null,
                    null, null, false, notices);
        }).exceptionally(t -> {
            log.log(Level.WARNING, "Could not resolve profile for " + typedName, unwrap(t));
            return ProfileResolution.deny("kick-storage");
        });
    }

    Account moveToPrefix(AccountStore st, Account acc) throws StorageException {
        Settings s = settings;
        if (acc.name == null || acc.name.startsWith(s.offlinePrefix)) return acc;
        String target = s.offlinePrefix + acc.name;
        if (target.length() > 16) return null;
        Account holder = st.findByName(target.toLowerCase(Locale.ROOT));
        if (holder != null && holder.id != acc.id) return null;
        String old = acc.name;
        acc.name = target;
        acc.nameLower = target.toLowerCase(Locale.ROOT);
        st.update(acc);
        log.info("[Veylock] Offline account " + old + " is now called " + target + " (uuid " + acc.serverUuid + " kept)");
        notifyAdmins("notify-name-moved", "old", old, "name", target);
        return acc;
    }

    private void setAside(AccountStore st, Account old, Account into, String ownerName) throws StorageException {
        log.warning("[Veylock] Premium account " + old.name + " (#" + old.id + ", uuid " + old.serverUuid + ") was set aside: its owner "
                + ownerName + " moved the offline account " + into.name + " into premium. Restore it with /veylock rename #" + old.id + " <name>.");
        if (into.email == null && old.email != null) {
            into.email = old.email;
            old.email = null;
        }
        if (into.discordId == null && old.discordId != null) {
            into.discordId = old.discordId;
            old.discordId = null;
        }
        old.premiumUuid = null;
        old.nameLower = null;
        old.type = AccountType.CRACKED;
        old.passwordHash = null;
        st.update(old);
        notifyAdmins("notify-premium-merged", "name", ownerName, "old", into.name, "id", old.id);
    }

    private void releaseOrMove(AccountStore st, Account holder, String reason) throws StorageException {
        if (settings.offlinePrefixEnabled && holder.type == AccountType.CRACKED && moveToPrefix(st, holder) != null) return;
        releaseName(st, holder, reason);
    }

    public CompletableFuture<ProfileResolution> resolveBedrock(UUID uuid, String name, String xuid, boolean linked, InetAddress ip) {
        Settings s = settings;
        long now = System.currentTimeMillis();
        String ipStr = SecurityGuard.key(ip);
        return db(st -> {
            Account acc = st.findByServerUuid(uuid);
            if (acc == null && linked) acc = st.findByPremiumUuid(uuid);
            if (acc == null) {
                acc = new Account();
                acc.type = AccountType.BEDROCK;
                acc.name = name;
                String lower = name.toLowerCase(Locale.ROOT);
                acc.nameLower = st.findByName(lower) == null ? lower : null;
                acc.serverUuid = uuid;
                acc.xuid = xuid;
                acc.registeredAt = now;
                acc.lastLoginAt = now;
                acc.registerIp = ipStr;
                acc.lastIp = ipStr;
                try {
                    acc = st.insert(acc);
                } catch (DuplicateKeyException e) {
                    if (!"name".equals(e.field())) throw e;
                    acc.nameLower = null;
                    acc = st.insert(acc);
                }
            } else {
                acc.lastLoginAt = now;
                acc.lastIp = ipStr;
                if (acc.type == AccountType.BEDROCK && xuid != null) acc.xuid = xuid;
                st.update(acc);
            }
            if (s.bedrockAutoLogin) {
                return new ProfileResolution(false, null, null, uuid, name, AuthState.AUTHENTICATED, acc.id,
                        AccountType.BEDROCK, LoginMethod.BEDROCK_AUTO, true, List.of());
            }
            return new ProfileResolution(false, null, null, uuid, name, acc.hasPassword() ? AuthState.NEED_LOGIN : AuthState.NEED_REGISTER,
                    acc.id, AccountType.BEDROCK, null, true, List.of());
        }).exceptionally(t -> {
            log.log(Level.WARNING, "Could not resolve Bedrock profile for " + name, unwrap(t));
            return ProfileResolution.deny("kick-storage");
        });
    }

    public Account findLookalike(AccountStore st, String name) throws StorageException {
        List<String> candidates = NameSkeleton.lowerCandidates(name, 729);
        if (candidates == null) return null;
        String lower = name.toLowerCase(Locale.ROOT);
        candidates.remove(lower);
        if (candidates.isEmpty()) return null;
        String skeleton = NameSkeleton.of(name);
        for (Account a : st.findByNames(candidates)) {
            if (a.name != null && a.nameLower != null && !a.nameLower.equals(lower) && NameSkeleton.of(a.name).equals(skeleton)) return a;
        }
        return null;
    }

    public UUID pickServerUuid(AccountStore st, AccountType type, String name, UUID mojangUuid) throws StorageException {
        List<UUID> candidates = new ArrayList<>();
        UUID offline = UuidUtil.offline(name);
        if (type == AccountType.PREMIUM && settings.premiumUuidMode == Settings.UuidMode.MOJANG && mojangUuid != null) {
            candidates.add(mojangUuid);
            candidates.add(offline);
        } else {
            candidates.add(offline);
            if (mojangUuid != null) candidates.add(mojangUuid);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (int i = 1; i <= 3; i++) candidates.add(UuidUtil.alternative(lower, i));
        for (UUID c : candidates) {
            if (st.findByServerUuid(c) == null) return c;
        }
        UUID r;
        do {
            r = UUID.randomUUID();
        } while (st.findByServerUuid(r) != null);
        return r;
    }

    private void releaseName(AccountStore st, Account holder, String reason) throws StorageException {
        log.warning("[Veylock] Name '" + holder.name + "' released from account #" + holder.id + " (" + holder.type
                + ", uuid " + holder.serverUuid + "): " + reason + ". Use /veylock rename to give that account a new name.");
        holder.nameLower = null;
        st.update(holder);
        notifyAdmins("notify-name-released", "name", holder.name, "reason", reason);
    }

    public AuthSession openSession(ProfileResolution r, InetAddress ip) {
        AuthSession s = new AuthSession(r.uuid(), r.name(), ip, r.bedrock(), r.state(), r.accountId(), r.type(), r.method(), r.notices());
        AuthSession old = sessions.put(r.uuid(), s);
        if (old != null) log.fine("Replaced stale session of " + r.name());
        if (r.accountId() != null && r.state() == AuthState.AUTHENTICATED && r.type() == AccountType.CRACKED) {
            guard.noteAccountOnIp(r.accountId(), ip);
        }
        return s;
    }

    public AuthSession session(UUID uuid) {
        return uuid == null ? null : sessions.get(uuid);
    }

    public AuthSession sessionByName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (AuthSession s : sessions.values()) if (s.nameLower.equals(lower)) return s;
        return null;
    }

    public void closeSession(UUID uuid) {
        sessions.remove(uuid);
    }

    public void closeSession(AuthSession session) {
        if (session != null) sessions.remove(session.uuid, session);
    }

    public Collection<AuthSession> sessions() {
        return sessions.values();
    }

    public OnlineState onlineState(String name) {
        AuthSession s = sessionByName(name);
        if (s == null) return OnlineState.NONE;
        return s.isAuthenticated() ? OnlineState.AUTHENTICATED : OnlineState.UNAUTHENTICATED;
    }

    public String checkPassword(String password, String name) {
        Settings s = settings;
        if (password.length() < s.minPasswordLength) return "password-too-short";
        if (password.length() > s.maxPasswordLength) return "password-too-long";
        if (password.equalsIgnoreCase(name)) return "password-is-name";
        if (s.blockedPasswords.contains(password.toLowerCase(Locale.ROOT))) return "password-too-weak";
        for (int i = 0; i < password.length(); i++) {
            if (Character.isISOControl(password.charAt(i))) return "password-invalid-chars";
        }
        return null;
    }

    public CompletableFuture<AuthResult> register(AuthSession session, String password, String confirm) {
        Settings s = settings;
        if (session.isAuthenticated()) return done(AuthResult.fail("already-logged-in"));
        if (session.state() == AuthState.NEED_LOGIN) return done(AuthResult.fail("already-registered"));
        if (s.confirmPassword && (confirm == null || !confirm.equals(password))) return done(AuthResult.fail("password-mismatch"));
        String bad = checkPassword(password, session.name);
        if (bad != null) return done(AuthResult.fail(bad, "min", s.minPasswordLength, "max", s.maxPasswordLength));
        if (!session.busy.compareAndSet(false, true)) return done(AuthResult.fail("please-wait"));

        String ipStr = SecurityGuard.key(session.ip);
        return hashAsync(password).thenCompose(hash -> db(st -> {
            long now = System.currentTimeMillis();
            Long existingId = session.accountId();
            if (existingId != null) {
                Account acc = st.findById(existingId);
                if (acc == null) return AuthResult.kick("kick-account-gone");
                if (acc.hasPassword()) return AuthResult.fail("already-registered");
                acc.passwordHash = hash;
                acc.lastLoginAt = now;
                acc.lastIp = ipStr;
                st.update(acc);
                session.authenticate(acc.id, acc.type, LoginMethod.REGISTER);
                guard.rememberSession(acc.id, session.ip);
                return AuthResult.authenticated("register-success");
            }
            if (s.maxAccountsPerIp > 0 && guard.trustworthy(session.ip) && st.countByRegisterIp(ipStr) >= s.maxAccountsPerIp) {
                return AuthResult.fail("too-many-accounts", "max", s.maxAccountsPerIp);
            }
            if (s.blockLookalikeNames) {
                Account similar = findLookalike(st, session.name);
                if (similar != null) {
                    notifyAdmins("notify-lookalike", "player", session.name, "similar", similar.name);
                    return AuthResult.kick("kick-lookalike-name", "name", similar.name);
                }
            }
            Account acc = new Account();
            acc.type = AccountType.CRACKED;
            acc.name = session.name;
            acc.nameLower = session.nameLower;
            acc.serverUuid = session.uuid;
            acc.passwordHash = hash;
            acc.registeredAt = now;
            acc.lastLoginAt = now;
            acc.registerIp = ipStr;
            acc.lastIp = ipStr;
            try {
                acc = st.insert(acc);
            } catch (DuplicateKeyException e) {
                return AuthResult.kick(e.field().equals("name") ? "kick-name-taken" : "kick-uuid-conflict");
            }
            session.authenticate(acc.id, AccountType.CRACKED, LoginMethod.REGISTER);
            guard.rememberSession(acc.id, session.ip);
            guard.noteAccountOnIp(acc.id, session.ip);
            log.info("[Veylock] " + acc.name + " registered (uuid " + acc.serverUuid + ")");
            notifyAdmins("notify-register", "player", acc.name, "ip", ipStr);
            return AuthResult.authenticated("register-success");
        })).exceptionally(t -> failure(t, "register")).whenComplete((r, t) -> session.busy.set(false));
    }

    public CompletableFuture<AuthResult> login(AuthSession session, String password) {
        Settings s = settings;
        if (session.isAuthenticated()) return done(AuthResult.fail("already-logged-in"));
        if (session.state() == AuthState.NEED_REGISTER) return done(AuthResult.fail("not-registered"));
        Long id = session.accountId();
        if (id == null) return done(AuthResult.fail("not-registered"));
        long lock = guard.lockMinutesLeft(id, session.ip);
        if (lock > 0) return done(AuthResult.kick("kick-locked", "minutes", lock));
        if (!session.busy.compareAndSet(false, true)) return done(AuthResult.fail("please-wait"));

        return db(st -> st.findById(id)).thenCompose(acc -> {
            if (acc == null) return done(AuthResult.kick("kick-account-gone"));
            if (!acc.hasPassword()) return done(AuthResult.fail("not-registered"));
            return verifyAsync(password, acc.passwordHash).thenCompose(ok -> {
                if (!ok) {
                    guard.recordFailure(acc.id, session.ip);
                    int failed = session.incrementFailed();
                    if (failed >= s.maxAttempts) {
                        guard.recordKick(acc.id);
                        log.info("[Veylock] " + session.name + " was kicked after " + failed + " wrong passwords (" + SecurityGuard.key(session.ip) + ")");
                        notifyAdmins("notify-lockout", "player", session.name, "ip", SecurityGuard.key(session.ip), "attempts", failed);
                        return done(AuthResult.kick("kick-wrong-password"));
                    }
                    return done(AuthResult.fail("wrong-password", "left", s.maxAttempts - failed));
                }
                CompletableFuture<String> rehash = hasher.needsRehash(acc.passwordHash) ? hashAsync(password) : done(null);
                return rehash.thenCompose(newHash -> db(st -> {
                    if (newHash != null) acc.passwordHash = newHash;
                    acc.lastLoginAt = System.currentTimeMillis();
                    acc.lastIp = SecurityGuard.key(session.ip);
                    st.update(acc);
                    guard.recordSuccess(acc.id);
                    session.authenticate(acc.id, acc.type, LoginMethod.PASSWORD);
                    guard.rememberSession(acc.id, session.ip);
                    guard.noteAccountOnIp(acc.id, session.ip);
                    return AuthResult.authenticated("login-success");
                }));
            });
        }).exceptionally(t -> failure(t, "login")).whenComplete((r, t) -> session.busy.set(false));
    }

    public CompletableFuture<AuthResult> changePassword(AuthSession session, String oldPassword, String newPassword) {
        if (!session.isAuthenticated()) return done(AuthResult.fail("not-logged-in"));
        Long id = session.accountId();
        if (id == null) return done(AuthResult.fail("not-registered"));
        Settings s = settings;
        String bad = checkPassword(newPassword, session.name);
        if (bad != null) return done(AuthResult.fail(bad, "min", s.minPasswordLength, "max", s.maxPasswordLength));
        if (!session.busy.compareAndSet(false, true)) return done(AuthResult.fail("please-wait"));
        return db(st -> st.findById(id)).thenCompose(acc -> {
            if (acc == null) return done(AuthResult.kick("kick-account-gone"));
            if (!acc.hasPassword()) return done(AuthResult.fail("no-password-set"));
            return verifyAsync(oldPassword, acc.passwordHash).thenCompose(ok -> {
                if (!ok) return done(AuthResult.fail("wrong-old-password"));
                return hashAsync(newPassword).thenCompose(hash -> db(st -> {
                    acc.passwordHash = hash;
                    st.update(acc);
                    guard.forgetSession(acc.id);
                    guard.rememberSession(acc.id, session.ip);
                    return AuthResult.ok("password-changed");
                }));
            });
        }).exceptionally(t -> failure(t, "changepassword")).whenComplete((r, t) -> session.busy.set(false));
    }

    public CompletableFuture<AuthResult> unregister(AuthSession session, String password) {
        if (!session.isAuthenticated()) return done(AuthResult.fail("not-logged-in"));
        Long id = session.accountId();
        if (id == null || session.type() != AccountType.CRACKED) return done(AuthResult.fail("unregister-not-cracked"));
        if (!session.busy.compareAndSet(false, true)) return done(AuthResult.fail("please-wait"));
        return db(st -> st.findById(id)).thenCompose(acc -> {
            if (acc == null) return done(AuthResult.kick("kick-account-gone"));
            return verifyAsync(password, acc.passwordHash).thenCompose(ok -> {
                if (!ok) return done(AuthResult.fail("wrong-password-simple"));
                return db(st -> {
                    st.delete(acc.id);
                    guard.forgetSession(acc.id);
                    log.info("[Veylock] " + acc.name + " deleted their account");
                    return AuthResult.kickOk("kick-unregistered");
                });
            });
        }).exceptionally(t -> failure(t, "unregister")).whenComplete((r, t) -> session.busy.set(false));
    }

    public AuthResult logout(AuthSession session) {
        if (!session.isAuthenticated()) return AuthResult.fail("not-logged-in");
        if (session.type() != AccountType.CRACKED || session.accountId() == null) return AuthResult.fail("logout-not-cracked");
        guard.forgetSession(session.accountId());
        session.deauthenticate(AuthState.NEED_LOGIN);
        return AuthResult.kickOk("kick-logged-out");
    }

    public CompletableFuture<AuthResult> requestPremium(AuthSession session, boolean confirmed) {
        if (standalone) return done(AuthResult.fail("premium-needs-proxy"));
        if (session.bedrock) return done(AuthResult.fail("premium-bedrock"));
        Settings s = settings;
        if (session.isAuthenticated() && session.type() != AccountType.CRACKED) return done(AuthResult.fail("already-premium"));
        boolean prefixed = s.offlinePrefixEnabled;
        if (!prefixed && !session.isAuthenticated() && session.state() == AuthState.NEED_LOGIN && !s.allowNameClaim) {
            return done(AuthResult.fail("claim-disabled"));
        }
        String base = baseName(session.name);
        return mojang.lookup(base).thenCompose(lookup -> {
            if (lookup.status() == MojangClient.Status.ERROR) return done(AuthResult.fail("error-mojang"));
            if (!lookup.premium()) return done(AuthResult.fail("not-premium-name"));
            String key = attemptKey(base.toLowerCase(Locale.ROOT), session.ip);
            long ttl = s.secondAttemptSeconds * 1000L;
            if (session.isAuthenticated()) {
                if (!confirmed) {
                    Long self = session.accountId();
                    UUID owner = lookup.uuid();
                    return db(st -> {
                        Account existing = owner == null ? null : st.findByPremiumUuid(owner);
                        if (existing != null && (self == null || existing.id != self)) {
                            return AuthResult.ok("premium-confirm-merge", "name", existing.name);
                        }
                        return AuthResult.ok("premium-confirm");
                    });
                }
                attempts.put(key, new Attempt(AttemptKind.CONVERSION, false, session.accountId()), ttl);
                return done(AuthResult.kickOk("kick-premium-verify"));
            }
            if (prefixed) {
                if (!confirmed) return done(AuthResult.ok("premium-retry-confirm"));
                attempts.put(key, new Attempt(AttemptKind.UNKNOWN_PREMIUM, false, -1), ttl);
                return done(AuthResult.kickOk("kick-premium-verify"));
            }
            if (!confirmed) return done(AuthResult.ok(session.state() == AuthState.NEED_LOGIN ? "claim-confirm" : "premium-retry-confirm"));
            attempts.put(key, new Attempt(AttemptKind.CLAIM, false, session.accountId() == null ? -1 : session.accountId()), ttl);
            return done(AuthResult.kickOk("kick-premium-verify"));
        }).exceptionally(t -> failure(t, "premium"));
    }

    public CompletableFuture<AuthResult> toCracked(AuthSession session, String password, String confirm) {
        if (!session.isAuthenticated() || session.type() != AccountType.PREMIUM || session.accountId() == null) {
            return done(AuthResult.fail("cracked-not-premium"));
        }
        Settings s = settings;
        if (s.confirmPassword && (confirm == null || !confirm.equals(password))) return done(AuthResult.fail("password-mismatch"));
        String bad = checkPassword(password, session.name);
        if (bad != null) return done(AuthResult.fail(bad, "min", s.minPasswordLength, "max", s.maxPasswordLength));
        if (!session.busy.compareAndSet(false, true)) return done(AuthResult.fail("please-wait"));
        long id = session.accountId();
        return hashAsync(password).thenCompose(hash -> db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            if (s.offlinePrefixEnabled && acc.name != null && !acc.name.startsWith(s.offlinePrefix)) {
                String target = s.offlinePrefix + acc.name;
                if (target.length() > 16) return AuthResult.fail("cracked-name-too-long", "max", 16 - s.offlinePrefix.length());
                Account holder = st.findByName(target.toLowerCase(Locale.ROOT));
                if (holder != null && holder.id != acc.id) return AuthResult.fail("cracked-name-taken", "name", target);
                acc.name = target;
                acc.nameLower = target.toLowerCase(Locale.ROOT);
            }
            acc.type = AccountType.CRACKED;
            acc.premiumUuid = null;
            acc.passwordHash = hash;
            st.update(acc);
            log.info("[Veylock] " + acc.name + " switched to cracked mode (password login)");
            return AuthResult.kickOk("kick-now-cracked", "name", acc.name);
        })).exceptionally(t -> failure(t, "cracked")).whenComplete((r, t) -> session.busy.set(false));
    }

    public CompletableFuture<Account> findAccount(String nameOrUuid) {
        UUID u = UuidUtil.parse(nameOrUuid);
        return db(st -> {
            if (u != null) {
                Account a = st.findByServerUuid(u);
                return a != null ? a : st.findByPremiumUuid(u);
            }
            if (nameOrUuid.startsWith("#")) {
                try {
                    return st.findById(Long.parseLong(nameOrUuid.substring(1)));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            Account a = st.findByName(nameOrUuid.toLowerCase(Locale.ROOT));
            if (a == null && settings.offlinePrefixEnabled && !nameOrUuid.startsWith(settings.offlinePrefix)) {
                a = st.findByName((settings.offlinePrefix + nameOrUuid).toLowerCase(Locale.ROOT));
            }
            return a;
        });
    }

    public CompletableFuture<Boolean> adminDelete(Account acc) {
        return db(st -> {
            guard.forgetSession(acc.id);
            return st.delete(acc.id);
        });
    }

    public CompletableFuture<AuthResult> adminSetPassword(Account acc, String password) {
        return hashAsync(password).thenCompose(hash -> db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            a.passwordHash = hash;
            st.update(a);
            guard.forgetSession(a.id);
            guard.unlock(a.id);
            return AuthResult.ok("admin-password-set", "name", a.name);
        })).exceptionally(t -> failure(t, "admin setpassword"));
    }

    public CompletableFuture<AuthResult> adminSetPremium(Account acc) {
        return mojang.lookup(baseName(acc.name)).thenCompose(lookup -> {
            if (lookup.status() == MojangClient.Status.ERROR) return done(AuthResult.fail("error-mojang"));
            if (!lookup.premium()) return done(AuthResult.fail("not-premium-name"));
            return db(st -> {
                Account a = st.findById(acc.id);
                if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
                Account other = st.findByPremiumUuid(lookup.uuid());
                if (other != null && other.id != a.id) return AuthResult.fail("admin-premium-taken", "name", other.name);
                Account holder = st.findByName(lookup.name().toLowerCase(Locale.ROOT));
                if (holder != null && holder.id != a.id) return AuthResult.fail("admin-name-taken", "name", holder.name);
                a.type = AccountType.PREMIUM;
                a.premiumUuid = lookup.uuid();
                a.name = lookup.name();
                a.nameLower = lookup.name().toLowerCase(Locale.ROOT);
                st.update(a);
                return AuthResult.ok("admin-now-premium", "name", a.name);
            });
        }).exceptionally(t -> failure(t, "admin setpremium"));
    }

    public CompletableFuture<AuthResult> adminSetCracked(Account acc) {
        return db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            Settings s = settings;
            if (s.offlinePrefixEnabled && a.nameLower != null && !a.name.startsWith(s.offlinePrefix)) {
                String target = s.offlinePrefix + a.name;
                if (target.length() > 16) return AuthResult.fail("admin-invalid-name");
                Account holder = st.findByName(target.toLowerCase(Locale.ROOT));
                if (holder != null && holder.id != a.id) return AuthResult.fail("admin-name-taken", "name", holder.name);
                a.name = target;
                a.nameLower = target.toLowerCase(Locale.ROOT);
            }
            a.type = AccountType.CRACKED;
            a.premiumUuid = null;
            st.update(a);
            return AuthResult.ok(a.hasPassword() ? "admin-now-cracked" : "admin-now-cracked-nopass", "name", a.name);
        }).exceptionally(t -> failure(t, "admin setcracked"));
    }

    public CompletableFuture<AuthResult> adminRename(Account acc, String newName) {
        String base = baseName(newName);
        if (!validName(base)) return done(AuthResult.fail("admin-invalid-name"));
        return db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            String target = a.type == AccountType.CRACKED ? offlineName(base) : base;
            if (target.length() > 16) return AuthResult.fail("admin-invalid-name");
            Account holder = st.findByName(target.toLowerCase(Locale.ROOT));
            if (holder != null && holder.id != a.id) return AuthResult.fail("admin-name-taken", "name", holder.name);
            String old = a.name;
            a.name = target;
            a.nameLower = target.toLowerCase(Locale.ROOT);
            st.update(a);
            return AuthResult.ok("admin-renamed", "old", old, "name", target, "uuid", a.serverUuid);
        }).exceptionally(t -> failure(t, "admin rename"));
    }

    public CompletableFuture<AuthResult> adminRelease(Account acc) {
        return db(st -> {
            Account a = st.findById(acc.id);
            if (a == null || a.nameLower == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            releaseName(st, a, "released by an admin");
            return AuthResult.ok("admin-released", "name", a.name);
        }).exceptionally(t -> failure(t, "admin release"));
    }

    public void adminUnlock(Account acc) {
        guard.unlock(acc.id);
    }

    public boolean forceLogin(AuthSession session) {
        Long id = session.accountId();
        if (session.isAuthenticated() || id == null) return false;
        session.authenticate(id, session.type() == null ? AccountType.CRACKED : session.type(), LoginMethod.ADMIN_FORCE);
        return true;
    }

    public CompletableFuture<long[]> stats() {
        return db(st -> {
            long premium = 0, cracked = 0, bedrock = 0;
            for (Account a : st.listAll()) {
                switch (a.type) {
                    case PREMIUM -> premium++;
                    case CRACKED -> cracked++;
                    case BEDROCK -> bedrock++;
                }
            }
            return new long[]{premium + cracked + bedrock, premium, cracked, bedrock};
        });
    }

    public <T> CompletableFuture<T> withStore(StoreFunction<T> fn) {
        return db(fn::apply);
    }

    @FunctionalInterface
    public interface StoreFunction<T> {
        T apply(AccountStore store) throws StorageException;
    }
}
