// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.network;

import net.minecraft.network.ChannelHolder;

public class ServerGamePacketListenerImpl {
    public final net.minecraft.network.NetworkManager connection;

    public ServerGamePacketListenerImpl(ChannelHolder holder) {
        connection = new net.minecraft.network.NetworkManager(holder.channel());
    }
}
