// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.mod.VeylockMod;
import com.unknownofc.veylock.mod.WaitingRoom;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.MinecraftServer;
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
    MinecraftServer server;
    @Shadow
    @Final
    Connection connection;
    @Shadow
    GameProfile gameProfile;

    @Shadow
    public abstract void disconnect(Component reason);

    @Shadow
    public abstract void handleHello(ServerboundHelloPacket packet);

    @Shadow
    public abstract void handleAcceptedLogin();

    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void veylock$hello(ServerboundHelloPacket packet, CallbackInfo ci) {
        if (VeylockMod.hello(connection, packet.name(), packet.profileId().orElse(null), () -> handleHello(packet), this::disconnect)) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void veylock$wait(CallbackInfo ci) {
        if (WaitingRoom.tick(connection)) ci.cancel();
    }

    @Inject(method = "handleAcceptedLogin", at = @At("HEAD"), cancellable = true)
    private void veylock$identity(CallbackInfo ci) {
        GameProfile own = VeylockMod.identity(connection, gameProfile, this::disconnect);
        if (own == null) ci.cancel();
        else gameProfile = own;
    }

    @Inject(method = "handleAcceptedLogin", cancellable = true, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;"))
    private void veylock$login(CallbackInfo ci) {
        if (WaitingRoom.enter(server, connection, this::handleAcceptedLogin)) ci.cancel();
    }

    @ModifyVariable(method = "disconnect", at = @At("HEAD"), argsOnly = true)
    private Component veylock$reason(Component reason) {
        return VeylockMod.reason(connection, reason);
    }

    @Inject(method = "disconnect", at = @At("HEAD"), cancellable = true)
    private void veylock$close(Component reason, CallbackInfo ci) {
        if (WaitingRoom.closes(connection, reason)) ci.cancel();
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void veylock$left(Component reason, CallbackInfo ci) {
        VeylockMod.left(connection);
    }
}
