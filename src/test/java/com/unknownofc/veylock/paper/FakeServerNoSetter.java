// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

public class FakeServerNoSetter {
    private boolean onlineMode;

    public boolean usesAuthentication() {
        return onlineMode;
    }
}
