// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.net.InetAddress;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

final class SecurityGuard {
    private static final long HOUR = 3_600_000L;

    private final ExpiringMap<String, AtomicInteger> joinsPerIp = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, AtomicInteger> failsPerIp = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, AtomicInteger> failsPerAccount = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, AtomicInteger> kicksPerAccount = new ExpiringMap<>(100_000);
    private final ExpiringMap<Long, Long> lockedAccounts = new ExpiringMap<>(100_000);
    private final ExpiringMap<String, Long> lockedIps = new ExpiringMap<>(100_000);

    private final ExpiringMap<Long, String> ipSessions = new ExpiringMap<>(200_000);

    private final ExpiringMap<String, Set<Long>> accountsPerIp = new ExpiringMap<>(100_000);

    private volatile Settings settings;

    SecurityGuard(Settings settings) {
        this.settings = settings;
    }

    void settings(Settings s) {
        this.settings = s;
    }

    static String key(InetAddress ip) {
        return ip == null ? "unknown" : ip.getHostAddress();
    }

    boolean trustworthy(InetAddress ip) {
        if (ip == null) return false;
        if (ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress() || ip.isAnyLocalAddress()) return false;
        Set<Long> seen = accountsPerIp.get(key(ip));
        if (seen == null) return true;
        synchronized (seen) {
            return seen.size() < 3;
        }
    }

    boolean allowJoin(InetAddress ip) {
        int max = settings.maxJoinsPerIpPerMinute;
        if (max <= 0 || !trustworthy(ip)) return true;
        AtomicInteger n = joinsPerIp.compute(key(ip), 60_000, (k, v) -> v == null ? new AtomicInteger() : v);
        return n.incrementAndGet() <= max;
    }

    void noteAccountOnIp(long accountId, InetAddress ip) {
        if (ip == null) return;
        Set<Long> set = accountsPerIp.compute(key(ip), HOUR, (k, v) -> v == null ? new HashSet<>() : v);
        synchronized (set) {
            set.add(accountId);
        }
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

    long lockMinutesLeft(Long accountId, InetAddress ip) {
        long now = System.currentTimeMillis();
        long until = 0;
        if (accountId != null) {
            Long u = lockedAccounts.get(accountId);
            if (u != null) until = Math.max(until, u);
        }
        if (trustworthy(ip)) {
            Long u = lockedIps.get(key(ip));
            if (u != null) until = Math.max(until, u);
        }
        return until > now ? Math.max(1, (until - now + 59_999) / 60_000) : 0;
    }

    void recordFailure(long accountId, InetAddress ip) {
        long window = settings.lockoutMinutes * 60_000L * 3;
        failsPerAccount.compute(accountId, window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
        if (trustworthy(ip)) {
            int ipFails = failsPerIp.compute(key(ip), window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
            if (ipFails >= settings.maxAttempts * settings.lockoutAfterKicks * 2) {
                lockedIps.put(key(ip), System.currentTimeMillis() + settings.lockoutMinutes * 60_000L, settings.lockoutMinutes * 60_000L);
                failsPerIp.remove(key(ip));
            }
        }
    }

    void recordKick(long accountId) {
        long window = settings.lockoutMinutes * 60_000L * 3;
        int kicks = kicksPerAccount.compute(accountId, window, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
        if (kicks >= settings.lockoutAfterKicks) {
            long ms = settings.lockoutMinutes * 60_000L;
            lockedAccounts.put(accountId, System.currentTimeMillis() + ms, ms);
            kicksPerAccount.remove(accountId);
        }
    }

    void recordSuccess(long accountId) {
        failsPerAccount.remove(accountId);
        kicksPerAccount.remove(accountId);
    }

    void unlock(long accountId) {
        lockedAccounts.remove(accountId);
        kicksPerAccount.remove(accountId);
        failsPerAccount.remove(accountId);
    }

    void cleanup() {
        joinsPerIp.cleanup();
        failsPerIp.cleanup();
        failsPerAccount.cleanup();
        kicksPerAccount.cleanup();
        lockedAccounts.cleanup();
        lockedIps.cleanup();
        ipSessions.cleanup();
        accountsPerIp.cleanup();
    }
}
