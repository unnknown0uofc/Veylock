// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.tree.RootCommandNode;
import com.unknownofc.veylock.common.MiniText;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.util.Json;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundChatPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesPacket;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

final class Native {
    static final String LOGIN = "players log in with commands in a waiting room before they enter the world";

    private Native() {
    }

    static Logger logger() {
        return new Log4jLogger("Veylock");
    }

    static UUID id(GameProfile profile) {
        return profile.getId();
    }

    static String name(GameProfile profile) {
        return profile.getName();
    }

    static GameProfile profile(UUID id, String name, GameProfile from) {
        GameProfile out = new GameProfile(id, name);
        out.getProperties().putAll(from.getProperties());
        return out;
    }

    static Path directory(MinecraftServer server) {
        return server.getServerDirectory().toPath();
    }

    static Component text(String mini) {
        if (mini == null || mini.isEmpty()) return TextComponent.EMPTY;
        try {
            Component text = Component.Serializer.fromJson(Json.write(MiniText.json(MiniText.parse(mini), false)));
            if (text != null) return text;
        } catch (RuntimeException e) {
            VeylockMod.LOG.fine("Text not understood: " + e);
        }
        return new TextComponent(MiniText.plain(mini));
    }

    static void send(ServerPlayer player, Component text) {
        player.sendMessage(text, Util.NIL_UUID);
    }

    static void send(CommandSourceStack to, Component text) {
        to.sendSuccess(text, false);
    }

    static ServerPlayer player(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer p ? p : null;
    }

    static boolean trusted(CommandSourceStack source) {
        return source.hasPermission(3);
    }

    static void command(MinecraftServer server, CommandSourceStack source, String command) {
        server.getCommands().performCommand(source, command);
    }

    static boolean operator(MinecraftServer server, UUID id, String name) {
        GameProfile who = new GameProfile(id, name);
        return server.getPlayerList().isOp(who) && server.getProfilePermissions(who) >= 3;
    }

    static String host(ClientIntentionPacket packet) {
        return ((Contents.Host) packet).veylock$host();
    }

    static String language(Packet<?> packet) {
        return packet instanceof ServerboundClientInformationPacket ? ((Contents.Language) packet).veylock$language() : null;
    }

    static Windows.View view(VeylockMod mod, AuthSession session, ServerPlayer player) {
        return null;
    }

    static Packet<?> commands(RootCommandNode<SharedSuggestionProvider> root) {
        return new ClientboundCommandsPacket(root);
    }

    static Packet<?> chat(Component text) {
        return new ClientboundChatPacket(text, ChatType.SYSTEM, Util.NIL_UUID);
    }

    static Packet<?> actionbar(Component text) {
        return new ClientboundSetTitlesPacket(ClientboundSetTitlesPacket.Type.ACTIONBAR, text);
    }

    static List<Packet<?>> title(Component title, Component subtitle, int seconds) {
        return List.of(new ClientboundSetTitlesPacket(0, seconds * 20, 6), new ClientboundSetTitlesPacket(ClientboundSetTitlesPacket.Type.SUBTITLE, subtitle),
                new ClientboundSetTitlesPacket(ClientboundSetTitlesPacket.Type.TITLE, title));
    }

    static Packet<?> clearTitle() {
        return new ClientboundSetTitlesPacket(ClientboundSetTitlesPacket.Type.RESET, null);
    }
}
