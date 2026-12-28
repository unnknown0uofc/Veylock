// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.VeylockMod;
import com.unknownofc.veylock.mod.WaitingRoom;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ConfigurationMixin extends ServerCommonPacketListenerImpl {
    @Shadow
    private ClientInformation clientInformation;
    @Unique
    private CommonListenerCookie veylock$cookie;

    private ConfigurationMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        super(server, connection, cookie);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void veylock$created(MinecraftServer server, Connection connection, CommonListenerCookie cookie, CallbackInfo ci) {
        veylock$cookie = cookie;
        WaitingRoom.configuring(connection, (ServerConfigurationPacketListenerImpl) (Object) this);
    }

    @Inject(method = "handleConfigurationFinished", cancellable = true,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getPlayerList()Lnet/minecraft/server/players/PlayerList;"))
    private void veylock$login(ServerboundFinishConfigurationPacket packet, CallbackInfo ci) {
        if (WaitingRoom.enter(server, connection, veylock$cookie, clientInformation)) ci.cancel();
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void veylock$left(DisconnectionDetails details, CallbackInfo ci) {
        VeylockMod.left(connection);
    }
}
