// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

import com.mojang.authlib.GameProfile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class LoginListener implements PacketListener {
    public enum EnumProtocolState { HELLO, KEY, AUTHENTICATING, READY_TO_ACCEPT }

    private final byte[] e = new byte[4];
    private final MinecraftServer f;
    public final NetworkManager networkManager;
    private volatile EnumProtocolState g = EnumProtocolState.HELLO;
    private volatile GameProfile i;
    public String hostname = "";

    LoginListener(MinecraftServer server, NetworkManager manager) {
        f = server;
        networkManager = manager;
        hostname = "play.example.com:25565";
    }

    void a(PacketLoginInStart packet) {
        if (g != EnumProtocolState.HELLO) throw new IllegalStateException("Unexpected hello packet");
        i = packet.a();
        if (f.getOnlineMode()) {
            g = EnumProtocolState.KEY;
            networkManager.channel.writeAndFlush(new PacketLoginOutEncryptionBegin());
        } else {
            i = new GameProfile(UUID.nameUUIDFromBytes(("OfflinePlayer:" + i.getName()).getBytes(StandardCharsets.UTF_8)), i.getName());
            g = EnumProtocolState.AUTHENTICATING;
        }
    }

    void a(PacketLoginInEncryptionBegin packet) {
        if (g != EnumProtocolState.KEY) throw new IllegalStateException("Unexpected key packet");
        g = EnumProtocolState.AUTHENTICATING;
        i = new GameProfile(mojang(i.getName()), i.getName());
    }

    public static UUID mojang(String name) {
        return new UUID(0x1234567812344321L, 0x8000000000000000L | name.hashCode() & 0xffffffffL);
    }

    public boolean ready() {
        return g == EnumProtocolState.AUTHENTICATING;
    }

    public boolean asked() {
        return g == EnumProtocolState.KEY;
    }

    public GameProfile profile() {
        return i;
    }
}
