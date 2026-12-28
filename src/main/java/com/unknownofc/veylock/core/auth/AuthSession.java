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
import java.util.function.Consumer;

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
    private volatile LoginMethod pendingMethod;
    private volatile Locale locale;
    private volatile int failedAttempts;
    private volatile long authenticatedAt;
    private volatile long stateSince = System.currentTimeMillis();
    private volatile boolean secondFactor;
    private volatile boolean secondFactorStarted;
    private volatile boolean secondStepDone;
    private volatile Consumer<AuthResult> finisher;
    private volatile AuthResult prompt;
    private volatile AuthResult outcome;
    private volatile boolean noticesShown;
    private volatile long previousLoginAt;
    private volatile String previousIp;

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
        this.notices = List.copyOf(notices);
        if (state == AuthState.AUTHENTICATED) {
            this.method = method;
            authenticatedAt = System.currentTimeMillis();
        } else {
            this.pendingMethod = method;
            this.secondFactor = state == AuthState.NEED_SECOND_FACTOR;
        }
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

    LoginMethod pendingMethod() {
        return pendingMethod;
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

    synchronized int incrementFailed() {
        return ++failedAttempts;
    }

    public long authenticatedAt() {
        return authenticatedAt;
    }

    public boolean secondFactor() {
        return secondFactor;
    }

    void secondFactor(boolean on) {
        this.secondFactor = on;
    }

    boolean secondStepDone() {
        return secondStepDone;
    }

    void secondStepDone(boolean done) {
        this.secondStepDone = done;
    }

    public boolean automatic() {
        return state == AuthState.AUTHENTICATED && method == LoginMethod.SESSION;
    }

    synchronized void passwordConfirmed() {
        if (automatic()) this.method = LoginMethod.PASSWORD;
        this.failedAttempts = 0;
    }

    public boolean startSecondFactor() {
        synchronized (this) {
            if (state != AuthState.NEED_SECOND_FACTOR || secondFactorStarted) return false;
            secondFactorStarted = true;
            return true;
        }
    }

    public Consumer<AuthResult> finisher() {
        return finisher;
    }

    public void finisher(Consumer<AuthResult> finisher) {
        this.finisher = finisher;
    }

    public AuthResult prompt() {
        return prompt;
    }

    public void prompt(AuthResult prompt) {
        this.prompt = prompt;
    }

    public AuthResult outcome() {
        return outcome;
    }

    public void outcome(AuthResult outcome) {
        this.outcome = outcome;
    }

    public boolean noticesShown() {
        return noticesShown;
    }

    public void noticesShown(boolean shown) {
        this.noticesShown = shown;
    }

    public long previousLoginAt() {
        return previousLoginAt;
    }

    public String previousIp() {
        return previousIp;
    }

    void previousLogin(long at, String ip) {
        this.previousLoginAt = at;
        this.previousIp = ip;
    }

    synchronized void authenticate(long accountId, AccountType type, LoginMethod method) {
        this.accountId = accountId;
        this.type = type;
        this.method = method;
        this.pendingMethod = null;
        this.failedAttempts = 0;
        this.state = AuthState.AUTHENTICATED;
        this.authenticatedAt = System.currentTimeMillis();
        this.stateSince = authenticatedAt;
    }

    synchronized void awaitSecondFactor(long accountId, AccountType type, LoginMethod method) {
        this.accountId = accountId;
        this.type = type;
        this.method = null;
        this.pendingMethod = method;
        this.secondFactor = true;
        this.secondFactorStarted = false;
        this.state = AuthState.NEED_SECOND_FACTOR;
        this.stateSince = System.currentTimeMillis();
    }

    public synchronized boolean requireSecondFactorSetup() {
        if (state != AuthState.AUTHENTICATED || secondFactor) return false;
        this.pendingMethod = method;
        this.method = null;
        this.state = AuthState.NEED_SECOND_FACTOR_SETUP;
        this.stateSince = System.currentTimeMillis();
        return true;
    }

    synchronized void deauthenticate(AuthState newState) {
        this.state = newState;
        this.method = null;
        this.stateSince = System.currentTimeMillis();
    }

    public long secondsLeft(int timeoutSeconds) {
        long from = state == AuthState.NEED_SECOND_FACTOR || state == AuthState.NEED_SECOND_FACTOR_SETUP ? stateSince : joinedAt;
        long limit = state == AuthState.NEED_SECOND_FACTOR_SETUP ? Math.max(timeoutSeconds, 300) : timeoutSeconds;
        long left = limit - (System.currentTimeMillis() - from) / 1000;
        return Math.max(0, left);
    }
}
