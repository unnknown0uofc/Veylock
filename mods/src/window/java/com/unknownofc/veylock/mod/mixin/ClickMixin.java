// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.Screens;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class ClickMixin {
    @Shadow
    @Final
    protected Connection connection;

    @Inject(method = "handleCustomClickAction", at = @At("HEAD"), cancellable = true)
    private void veylock$click(ServerboundCustomClickActionPacket packet, CallbackInfo ci) {
        if (Screens.click(connection, packet.id().toString(), packet.payload())) ci.cancel();
    }
}
