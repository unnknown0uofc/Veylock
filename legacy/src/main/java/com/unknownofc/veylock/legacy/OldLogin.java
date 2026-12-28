// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.bukkit.LoginAccess;
import com.unknownofc.veylock.bukkit.PacketGuard;
import io.netty.channel.Channel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.KeyPair;
import java.util.UUID;

final class OldLogin implements LoginAccess {
    private interface Switch {
        void set(boolean on) throws ReflectiveOperationException;
    }

    private final Object server;
    private final Method online;
    private final Switch toggle;
    private final Class<?> hello;
    private final Field profile;
    private final Class<?> request;
    private final Class<?> connection;
    private final Field listener;
    private final Field remote;
    private final Class<?> login;
    private final Field state;
    private final Field host;

    OldLogin(Object server, Object craft, String revision, int minor) throws ReflectiveOperationException {
        ClassLoader loader = server.getClass().getClassLoader();
        this.server = server;
        online = reader(server, minor);
        hello = Server.minecraft(loader, revision, "PacketLoginInStart", "network.protocol.login");
        profile = PacketGuard.field(hello, t -> t == GameProfile.class);
        request = Server.minecraft(loader, revision, "PacketLoginOutEncryptionBegin", "network.protocol.login");
        connection = Server.minecraft(loader, revision, "NetworkManager", "network");
        listener = PacketGuard.field(connection, t -> t.getSimpleName().equals("PacketListener"));
        remote = PacketGuard.field(connection, t -> t == SocketAddress.class);
        login = Server.minecraft(loader, revision, "LoginListener", "server.network");
        state = PacketGuard.field(login, Class::isEnum);
        host = host(login);
        if (PacketGuard.field(server.getClass(), t -> t == KeyPair.class).get(server) == null) throw new IllegalStateException("the server has no encryption keys");
        toggle = toggle(server, craft, minor);
    }

    private static Field host(Class<?> login) {
        try {
            Field f = login.getDeclaredField("hostname");
            if (f.getType() != String.class) return null;
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException | RuntimeException e) {
            return null;
        }
    }

    private static Method reader(Object server, int minor) throws NoSuchMethodException {
        Method m = server.getClass().getMethod(minor < 18 ? "getOnlineMode" : "U");
        if (m.getReturnType() != boolean.class) throw new NoSuchMethodException(m.getName() + "() does not return boolean");
        return m;
    }

    private Switch toggle(Object server, Object craft, int minor) throws ReflectiveOperationException {
        try {
            Method set = server.getClass().getMethod(minor < 18 ? "setOnlineMode" : "d", boolean.class);
            Switch s = on -> set.invoke(server, on);
            if (works(s)) return s;
        } catch (NoSuchMethodException ignored) {
        }
        Field wrapper = craft.getClass().getDeclaredField("online");
        wrapper.setAccessible(true);
        Object box = wrapper.get(craft);
        Field value = PacketGuard.field(box.getClass(), t -> t == boolean.class);
        Switch s = on -> value.setBoolean(box, on);
        if (works(s)) return s;
        throw new IllegalStateException("the authentication switch does not work on this server");
    }

    private boolean works(Switch s) throws ReflectiveOperationException {
        if (usesAuthentication()) throw new IllegalStateException("the server already runs with online-mode=true");
        s.set(true);
        boolean on = usesAuthentication();
        s.set(false);
        if (usesAuthentication()) throw new IllegalStateException("the authentication switch cannot be turned off");
        return on;
    }

    @Override
    public boolean usesAuthentication() throws ReflectiveOperationException {
        return (boolean) online.invoke(server);
    }

    @Override
    public void setUsesAuthentication(boolean value) throws ReflectiveOperationException {
        toggle.set(value);
    }

    @Override
    public boolean isHello(Object msg) {
        return hello.isInstance(msg);
    }

    @Override
    public String helloName(Object packet) throws ReflectiveOperationException {
        return profile.get(packet) instanceof GameProfile p ? p.getName() : null;
    }

    @Override
    public UUID helloProfileId(Object packet) {
        return null;
    }

    @Override
    public int keyRequestKind(Object msg) {
        return request.isInstance(msg) ? 1 : -1;
    }

    @Override
    public Object loginListener(Object handler) {
        if (!connection.isInstance(handler)) return null;
        try {
            Object l = listener.get(handler);
            return login.isInstance(l) ? l : null;
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public String loginState(Object l) {
        try {
            return l != null && state.get(l) instanceof Enum<?> e ? e.name() : null;
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public InetAddress remoteIp(Object handler, Channel channel) {
        try {
            if (connection.isInstance(handler) && remote.get(handler) instanceof InetSocketAddress a && a.getAddress() != null) return a.getAddress();
        } catch (IllegalAccessException | RuntimeException ignored) {
        }
        return channel.remoteAddress() instanceof InetSocketAddress a && a.getAddress() != null ? a.getAddress() : InetAddress.getLoopbackAddress();
    }

    @Override
    public String host(Object handler) {
        Object l = host == null ? null : loginListener(handler);
        if (l == null) return null;
        try {
            return address((String) host.get(l));
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    static String address(String hostAndPort) {
        if (hostAndPort == null || hostAndPort.isEmpty()) return null;
        int colon = hostAndPort.lastIndexOf(':');
        return colon > 0 ? hostAndPort.substring(0, colon) : hostAndPort;
    }

    @Override
    public String describe() {
        return request.getSimpleName();
    }
}
