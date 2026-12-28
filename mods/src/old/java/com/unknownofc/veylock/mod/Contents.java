// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

public interface Contents {
    interface Host {
        String veylock$host();
    }

    interface Language {
        String veylock$language();
    }

    interface World {
        long veylock$seed();

        GameType veylock$mode();

        GameType veylock$previousMode();

        DimensionType veylock$type();

        ResourceKey<Level> veylock$dimension();

        boolean veylock$debug();

        boolean veylock$flat();
    }
}
