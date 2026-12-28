// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.velocitypowered.proxy.connection;

import com.velocitypowered.proxy.protocol.StateRegistry;
import io.netty.channel.Channel;

public class MinecraftConnection {
    public final Channel channel;
    public volatile StateRegistry state = StateRegistry.CONFIG;

    public MinecraftConnection(Channel channel) {
        this.channel = channel;
    }

    public Channel getChannel() {
        return channel;
    }

    public StateRegistry getState() {
        return state;
    }
}
