// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.core.auth.TestSupport;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.ChannelHolder;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.PacketPlayInCustomPayload;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.bukkit.entity.Player;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class GuardTests {
    public interface Handled {
        Object getHandle();
    }

    public static class Handle {
        public final ServerGamePacketListenerImpl connection;

        Handle(ServerGamePacketListenerImpl connection) {
            this.connection = connection;
        }
    }

    static final class Server extends ChannelInboundHandlerAdapter {
        final List<Object> received = new ArrayList<>();

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            received.add(msg);
        }
    }

    record Conn(EmbeddedChannel ch, Server server, Player player) {
        boolean sent(Object packet) {
            ch.writeInbound(packet);
            ch.runPendingTasks();
            for (Object got : server.received) if (got == packet) return true;
            return false;
        }
    }

    static final ConnectionHook NOWHERE = new ConnectionHook() {
        @Override
        public void add(String name, java.util.function.Consumer<io.netty.channel.Channel> onNewConnection) {
        }

        @Override
        public void remove(String name) {
        }
    };

    static PacketGuard guard() {
        PacketGuard g = new PacketGuard(TestSupport.log(), NOWHERE);
        try {
            g.install();
        } catch (NullPointerException stub) {
            return g;
        }
        return g;
    }

    static Conn open(PacketGuard guard) {
        EmbeddedChannel ch = new EmbeddedChannel();
        Server server = new Server();
        ch.pipeline().addLast(PremiumGate.PACKET_HANDLER, server);
        guard.prepare(ch);
        ch.pipeline().fireChannelActive();
        Handle handle = new Handle(new ServerGamePacketListenerImpl(new ChannelHolder(ch)));
        Player player = (Player) Proxy.newProxyInstance(GuardTests.class.getClassLoader(), new Class<?>[]{Player.class, Handled.class},
                (proxy, method, args) -> method.getName().equals("getHandle") ? handle : method.getName().equals("getName") ? "Steve" : null);
        return new Conn(ch, server, player);
    }

    static ServerboundCustomPayloadPacket message(String namespace, String path, int size) {
        return new ServerboundCustomPayloadPacket(new DiscardedPayload(new Identifier(namespace, path), new byte[size]));
    }

    public static void main(String[] args) {
        testActions();
        testMessages();
        testOldMessages();
        testBeforeJoin();
        testOldNames();
        testLimits();
        testPlaces();
        System.out.println("\nRESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }

    static void testActions() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        check(c.ch.pipeline().get(PacketGuard.HANDLER) != null && c.ch.pipeline().get(PacketGuard.INSTALLER) == null, "guard: on every new connection");
        check(c.sent(new ServerboundCustomClickActionPacket(new Identifier("other", "menu"))), "guard: configuration clicks pass");
        check(c.sent(new ServerboundFinishConfigurationPacket()), "guard: finishing the configuration passes");
        check(guard.close(c.player), "guard: found on the player's connection");
        check(!c.sent(new ServerboundSetCommandBlockPacket()), "guard: command blocks cannot be edited before the login");
        check(c.sent(new ServerboundMovePlayerPacket.Pos()), "guard: movement reaches the lock");
        check(c.sent(new ServerboundChatCommandPacket("login secret")), "guard: commands reach the lock");
        check(!c.sent(new ServerboundCustomClickActionPacket(new Identifier("other", "menu"))), "guard: windows of other plugins do nothing before the login");
        check(c.sent(new ServerboundCustomClickActionPacket(new Identifier("veylock", "w/login"))), "guard: Veylock's own window works");
        check(guard.open(c.player), "guard: reports that something was refused");
        c.ch.runPendingTasks();
        check(c.ch.pipeline().get(PacketGuard.HANDLER) == null, "guard: gone after the login");
        check(c.sent(new ServerboundSetCommandBlockPacket()), "guard: everything passes after the login");
        check(guard.close(c.player) && !c.sent(new ServerboundSetCommandBlockPacket()), "guard: can be put back");
        c.ch.close();
    }

    static void testMessages() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        check(c.sent(message("axiom", "hello", 4)), "messages: pass while the connection is configured");
        c.sent(new ServerboundFinishConfigurationPacket());
        guard.close(c.player);
        ServerboundCustomPayloadPacket first = message("axiom", "hello", 4);
        ServerboundCustomPayloadPacket second = message("voicechat", "request_secret", 4);
        check(!c.sent(first) && !c.sent(second), "messages: other plugins get nothing from a player who is not logged in");
        check(c.sent(message("minecraft", "register", 20)), "messages: Minecraft's own ones pass");
        check(c.sent(new ServerboundCustomPayloadPacket(new BrandPayload("vanilla"))), "messages: the client brand passes");
        check(c.sent(message("veylock", "main", 60)), "messages: the proxy's answer passes");
        guard.open(c.player);
        c.ch.runPendingTasks();
        List<Object> got = c.server.received;
        check(got.indexOf(first) > 0 && got.indexOf(second) == got.indexOf(first) + 1, "messages: delivered in order after the login");
        check(c.sent(message("axiom", "set_block", 9)), "messages: normal after the login");

        Conn back = open(guard);
        back.sent(new ServerboundFinishConfigurationPacket());
        back.sent(new ServerboundConfigurationAcknowledgedPacket());
        check(back.sent(message("axiom", "hello", 4)), "messages: pass when the player is configured again");
        back.ch.close();
        c.ch.close();
    }

    static void testOldMessages() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        ByteBuf secret = Unpooled.wrappedBuffer(new byte[10]);
        ByteBuf brand = Unpooled.wrappedBuffer(new byte[10]);
        PacketPlayInCustomPayload held = new PacketPlayInCustomPayload(new Identifier("worldedit", "cui"), secret);
        check(!c.sent(held), "old messages: held before the join");
        guard.close(c.player);
        c.ch.runPendingTasks();
        check(!c.server.received.contains(held), "old messages: held before the login");
        check(c.sent(new PacketPlayInCustomPayload(new Identifier("minecraft", "brand"), brand)), "old messages: brand passes");
        check(secret.refCnt() == 1, "old messages: the content is kept");
        guard.open(c.player);
        c.ch.runPendingTasks();
        check(c.server.received.contains(held) && secret.refCnt() == 1, "old messages: delivered after the login");

        Conn gone = open(guard);
        ByteBuf lost = Unpooled.wrappedBuffer(new byte[10]);
        gone.sent(new PacketPlayInCustomPayload(new Identifier("worldedit", "cui"), lost));
        gone.ch.close();
        gone.ch.runPendingTasks();
        check(lost.refCnt() == 0, "old messages: memory is given back when the player leaves");
        secret.release();
        brand.release();
        c.ch.close();
    }

    static void testBeforeJoin() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        c.sent(new ServerboundFinishConfigurationPacket());
        ServerboundChatCommandPacket typed = new ServerboundChatCommandPacket("op attacker");
        ServerboundMovePlayerPacket moved = new ServerboundMovePlayerPacket.Pos();
        ServerboundCustomPayloadPacket mod = message("axiom", "hello", 4);
        check(!c.sent(moved) && !c.sent(typed) && !c.sent(new ServerboundSetCommandBlockPacket()) && !c.sent(mod), "early: nothing reaches the server before the join is decided");
        check(!c.sent(new ServerboundCustomClickActionPacket(new Identifier("veylock", "w/login"))), "early: not even a window click");
        guard.close(c.player);
        c.ch.runPendingTasks();
        List<Object> got = c.server.received;
        check(got.indexOf(moved) == 1 && got.indexOf(typed) == 2 && got.size() == 4, "early: allowed packets follow in order once the player is locked");
        check(!got.contains(mod), "early: messages of mods still wait for the login");
        guard.open(c.player);
        c.ch.runPendingTasks();
        check(got.get(got.size() - 1) == mod, "early: and arrive after it");
        c.ch.close();

        Conn premium = open(guard);
        premium.sent(new ServerboundFinishConfigurationPacket());
        ServerboundSetCommandBlockPacket block = new ServerboundSetCommandBlockPacket();
        premium.sent(moved);
        premium.sent(block);
        premium.sent(typed);
        guard.open(premium.player);
        premium.ch.runPendingTasks();
        check(premium.server.received.subList(1, 4).equals(List.of(moved, block, typed)), "early: a player who is logged in at the join loses nothing");
        premium.ch.close();

        Conn flood = open(guard);
        flood.sent(new ServerboundFinishConfigurationPacket());
        for (int i = 0; i < 3000; i++) flood.ch.writeInbound(new ServerboundMovePlayerPacket.Pos());
        guard.open(flood.player);
        flood.ch.runPendingTasks();
        check(flood.server.received.size() == 1 + PacketGuard.MAX_EARLY, "early: a flood cannot fill the memory (" + flood.server.received.size() + ")");
        flood.ch.close();

        Conn gone = open(guard);
        ByteBuf lost = Unpooled.wrappedBuffer(new byte[10]);
        gone.sent(new PacketPlayInCustomPayload(new Identifier("worldedit", "cui"), lost));
        gone.ch.close();
        gone.ch.runPendingTasks();
        check(lost.refCnt() == 0, "early: memory is given back when the connection ends first");
    }

    static void testOldNames() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        check(c.sent(new net.minecraft.server.v1_12_R1.PacketLoginInStart()), "1.12: login packets pass");
        check(c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInKeepAlive()), "1.12: keep-alive always passes");
        check(!c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInChat()), "1.12: chat waits for the join");
        guard.close(c.player);
        c.ch.runPendingTasks();
        check(c.server.received.size() == 3, "1.12: and follows after it");
        check(c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInFlying.PacketPlayInPosition()) && c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInTransaction()), "1.12: movement and confirmations pass");
        check(!c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInSetCreativeSlot()) && !c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInTabComplete()), "1.12: items and completions do not");
        ByteBuf danger = Unpooled.wrappedBuffer(new byte[10]);
        ByteBuf other = Unpooled.wrappedBuffer(new byte[10]);
        ByteBuf brand = Unpooled.wrappedBuffer(new byte[10]);
        var command = new net.minecraft.server.v1_12_R1.PacketPlayInCustomPayload("MC|AdvCmd", danger);
        var mod = new net.minecraft.server.v1_12_R1.PacketPlayInCustomPayload("WECUI", other);
        check(!c.sent(command) && danger.refCnt() == 0, "1.12: a command block message is thrown away");
        check(!c.sent(mod) && other.refCnt() == 1, "1.12: a mod message is kept");
        check(c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInCustomPayload("MC|Brand", brand)), "1.12: the client brand passes");
        check(c.sent(new net.minecraft.server.v1_12_R1.PacketPlayInCustomPayload("REGISTER", Unpooled.EMPTY_BUFFER)), "1.12: channel registration passes");
        c.ch.writeOutbound(new net.minecraft.server.v1_12_R1.PacketPlayOutPosition(0.5, 64, 0.5));
        c.ch.writeOutbound(new net.minecraft.server.v1_12_R1.PacketPlayOutPosition(5000, 64, 5000));
        check(c.ch.outboundMessages().size() == 1, "1.12: the real position is not sent before the login");
        guard.open(c.player);
        c.ch.runPendingTasks();
        check(c.server.received.contains(mod) && !c.server.received.contains(command), "1.12: only the mod message is delivered after the login");
        c.ch.close();
    }

    static void testLimits() {
        PacketGuard guard = guard();
        Conn many = open(guard);
        many.sent(new ServerboundFinishConfigurationPacket());
        guard.close(many.player);
        for (int i = 0; i < 500; i++) many.sent(message("spam", "a" + i, 1));
        guard.open(many.player);
        many.ch.runPendingTasks();
        check(many.server.received.size() == 1 + PacketGuard.MAX_MESSAGES, "limits: only the first messages are kept");
        Conn big = open(guard);
        big.sent(new ServerboundFinishConfigurationPacket());
        guard.close(big.player);
        for (int i = 0; i < 20; i++) big.sent(message("spam", "b" + i, 32_000));
        guard.open(big.player);
        big.ch.runPendingTasks();
        check(big.server.received.size() == 5, "limits: and not more than 128 KB (" + big.server.received.size() + ")");
        many.ch.close();
        big.ch.close();
    }

    static void testPlaces() {
        PacketGuard guard = guard();
        Conn c = open(guard);
        guard.close(c.player);
        c.ch.writeOutbound(new ClientboundPlayerPositionPacket(0.5, 64, 0.5));
        c.ch.writeOutbound(new ClientboundSetChunkCacheCenterPacket(0, 0));
        c.ch.writeOutbound(new ClientboundPlayerPositionPacket(5000, 64, -300));
        c.ch.writeOutbound(new ClientboundSetChunkCacheCenterPacket(312, -19));
        check(c.ch.outboundMessages().size() == 2, "places: the real position is not sent before the login");
        guard.settle(c.player, false);
        c.ch.runPendingTasks();
        check(c.ch.outboundMessages().size() == 2, "places: and not when the player leaves");
        Conn shown = open(guard);
        shown.ch.writeOutbound(new ClientboundPlayerPositionPacket(0.5, 64, 0.5));
        shown.ch.writeOutbound(new ClientboundPlayerPositionPacket(900, 64, 900));
        guard.open(shown.player);
        shown.ch.runPendingTasks();
        check(shown.ch.outboundMessages().size() == 2, "places: held packets are sent once logged in");
        c.ch.close();
        shown.ch.close();
    }
}
