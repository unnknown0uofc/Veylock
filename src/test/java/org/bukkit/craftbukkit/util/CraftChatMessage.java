// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package org.bukkit.craftbukkit.util;

public final class CraftChatMessage {
    public record Line(String text) {
    }

    private CraftChatMessage() {
    }

    public static Line[] fromString(String text, boolean keepNewlines) {
        return new Line[]{new Line(text)};
    }
}
