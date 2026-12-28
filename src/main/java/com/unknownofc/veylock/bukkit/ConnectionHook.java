// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import io.netty.channel.Channel;

import java.util.function.Consumer;

public interface ConnectionHook {
    void add(String name, Consumer<Channel> onNewConnection);

    void remove(String name);
}
