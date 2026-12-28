// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Supplier;

public final class LoginRefusal {
    private static final List<String> UNVERIFIED = List.of("unverified_username", "Failed to verify username");

    private final Class<?> packet;
    private final Constructor<?> create;
    private final Field reason;
    private final Method text;

    private LoginRefusal(Class<?> packet, Constructor<?> create, Field reason, Method text) {
        this.packet = packet;
        this.create = create;
        this.reason = reason;
        this.text = text;
    }

    public static LoginRefusal find(Object craftServer, String... packets) {
        ClassLoader loader = craftServer.getClass().getClassLoader();
        try {
            Method text = Class.forName(craftServer.getClass().getPackage().getName() + ".util.CraftChatMessage", true, loader)
                    .getMethod("fromString", String.class, boolean.class);
            Class<?> component = text.getReturnType().getComponentType();
            for (String name : packets) {
                try {
                    Class<?> packet = Class.forName(name, false, loader);
                    return new LoginRefusal(packet, packet.getConstructor(component), PacketGuard.field(packet, t -> t == component), text);
                } catch (ClassNotFoundException ignored) {
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    Object explain(Object msg, Supplier<String> better) {
        if (!packet.isInstance(msg)) return msg;
        try {
            String given = String.valueOf(reason.get(msg));
            if (UNVERIFIED.stream().noneMatch(given::contains)) return msg;
            String legacy = better.get();
            return legacy == null ? msg : create.newInstance(((Object[]) text.invoke(null, legacy, true))[0]);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return msg;
        }
    }
}
