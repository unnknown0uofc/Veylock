// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.LoginState;
import com.unknownofc.veylock.mod.VeylockConnection;
import com.unknownofc.veylock.mod.VeylockMod;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class ConnectionMixin implements VeylockConnection {
    @Shadow
    private Channel channel;
    @Unique
    private final LoginState veylock$login = new LoginState();

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void veylock$receive(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (VeylockMod.receive((Connection) (Object) this, packet)) ci.cancel();
    }

    @Override
    public LoginState veylock$state() {
        return veylock$login;
    }

    @Override
    public Channel veylock$channel() {
        return channel;
    }
}
