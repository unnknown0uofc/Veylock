// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.bukkit.LoginAccess;
import io.netty.channel.Channel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

final class LoginInternals implements LoginAccess {
    record Names(String hello, String helloName, String helloProfileId, String connection, String packetListener, String remoteAddress,
                 String loginListener, String loginState, String usesAuthentication, String setUsesAuthentication, List<String> keyRequests) {
    }

    static final Names MOJANG = new Names("net.minecraft.network.protocol.login.ServerboundHelloPacket", "name", "profileId",
            "net.minecraft.network.Connection", "getPacketListener", "getRemoteAddress",
            "net.minecraft.server.network.ServerLoginPacketListenerImpl", "state", "usesAuthentication", "setUsesAuthentication",
            List.of("net.minecraft.network.protocol.login.ClientboundHelloPacket", "net.minecraft.network.protocol.login.ClientboundKeyPacket"));

    static final Map<String, Names> SPIGOT = Map.of(
            "1.19.2", spigot("b", "d", "T"),
            "1.20.1", spigot("a", "c", "U"));

    private static Names spigot(String helloName, String helloProfileId, String usesAuthentication) {
        return new Names("net.minecraft.network.protocol.login.PacketLoginInStart", helloName, helloProfileId,
                "net.minecraft.network.NetworkManager", "j", "c", "net.minecraft.server.network.LoginListener", "h", usesAuthentication, "d",
                List.of("net.minecraft.network.protocol.login.PacketLoginOutEncryptionBegin"));
    }

    @FunctionalInterface
    interface BooleanReader {
        boolean read(Object o) throws Exception;
    }

    private final Object server;
    private final Method usesAuthentication;
    private final Method setUsesAuthentication;
    private final Field onlineModeField;
    private final Class<?> helloClass;
    private final Method helloName;
    private final Method helloProfileId;
    private final Class<?> connectionClass;
    private final Method getPacketListener;
    private final Method getRemoteAddress;
    private final Class<?> loginListenerClass;
    private final Field loginState;
    private final Map<Class<?>, BooleanReader> keyRequests;
    private final Field virtualHost;

    private LoginInternals(Object server, Method usesAuthentication, Method setUsesAuthentication, Field onlineModeField, Class<?> helloClass,
                           Method helloName, Method helloProfileId, Class<?> connectionClass, Method getPacketListener,
                           Method getRemoteAddress, Class<?> loginListenerClass, Field loginState,
                           Map<Class<?>, BooleanReader> keyRequests) {
        this.server = server;
        this.usesAuthentication = usesAuthentication;
        this.setUsesAuthentication = setUsesAuthentication;
        this.onlineModeField = onlineModeField;
        this.helloClass = helloClass;
        this.helloName = helloName;
        this.helloProfileId = helloProfileId;
        this.connectionClass = connectionClass;
        this.getPacketListener = getPacketListener;
        this.getRemoteAddress = getRemoteAddress;
        this.loginListenerClass = loginListenerClass;
        this.loginState = loginState;
        this.keyRequests = keyRequests;
        Field host = null;
        try {
            host = connectionClass.getField("virtualHost");
        } catch (NoSuchFieldException ignored) {
        }
        this.virtualHost = host;
    }

    private static final Set<String> OLD_REQUESTS = Set.of("1.19.2", "1.20.1");

    private static Names names(String version, ClassLoader loader) {
        Names spigot = version == null ? null : SPIGOT.get(version);
        if (spigot == null) return MOJANG;
        try {
            Class.forName(spigot.connection, false, loader);
            return spigot;
        } catch (ClassNotFoundException e) {
            return MOJANG;
        }
    }

    static LoginInternals resolve(Object server, ClassLoader loader, String version) throws ReflectiveOperationException {
        Names n = names(version, loader);
        Method uses = server.getClass().getMethod(n.usesAuthentication);
        if (uses.getReturnType() != boolean.class) throw new NoSuchMethodException(n.usesAuthentication + "() does not return boolean");
        Method set = null;
        Field field = null;
        try {
            set = server.getClass().getMethod(n.setUsesAuthentication, boolean.class);
        } catch (NoSuchMethodException e) {
            for (Class<?> c = server.getClass(); c != null && field == null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("onlineMode");
                    if (f.getType() == boolean.class && !Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers())
                            && f.trySetAccessible()) field = f;
                } catch (NoSuchFieldException ignored) {
                }
            }
            if (field == null) throw e;
        }

        Class<?> hello = Class.forName(n.hello, false, loader);
        Method name = hello.getMethod(n.helloName);
        Method profileId = hello.getMethod(n.helloProfileId);
        if (name.getReturnType() != String.class) throw new NoSuchMethodException(n.hello + "." + n.helloName + "() does not return String");
        if (profileId.getReturnType() != UUID.class && profileId.getReturnType() != Optional.class) {
            throw new NoSuchMethodException(n.hello + "." + n.helloProfileId + "() does not return UUID");
        }

        Class<?> connection = Class.forName(n.connection, false, loader);
        Method listener = connection.getMethod(n.packetListener);
        Method remote = connection.getMethod(n.remoteAddress);
        if (!SocketAddress.class.isAssignableFrom(remote.getReturnType())) throw new NoSuchMethodException(n.connection + "." + n.remoteAddress);

        Class<?> login = Class.forName(n.loginListener, false, loader);
        Field state = null;
        for (Class<?> c = login; c != null && state == null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(n.loginState);
                if (f.trySetAccessible()) state = f;
            } catch (NoSuchFieldException ignored) {
            }
        }

        Map<Class<?>, BooleanReader> keys = new LinkedHashMap<>();
        for (String request : n.keyRequests) {
            Class<?> c;
            try {
                c = Class.forName(request, false, loader);
            } catch (ClassNotFoundException e) {
                continue;
            }
            BooleanReader r = authFlagReader(c);
            if (r == null && OLD_REQUESTS.contains(String.valueOf(version))) r = o -> true;
            if (r != null) keys.put(c, r);
        }
        if (keys.isEmpty()) {
            throw new ClassNotFoundException("no encryption request packet with an 'authentication requested' flag (looked for "
                    + String.join(", ", n.keyRequests) + ")");
        }
        LoginInternals li = new LoginInternals(server, uses, set, field, hello, name, profileId, connection, listener, remote, login, state, keys);

        boolean before = li.usesAuthentication();
        if (!before) {
            li.setUsesAuthentication(true);
            boolean on = li.usesAuthentication();
            li.setUsesAuthentication(false);
            if (!on || li.usesAuthentication()) throw new IllegalStateException("the authentication switch does not work on this server");
        }
        return li;
    }

    static BooleanReader authFlagReader(Class<?> c) {
        if (c.isRecord()) {
            RecordComponent pick = null;
            RecordComponent onlyBoolean = null;
            int booleans = 0;
            for (RecordComponent rc : c.getRecordComponents()) {
                if (rc.getType() != boolean.class) continue;
                booleans++;
                onlyBoolean = rc;
                if (rc.getName().toLowerCase(Locale.ROOT).contains("auth")) pick = rc;
            }
            if (pick == null && booleans == 1) pick = onlyBoolean;
            if (pick == null) return null;
            Method accessor = pick.getAccessor();
            if (!accessor.trySetAccessible()) return null;
            return o -> (boolean) accessor.invoke(o);
        }
        for (Method m : c.getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType() == boolean.class && !Modifier.isStatic(m.getModifiers())
                    && m.getName().toLowerCase(Locale.ROOT).contains("auth")) {
                return o -> (boolean) m.invoke(o);
            }
        }
        for (Field f : c.getDeclaredFields()) {
            if (f.getType() == boolean.class && !Modifier.isStatic(f.getModifiers())
                    && f.getName().toLowerCase(Locale.ROOT).contains("auth") && f.trySetAccessible()) {
                return f::getBoolean;
            }
        }
        return null;
    }

    @Override
    public boolean usesAuthentication() throws ReflectiveOperationException {
        return (boolean) usesAuthentication.invoke(server);
    }

    @Override
    public void setUsesAuthentication(boolean value) throws ReflectiveOperationException {
        if (setUsesAuthentication != null) setUsesAuthentication.invoke(server, value);
        else onlineModeField.setBoolean(server, value);
    }

    @Override
    public boolean isHello(Object msg) {
        return helloClass.isInstance(msg);
    }

    @Override
    public String helloName(Object hello) throws ReflectiveOperationException {
        return (String) helloName.invoke(hello);
    }

    @Override
    public UUID helloProfileId(Object hello) throws ReflectiveOperationException {
        Object id = helloProfileId.invoke(hello);
        if (id instanceof Optional<?> o) id = o.orElse(null);
        return id instanceof UUID u ? u : null;
    }

    @Override
    public int keyRequestKind(Object msg) {
        if (msg == null) return -1;
        BooleanReader r = keyRequests.get(msg.getClass());
        if (r == null) return -1;
        try {
            return r.read(msg) ? 1 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public Object loginListener(Object connection) {
        if (!connectionClass.isInstance(connection)) return null;
        try {
            Object l = getPacketListener.invoke(connection);
            return loginListenerClass.isInstance(l) ? l : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public String loginState(Object listener) {
        if (loginState == null || listener == null) return null;
        try {
            Object s = loginState.get(listener);
            return s instanceof Enum<?> e ? e.name() : String.valueOf(s);
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public InetAddress remoteIp(Object connection, Channel channel) {
        try {
            if (connectionClass.isInstance(connection) && getRemoteAddress.invoke(connection) instanceof InetSocketAddress a
                    && a.getAddress() != null) {
                return a.getAddress();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        SocketAddress raw = channel.remoteAddress();
        if (raw instanceof InetSocketAddress a && a.getAddress() != null) return a.getAddress();
        return InetAddress.getLoopbackAddress();
    }

    @Override
    public String host(Object connection) {
        if (virtualHost == null || !connectionClass.isInstance(connection)) return null;
        try {
            return virtualHost.get(connection) instanceof InetSocketAddress a ? a.getHostString() : null;
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public String describe() {
        StringBuilder sb = new StringBuilder();
        for (Class<?> c : keyRequests.keySet()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(c.getSimpleName());
        }
        return sb.toString();
    }
}
