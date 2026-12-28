// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod.mixin;

import com.unknownofc.veylock.mod.Contents;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ClientboundLoginPacket.class)
abstract class WorldMixin implements Contents.World {
    @Shadow
    private long seed;
    @Shadow
    private GameType gameType;
    @Shadow
    private GameType previousGameType;
    @Shadow
    private DimensionType dimensionType;
    @Shadow
    private ResourceKey<Level> dimension;
    @Shadow
    private boolean isDebug;
    @Shadow
    private boolean isFlat;

    @Override
    public long veylock$seed() {
        return seed;
    }

    @Override
    public GameType veylock$mode() {
        return gameType;
    }

    @Override
    public GameType veylock$previousMode() {
        return previousGameType;
    }

    @Override
    public DimensionType veylock$type() {
        return dimensionType;
    }

    @Override
    public ResourceKey<Level> veylock$dimension() {
        return dimension;
    }

    @Override
    public boolean veylock$debug() {
        return isDebug;
    }

    @Override
    public boolean veylock$flat() {
        return isFlat;
    }
}
