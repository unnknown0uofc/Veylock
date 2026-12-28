// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

public record AuthResult(boolean success, String key, Object[] args, Action action) {
    public enum Action { NONE, AUTHENTICATED, STEP, KICK }

    public static AuthResult ok(String key, Object... args) {
        return new AuthResult(true, key, args, Action.NONE);
    }

    public static AuthResult authenticated(String key, Object... args) {
        return new AuthResult(true, key, args, Action.AUTHENTICATED);
    }

    public static AuthResult step(String key, Object... args) {
        return new AuthResult(true, key, args, Action.STEP);
    }

    public static AuthResult fail(String key, Object... args) {
        return new AuthResult(false, key, args, Action.NONE);
    }

    public static AuthResult kick(String key, Object... args) {
        return new AuthResult(false, key, args, Action.KICK);
    }

    public static AuthResult kickOk(String key, Object... args) {
        return new AuthResult(true, key, args, Action.KICK);
    }
}
