// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.commands.CommandSource;

public interface VeylockSource {
    CommandSource veylock$source();

    boolean veylock$silent();
}
