// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network.protocol.login;

public record ClientboundHelloPacket(String serverId, byte[] publicKey, byte[] challenge, boolean shouldAuthenticate) {
}
