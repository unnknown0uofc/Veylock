// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_12_R1;

import io.netty.buffer.ByteBuf;

public class PacketPlayInCustomPayload {
    private final String a;
    private final ByteBuf b;

    public PacketPlayInCustomPayload(String channel, ByteBuf data) {
        a = channel;
        b = data;
    }
}
