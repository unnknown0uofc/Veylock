// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.network;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

public class Connection extends ChannelInboundHandlerAdapter {
    public final ServerLoginPacketListenerImpl listener = new ServerLoginPacketListenerImpl(this);
    public final List<Object> received = new ArrayList<>();
    public volatile SocketAddress address;
    public boolean memory;
    public boolean ignoreHello;
    public boolean throwInHello;

    public Object getPacketListener() {
        return listener;
    }

    public SocketAddress getRemoteAddress() {
        return address;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        received.add(msg);
        if (msg instanceof ServerboundHelloPacket h && !ignoreHello) listener.handleHello(h, ctx);
    }
}
