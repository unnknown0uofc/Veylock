// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import com.velocitypowered.api.proxy.Player;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufHolder;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.RejectedExecutionException;

final class BackendHold {
    static final String HANDLER = "veylock_hold";
    private static final String LAST = "handler";
    private static final String PROXY = "com.velocitypowered.proxy.";
    private static final int MAX_PACKETS = 512;
    private static final int MAX_BYTES = 131_072;

    private final Method connection;
    private final Method channel;
    private final Method state;
    private final Object playState;

    BackendHold(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> conn = Class.forName(PROXY + "connection.MinecraftConnection", true, loader);
        connection = Class.forName(PROXY + "connection.client.ConnectedPlayer", true, loader).getMethod("getConnection");
        channel = conn.getMethod("getChannel");
        state = conn.getMethod("getState");
        playState = Class.forName(PROXY + "protocol.StateRegistry", true, loader).getField("PLAY").get(null);
    }

    boolean start(Player player) {
        try {
            Object c = connection.invoke(player);
            Channel ch = (Channel) channel.invoke(c);
            if (ch.pipeline().get(HANDLER) == null) ch.pipeline().addBefore(LAST, HANDLER, new Holder(c));
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    void release(Player player) {
        try {
            Channel ch = (Channel) channel.invoke(connection.invoke(player));
            if (ch.pipeline().get(HANDLER) instanceof Holder h) ch.eventLoop().execute(h::release);
        } catch (ReflectiveOperationException | RejectedExecutionException ignored) {
        }
    }

    static boolean gameplay(Object msg) {
        if (msg instanceof ByteBuf) return true;
        String type = msg.getClass().getSimpleName();
        if (type.startsWith("TabCompleteRequest") || type.startsWith("ServerboundCustomClickAction")) return true;
        return type.startsWith("PluginMessage") && !forgeHandshake(msg);
    }

    private static boolean forgeHandshake(Object message) {
        try {
            String name = String.valueOf(message.getClass().getMethod("getChannel").invoke(message));
            return name.startsWith("FML") || name.startsWith("fml:");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    final class Holder extends ChannelInboundHandlerAdapter {
        private final Object connection;
        private ChannelHandlerContext context;
        private List<Object> held = new ArrayList<>();
        private int bytes;

        Holder(Object connection) {
            this.connection = connection;
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            context = ctx;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (held == null || !gameplay(msg) || state.invoke(connection) != playState) {
                ctx.fireChannelRead(msg);
                return;
            }
            int size = msg instanceof ByteBuf b ? b.readableBytes() : msg instanceof ByteBufHolder h ? h.content().readableBytes() : 64;
            if (held.size() >= MAX_PACKETS || bytes + size > MAX_BYTES) {
                ReferenceCountUtil.release(msg);
                return;
            }
            bytes += size;
            held.add(msg);
        }

        void release() {
            List<Object> waiting = held;
            held = null;
            if (waiting == null) return;
            for (Object msg : waiting) context.fireChannelRead(msg);
            try {
                context.pipeline().remove(this);
            } catch (NoSuchElementException ignored) {
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            discard();
            ctx.fireChannelInactive();
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            discard();
        }

        private void discard() {
            List<Object> waiting = held;
            held = null;
            if (waiting != null) waiting.forEach(ReferenceCountUtil::release);
        }
    }
}
