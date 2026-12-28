// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.VeylockSource;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CommandSourceStack.class)
abstract class SourceMixin implements VeylockSource {
    @Shadow
    @Final
    private CommandSource source;
    @Shadow
    @Final
    private boolean silent;

    @Override
    public CommandSource veylock$source() {
        return source;
    }

    @Override
    public boolean veylock$silent() {
        return silent;
    }
}
