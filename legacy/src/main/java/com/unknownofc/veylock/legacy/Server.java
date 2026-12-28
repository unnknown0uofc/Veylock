// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import org.bukkit.Bukkit;

import java.lang.reflect.InvocationTargetException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Server {
    static final int LAST = 18;
    private static int known;

    private Server() {
    }

    static int minor() {
        if (known == 0) known = minor(Bukkit.getBukkitVersion());
        return known;
    }

    static int minor(String version) {
        Matcher m = Pattern.compile("^(\\d+)\\.(\\d+)").matcher(version);
        if (!m.find()) return 8;
        return m.group(1).equals("1") ? Integer.parseInt(m.group(2)) : 21 + Integer.parseInt(m.group(1));
    }

    static boolean has(String type) {
        try {
            Class.forName(type, false, Server.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    static Object handle() throws ReflectiveOperationException {
        Object craft = Bukkit.getServer();
        return craft.getClass().getMethod("getServer").invoke(craft);
    }

    static String revision() {
        String name = Bukkit.getServer().getClass().getPackage().getName();
        return name.substring(name.lastIndexOf('.') + 1);
    }

    static Class<?> minecraft(ClassLoader loader, String revision, String simple, String modern) throws ClassNotFoundException {
        try {
            return Class.forName("net.minecraft.server." + revision + "." + simple, false, loader);
        } catch (ClassNotFoundException e) {
            return Class.forName("net.minecraft." + modern + "." + simple, false, loader);
        }
    }

    static boolean knownPackets(ClassLoader loader, String revision) {
        try {
            minecraft(loader, revision, "PacketPlayInFlying", "network.protocol.game");
            minecraft(loader, revision, "PacketPlayInCustomPayload", "network.protocol.game");
            return true;
        } catch (ClassNotFoundException | RuntimeException e) {
            return false;
        }
    }

    static Throwable cause(Throwable t) {
        return t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
    }
}
