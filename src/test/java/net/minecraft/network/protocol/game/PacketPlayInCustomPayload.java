// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.game;

import io.netty.buffer.ByteBuf;
import net.minecraft.resources.Identifier;

public class PacketPlayInCustomPayload {
    public final Identifier c;
    public final ByteBuf d;

    public PacketPlayInCustomPayload(Identifier c, ByteBuf d) {
        this.c = c;
        this.d = d;
    }
}
