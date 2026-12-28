// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Abilities;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class WaitingRoom implements ChatLogin.Room {
    static final ResourceLocation PLACE = new ResourceLocation("veylock", "login");
    private static final long ALIVE_MS = 10_000;
    private static final long LOST_MS = 30_000;

    private final MinecraftServer server;
    private final Connection connection;
    private final LoginState state;
    private final ChatLogin login;
    private final Runnable resume;
    private final Set<Long> unanswered = ConcurrentHashMap.newKeySet();
    private volatile boolean leaving;
    private boolean arrived;
    private int age;
    private volatile long answered = System.currentTimeMillis();
    private long asked = answered;

    private WaitingRoom(MinecraftServer server, Connection connection, LoginState state, ChatLogin login, Runnable resume) {
        this.server = server;
        this.connection = connection;
        this.state = state;
        this.login = login;
        this.resume = resume;
    }

    public static boolean enter(MinecraftServer server, Connection connection, Runnable resume) {
        VeylockMod mod = VeylockMod.instance();
        LoginState state = VeylockMod.state(connection);
        if (mod == null || state.session == null) return false;
        state.closer = reason -> Spot.close(connection, reason);
        ChatLogin login = ChatLogin.needed(mod, state);
        if (login == null) return false;
        new WaitingRoom(server, connection, state, login, resume).open();
        return true;
    }

    private void open() {
        login.open(this);
        show(Spot.world(server));
        for (Packet<?> p : Spot.basics(server, state.session)) show(p);
        show(new ClientboundCustomPayloadPacket(ClientboundCustomPayloadPacket.BRAND, new FriendlyByteBuf(Unpooled.buffer()).writeUtf(server.getServerModName())));
        Abilities still = new Abilities();
        still.invulnerable = true;
        still.mayfly = true;
        still.flying = true;
        show(new ClientboundPlayerAbilitiesPacket(still));
        show(new ClientboundSetDefaultSpawnPositionPacket(BlockPos.ZERO, 0f));
        show(Spot.position());
        login.begin();
    }

    public static boolean tick(Connection connection) {
        if (!(VeylockMod.state(connection).waiting instanceof ChatLogin login) || !(login.room() instanceof WaitingRoom room) || room.leaving) return false;
        room.tick();
        return true;
    }

    private void tick() {
        if (age++ % 20 == 2) VeylockMod.wake(connection);
        long now = System.currentTimeMillis();
        if (now - asked >= ALIVE_MS) {
            asked = now;
            if (now - answered > LOST_MS) {
                state.close(Native.text("<lang:disconnect.timeout>"));
                return;
            }
            unanswered.add(now);
            show(new ClientboundKeepAlivePacket(now));
        }
        login.tick();
    }

    @Override
    public void show(Packet<?> packet) {
        connection.send(packet);
    }

    @Override
    public void leave() {
        leaving = true;
        state.again = true;
        resume.run();
    }

    @Override
    public boolean take(Packet<?> packet) {
        if (packet instanceof ServerboundKeepAlivePacket p && unanswered.remove(p.getId())) {
            answered = System.currentTimeMillis();
            return true;
        }
        if (leaving) {
            if (!state.ready) return true;
            if (!arrived) {
                arrived = Native.language(packet) != null;
                return Spot.fromBefore(packet);
            }
            if (unanswered.isEmpty()) login.leftRoom();
            return false;
        }
        String typed = Spot.typed(packet);
        if (typed == null) return true;
        if (typed.isEmpty()) login.refused("blocked-chat");
        else login.command(typed);
        return true;
    }

    public static boolean closes(Connection connection, Component reason) {
        LoginState state = VeylockMod.state(connection);
        if (!state.again) return false;
        state.close(reason);
        return true;
    }

    public static boolean mutes(Connection connection, Packet<?> packet) {
        LoginState state = VeylockMod.state(connection);
        if (!state.again) return false;
        if (packet instanceof ClientboundLoginPacket) state.ready = true;
        return packet instanceof ClientboundGameProfilePacket || packet instanceof ClientboundLoginCompressionPacket;
    }

    public static void sent(Connection connection, Packet<?> packet) {
        LoginState state = VeylockMod.state(connection);
        if (!state.again || !(packet instanceof ClientboundLoginPacket world)) return;
        state.again = false;
        connection.send(Spot.respawn(world));
    }
}
