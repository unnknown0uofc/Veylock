// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.util;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class UuidUtil {
    private UuidUtil() {
    }

    public static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public static UUID alternative(String nameLower, int attempt) {
        return UUID.nameUUIDFromBytes(("Veylock:" + attempt + ":" + nameLower).getBytes(StandardCharsets.UTF_8));
    }

    public static UUID parse(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            if (s.length() == 32) {
                return new UUID(Long.parseUnsignedLong(s.substring(0, 16), 16), Long.parseUnsignedLong(s.substring(16), 16));
            }
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String undashed(UUID u) {
        return u.toString().replace("-", "");
    }

    public static boolean looksLikeFloodgate(UUID u) {
        return u != null && u.getMostSignificantBits() == 0L;
    }
}
