// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import com.unknownofc.veylock.common.Window;
import com.unknownofc.veylock.core.util.Nbt;
import com.velocitypowered.api.proxy.Player;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufHolder;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

final class DialogLink {
    interface Clicks {
        void clicked(Player player, String action, Map<String, String> values);
    }

    private static final String HANDLER = "veylock_windows";
    private static final String LAST = "handler";
    private static final String PROXY = "com.velocitypowered.proxy.";
    private static final int MAX_CLICK = 8192;

    private record PlayIds(int show, int clear, int click) {
    }

    private static final Map<Integer, PlayIds> PLAY = Map.of(
            771, new PlayIds(133, 132, 65), 772, new PlayIds(133, 132, 65), 773, new PlayIds(138, 137, 65), 774, new PlayIds(138, 137, 65),
            775, new PlayIds(140, 139, 68), 776, new PlayIds(140, 139, 68), 777, new PlayIds(143, 142, 68), 778, new PlayIds(144, 143, 68),
            779, new PlayIds(144, 143, 68));

    private final Method connection;
    private final Method channel;
    private final Method write;
    private final Method state;
    private final Method version;
    private final Object configState;
    private final Object playState;
    private final Object clientbound;
    private final Constructor<?> show;
    private final Method decode;
    private final Object clear;
    private final Class<?> click;
    private final Constructor<?> keepAlive;
    private final Method keepAliveId;
    private final Clicks clicks;

    DialogLink(ClassLoader loader, Clicks clicks) throws ReflectiveOperationException {
        this.clicks = clicks;
        Class<?> player = Class.forName(PROXY + "connection.client.ConnectedPlayer", true, loader);
        Class<?> conn = Class.forName(PROXY + "connection.MinecraftConnection", true, loader);
        Class<?> states = Class.forName(PROXY + "protocol.StateRegistry", true, loader);
        Class<?> direction = Class.forName(PROXY + "protocol.ProtocolUtils$Direction", true, loader);
        Class<?> showClass = Class.forName(PROXY + "protocol.packet.DialogShowPacket", true, loader);
        Class<?> clearClass = Class.forName(PROXY + "protocol.packet.DialogClearPacket", true, loader);
        Class<?> aliveClass = Class.forName(PROXY + "protocol.packet.KeepAlivePacket", true, loader);
        click = Class.forName(PROXY + "protocol.packet.ServerboundCustomClickActionPacket", true, loader);
        if (!ByteBufHolder.class.isAssignableFrom(click)) throw new NoSuchMethodException(click.getName() + ".content()");
        connection = player.getMethod("getConnection");
        channel = conn.getMethod("getChannel");
        write = conn.getMethod("write", Object.class);
        state = conn.getMethod("getState");
        version = conn.getMethod("getProtocolVersion");
        configState = states.getField("CONFIG").get(null);
        playState = states.getField("PLAY").get(null);
        clientbound = direction.getField("CLIENTBOUND").get(null);
        show = showClass.getConstructor(states);
        decode = showClass.getMethod("decode", ByteBuf.class, direction, version.getReturnType());
        clear = clearClass.getField("INSTANCE").get(null);
        keepAlive = aliveClass.getConstructor();
        keepAliveId = aliveClass.getMethod("setRandomId", long.class);
    }

    static boolean inGame(Player player) {
        return PLAY.containsKey(player.getProtocolVersion().getProtocol());
    }

    boolean show(Player player, Window window) {
        try {
            Object c = connection.invoke(player);
            Object now = state.invoke(c);
            Channel ch = (Channel) channel.invoke(c);
            if (!ch.isActive()) return false;
            byte[] nbt = Nbt.write(window.json());
            if (now == playState) {
                PlayIds ids = PLAY.get(player.getProtocolVersion().getProtocol());
                if (ids == null) return false;
                listen(ch, player, ids.click());
                write.invoke(c, Unpooled.wrappedBuffer(varInt(ids.show()), new byte[]{0}, nbt));
                return true;
            }
            if (now != configState) return false;
            listen(ch, player, -1);
            Object packet = show.newInstance(now);
            decode.invoke(packet, Unpooled.wrappedBuffer(nbt), clientbound, version.invoke(c));
            write.invoke(c, packet);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    void clear(Player player) {
        try {
            Object c = connection.invoke(player);
            Object now = state.invoke(c);
            PlayIds ids = PLAY.get(player.getProtocolVersion().getProtocol());
            if (now == configState) write.invoke(c, clear);
            else if (now == playState && ids != null) write.invoke(c, Unpooled.wrappedBuffer(varInt(ids.clear())));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    void keepAlive(Player player) {
        try {
            Object c = connection.invoke(player);
            if (state.invoke(c) != configState) return;
            Object packet = keepAlive.newInstance();
            keepAliveId.invoke(packet, ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
            write.invoke(c, packet);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private void listen(Channel ch, Player player, int playClick) {
        if (ch.pipeline().get(HANDLER) instanceof Listener l) l.playClick = playClick;
        else ch.pipeline().addBefore(LAST, HANDLER, new Listener(player, playClick));
    }

    private static byte[] varInt(int value) {
        return value < 128 ? new byte[]{(byte) value} : new byte[]{(byte) (value & 127 | 128), (byte) (value >>> 7)};
    }

    private final class Listener extends ChannelInboundHandlerAdapter {
        private final Player player;
        private volatile int playClick;

        Listener(Player player, int playClick) {
            this.player = player;
            this.playClick = playClick;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            ByteBuf content = null;
            int skip = 0;
            if (click.isInstance(msg)) content = ((ByteBufHolder) msg).content();
            else if (playClick > 0 && msg instanceof ByteBuf raw && raw.readableBytes() > 1 && raw.getByte(raw.readerIndex()) == playClick) {
                content = raw;
                skip = 1;
            }
            if (content == null) {
                ctx.fireChannelRead(msg);
                return;
            }
            byte[] data = new byte[Math.min(content.readableBytes() - skip, MAX_CLICK)];
            content.getBytes(content.readerIndex() + skip, data);
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            String action = null;
            try {
                action = Window.actionOf(readString(in));
            } catch (IOException ignored) {
            }
            if (action == null) {
                ctx.fireChannelRead(msg);
                return;
            }
            ReferenceCountUtil.release(msg);
            Map<String, String> values = new HashMap<>();
            try {
                readVarInt(in);
                for (Map.Entry<String, Object> e : Nbt.read(in).entrySet()) {
                    if (e.getValue() instanceof String s && s.length() <= 256) values.put(e.getKey(), s);
                }
            } catch (IOException | RuntimeException ignored) {
                values.clear();
            }
            clicks.clicked(player, action, values);
        }
    }

    static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = in.readUnsignedByte();
            value |= (b & 127) << shift;
            if ((b & 128) == 0) return value;
        }
        throw new IOException("bad varint");
    }

    static String readString(DataInputStream in) throws IOException {
        int length = readVarInt(in);
        if (length < 0 || length > in.available()) throw new IOException("bad string");
        byte[] b = new byte[length];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }
}
