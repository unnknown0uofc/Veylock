// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.common.MiniText;
import com.unknownofc.veylock.core.util.Json;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class OldText {
    private static final int HEX_COLORS = 16;
    private static final int CLIPBOARD = 15;
    private static final int LONG_CHAT = 11;
    private static final String[] NAMES = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};

    private OldText() {
    }

    static String legacy(String mini) {
        return mini == null ? "" : MiniText.legacy(mini);
    }

    static void send(CommandSender to, String mini) {
        if (mini == null || mini.isEmpty()) return;
        if (to instanceof Player player) {
            try {
                player.spigot().sendMessage(ComponentSerializer.parse(json(mini, Server.minor())));
                return;
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        to.sendMessage(legacy(mini));
    }

    static String json(String mini, int minor) {
        return Json.write(old(MiniText.json(MiniText.parse(mini), false), minor));
    }

    private static Object old(Object value, int minor) {
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object v : list) out.add(old(v, minor));
            return out;
        }
        if (!(value instanceof Map<?, ?> map)) return value;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = String.valueOf(e.getKey());
            Object v = e.getValue();
            if (key.equals("color") && minor < HEX_COLORS && v instanceof String color && color.startsWith("#")) v = nearest(color);
            if (key.equals("clickEvent") && minor < CLIPBOARD && v instanceof Map<?, ?> click && "copy_to_clipboard".equals(click.get("action"))) {
                v = typed(String.valueOf(click.get("value")), minor);
                if (v == null) continue;
            }
            out.put(key.equals("contents") ? "value" : key, old(v, minor));
        }
        return out;
    }

    private static Map<String, Object> typed(String value, int minor) {
        String text = "/2fa " + value;
        if (text.length() > (minor < LONG_CHAT ? 100 : 256)) return null;
        Map<String, Object> click = new LinkedHashMap<>();
        click.put("action", "suggest_command");
        click.put("value", text);
        return click;
    }

    private static String nearest(String hex) {
        String code = MiniText.legacy("<" + hex + ">x");
        return code.length() < 2 ? "white" : NAMES[Character.digit(code.charAt(1), 16)];
    }
}
