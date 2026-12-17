// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import com.unknownofc.veylock.api.AccountType;

import java.util.UUID;

public final class Account {
    public long id;

    public String name;

    public String nameLower;

    public UUID serverUuid;

    public UUID premiumUuid;
    public AccountType type;
    public String passwordHash;

    public String xuid;
    public long registeredAt;
    public long lastLoginAt;
    public String registerIp;
    public String lastIp;
    public String email;
    public String discordId;

    public Account copy() {
        Account a = new Account();
        a.id = id;
        a.name = name;
        a.nameLower = nameLower;
        a.serverUuid = serverUuid;
        a.premiumUuid = premiumUuid;
        a.type = type;
        a.passwordHash = passwordHash;
        a.xuid = xuid;
        a.registeredAt = registeredAt;
        a.lastLoginAt = lastLoginAt;
        a.registerIp = registerIp;
        a.lastIp = lastIp;
        a.email = email;
        a.discordId = discordId;
        return a;
    }

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isEmpty();
    }

    @Override
    public String toString() {
        return "Account#" + id + "{" + name + ", " + type + ", uuid=" + serverUuid + (premiumUuid != null ? ", premium=" + premiumUuid : "") + "}";
    }
}
