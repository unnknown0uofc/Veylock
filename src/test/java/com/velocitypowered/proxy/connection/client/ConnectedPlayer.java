// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.velocitypowered.proxy.connection.client;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.proxy.connection.MinecraftConnection;

public interface ConnectedPlayer extends Player {
    MinecraftConnection getConnection();
}
