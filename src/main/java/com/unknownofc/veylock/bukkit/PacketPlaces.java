// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

final class PacketPlaces {
    private static final double NEAR = 48;

    private record Shape(List<Field> doubles, List<Field> ints, List<Field> objects) {
    }

    private static final ClassValue<Shape> SHAPES = new ClassValue<>() {
        @Override
        protected Shape computeValue(Class<?> type) {
            Shape s = new Shape(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            for (Field f : type.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                List<Field> list = f.getType() == double.class ? s.doubles : f.getType() == int.class ? s.ints
                        : f.getType().getName().startsWith("net.minecraft.world.") ? s.objects : null;
                if (list == null) continue;
                f.setAccessible(true);
                list.add(f);
            }
            return s;
        }
    };

    private PacketPlaces() {
    }

    static double[] position(Object packet) {
        try {
            Object at = packet;
            for (int depth = 0; at != null && depth < 3; depth++) {
                Shape s = SHAPES.get(at.getClass());
                if (s.doubles.size() >= 3) return new double[]{s.doubles.get(0).getDouble(at), s.doubles.get(2).getDouble(at)};
                at = s.objects.isEmpty() ? null : s.objects.get(0).get(at);
            }
        } catch (IllegalAccessException | RuntimeException ignored) {
        }
        return null;
    }

    static double[] center(Object packet) {
        try {
            Shape s = SHAPES.get(packet.getClass());
            if (s.ints.size() == 2) return new double[]{s.ints.get(0).getInt(packet) * 16.0 + 8, s.ints.get(1).getInt(packet) * 16.0 + 8};
        } catch (IllegalAccessException | RuntimeException ignored) {
        }
        return null;
    }

    static boolean near(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) <= NEAR && Math.abs(a[1] - b[1]) <= NEAR;
    }
}
