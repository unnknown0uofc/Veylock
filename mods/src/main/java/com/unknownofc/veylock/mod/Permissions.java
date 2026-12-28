// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

final class Permissions {
    private final Logger log;
    private volatile Object luckPerms;
    private Method userManager;
    private Method user;
    private Method cachedData;
    private Method permissionData;
    private Method check;

    Permissions(Logger log) {
        this.log = log;
    }

    void connect(ClassLoader loader) {
        try {
            Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider", true, loader);
            Class<?> api = Class.forName("net.luckperms.api.LuckPerms", true, loader);
            userManager = api.getMethod("getUserManager");
            user = Class.forName("net.luckperms.api.model.user.UserManager", true, loader).getMethod("getUser", UUID.class);
            cachedData = Class.forName("net.luckperms.api.model.PermissionHolder", true, loader).getMethod("getCachedData");
            permissionData = Class.forName("net.luckperms.api.cacheddata.CachedDataManager", true, loader).getMethod("getPermissionData");
            check = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData", true, loader).getMethod("checkPermission", String.class);
            luckPerms = provider.getMethod("get").invoke(null);
            log.info("LuckPerms found: Veylock's permissions are read from it.");
        } catch (ClassNotFoundException e) {
            luckPerms = null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            luckPerms = null;
            log.warning("LuckPerms was found but could not be used (" + e + "). Admin commands are for operators.");
        }
    }

    Boolean check(UUID id, String permission) {
        Object api = luckPerms;
        if (api == null) return null;
        try {
            Object u = user.invoke(userManager.invoke(api), id);
            if (u == null) return null;
            return switch (String.valueOf(check.invoke(permissionData.invoke(cachedData.invoke(u)), permission))) {
                case "TRUE" -> Boolean.TRUE;
                case "FALSE" -> Boolean.FALSE;
                default -> null;
            };
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
