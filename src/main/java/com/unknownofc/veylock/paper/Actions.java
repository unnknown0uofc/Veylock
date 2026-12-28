// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.config.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

final class Actions {
    private Actions() {
    }

    static void run(VeylockPaper plugin, Player p, List<String> actions) {
        for (String line : actions) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                plugin.getLogger().warning("Unknown action '" + line + "' (use console: ..., player: ... or message: ...)");
                continue;
            }
            String kind = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String text = line.substring(colon + 1).trim();
            if (text.isEmpty()) continue;
            String command = text.replace("<player>", p.getName());
            if (command.startsWith("/")) command = command.substring(1);
            String run = command;
            switch (kind) {
                case "console" -> plugin.tasks().global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), run));
                case "player" -> plugin.tasks().player(p, () -> p.performCommand(run));
                case "message" -> p.sendMessage(Text.parse(text.replace("<player>", Messages.escape(p.getName()))));
                default -> plugin.getLogger().warning("Unknown action '" + line + "' (use console: ..., player: ... or message: ...)");
            }
        }
    }
}
