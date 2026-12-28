// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.bukkit.ConnectionHook;
import com.unknownofc.veylock.bukkit.PacketGuard;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.logging.Logger;

final class Listening implements ConnectionHook {
    static final String NAME = "veylock_connections";

    private final Object server;
    private final Field network;
    private final Logger log;
    private final Map<String, Consumer<Channel>> hooks = new ConcurrentHashMap<>();
    private final Accept accept = new Accept();
    private List<Channel> watched = List.of();

    Listening(Object server, Logger log) throws ReflectiveOperationException {
        this.server = server;
        this.network = PacketGuard.field(server.getClass(), t -> t.getSimpleName().equals("ServerConnection"));
        this.log = log;
    }

    @ChannelHandler.Sharable
    private final class Accept extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof Channel child) for (Consumer<Channel> hook : hooks.values()) hook.accept(child);
            ctx.fireChannelRead(msg);
        }
    }

    @Override
    public void add(String name, Consumer<Channel> onNewConnection) {
        hooks.put(name, onNewConnection);
        refresh();
    }

    @Override
    public void remove(String name) {
        hooks.remove(name);
    }

    boolean refresh() {
        List<Channel> all = channels();
        if (all.equals(watched)) return !all.isEmpty();
        for (Channel c : all) {
            if (c.pipeline().get(NAME) != null) continue;
            try {
                c.pipeline().addFirst(NAME, accept);
                if (!c.eventLoop().inEventLoop()) c.eventLoop().submit(() -> { }).awaitUninterruptibly(1000);
            } catch (IllegalArgumentException | RejectedExecutionException e) {
                log.fine("Already watching " + c);
            }
        }
        watched = all;
        return !all.isEmpty();
    }

    void close() {
        hooks.clear();
        for (Channel c : watched) {
            try {
                c.pipeline().remove(NAME);
            } catch (NoSuchElementException ignored) {
            }
        }
        watched = List.of();
    }

    private List<Channel> channels() {
        List<Channel> out = new ArrayList<>();
        try {
            Object at = network.get(server);
            if (at == null) return out;
            for (Class<?> c = at.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    if (!(f.get(at) instanceof List<?> list)) continue;
                    synchronized (list) {
                        for (Object o : list) if (o instanceof ChannelFuture future) out.add(future.channel());
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.fine("Could not read the server's connections: " + e);
        }
        return out;
    }
}
