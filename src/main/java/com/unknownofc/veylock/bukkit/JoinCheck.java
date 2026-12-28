// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import com.unknownofc.veylock.core.config.Settings;

import java.net.InetAddress;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class JoinCheck {
    private static final int TIMEOUT_SECONDS = 10;

    private final AuthService auth;
    private final FloodgateHook floodgate;
    private final Supplier<Settings> settings;
    private final Logger log;

    public JoinCheck(AuthService auth, FloodgateHook floodgate, Supplier<Settings> settings, Logger log) {
        this.auth = auth;
        this.floodgate = floodgate;
        this.settings = settings;
        this.log = log;
    }

    public ProfileResolution check(UUID uuid, String name, InetAddress ip, boolean onlineMode, Supplier<PremiumGate.Verdict> gate) {
        try {
            return resolve(uuid, name, ip, onlineMode, gate).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return ProfileResolution.deny("kick-busy");
        } catch (Exception e) {
            log.log(Level.WARNING, "Login check failed for " + name, e);
            return ProfileResolution.deny("kick-storage");
        }
    }

    private CompletableFuture<ProfileResolution> resolve(UUID uuid, String name, InetAddress ip, boolean onlineMode, Supplier<PremiumGate.Verdict> gate) {
        if (floodgate != null && floodgate.isBedrock(uuid)) {
            return auth.resolveBedrock(uuid, name, floodgate.xuid(uuid), floodgate.linked(uuid), ip);
        }
        if (gate != null) {
            PremiumGate.Verdict v = gate.get();
            return switch (v.kind()) {
                case ONLINE -> auth.resolvePremium(v.context(), uuid, name, ip);
                case OFFLINE -> auth.resolveCracked(v.context(), name, ip);
                case PASSTHROUGH -> unverified(name, ip);
                default -> CompletableFuture.completedFuture(ProfileResolution.deny(v.messageKey(), v.args()));
            };
        }
        if (!onlineMode) return unverified(name, ip);
        String refused = refusal(name, ip, auth.onlineState(name) != AuthService.OnlineState.NONE && !settings.get().premiumReconnect);
        return refused != null ? CompletableFuture.completedFuture(ProfileResolution.deny(refused)) : auth.resolvePremium(null, uuid, name, ip);
    }

    private CompletableFuture<ProfileResolution> unverified(String name, InetAddress ip) {
        String refused = refusal(name, ip, auth.onlineState(auth.offlineName(name)) != AuthService.OnlineState.NONE);
        return refused != null ? CompletableFuture.completedFuture(ProfileResolution.deny(refused)) : auth.resolveCracked(null, name, ip);
    }

    private String refusal(String name, InetAddress ip, boolean online) {
        if (!auth.validName(name)) return "kick-invalid-name";
        if (!auth.allowJoin(ip)) return "kick-too-many-connections";
        return online ? "kick-already-online" : null;
    }
}
