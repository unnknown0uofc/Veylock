// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import io.netty.channel.Channel;
import io.papermc.paper.network.ChannelInitializeListenerHolder;
import net.kyori.adventure.key.Key;

import java.util.function.Consumer;

final class PaperChannelHook {
    private static final Key KEY = Key.key("veylock", "premium_gate");

    private PaperChannelHook() {
    }

    static void register(Consumer<Channel> onNewConnection) {
        ChannelInitializeListenerHolder.addListener(KEY, onNewConnection::accept);
    }

    static void unregister() {
        ChannelInitializeListenerHolder.removeListener(KEY);
    }
}
