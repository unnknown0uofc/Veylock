// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;

import java.net.InetAddress;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AuthSession {
    public final UUID uuid;
    public final String name;
    public final String nameLower;
    public final InetAddress ip;
    public final boolean bedrock;
    public final long joinedAt = System.currentTimeMillis();
    final AtomicBoolean busy = new AtomicBoolean();
    private final List<String> notices;

    private volatile AuthState state;
    private volatile Long accountId;
    private volatile AccountType type;
    private volatile LoginMethod method;
    private volatile Locale locale;
    private volatile int failedAttempts;
    private volatile long authenticatedAt;

    public volatile long lastReminder;

    AuthSession(UUID uuid, String name, InetAddress ip, boolean bedrock, AuthState state, Long accountId,
                AccountType type, LoginMethod method, List<String> notices) {
        this.uuid = uuid;
        this.name = name;
        this.nameLower = name.toLowerCase(Locale.ROOT);
        this.ip = ip;
        this.bedrock = bedrock;
        this.state = state;
        this.accountId = accountId;
        this.type = type;
        this.method = method;
        this.notices = List.copyOf(notices);
        if (state == AuthState.AUTHENTICATED) authenticatedAt = System.currentTimeMillis();
    }

    public AuthState state() {
        return state;
    }

    public boolean isAuthenticated() {
        return state == AuthState.AUTHENTICATED;
    }

    public Long accountId() {
        return accountId;
    }

    public AccountType type() {
        return type;
    }

    public LoginMethod method() {
        return method;
    }

    public Locale locale() {
        return locale;
    }

    public void locale(Locale locale) {
        this.locale = locale;
    }

    public List<String> notices() {
        return notices;
    }

    int failedAttempts() {
        return failedAttempts;
    }

    int incrementFailed() {
        return ++failedAttempts;
    }

    public long authenticatedAt() {
        return authenticatedAt;
    }

    synchronized void authenticate(long accountId, AccountType type, LoginMethod method) {
        this.accountId = accountId;
        this.type = type;
        this.method = method;
        this.state = AuthState.AUTHENTICATED;
        this.authenticatedAt = System.currentTimeMillis();
    }

    synchronized void deauthenticate(AuthState newState) {
        this.state = newState;
        this.method = null;
    }

    public long secondsLeft(int timeoutSeconds) {
        long left = timeoutSeconds - (System.currentTimeMillis() - joinedAt) / 1000;
        return Math.max(0, left);
    }
}
