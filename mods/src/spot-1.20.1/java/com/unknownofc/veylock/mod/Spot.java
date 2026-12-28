// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.unknownofc.veylock.core.auth.AuthSession;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.RegistrySynchronization;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateEnabledFeaturesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatSessionUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;
import java.util.Set;

final class Spot {
    private Spot() {
    }

    static Packet<?> world(MinecraftServer server) {
        ResourceKey<Level> place = ResourceKey.create(Registries.DIMENSION, WaitingRoom.PLACE);
        RegistryAccess.Frozen registries = new RegistryAccess.ImmutableRegistryAccess(RegistrySynchronization.networkedRegistries(server.registries())).freeze();
        return new ClientboundLoginPacket(0, false, GameType.SPECTATOR, null, Set.of(place), registries, server.overworld().dimensionTypeId(), place, 0L,
                server.getMaxPlayers(), 2, 2, true, true, false, true, Optional.empty(), 0);
    }

    static List<Packet<?>> basics(MinecraftServer server, AuthSession session) {
        return List.of(new ClientboundUpdateEnabledFeaturesPacket(FeatureFlags.REGISTRY.toNames(server.getWorldData().enabledFeatures())),
                new ClientboundUpdateTagsPacket(TagNetworkSerialization.serializeTagsToNetwork(server.registries())));
    }

    static void close(Connection connection, Component reason) {
        connection.send(new ClientboundDisconnectPacket(reason), PacketSendListener.thenRun(() -> connection.disconnect(reason)));
        connection.setReadOnly();
    }

    static String typed(Packet<?> packet) {
        if (packet instanceof ServerboundChatCommandPacket p) return p.command();
        return packet instanceof ServerboundChatPacket ? "" : null;
    }

    static boolean fromBefore(Packet<?> packet) {
        return packet instanceof ServerboundChatSessionUpdatePacket;
    }

    static Packet<?> position() {
        return new ClientboundPlayerPositionPacket(0.5, 5000, 0.5, 0f, 0f, Set.of(), ChatLogin.TELEPORT);
    }

    static Packet<?> respawn(ClientboundLoginPacket p) {
        return new ClientboundRespawnPacket(p.dimensionType(), p.dimension(), p.seed(), p.gameType(), p.previousGameType(), p.isDebug(), p.isFlat(),
                (byte) 0, p.lastDeathLocation(), p.portalCooldown());
    }
}
