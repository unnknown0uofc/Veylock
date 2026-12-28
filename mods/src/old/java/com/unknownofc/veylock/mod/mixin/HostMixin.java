// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.Contents;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ClientIntentionPacket.class)
abstract class HostMixin implements Contents.Host {
    @Shadow
    private String hostName;

    @Override
    public String veylock$host() {
        return hostName;
    }
}
