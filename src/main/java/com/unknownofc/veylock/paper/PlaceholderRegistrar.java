// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

final class PlaceholderRegistrar {
    private PlaceholderRegistrar() {
    }

    static void register(VeylockPaper plugin) {
        new VeylockExpansion().register();
    }
}
