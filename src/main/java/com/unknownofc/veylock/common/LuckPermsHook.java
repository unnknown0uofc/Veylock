// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.core.config.Settings;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

public final class LuckPermsHook {
    private LuckPermsHook() {
    }

    public static boolean install(ClassLoader loader, Object plugin, Supplier<Settings> settings, Logger log) {
        try {
            Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider", true, loader);
            Class<?> api = Class.forName("net.luckperms.api.LuckPerms", true, loader);
            Class<?> bus = Class.forName("net.luckperms.api.event.EventBus", true, loader);
            Class<?> event = Class.forName("net.luckperms.api.event.player.lookup.UsernameValidityCheckEvent", true, loader);
            if (!settings.get().offlinePrefixEnabled) return false;
            Object luckPerms = provider.getMethod("get").invoke(null);
            Object eventBus = api.getMethod("getEventBus").invoke(luckPerms);
            Method name = event.getMethod("getUsername");
            Method valid = event.getMethod("setValid", boolean.class);
            Consumer<Object> handler = e -> {
                try {
                    if (accepts(settings.get(), (String) name.invoke(e))) valid.invoke(e, true);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            };
            if (plugin == null) bus.getMethod("subscribe", Class.class, Consumer.class).invoke(eventBus, event, handler);
            else bus.getMethod("subscribe", Object.class, Class.class, Consumer.class).invoke(eventBus, plugin, event, handler);
            log.info("LuckPerms hooked: commands accept offline names such as " + settings.get().offlinePrefix + "Steve.");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log.warning("LuckPerms was found but could not be hooked (" + e + "). If /lp refuses names with a prefix, set allow-invalid-usernames: true in its config.");
            return false;
        }
    }

    static boolean accepts(Settings s, String name) {
        if (name == null || !s.offlinePrefixEnabled || !name.startsWith(s.offlinePrefix)) return false;
        return s.nameRegex.matcher(name.substring(s.offlinePrefix.length())).matches();
    }
}
