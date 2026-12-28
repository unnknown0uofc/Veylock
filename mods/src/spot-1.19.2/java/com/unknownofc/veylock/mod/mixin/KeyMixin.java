// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.VeylockMod;
import net.minecraft.network.Connection;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.util.SignatureValidator;
import net.minecraft.world.entity.player.ProfilePublicKey;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.UUID;

@Mixin(ServerLoginPacketListenerImpl.class)
abstract class KeyMixin {
    @Shadow
    @Final
    Connection connection;

    @Shadow
    private static ProfilePublicKey validatePublicKey(ProfilePublicKey.Data key, UUID id, SignatureValidator validator, boolean required) throws ProfilePublicKey.ValidationException {
        throw new AssertionError();
    }

    @Redirect(method = "handleAcceptedLogin", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerLoginPacketListenerImpl;"
            + "validatePublicKey(Lnet/minecraft/world/entity/player/ProfilePublicKey$Data;Ljava/util/UUID;Lnet/minecraft/util/SignatureValidator;Z)"
            + "Lnet/minecraft/world/entity/player/ProfilePublicKey;"))
    private ProfilePublicKey veylock$key(ProfilePublicKey.Data key, UUID id, SignatureValidator validator, boolean required) throws ProfilePublicKey.ValidationException {
        return VeylockMod.keepsChatKey(connection, id) ? validatePublicKey(key, id, validator, required) : null;
    }
}
