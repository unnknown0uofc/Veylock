// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.ServerboundPacketListener;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.function.Function;

public final class WaitingRoom implements ServerboundPacketListener, TickablePacketListener, ChatLogin.Room {
    private static final ResourceKey<Level> PLACE = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("veylock", "login"));
    private static final long ALIVE_MS = 10_000;
    private static final long LOST_MS = 30_000;

    private final MinecraftServer server;
    private final Connection connection;
    private final CommonListenerCookie cookie;
    private final LoginState state;
    private final ChatLogin login;
    private volatile ClientInformation information;
    private boolean left;
    private volatile long answered = System.currentTimeMillis();
    private long asked = answered;

    private WaitingRoom(MinecraftServer server, Connection connection, CommonListenerCookie cookie, ClientInformation information, LoginState state, ChatLogin login) {
        this.server = server;
        this.connection = connection;
        this.cookie = cookie;
        this.information = information;
        this.state = state;
        this.login = login;
    }

    public static void configuring(Connection connection, ServerConfigurationPacketListenerImpl listener) {
        VeylockMod.state(connection).closer = listener::disconnect;
    }

    public static boolean enter(MinecraftServer server, Connection connection, CommonListenerCookie cookie, ClientInformation information) {
        VeylockMod mod = VeylockMod.instance();
        LoginState state = VeylockMod.state(connection);
        if (mod == null || state.session == null) return false;
        ChatLogin login = ChatLogin.needed(mod, state);
        if (login == null) return false;
        new WaitingRoom(server, connection, cookie, information, state, login).open();
        return true;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void open() {
        state.closer = this::disconnect;
        login.open(this);
        ProtocolInfo<?> play = GameProtocols.SERVERBOUND_TEMPLATE.bind((Function) decorator(server.registryAccess(), cookie));
        connection.setupInboundProtocol((ProtocolInfo) play, (PacketListener) this);
        connection.send(new ClientboundLoginPacket(0, false, Set.of(PLACE), server.getMaxPlayers(), 2, 2, true, true, false, Spot.info(server, PLACE), false));
        Abilities still = new Abilities();
        still.invulnerable = true;
        still.mayfly = true;
        still.flying = true;
        still.setFlyingSpeed(0f);
        connection.send(new ClientboundPlayerAbilitiesPacket(still));
        connection.send(new ClientboundSetDefaultSpawnPositionPacket(BlockPos.ZERO, 0f));
        connection.send(Spot.position());
        connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START, 0f));
        login.begin();
    }

    private static Function<?, ?> decorator(RegistryAccess registries, CommonListenerCookie cookie) {
        for (Method m : RegistryFriendlyByteBuf.class.getMethods()) {
            if (!m.getName().equals("decorator") || m.getParameterCount() != 2) continue;
            try {
                Object type = cookie.getClass().getMethod("connectionType").invoke(cookie);
                return (Function<?, ?>) m.invoke(null, registries, type);
            } catch (ReflectiveOperationException | RuntimeException e) {
                break;
            }
        }
        return RegistryFriendlyByteBuf.decorator(registries);
    }

    private void disconnect(Component reason) {
        connection.send(new ClientboundDisconnectPacket(reason), PacketSendListener.thenRun(() -> connection.disconnect(reason)));
        connection.setReadOnly();
    }

    @Override
    public void show(Packet<?> packet) {
        VeylockMod.inOrder(connection, () -> {
            if (!left) connection.send(packet);
        });
    }

    @Override
    public void leave() {
        VeylockMod.inOrder(connection, () -> {
            if (left || !connection.isConnected()) return;
            left = true;
            connection.send(ClientboundStartConfigurationPacket.INSTANCE);
            connection.setupOutboundProtocol(ConfigurationProtocols.CLIENTBOUND);
        });
    }

    @Override
    public boolean take(Packet<?> packet) {
        if (packet instanceof ServerboundKeepAlivePacket) answered = System.currentTimeMillis();
        else if (packet instanceof ServerboundClientInformationPacket p) information = p.information();
        else if (packet instanceof ServerboundChatCommandPacket p) login.command(p.command());
        else if (packet instanceof ServerboundChatCommandSignedPacket p) login.command(p.command());
        else if (packet instanceof ServerboundChatPacket) login.refused("blocked-chat");
        else if (packet instanceof ServerboundConfigurationAcknowledgedPacket) configure();
        return true;
    }

    private void configure() {
        if (!connection.isConnected()) return;
        if (!left) {
            disconnect(VeylockMod.broken());
            return;
        }
        login.leftRoom();
        ServerConfigurationPacketListenerImpl next = new ServerConfigurationPacketListenerImpl(server, connection, cookie);
        connection.setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, next);
        ClientInformation known = information;
        if (known != null) next.handleClientInformation(new ServerboundClientInformationPacket(known));
        next.startConfiguration();
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        if (now - asked >= ALIVE_MS) {
            asked = now;
            if (now - answered > LOST_MS) {
                disconnect(Component.translatable("disconnect.timeout"));
                return;
            }
            show(new ClientboundKeepAlivePacket(now));
        }
        login.tick();
    }

    @Override
    public void onDisconnect(DisconnectionDetails details) {
        VeylockMod.left(connection);
    }

    @Override
    public ConnectionProtocol protocol() {
        return ConnectionProtocol.PLAY;
    }

    @Override
    public boolean isAcceptingMessages() {
        return connection.isConnected();
    }
}
