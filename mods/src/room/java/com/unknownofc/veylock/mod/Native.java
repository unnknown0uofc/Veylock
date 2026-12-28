// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.tree.RootCommandNode;
import com.mojang.serialization.JsonOps;
import com.unknownofc.veylock.common.MiniText;
import com.unknownofc.veylock.common.Slf4jLogger;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.util.Json;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

final class Native {
    static final String LOGIN = "players log in with commands in a waiting room before they enter the world";

    private Native() {
    }

    static Logger logger() {
        return new Slf4jLogger(LoggerFactory.getLogger("Veylock"));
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
        return server.getServerDirectory();
    }

    static Component text(String mini) {
        if (mini == null || mini.isEmpty()) return Component.empty();
        return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Json.write(MiniText.json(MiniText.parse(mini), false)))).result()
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
        return source.hasPermission(3);
    }

    static void command(MinecraftServer server, CommandSourceStack source, String command) {
        server.getCommands().performPrefixedCommand(source, command);
    }

    static boolean operator(MinecraftServer server, UUID id, String name) {
        GameProfile who = new GameProfile(id, name);
        return server.getPlayerList().isOp(who) && server.getProfilePermissions(who) >= 3;
    }

    static String host(ClientIntentionPacket packet) {
        return packet.hostName();
    }

    static String language(Packet<?> packet) {
        return packet instanceof ServerboundClientInformationPacket p ? p.information().language() : null;
    }

    static Windows.View view(VeylockMod mod, AuthSession session, ServerPlayer player) {
        return null;
    }

    static Packet<?> commands(RootCommandNode<SharedSuggestionProvider> root) {
        return new ClientboundCommandsPacket(root);
    }

    static Packet<?> chat(Component text) {
        return new ClientboundSystemChatPacket(text, false);
    }

    static Packet<?> actionbar(Component text) {
        return new ClientboundSetActionBarTextPacket(text);
    }

    static List<Packet<?>> title(Component title, Component subtitle, int seconds) {
        return List.of(new ClientboundSetTitlesAnimationPacket(0, seconds * 20, 6), new ClientboundSetSubtitleTextPacket(subtitle), new ClientboundSetTitleTextPacket(title));
    }

    static Packet<?> clearTitle() {
        return new ClientboundClearTitlesPacket(true);
    }
}
