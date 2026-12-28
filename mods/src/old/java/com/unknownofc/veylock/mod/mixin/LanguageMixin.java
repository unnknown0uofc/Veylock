// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.Contents;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerboundClientInformationPacket.class)
abstract class LanguageMixin implements Contents.Language {
    @Shadow
    private String language;

    @Override
    public String veylock$language() {
        return language;
    }
}
