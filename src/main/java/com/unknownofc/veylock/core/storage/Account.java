// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import com.unknownofc.veylock.api.AccountType;

import java.util.LinkedHashMap;
import java.util.Map;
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
    private Map<String, Object> extras = Map.of();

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
        a.extras = extras;
        return a;
    }

    public Map<String, Object> extras() {
        return extras;
    }

    public void extras(Map<String, Object> values) {
        extras = values == null || values.isEmpty() ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public Object extra(String key) {
        return extras.get(key);
    }

    public void extra(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>(extras);
        if (value == null) m.remove(key);
        else m.put(key, value);
        extras(m);
    }

    public static String network(String address) {
        int at = -1;
        for (int i = 0; i < 4; i++) {
            at = address.indexOf(':', at + 1);
            if (at < 0) return address;
        }
        return address.substring(0, at + 1);
    }

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isEmpty();
    }

    @Override
    public String toString() {
        return "Account#" + id + "{" + name + ", " + type + ", uuid=" + serverUuid + (premiumUuid != null ? ", premium=" + premiumUuid : "") + "}";
    }
}
