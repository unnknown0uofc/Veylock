// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import io.netty.buffer.ByteBuf;
import io.netty.util.ReferenceCountUtil;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class PluginMessages {
    private static final Set<String> KEYS = Set.of("Identifier", "ResourceLocation", "MinecraftKey");
    private static final Set<String> OLD_HARMLESS = Set.of("mc|brand", "register", "unregister");
    private static final String PAYLOADS = PacketGuard.PACKETS + "common.custom.";

    private static final ClassValue<List<Field>> FIELDS = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(Class<?> type) {
            List<Field> out = new ArrayList<>();
            boolean old = type.getSimpleName().equals("PacketPlayInCustomPayload");
            for (Field f : type.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (!KEYS.contains(t.getSimpleName()) && (!old || t != String.class) && t != byte[].class && !ByteBuf.class.isAssignableFrom(t) && !t.getName().startsWith(PAYLOADS)) continue;
                f.setAccessible(true);
                out.add(f);
            }
            return List.copyOf(out);
        }
    };

    private PluginMessages() {
    }

    static boolean harmless(Object packet) {
        String channel = channel(packet);
        return channel.startsWith("minecraft:") || channel.startsWith("veylock:") || OLD_HARMLESS.contains(channel.toLowerCase(Locale.ROOT));
    }

    static boolean game(Object packet) {
        return channel(packet).toLowerCase(Locale.ROOT).startsWith("mc|");
    }

    static String channel(Object packet) {
        if (packet.getClass().getSimpleName().equals("BrandPayload")) return "minecraft:brand";
        try {
            Object payload = null;
            for (Field f : FIELDS.get(packet.getClass())) {
                if (f.getType() == String.class || KEYS.contains(f.getType().getSimpleName())) return String.valueOf(f.get(packet));
                if (f.getType().getName().startsWith(PAYLOADS)) payload = f.get(packet);
            }
            return payload == null ? "" : channel(payload);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    static int size(Object packet) {
        int size = 64;
        for (Object data : contents(packet)) size += data instanceof ByteBuf buf ? buf.readableBytes() : ((byte[]) data).length;
        return size;
    }

    static void release(Object packet) {
        for (Object data : contents(packet)) ReferenceCountUtil.safeRelease(data);
    }

    private static List<Object> contents(Object packet) {
        List<Object> out = new ArrayList<>(1);
        try {
            for (Field f : FIELDS.get(packet.getClass())) {
                Object value = f.get(packet);
                if (value instanceof ByteBuf || value instanceof byte[]) out.add(value);
                else if (value != null && f.getType().getName().startsWith(PAYLOADS)) out.addAll(contents(value));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return out;
    }
}
