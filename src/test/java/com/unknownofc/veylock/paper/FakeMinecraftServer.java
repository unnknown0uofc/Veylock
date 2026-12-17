// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import java.util.concurrent.atomic.AtomicInteger;

public class FakeMinecraftServer {
    public static final FakeMinecraftServer INSTANCE = new FakeMinecraftServer();
    private volatile boolean onlineMode;
    public final AtomicInteger switchedOn = new AtomicInteger();
    public final AtomicInteger switchedOff = new AtomicInteger();
    public volatile boolean newKeyPacket;
    public volatile boolean requestAuthFlag = true;

    public boolean usesAuthentication() {
        return onlineMode;
    }

    public void setUsesAuthentication(boolean value) {
        if (value) switchedOn.incrementAndGet();
        else switchedOff.incrementAndGet();
        onlineMode = value;
    }
}
