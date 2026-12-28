// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.CommonPlayerSpawnInfo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.Set;

final class Spot {
    private Spot() {
    }

    static CommonPlayerSpawnInfo info(MinecraftServer server, ResourceKey<Level> place) {
        return new CommonPlayerSpawnInfo(server.overworld().dimensionTypeRegistration(), place, 0L, GameType.SPECTATOR, null, false, true, Optional.empty(), 0, 63);
    }

    static Packet<?> position() {
        return ClientboundPlayerPositionPacket.of(ChatLogin.TELEPORT, new PositionMoveRotation(new Vec3(0.5, 5000, 0.5), Vec3.ZERO, 0f, 0f), Set.of());
    }
}
