// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

public record PreLoginDecision(Action action, String messageKey, Object[] args, LoginContext context) {
    public enum Action { FORCE_ONLINE, FORCE_OFFLINE, DENY }

    static PreLoginDecision online(LoginContext ctx) {
        return new PreLoginDecision(Action.FORCE_ONLINE, null, new Object[0], ctx);
    }

    static PreLoginDecision offline(LoginContext ctx) {
        return new PreLoginDecision(Action.FORCE_OFFLINE, null, new Object[0], ctx);
    }

    static PreLoginDecision deny(LoginContext ctx, String key, Object... args) {
        return new PreLoginDecision(Action.DENY, key, args, ctx);
    }
}
