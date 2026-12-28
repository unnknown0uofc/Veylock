// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.common;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record ServerboundCustomPayloadPacket(CustomPacketPayload payload) {
}
