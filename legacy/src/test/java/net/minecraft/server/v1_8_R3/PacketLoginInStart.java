// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

import com.mojang.authlib.GameProfile;

public class PacketLoginInStart {
    private final GameProfile a;

    public PacketLoginInStart(GameProfile profile) {
        a = profile;
    }

    public GameProfile a() {
        return a;
    }
}
