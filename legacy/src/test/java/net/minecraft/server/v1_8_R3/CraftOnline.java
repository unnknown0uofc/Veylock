// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

public class CraftOnline {
    private static final class BooleanWrapper {
        private boolean value;
    }

    private final BooleanWrapper online = new BooleanWrapper();

    public boolean getOnlineMode() {
        return online.value;
    }
}
