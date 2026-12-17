// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

public final class FloodgateHook {
    private final Object api;
    private final Method isFloodgatePlayer;
    private final Method getPlayer;
    private final Method getXuid;
    private final Method isLinked;

    private FloodgateHook(Object api, Method isFloodgatePlayer, Method getPlayer, Method getXuid, Method isLinked) {
        this.api = api;
        this.isFloodgatePlayer = isFloodgatePlayer;
        this.getPlayer = getPlayer;
        this.getXuid = getXuid;
        this.isLinked = isLinked;
    }

    public static FloodgateHook tryCreate(ClassLoader loader, Logger log) {
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi", true, loader);
            Object api = apiClass.getMethod("getInstance").invoke(null);
            if (api == null) return null;
            Class<?> playerClass = Class.forName("org.geysermc.floodgate.api.player.FloodgatePlayer", true, loader);
            FloodgateHook hook = new FloodgateHook(api,
                    apiClass.getMethod("isFloodgatePlayer", UUID.class),
                    apiClass.getMethod("getPlayer", UUID.class),
                    playerClass.getMethod("getXuid"),
                    playerClass.getMethod("isLinked"));
            log.info("Floodgate detected: Bedrock players are verified by Xbox Live.");
            return hook;
        } catch (ClassNotFoundException e) {
            return null;
        } catch (Throwable t) {
            log.warning("Floodgate found but its API could not be used (" + t + "). Bedrock players will be treated as Java players.");
            return null;
        }
    }

    public String prefix() {
        try {
            return String.valueOf(api.getClass().getMethod("getPlayerPrefix").invoke(api));
        } catch (Throwable t) {
            return null;
        }
    }

    public static void checkPrefixes(FloodgateHook hook, com.unknownofc.veylock.core.config.Settings s, Logger log) {
        if (hook == null || !s.offlinePrefixEnabled) return;
        String fp = hook.prefix();
        if (fp != null && fp.equals(s.offlinePrefix)) {
            log.severe("names.offline-prefix.prefix '" + s.offlinePrefix + "' is the same as Floodgate's username-prefix: Bedrock and offline players"
                    + " could get the same names. Change one of them (for example '+' here and '.' in Floodgate).");
        }
    }

    public boolean isBedrock(UUID uuid) {
        try {
            return (boolean) isFloodgatePlayer.invoke(api, uuid);
        } catch (Throwable t) {
            return false;
        }
    }

    public String xuid(UUID uuid) {
        try {
            Object p = getPlayer.invoke(api, uuid);
            return p == null ? null : String.valueOf(getXuid.invoke(p));
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean linked(UUID uuid) {
        try {
            Object p = getPlayer.invoke(api, uuid);
            return p != null && (boolean) isLinked.invoke(p);
        } catch (Throwable t) {
            return false;
        }
    }
}
