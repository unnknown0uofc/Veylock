// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.unknownofc.veylock.core.auth.AuthSession;
import io.netty.buffer.Unpooled;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class Spot {
    private Spot() {
    }

    static Packet<?> world(MinecraftServer server) {
        ResourceKey<Level> place = ResourceKey.create(Registry.DIMENSION_REGISTRY, WaitingRoom.PLACE);
        return new ClientboundLoginPacket(0, GameType.SPECTATOR, GameType.NOT_SET, 0L, false, Set.of(place), (RegistryAccess.RegistryHolder) server.registryAccess(),
                server.overworld().dimensionType(), place, server.getMaxPlayers(), 2, true, true, false, true);
    }

    static List<Packet<?>> basics(MinecraftServer server, AuthSession session) {
        List<Packet<?>> out = new ArrayList<>();
        out.add(new ClientboundUpdateTagsPacket(server.getTags()));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeEnum(ClientboundPlayerInfoPacket.Action.ADD_PLAYER);
        buf.writeVarInt(1);
        buf.writeUUID(session.uuid);
        buf.writeUtf(session.name);
        buf.writeVarInt(0);
        buf.writeVarInt(GameType.SPECTATOR.getId());
        buf.writeVarInt(0);
        buf.writeBoolean(false);
        ClientboundPlayerInfoPacket self = new ClientboundPlayerInfoPacket();
        try {
            self.read(buf);
            out.add(self);
        } catch (IOException e) {
            VeylockMod.LOG.fine("Player entry not sent: " + e);
        } finally {
            buf.release();
        }
        return out;
    }

    static void close(Connection connection, Component reason) {
        GenericFutureListener<Future<? super Void>> done = f -> connection.disconnect(reason);
        connection.send(new ClientboundDisconnectPacket(reason), done);
        connection.setReadOnly();
    }

    static String typed(Packet<?> packet) {
        if (!(packet instanceof ServerboundChatPacket p)) return null;
        String text = p.getMessage().trim();
        return text.startsWith("/") ? text.substring(1) : "";
    }

    static boolean fromBefore(Packet<?> packet) {
        return false;
    }

    static Packet<?> position() {
        return new ClientboundPlayerPositionPacket(0.5, 5000, 0.5, 0f, 0f, Set.of(), ChatLogin.TELEPORT);
    }

    static Packet<?> respawn(ClientboundLoginPacket packet) {
        Contents.World p = (Contents.World) packet;
        return new ClientboundRespawnPacket(p.veylock$type(), p.veylock$dimension(), p.veylock$seed(), p.veylock$mode(), p.veylock$previousMode(), p.veylock$debug(), p.veylock$flat(), false);
    }
}
