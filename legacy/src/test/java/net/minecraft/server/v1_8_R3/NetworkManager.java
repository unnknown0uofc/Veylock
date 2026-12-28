// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;

import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class NetworkManager extends SimpleChannelInboundHandler<Object> {
    public Channel channel;
    public SocketAddress l;
    private PacketListener m;
    public final List<Object> received = Collections.synchronizedList(new ArrayList<Object>());

    NetworkManager(MinecraftServer server) {
        m = new LoginListener(server, this);
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        super.channelActive(ctx);
        channel = ctx.channel();
        l = channel.remoteAddress();
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, Object msg) {
        received.add(msg);
        if (msg instanceof PacketLoginInStart) ((LoginListener) m).a((PacketLoginInStart) msg);
        if (msg instanceof PacketLoginInEncryptionBegin) ((LoginListener) m).a((PacketLoginInEncryptionBegin) msg);
    }

    public LoginListener login() {
        return (LoginListener) m;
    }
}
