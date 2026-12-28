// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;

import java.util.List;

final class Bar {
    private ServerBossEvent event;

    Packet<?> add(Component name, float progress) {
        event = new ServerBossEvent(name, BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS);
        event.setPercent(progress);
        return packet(ClientboundBossEventPacket.Operation.ADD);
    }

    List<Packet<?>> update(Component name, float progress) {
        event.setName(name);
        event.setPercent(progress);
        return List.of(packet(ClientboundBossEventPacket.Operation.UPDATE_NAME), packet(ClientboundBossEventPacket.Operation.UPDATE_PCT));
    }

    Packet<?> remove() {
        return packet(ClientboundBossEventPacket.Operation.REMOVE);
    }

    private Packet<?> packet(ClientboundBossEventPacket.Operation operation) {
        return new ClientboundBossEventPacket(operation, event);
    }
}
