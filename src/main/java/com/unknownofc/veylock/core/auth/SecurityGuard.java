// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

final class SecurityGuard {
    private static final long HOUR = 3_600_000L;
    static final int SHARED = 3;
    static final int CROWD = 10;

    private static final class Crowd {
        private final Map<Long, Long> seen = new HashMap<>();

        synchronized void add(long accountId) {
            seen.put(accountId, System.currentTimeMillis());
        }

        synchronized int size() {
            long now = System.currentTimeMillis();
            seen.values().removeIf(at -> now - at > HOUR);
            return seen.size();
        }
    }

    private final ExpiringMap<String, AtomicInteger> joinsPerIp = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, AtomicInteger> failsPerIp = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, AtomicInteger> failsPerAccount = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, AtomicInteger> kicksPerAccount = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, Boolean> kickedFrom = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, Long> lockedAccounts = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, Long> lockedIps = new ExpiringMap<>(100_000);

    private final ExpiringMap<Long, String> ipSessions = new ExpiringMap<>(200_000);
    private final ExpiringMap<String, Boolean> trustedAddresses = new ExpiringMap<>(200_000);

    private final ExpiringMap<String, Crowd> namesPerIp = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, Crowd> playersPerIp = new ExpiringMap<>(100_000);

    private volatile Settings settings;
    private volatile boolean forgeable;

    SecurityGuard(Settings settings) {
        this.settings = settings;
    }

    void settings(Settings s) {
        this.settings = s;
    }

    void forgeable(boolean on) {
        forgeable = on;
    }

    static String key(InetAddress ip) {
        return ip == null ? "unknown" : ip.getHostAddress();
    }

    private static String network(InetAddress ip) {
        return ip instanceof Inet6Address ? Account.network(key(ip)) : key(ip);
    }

    static boolean local(InetAddress ip) {
        if (ip == null || ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress() || ip.isAnyLocalAddress()) return true;
        byte[] raw = ip.getAddress();
        return raw.length == 16 && (raw[0] & 0xfe) == 0xfc;
    }

    boolean trustworthy(InetAddress ip) {
        if (forgeable || local(ip)) return false;
        Crowd seen = namesPerIp.get(network(ip));
        return seen == null || seen.size() < SHARED;
    }

    int crowd(InetAddress ip) {
        Crowd seen = ip == null ? null : playersPerIp.get(network(ip));
        return seen == null ? 0 : seen.size();
    }

    boolean allowJoin(InetAddress ip) {
        int max = settings.maxJoinsPerIpPerMinute;
        if (max <= 0 || local(ip)) return true;
        AtomicInteger n = joinsPerIp.compute(network(ip), 60_000, (k, v) -> v == null ? new AtomicInteger() : v);
        return n.incrementAndGet() <= max * Math.max(1, crowd(ip));
    }

    boolean tooManyAccounts(int registered, InetAddress ip) {
        int max = settings.maxAccountsPerIp;
        return max > 0 && !local(ip) && registered >= max && crowd(ip) < Math.max(CROWD, max * 3);
    }

    private static void note(ExpiringMap<String, Crowd> map, long accountId, InetAddress ip) {
        String key = network(ip);
        Crowd c = map.compute(key, HOUR, (k, v) -> v == null ? new Crowd() : v);
        c.add(accountId);
        map.put(key, c, HOUR);
    }

    void noteName(long accountId, InetAddress ip) {
        if (ip != null) note(namesPerIp, accountId, ip);
    }

    void notePlayer(long accountId, InetAddress ip, boolean offline) {
        if (ip == null) return;
        if (offline) note(namesPerIp, accountId, ip);
        note(playersPerIp, accountId, ip);
    }

    void rememberSession(long accountId, InetAddress ip) {
        int minutes = settings.sessionMinutes;
        if (minutes <= 0 || !trustworthy(ip)) return;
        ipSessions.put(accountId, key(ip), minutes * 60_000L);
    }

    boolean hasSession(long accountId, InetAddress ip) {
        if (settings.sessionMinutes <= 0 || !trustworthy(ip)) return false;
        String s = ipSessions.get(accountId);
        return s != null && s.equals(key(ip));
    }

    void forgetSession(long accountId) {
        ipSessions.remove(accountId);
    }

    void trustSecondFactor(long accountId, InetAddress ip) {
        int minutes = settings.twoFactorTrustMinutes;
        if (minutes <= 0 || !trustworthy(ip)) return;
        trustedAddresses.put(accountId + "|" + key(ip), Boolean.TRUE, minutes * 60_000L);
    }

    boolean secondFactorTrusted(long accountId, InetAddress ip) {
        return settings.twoFactorTrustMinutes > 0 && trustworthy(ip) && trustedAddresses.containsKey(accountId + "|" + key(ip));
    }

    void forgetTrust(long accountId) {
        String prefix = accountId + "|";
        trustedAddresses.removeIf((k, v) -> k.startsWith(prefix));
    }

    private boolean ownAddress(long accountId, InetAddress ip, String lastIp) {
        return lastIp != null && trustworthy(ip) && lastIp.equals(key(ip)) && !kickedFrom.containsKey(accountId + "|" + key(ip));
    }

    long lockMinutesLeft(Account account, InetAddress ip) {
        return account == null ? lockMinutesLeft(null, ip, null) : lockMinutesLeft(account.id, ip, account.lastIp);
    }

    long lockMinutesLeft(Long accountId, InetAddress ip, String lastIp) {
        long now = System.currentTimeMillis();
        long until = 0;
        if (accountId != null && !ownAddress(accountId, ip, lastIp)) {
            Long u = lockedAccounts.get(accountId);
            if (u != null) until = Math.max(until, u);
        }
        if (!local(ip) && !(crowd(ip) >= SHARED && key(ip).equals(lastIp))) {
            Long u = lockedIps.get(network(ip));
            if (u != null) until = Math.max(until, u);
        }
        return until > now ? Math.max(1, (until - now + 59_999) / 60_000) : 0;
    }

    private void lockAccount(long accountId) {
        long ms = settings.lockoutMinutes * 60_000L;
        lockedAccounts.put(accountId, System.currentTimeMillis() + ms, ms);
        kicksPerAccount.remove(accountId);
        failsPerAccount.remove(accountId);
    }

    void recordFailure(long accountId, InetAddress ip) {
        long window = settings.lockoutMinutes * 60_000L * 3;
        int limit = settings.maxAttempts * settings.lockoutAfterKicks;
        int fails = failsPerAccount.compute(accountId, window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
        if (fails >= limit) lockAccount(accountId);
        if (!local(ip)) {
            String key = network(ip);
            int ipFails = failsPerIp.compute(key, window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
            if (ipFails >= limit * 2 * Math.max(1, crowd(ip))) {
                lockedIps.put(key, System.currentTimeMillis() + settings.lockoutMinutes * 60_000L, settings.lockoutMinutes * 60_000L);
                failsPerIp.remove(key);
            }
        }
    }

    void recordKick(long accountId, InetAddress ip) {
        long window = settings.lockoutMinutes * 60_000L * 3;
        kickedFrom.put(accountId + "|" + key(ip), Boolean.TRUE, window);
        int kicks = kicksPerAccount.compute(accountId, window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
        if (kicks >= settings.lockoutAfterKicks) lockAccount(accountId);
    }

    void recordSuccess(long accountId) {
        failsPerAccount.remove(accountId);
        kicksPerAccount.remove(accountId);
    }

    void unlock(long accountId) {
        lockedAccounts.remove(accountId);
        kicksPerAccount.remove(accountId);
        failsPerAccount.remove(accountId);
        String prefix = accountId + "|";
        kickedFrom.removeIf((k, v) -> k.startsWith(prefix));
    }

    void cleanup() {
        joinsPerIp.cleanup();
        failsPerIp.cleanup();
        failsPerAccount.cleanup();
        kicksPerAccount.cleanup();
        kickedFrom.cleanup();
        trustedAddresses.cleanup();
        lockedAccounts.cleanup();
        lockedIps.cleanup();
        ipSessions.cleanup();
        namesPerIp.cleanup();
        playersPerIp.cleanup();
    }
}
