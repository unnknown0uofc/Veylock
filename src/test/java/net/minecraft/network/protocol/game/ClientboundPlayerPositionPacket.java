// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.game;

public class ClientboundPlayerPositionPacket {
    private final double x;
    private final double y;
    private final double z;

    public ClientboundPlayerPositionPacket(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public double y() {
        return y;
    }
}
