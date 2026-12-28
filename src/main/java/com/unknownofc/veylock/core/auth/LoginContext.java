// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class LoginContext {
    public final String typedName;
    public final String nameLower;
    public final InetAddress ip;
    public final long createdAt = System.currentTimeMillis();
    final List<String> notices = new ArrayList<>();
    AttemptKind attempt;
    long attemptAccountId = -1;

    UUID lookupUuid;

    public LoginContext(String typedName, InetAddress ip) {
        this.typedName = typedName;
        this.nameLower = typedName.toLowerCase(Locale.ROOT);
        this.ip = ip;
    }

    String attemptKey() {
        return AuthService.attemptKey(nameLower, ip);
    }

    public boolean canRejoinOffline() {
        return attempt != null;
    }

    public List<String> notices() {
        return notices;
    }
}
