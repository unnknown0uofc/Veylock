// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import com.unknownofc.veylock.common.MiniText;
import com.unknownofc.veylock.common.Slf4jLogger;
import com.unknownofc.veylock.common.Window;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.util.Json;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

final class Native {
    static final String LOGIN = "players log in in a window before they enter the world";

    private Native() {
    }

    static Logger logger() {
        return new Slf4jLogger(LoggerFactory.getLogger("Veylock"));
    }

    static UUID id(GameProfile profile) {
        return profile.id();
    }

    static String name(GameProfile profile) {
        return profile.name();
    }

    static GameProfile profile(UUID id, String name, GameProfile from) {
        return new GameProfile(id, name, from.properties());
    }

    static Path directory(MinecraftServer server) {
        return server.getServerDirectory();
    }

    static Component text(String mini) {
        if (mini == null || mini.isEmpty()) return Component.empty();
        return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Json.write(MiniText.json(mini)))).result()
                .orElseGet(() -> Component.literal(MiniText.plain(mini)));
    }

    static void send(ServerPlayer player, Component text) {
        player.sendSystemMessage(text);
    }

    static void send(CommandSourceStack to, Component text) {
        CommandSource source = ((VeylockSource) to).veylock$source();
        if (source.acceptsSuccess() && !((VeylockSource) to).veylock$silent()) source.sendSystemMessage(text);
    }

    static ServerPlayer player(CommandSourceStack source) {
        return source.getPlayer();
    }

    static boolean trusted(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_ADMIN);
    }

    static void command(MinecraftServer server, CommandSourceStack source, String command) {
        server.getCommands().performPrefixedCommand(source, command);
    }

    static boolean operator(MinecraftServer server, UUID id, String name) {
        NameAndId who = new NameAndId(id, name);
        return server.getPlayerList().isOp(who) && server.getProfilePermissions(who).level().isEqualOrHigherThan(PermissionLevel.ADMINS);
    }

    static String host(ClientIntentionPacket packet) {
        return packet.hostName();
    }

    static String language(Packet<?> packet) {
        return packet instanceof ServerboundClientInformationPacket p ? p.information().language() : null;
    }

    static Windows.View view(VeylockMod mod, AuthSession session, ServerPlayer player) {
        return new Windows.View() {
            @Override
            public void show(Window window) {
                player.connection.send(Screens.packet(window));
            }

            @Override
            public void close() {
                player.connection.send(ClientboundClearDialogPacket.INSTANCE);
            }

            @Override
            public void finished(AuthResult result) {
                close();
                mod.runtime().apply(session, result);
            }
        };
    }
}
