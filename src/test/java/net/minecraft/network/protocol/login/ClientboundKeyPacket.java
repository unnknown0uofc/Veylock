// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.login;

public record ClientboundKeyPacket(byte[] salt, String serverId, byte[] publicKey, boolean authenticationRequested) {
}
