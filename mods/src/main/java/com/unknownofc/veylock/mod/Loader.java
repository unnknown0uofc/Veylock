// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import java.util.List;

final class Loader {
    private static final ClassLoader HERE = Loader.class.getClassLoader();

    private Loader() {
    }

    private static Class<?> find(String... names) {
        for (String n : names) {
            try {
                return Class.forName(n, true, HERE);
            } catch (ClassNotFoundException | LinkageError ignored) {
            }
        }
        return null;
    }

    static String name() {
        if (find("net.neoforged.fml.ModList") != null) return "NeoForge";
        if (find("net.minecraftforge.fml.ModList") != null) return "Forge";
        return find("net.fabricmc.loader.api.FabricLoader") != null ? "Fabric" : "this server";
    }

    static boolean has(String mod) {
        try {
            Class<?> fabric = find("net.fabricmc.loader.api.FabricLoader");
            if (fabric != null) return (boolean) fabric.getMethod("isModLoaded", String.class).invoke(fabric.getMethod("getInstance").invoke(null), mod);
            Class<?> list = find("net.neoforged.fml.ModList", "net.minecraftforge.fml.ModList");
            return list != null && (boolean) list.getMethod("isLoaded", String.class).invoke(list.getMethod("get").invoke(null), mod);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    static String firstOf(List<String> mods) {
        for (String m : mods) if (has(m)) return m;
        return null;
    }
}
