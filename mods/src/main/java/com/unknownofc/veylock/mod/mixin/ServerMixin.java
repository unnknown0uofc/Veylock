// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.VeylockMod;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

@Mixin(MinecraftServer.class)
abstract class ServerMixin {
    @Inject(method = "tickServer", at = @At("TAIL"))
    private void veylock$tick(BooleanSupplier time, CallbackInfo ci) {
        VeylockMod.tick();
    }

    @Inject(method = "usesAuthentication", at = @At("HEAD"), cancellable = true)
    private void veylock$verify(CallbackInfoReturnable<Boolean> ci) {
        Boolean verify = VeylockMod.verify();
        if (verify != null) ci.setReturnValue(verify);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void veylock$stop(CallbackInfo ci) {
        VeylockMod.stop();
    }
}
