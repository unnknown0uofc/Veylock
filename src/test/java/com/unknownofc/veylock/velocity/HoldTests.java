// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.protocol.StateRegistry;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public final class HoldTests {
    private static int passed;
    private static int failed;

    public record KeepAlivePacket() {
    }

    public record TabCompleteRequestPacket() {
    }

    public record PluginMessagePacket(String channel) {
        public String getChannel() {
            return channel;
        }
    }

    private static final class Joined {
        final List<Object> arrived = new ArrayList<>();
        final EmbeddedChannel channel = new EmbeddedChannel();
        final MinecraftConnection connection = new MinecraftConnection(channel);
        final Player player = (Player) Proxy.newProxyInstance(HoldTests.class.getClassLoader(), new Class<?>[]{ConnectedPlayer.class},
                (self, method, args) -> method.getName().equals("getConnection") ? connection : null);

        Joined() {
            channel.pipeline().addLast("handler", new ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) {
                    arrived.add(msg);
                }
            });
        }

        void send(Object... packets) {
            for (Object p : packets) channel.pipeline().fireChannelRead(p);
        }

        boolean holding() {
            return channel.pipeline().get(BackendHold.HANDLER) != null;
        }
    }

    private static void check(boolean ok, String name) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("  FAIL: " + name);
        }
    }

    private static ByteBuf raw(int size) {
        return Unpooled.buffer(size).writeZero(size);
    }

    public static void main(String[] args) throws Exception {
        BackendHold hold = new BackendHold(HoldTests.class.getClassLoader());

        Joined j = new Joined();
        check(hold.start(j.player) && j.holding(), "starts");
        check(hold.start(j.player) && j.channel.pipeline().names().stream().filter(BackendHold.HANDLER::equals).count() == 1, "only once per player");
        ByteBuf early = raw(4);
        j.send(early);
        check(j.arrived.equals(List.of(early)), "configuration packets pass");
        j.connection.state = StateRegistry.PLAY;
        ByteBuf move = raw(8);
        ByteBuf drop = raw(9);
        Object alive = new KeepAlivePacket();
        Object forge = new PluginMessagePacket("FML|HS");
        Object brand = new PluginMessagePacket("minecraft:brand");
        Object tab = new TabCompleteRequestPacket();
        j.send(move, alive, brand, forge, tab, drop);
        check(j.arrived.equals(List.of(early, alive, forge)), "game packets wait, keep-alive and the Forge handshake pass: " + j.arrived);
        hold.release(j.player);
        j.channel.runPendingTasks();
        check(j.arrived.equals(List.of(early, alive, forge, move, brand, tab, drop)), "all of them arrive in order: " + j.arrived);
        check(!j.holding(), "gone after the answer");
        ByteBuf later = raw(3);
        j.send(later);
        check(j.arrived.get(j.arrived.size() - 1) == later && move.refCnt() == 1, "later packets pass");
        hold.release(j.player);
        check(j.arrived.size() == 8, "a second answer changes nothing");

        Joined flood = new Joined();
        flood.connection.state = StateRegistry.PLAY;
        hold.start(flood.player);
        List<ByteBuf> many = new ArrayList<>();
        for (int i = 0; i < 700; i++) many.add(raw(10));
        many.forEach(flood::send);
        check(many.stream().filter(b -> b.refCnt() == 1).count() == 512, "at most 512 packets are kept");
        hold.release(flood.player);
        flood.channel.runPendingTasks();
        check(flood.arrived.size() == 512, "and delivered");

        Joined big = new Joined();
        big.connection.state = StateRegistry.PLAY;
        hold.start(big.player);
        List<ByteBuf> large = new ArrayList<>();
        for (int i = 0; i < 6; i++) large.add(raw(30_000));
        large.forEach(big::send);
        check(large.stream().filter(b -> b.refCnt() == 1).count() == 4, "at most 128 KB are kept");
        big.channel.close();
        check(large.stream().allMatch(b -> b.refCnt() == 0) && big.arrived.isEmpty(), "nothing leaks and nothing arrives when the player leaves");

        System.out.println("RESULT: passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
