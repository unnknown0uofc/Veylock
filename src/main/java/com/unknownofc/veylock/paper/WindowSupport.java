// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthSession;
import org.bukkit.event.Listener;

interface WindowSupport extends Listener {
    Windows.View view(AuthSession session);

    int open();

    void shutdown();
}
