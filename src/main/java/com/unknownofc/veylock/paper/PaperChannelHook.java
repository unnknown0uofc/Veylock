// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.bukkit.ConnectionHook;
import io.netty.channel.Channel;
import io.papermc.paper.network.ChannelInitializeListenerHolder;
import net.kyori.adventure.key.Key;

import java.util.function.Consumer;

final class PaperChannelHook implements ConnectionHook {
    @Override
    public void add(String name, Consumer<Channel> onNewConnection) {
        ChannelInitializeListenerHolder.addListener(Key.key("veylock", name), onNewConnection::accept);
    }

    @Override
    public void remove(String name) {
        ChannelInitializeListenerHolder.removeListener(Key.key("veylock", name));
    }
}
