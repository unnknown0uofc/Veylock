// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.unknownofc.veylock.core.config.Messages;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;

final class Actions {
    private Actions() {
    }

    static void run(VeylockMod mod, ServerPlayer player, List<String> actions) {
        String name = Native.name(player.getGameProfile());
        for (String line : actions) {
            int colon = line.indexOf(':');
            String kind = colon <= 0 ? "" : line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String text = line.substring(colon + 1).trim();
            if (text.isEmpty()) continue;
            switch (kind) {
                case "console" -> command(mod, mod.server.createCommandSourceStack(), text, name);
                case "player" -> command(mod, player.createCommandSourceStack(), text, name);
                case "message" -> Native.send(player, Native.text(text.replace("<player>", Messages.escape(name))));
                default -> VeylockMod.LOG.warning("Unknown action '" + line + "' (use console: ..., player: ... or message: ...)");
            }
        }
    }

    private static void command(VeylockMod mod, CommandSourceStack source, String text, String name) {
        String command = text.replace("<player>", name);
        Native.command(mod.server, source, command.startsWith("/") ? command.substring(1) : command);
    }
}
