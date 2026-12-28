// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerKickEvent;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings("deprecation")
final class Extras {
    private static final Set<String> MISSING = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private Extras() {
    }

    private static boolean attempt(String what, Runnable action) {
        if (MISSING.contains(what)) return false;
        try {
            action.run();
            return true;
        } catch (LinkageError | IllegalArgumentException | UnsupportedOperationException e) {
            MISSING.add(what);
            return false;
        }
    }

    static final class Bar {
        private final BossBar bar;

        Bar(Player p, String text, float progress) {
            bar = Bukkit.createBossBar(text, BarColor.BLUE, BarStyle.SOLID);
            bar.setProgress(progress);
            bar.addPlayer(p);
        }

        void update(String text, float progress) {
            bar.setTitle(text);
            bar.setProgress(progress);
        }

        void hide() {
            bar.removeAll();
        }
    }

    static Bar bar(Player p, String text, float progress) {
        Bar[] made = new Bar[1];
        attempt("bossbar", () -> made[0] = new Bar(p, text, progress));
        return made[0];
    }

    static void actionbar(Player p, String text) {
        if (!attempt("actionbar", () -> p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text)))) {
            attempt("actionbar-old", () -> OldTitles.actionbar(p, text));
        }
    }

    static boolean title(Player p, String title, String subtitle, int seconds) {
        if (attempt("title", () -> p.sendTitle(title, subtitle, 0, seconds * 20, 6))) return true;
        boolean timed = attempt("title-times", () -> OldTitles.times(p, 0, seconds * 20, 6));
        attempt("title-old", () -> p.sendTitle(title, subtitle));
        return timed;
    }

    static void sound(Player p, boolean good) {
        String[] names = good ? new String[]{"ENTITY_EXPERIENCE_ORB_PICKUP", "ORB_PICKUP"} : new String[]{"BLOCK_NOTE_BLOCK_BASS", "BLOCK_NOTE_BASS", "NOTE_BASS"};
        for (String name : names) {
            try {
                p.playSound(p.getLocation(), Sound.valueOf(name), 0.6f, good ? 1.1f : 0.7f);
                return;
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    static Locale locale(Player p) {
        String[] code = new String[1];
        if (!attempt("locale", () -> code[0] = p.getLocale())) attempt("locale-old", () -> code[0] = OldTitles.locale(p));
        return code[0] == null || code[0].isEmpty() ? null : Locale.forLanguageTag(code[0].replace('_', '-'));
    }

    static void updateCommands(Player p) {
        attempt("commands", p::updateCommands);
    }

    static boolean flyingKick(PlayerKickEvent e) {
        try {
            Method cause = e.getClass().getMethod("getCause");
            return String.valueOf(cause.invoke(e)).equals("FLYING_PLAYER");
        } catch (ReflectiveOperationException x) {
            String reason = e.getReason();
            return reason != null && reason.toLowerCase(Locale.ROOT).contains("flying is not enabled");
        }
    }
}
