// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.Sender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Completions {
    private Completions() {
    }

    public static List<String> of(String command, String[] args, Sender sender) {
        if (args.length != 1) return List.of();
        String typed = args[0].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options(command.toLowerCase(Locale.ROOT), sender)) if (o.startsWith(typed)) out.add(o);
        return out;
    }

    private static List<String> options(String command, Sender sender) {
        switch (command) {
            case "email":
                return List.of("add", "verify", "remove", "show", "recover", "reset");
            case "discord":
                return List.of("link", "unlink", "status");
            case "2fa":
                return List.of("setup", "confirm", "discord", "email", "off", "codes", "status");
            case "veylock":
                List<String> subs = new ArrayList<>(List.of("about"));
                if (AuthRuntime.isAnyAdmin(sender)) subs.add("help");
                for (String sub : AuthRuntime.ADMIN_SUBCOMMANDS) if (AuthRuntime.canUseAdmin(sender, sub)) subs.add(sub);
                return subs;
            default:
                return List.of();
        }
    }
}
