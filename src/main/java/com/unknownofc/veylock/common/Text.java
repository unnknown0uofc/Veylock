// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;

public final class Text {
    private Text() {
    }

    public static Component parse(String miniMessage) {
        if (miniMessage == null || miniMessage.isEmpty()) return Component.empty();
        try {
            return MiniMessage.miniMessage().deserialize(miniMessage);
        } catch (RuntimeException e) {
            return Component.text(miniMessage);
        }
    }
}
