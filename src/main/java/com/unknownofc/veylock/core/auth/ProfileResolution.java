// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;

import java.util.List;
import java.util.UUID;

public record ProfileResolution(boolean denied, String denyKey, Object[] denyArgs,
                                UUID uuid, String name, AuthState state, Long accountId,
                                AccountType type, LoginMethod method, boolean bedrock,
                                List<String> notices, boolean secondFactor) {
    public static ProfileResolution deny(String key, Object... args) {
        return new ProfileResolution(true, key, args, null, null, null, null, null, null, false, List.of(), false);
    }
}
