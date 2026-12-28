// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.login;

import org.bukkit.craftbukkit.util.CraftChatMessage;

public record ClientboundLoginDisconnectPacket(CraftChatMessage.Line reason) {
}
