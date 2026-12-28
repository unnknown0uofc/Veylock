// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.Sender;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class ModCommands {
    private static final List<String> PLAYER = List.of("login", "changepassword", "logout", "unregister", "premium", "cracked", "email", "discord", "2fa", "account");
    private static final String TEXT = "text";

    private interface Run {
        int run(CommandContext<CommandSourceStack> context, String text);
    }

    private ModCommands() {
    }

    @SuppressWarnings("unchecked")
    private static ArgumentType<String> greedy() {
        try {
            return (ArgumentType<String>) Class.forName("net.minecraft.commands.arguments.StringArgument").getMethod("greedyString").invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            return StringArgumentType.greedyString();
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> command(String name, List<String> words, Run run) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(name).executes(c -> run.run(c, ""));
        for (String w : words) {
            LiteralArgumentBuilder<CommandSourceStack> sub = Commands.literal(w);
            root.then(sub.executes(c -> run.run(c, w)).then(Commands.argument(TEXT, greedy()).executes(c -> run.run(c, w + " " + c.getArgument(TEXT, String.class)))));
        }
        return root.then(Commands.argument(TEXT, greedy()).executes(c -> run.run(c, c.getArgument(TEXT, String.class))));
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : PLAYER) dispatcher.register(command(name, words(name), (c, text) -> player(c, name, text)));
        List<String> admin = new ArrayList<>(AuthRuntime.ADMIN_SUBCOMMANDS);
        admin.add("help");
        for (String name : List.of("veylock", "vlock")) dispatcher.register(command(name, admin, ModCommands::admin));
    }

    private static List<String> words(String command) {
        return switch (command) {
            case "email" -> List.of("add", "verify", "remove", "show");
            case "discord" -> List.of("link", "unlink", "status");
            case "2fa" -> List.of("setup", "confirm", "discord", "email", "off", "codes", "status");
            case "premium" -> List.of("confirm");
            default -> List.of();
        };
    }

    private static String[] split(String text) {
        String t = text.trim();
        return t.isEmpty() ? new String[0] : t.split(" +");
    }

    private static ServerPlayer typed(VeylockMod mod, CommandSourceStack stack) {
        CommandSource source = ((VeylockSource) stack).veylock$source();
        for (ServerPlayer p : mod.server.getPlayerList().getPlayers()) {
            if (((VeylockSource) p.createCommandSourceStack()).veylock$source() == source) return p;
        }
        return null;
    }

    private static int player(CommandContext<CommandSourceStack> c, String name, String text) {
        VeylockMod mod = VeylockMod.instance();
        ServerPlayer p = Native.player(c.getSource());
        if (mod == null) return 0;
        if (p == null || p != typed(mod, c.getSource()) || ((VeylockSource) c.getSource()).veylock$silent()) {
            Native.send(c.getSource(), Native.text(mod.runtime().msgDefault("player-only")));
            return 0;
        }
        mod.runtime().playerCommand(name, p.getUUID(), split(text));
        return 1;
    }

    private static int admin(CommandContext<CommandSourceStack> c, String text) {
        VeylockMod mod = VeylockMod.instance();
        if (mod == null) return 0;
        mod.runtime().adminCommand(new Source(mod, c.getSource(), typed(mod, c.getSource())), split(text));
        return 1;
    }

    private record Source(VeylockMod mod, CommandSourceStack stack, ServerPlayer player) implements Sender {
        @Override
        public UUID uuid() {
            return player == null ? null : player.getUUID();
        }

        @Override
        public String name() {
            return player == null ? stack.getTextName() : Native.name(player.getGameProfile());
        }

        @Override
        public boolean hasPermission(String permission) {
            if (player == null) return Native.trusted(stack);
            return !((VeylockSource) stack).veylock$silent() && mod.granted(player.getUUID(), name(), permission);
        }

        @Override
        public void send(String mini) {
            mod.server.execute(() -> {
                if (player != null) Native.send(player, Native.text(mini));
                else Native.send(stack, Native.text(mini));
            });
        }

        @Override
        public Locale locale() {
            return player == null ? null : mod.locale(player.getUUID());
        }
    }
}
