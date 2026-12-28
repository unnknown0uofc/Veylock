// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.core.util.Json;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;

final class OldTitles {
    private OldTitles() {
    }

    private static UnsupportedOperationException missing(Throwable t) {
        return new UnsupportedOperationException(t);
    }

    static void times(Player p, int in, int stay, int out) {
        try {
            try {
                p.getClass().getMethod("setTitleTimes", int.class, int.class, int.class).invoke(p, in, stay, out);
            } catch (NoSuchMethodException e) {
                send(p, minecraft("PacketPlayOutTitle").getConstructor(int.class, int.class, int.class).newInstance(in, stay, out));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw missing(e);
        }
    }

    static void actionbar(Player p, String text) {
        try {
            Class<?> component = minecraft("IChatBaseComponent");
            Object line = serializer().getMethod("a", String.class).invoke(null, Json.write(Map.of("text", text)));
            Constructor<?> packet = minecraft("PacketPlayOutChat").getConstructor(component, byte.class);
            send(p, packet.newInstance(line, (byte) 2));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw missing(e);
        }
    }

    static String locale(Player p) {
        try {
            return (String) Player.Spigot.class.getMethod("getLocale").invoke(p.spigot());
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw missing(e);
        }
    }

    private static Class<?> minecraft(String simple) throws ClassNotFoundException {
        return Server.minecraft(Bukkit.getServer().getClass().getClassLoader(), Server.revision(), simple, "network.protocol.game");
    }

    private static Class<?> serializer() throws ClassNotFoundException {
        for (Class<?> c : minecraft("IChatBaseComponent").getDeclaredClasses()) if (c.getSimpleName().equals("ChatSerializer")) return c;
        return minecraft("ChatSerializer");
    }

    private static void send(Player p, Object packet) throws ReflectiveOperationException {
        Object handle = p.getClass().getMethod("getHandle").invoke(p);
        Object connection = handle.getClass().getField("playerConnection").get(handle);
        for (Method m : connection.getClass().getMethods()) {
            if (!m.getName().equals("sendPacket") || m.getParameterCount() != 1 || !m.getParameterTypes()[0].isInstance(packet)) continue;
            m.invoke(connection, packet);
            return;
        }
        throw new NoSuchMethodException("sendPacket");
    }
}
