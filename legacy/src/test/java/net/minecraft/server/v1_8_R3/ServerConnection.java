// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

import com.mojang.authlib.GameProfile;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.MessageToMessageDecoder;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ServerConnection {
    private final List<ChannelFuture> g = Collections.synchronizedList(new ArrayList<ChannelFuture>());
    private final List<NetworkManager> h = Collections.synchronizedList(new ArrayList<NetworkManager>());
    private final NioEventLoopGroup group = new NioEventLoopGroup(2);
    private final MinecraftServer server;

    ServerConnection(MinecraftServer server) {
        this.server = server;
    }

    public int bind() {
        ChannelFuture f = new ServerBootstrap().group(group).channel(NioServerSocketChannel.class).childHandler(new ChannelInitializer<Channel>() {
            @Override
            protected void initChannel(Channel channel) {
                NetworkManager manager = new NetworkManager(server);
                h.add(manager);
                channel.pipeline().addLast("splitter", new LineBasedFrameDecoder(256)).addLast("decoder", new Reader())
                        .addLast("encoder", new Writer()).addLast("packet_handler", manager);
            }
        }).localAddress("127.0.0.1", 0).bind().syncUninterruptibly();
        g.add(f);
        return ((InetSocketAddress) f.channel().localAddress()).getPort();
    }

    public List<NetworkManager> managers() {
        return h;
    }

    public Channel listening() {
        return g.get(0).channel();
    }

    public void stop() {
        group.shutdownGracefully();
    }

    static final class Reader extends MessageToMessageDecoder<ByteBuf> {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            String line = in.toString(StandardCharsets.UTF_8);
            if (line.startsWith("hello ")) out.add(new PacketLoginInStart(new GameProfile(null, line.substring(6))));
            else if (line.equals("key")) out.add(new PacketLoginInEncryptionBegin());
            else if (line.equals("fly")) out.add(new PacketPlayInFlying());
            else if (line.equals("chat")) out.add(new PacketPlayInChat());
            else if (line.equals("creative")) out.add(new PacketPlayInSetCreativeSlot());
        }
    }

    static final class Writer extends MessageToByteEncoder<Object> {
        @Override
        public boolean acceptOutboundMessage(Object msg) {
            return !(msg instanceof ByteBuf);
        }

        @Override
        protected void encode(ChannelHandlerContext ctx, Object msg, ByteBuf out) {
            out.writeBytes((msg.getClass().getSimpleName() + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }
}
