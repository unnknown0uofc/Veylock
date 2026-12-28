// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.core.VeylockCore;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Locale;
import java.util.UUID;

public final class VeylockExpansion extends PlaceholderExpansion {
    private VeylockExpansion() {
    }

    public static void hook() {
        new VeylockExpansion().register();
    }

    @Override
    public String getIdentifier() {
        return "veylock";
    }

    @Override
    public String getAuthor() {
        return AuthRuntime.AUTHOR;
    }

    @Override
    public String getVersion() {
        return VeylockCore.VERSION;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        VeylockApi api = VeylockApi.get();
        if (player == null || api == null) return "";
        UUID id = player.getUniqueId();
        switch (params.toLowerCase(Locale.ROOT)) {
            case "authenticated":
            case "logged_in":
                return String.valueOf(api.isAuthenticated(id));
            case "type":
                return api.getAccountType(id).map(t -> t.name().toLowerCase(Locale.ROOT)).orElse("unregistered");
            case "premium":
                return String.valueOf(api.getAccountType(id).orElse(null) == AccountType.PREMIUM);
            case "bedrock":
                return String.valueOf(api.getAccountType(id).orElse(null) == AccountType.BEDROCK);
            case "method":
                return api.getLoginMethod(id).map(m -> m.name().toLowerCase(Locale.ROOT)).orElse("none");
            default:
                return null;
        }
    }
}
