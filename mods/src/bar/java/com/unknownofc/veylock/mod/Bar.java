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
        event.setProgress(progress);
        return ClientboundBossEventPacket.createAddPacket(event);
    }

    List<Packet<?>> update(Component name, float progress) {
        event.setName(name);
        event.setProgress(progress);
        return List.of(ClientboundBossEventPacket.createUpdateNamePacket(event), ClientboundBossEventPacket.createUpdateProgressPacket(event));
    }

    Packet<?> remove() {
        return ClientboundBossEventPacket.createRemovePacket(event.getId());
    }
}
