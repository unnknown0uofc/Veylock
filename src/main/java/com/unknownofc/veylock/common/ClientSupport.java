// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import java.lang.reflect.Method;
import java.util.UUID;

public final class ClientSupport {
    public static final int DIALOG_PROTOCOL = 771;

    private final Object via;
    private final Method playerVersion;
    private final Object geyser;
    private final Method isBedrock;

    private ClientSupport(Object via, Method playerVersion, Object geyser, Method isBedrock) {
        this.via = via;
        this.playerVersion = playerVersion;
        this.geyser = geyser;
        this.isBedrock = isBedrock;
    }

    public static ClientSupport detect(ClassLoader loader) {
        Object via = null;
        Method version = null;
        try {
            via = Class.forName("com.viaversion.viaversion.api.Via", true, loader).getMethod("getAPI").invoke(null);
            version = Class.forName("com.viaversion.viaversion.api.ViaAPI", true, loader).getMethod("getPlayerVersion", UUID.class);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (present(loader, "com.viaversion.viaversion.api.Via") && version == null) via = Boolean.FALSE;
        }
        Object geyser = null;
        Method bedrock = null;
        try {
            Class<?> api = Class.forName("org.geysermc.geyser.api.GeyserApi", true, loader);
            geyser = api.getMethod("api").invoke(null);
            bedrock = Class.forName("org.geysermc.api.GeyserApiBase", true, loader).getMethod("isBedrockPlayer", UUID.class);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            geyser = null;
        }
        return new ClientSupport(via, version, geyser, bedrock);
    }

    private static boolean present(ClassLoader loader, String name) {
        try {
            Class.forName(name, false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    public boolean translated() {
        return via != null;
    }

    public boolean bedrock(UUID uuid) {
        if (geyser == null || isBedrock == null) return false;
        try {
            return (boolean) isBedrock.invoke(geyser, uuid);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public boolean dialogs(UUID uuid) {
        if (bedrock(uuid)) return false;
        if (via == null) return true;
        if (playerVersion == null) return false;
        try {
            return (int) playerVersion.invoke(via, uuid) >= DIALOG_PROTOCOL;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
