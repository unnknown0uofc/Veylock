// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

public final class DiscordLinkService {
    public record Reply(String key, Object[] args) {
        static Reply of(String key, Object... args) {
            return new Reply(key, args);
        }
    }

    @FunctionalInterface
    public interface LinkListener {
        void linked(UUID player, String accountName, String discordName);
    }

    record Pending(long accountId, UUID player, String accountName, long expires) {
    }

    static final int MAX_FAILURES = 5;

    private final AuthService auth;
    private final ExpiringMap<String, Pending> codes = new ExpiringMap<>(20_000);
    private final ExpiringMap<Long, String> codeOfAccount = new ExpiringMap<>(20_000);
    private final ExpiringMap<String, AtomicInteger> failures = new ExpiringMap<>(50_000);
    private final SecureRandom random = new SecureRandom();
    private volatile boolean available;
    private volatile LinkListener listener = (p, a, d) -> { };

    public DiscordLinkService(AuthService auth) {
        this.auth = auth;
    }

    public void available(boolean available) {
        this.available = available;
    }

    public boolean available() {
        return available;
    }

    public void listener(LinkListener l) {
        this.listener = l == null ? (p, a, d) -> { } : l;
    }

    public void tick() {
        codes.cleanup();
        codeOfAccount.cleanup();
        failures.cleanup();
    }

    public CompletableFuture<AuthResult> createCode(AuthSession session) {
        if (!available) return AuthService.done(AuthResult.fail("discord-disabled"));
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        if (session.automatic()) return AuthService.done(AuthResult.fail("confirm-first"));
        long id = session.accountId();
        Settings s = auth.settings();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            if (acc.discordId != null) return AuthResult.fail("discord-already-linked", "id", acc.discordId);
            String old = codeOfAccount.get(id);
            if (old != null) codes.remove(old);
            String code;
            do {
                code = newCode();
            } while (codes.containsKey(code));
            long ttl = s.discordCodeMinutes * 60_000L;
            codes.put(code, new Pending(id, session.uuid, acc.name, System.currentTimeMillis() + ttl), ttl);
            codeOfAccount.put(id, code, ttl);
            return AuthResult.ok("discord-code", "code", code, "minutes", s.discordCodeMinutes);
        }).exceptionally(t -> auth.failure(t, "discord link"));
    }

    static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final int CODE_LENGTH = 8;

    private String newCode() {
        char[] c = new char[CODE_LENGTH];
        for (int i = 0; i < c.length; i++) c[i] = CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length()));
        return new String(c);
    }

    static String normalize(String code) {
        if (code == null) return "";
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < code.length() && sb.length() <= CODE_LENGTH; i++) {
            char ch = code.charAt(i);
            if (ch == ' ' || ch == '-') continue;
            sb.append(Character.toUpperCase(ch));
        }
        return sb.toString();
    }

    public CompletableFuture<AuthResult> status(AuthSession session) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        long id = session.accountId();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            return acc.discordId == null ? AuthResult.ok(available ? "discord-not-linked" : "discord-disabled")
                    : AuthResult.ok("discord-status", "id", acc.discordId);
        }).exceptionally(t -> auth.failure(t, "discord status"));
    }

    public CompletableFuture<AuthResult> unlink(AuthSession session) {
        if (!session.isAuthenticated() || session.accountId() == null) return AuthService.done(AuthResult.fail("not-logged-in"));
        long id = session.accountId();
        return auth.db(st -> {
            Account acc = st.findById(id);
            if (acc == null) return AuthResult.kick("kick-account-gone");
            if (acc.discordId == null) return AuthResult.fail("discord-not-linked");
            if (TwoFactorService.guarded(acc, TwoFactorService.Method.DISCORD)) return AuthResult.fail("2fa-turn-off-first", "method", "discord");
            acc.discordId = null;
            st.update(acc);
            return AuthResult.ok("discord-unlinked");
        }).exceptionally(t -> auth.failure(t, "discord unlink"));
    }

    public CompletableFuture<Reply> redeem(String code, String discordId, String discordName) {
        if (discordId == null || !discordId.matches("\\d{5,25}")) return AuthService.done(Reply.of("discord-reply-invalid"));
        AtomicInteger f = failures.get(discordId);
        if (f != null && f.get() >= MAX_FAILURES) return AuthService.done(Reply.of("discord-reply-slow"));
        String clean = normalize(code);
        Pending p = clean.length() == CODE_LENGTH ? codes.remove(clean) : null;
        if (p == null || p.expires() < System.currentTimeMillis()) {
            failures.compute(discordId, 600_000, (k, v) -> v == null ? new AtomicInteger() : v).incrementAndGet();
            return AuthService.done(Reply.of("discord-reply-invalid"));
        }
        codeOfAccount.remove(p.accountId());
        Settings s = auth.settings();
        return auth.db(st -> {
            Account acc = st.findById(p.accountId());
            if (acc == null) return Reply.of("discord-reply-invalid");
            if (discordId.equals(acc.discordId)) return Reply.of("discord-reply-linked", "player", acc.name);
            if (acc.discordId != null) return Reply.of("discord-reply-invalid");
            List<Account> already = st.findByDiscordId(discordId);
            if (already.size() >= s.maxAccountsPerDiscord) return Reply.of("discord-reply-limit", "max", s.maxAccountsPerDiscord);
            acc.discordId = discordId;
            st.update(acc);
            auth.log.info(acc.name + " linked Discord account " + discordId);
            try {
                listener.linked(p.player(), acc.name, discordName);
            } catch (RuntimeException ignored) {
            }
            return Reply.of("discord-reply-linked", "player", acc.name);
        }).exceptionally(t -> Reply.of("discord-reply-error"));
    }

    public CompletableFuture<Reply> unlinkDiscord(String discordId) {
        if (discordId == null || !discordId.matches("\\d{5,25}")) return AuthService.done(Reply.of("discord-reply-none"));
        return auth.db(st -> {
            List<Account> linked = st.findByDiscordId(discordId);
            if (linked.isEmpty()) return Reply.of("discord-reply-none");
            StringBuilder names = new StringBuilder();
            for (Account a : linked) {
                if (TwoFactorService.guarded(a, TwoFactorService.Method.DISCORD)) return Reply.of("discord-reply-guarded", "player", a.name);
            }
            for (Account a : linked) {
                a.discordId = null;
                st.update(a);
                if (!names.isEmpty()) names.append(", ");
                names.append(a.name);
            }
            return Reply.of("discord-reply-unlinked", "player", names.toString());
        }).exceptionally(t -> Reply.of("discord-reply-error"));
    }

    public CompletableFuture<AuthResult> adminUnlink(Account acc) {
        return auth.db(st -> {
            Account a = st.findById(acc.id);
            if (a == null) return AuthResult.fail("admin-not-found", "name", acc.name);
            a.discordId = null;
            TwoFactorService.clear(a, TwoFactorService.Method.DISCORD);
            st.update(a);
            return AuthResult.ok("admin-discord-unlinked", "name", a.name);
        }).exceptionally(t -> auth.failure(t, "admin discord"));
    }
}
