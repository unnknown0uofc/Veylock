// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.LoginTask;
import com.unknownofc.veylock.mod.VeylockMod;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ConfigurationMixin extends ServerCommonPacketListenerImpl {
    @Shadow
    @Final
    private Queue<ConfigurationTask> configurationTasks;

    private ConfigurationMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        super(server, connection, cookie);
    }

    @Inject(method = "addOptionalTasks", at = @At("HEAD"))
    private void veylock$login(CallbackInfo ci) {
        LoginTask.add(connection, (ServerConfigurationPacketListenerImpl) (Object) this, configurationTasks);
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void veylock$left(DisconnectionDetails details, CallbackInfo ci) {
        VeylockMod.left(connection);
    }
}
