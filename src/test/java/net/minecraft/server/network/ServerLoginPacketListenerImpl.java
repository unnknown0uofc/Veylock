// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.network;

import com.unknownofc.veylock.paper.FakeMinecraftServer;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.login.ClientboundHelloPacket;
import net.minecraft.network.protocol.login.ClientboundKeyPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;

public class ServerLoginPacketListenerImpl {
    public enum State { HELLO, KEY, AUTHENTICATING, VERIFYING }

    public volatile State state = State.HELLO;
    public String requestedUsername;
    public volatile boolean offlineStarted;
    public volatile Boolean authFlagSeenInHello;
    private final Connection connection;

    public ServerLoginPacketListenerImpl(Connection connection) {
        this.connection = connection;
    }

    public void handleHello(ServerboundHelloPacket packet, ChannelHandlerContext ctx) {
        if (state != State.HELLO) throw new IllegalStateException("Unexpected hello packet");
        requestedUsername = packet.name();
        FakeMinecraftServer server = FakeMinecraftServer.INSTANCE;
        boolean auth = server.usesAuthentication();
        authFlagSeenInHello = auth;
        if (connection.throwInHello) throw new IllegalStateException("boom");
        if (auth && !connection.memory) {
            state = State.KEY;
            Object request = server.newKeyPacket
                    ? new ClientboundKeyPacket(new byte[8], "server", new byte[16], server.requestAuthFlag)
                    : new ClientboundHelloPacket("", new byte[16], new byte[4], server.requestAuthFlag);
            ctx.channel().writeAndFlush(request);
        } else {
            offlineStarted = true;
        }
    }
}
