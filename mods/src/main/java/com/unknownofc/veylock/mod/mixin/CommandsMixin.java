// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ResultConsumer;
import com.unknownofc.veylock.mod.ModCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Commands.class)
abstract class CommandsMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/brigadier/CommandDispatcher;setConsumer(Lcom/mojang/brigadier/ResultConsumer;)V", remap = false))
    private void veylock$commands(CommandDispatcher<CommandSourceStack> dispatcher, ResultConsumer<CommandSourceStack> consumer) {
        ModCommands.register(dispatcher);
        dispatcher.setConsumer(consumer);
    }
}
