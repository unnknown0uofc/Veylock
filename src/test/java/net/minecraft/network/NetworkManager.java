// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network;

import io.netty.channel.Channel;

public class NetworkManager {
    public final Channel channel;

    public NetworkManager(Channel channel) {
        this.channel = channel;
    }
}
