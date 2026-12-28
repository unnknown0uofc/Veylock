// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_12_R1;

public class PacketPlayOutPosition {
    private final double a;
    private final double b;
    private final double c;
    private final float d = 0;

    public PacketPlayOutPosition(double x, double y, double z) {
        a = x;
        b = y;
        c = z;
    }
}
