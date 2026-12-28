// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;

import java.util.List;

interface Waiting {
    boolean passed();

    void refuse(String key, Object... args);

    void end();

    void send(Component text);

    boolean receive(Packet<?> packet);

    List<Component> texts();

    void locked();

    void authenticated();
}
