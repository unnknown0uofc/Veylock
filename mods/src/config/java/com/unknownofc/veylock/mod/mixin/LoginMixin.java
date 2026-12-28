// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.mod.VeylockMod;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLoginPacketListenerImpl.class)
abstract class LoginMixin {
    @Shadow
    @Final
    private Connection connection;
    @Shadow(aliases = "resolvedUserProfile")
    private GameProfile authenticatedProfile;

    @Shadow
    public abstract void disconnect(Component reason);

    @Shadow
    public abstract void handleHello(ServerboundHelloPacket packet);

    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void veylock$hello(ServerboundHelloPacket packet, CallbackInfo ci) {
        if (VeylockMod.hello(connection, packet.name(), packet.profileId(), () -> handleHello(packet), this::disconnect)) ci.cancel();
    }

    @Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"), cancellable = true)
    private void veylock$identity(GameProfile profile, CallbackInfo ci) {
        GameProfile own = VeylockMod.identity(connection, profile, this::disconnect);
        if (own == profile) return;
        if (own != null) authenticatedProfile = own;
        ci.cancel();
    }

    @ModifyVariable(method = "disconnect", at = @At("HEAD"), argsOnly = true)
    private Component veylock$reason(Component reason) {
        return VeylockMod.reason(connection, reason);
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void veylock$left(DisconnectionDetails details, CallbackInfo ci) {
        VeylockMod.left(connection);
    }
}
