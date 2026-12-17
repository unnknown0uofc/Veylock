// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import io.netty.channel.Channel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class LoginInternals {
    static final String HELLO = "net.minecraft.network.protocol.login.ServerboundHelloPacket";
    static final String CONNECTION = "net.minecraft.network.Connection";
    static final String LOGIN_LISTENER = "net.minecraft.server.network.ServerLoginPacketListenerImpl";

    static final String[] KEY_REQUESTS = {
            "net.minecraft.network.protocol.login.ClientboundHelloPacket",
            "net.minecraft.network.protocol.login.ClientboundKeyPacket"
    };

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
    }

    static LoginInternals resolve(Object server, ClassLoader loader) throws ReflectiveOperationException {
        Method uses = server.getClass().getMethod("usesAuthentication");
        if (uses.getReturnType() != boolean.class) throw new NoSuchMethodException("usesAuthentication() does not return boolean");
        Method set = null;
        Field field = null;
        try {
            set = server.getClass().getMethod("setUsesAuthentication", boolean.class);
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

        Class<?> hello = Class.forName(HELLO, false, loader);
        Method name = hello.getMethod("name");
        Method profileId = hello.getMethod("profileId");
        if (name.getReturnType() != String.class) throw new NoSuchMethodException(HELLO + ".name() does not return String");
        if (profileId.getReturnType() != UUID.class) throw new NoSuchMethodException(HELLO + ".profileId() does not return UUID");

        Class<?> connection = Class.forName(CONNECTION, false, loader);
        Method listener = connection.getMethod("getPacketListener");
        Method remote = connection.getMethod("getRemoteAddress");

        Class<?> login = Class.forName(LOGIN_LISTENER, false, loader);
        Field state = null;
        for (Class<?> c = login; c != null && state == null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("state");
                if (f.trySetAccessible()) state = f;
            } catch (NoSuchFieldException ignored) {
            }
        }

        Map<Class<?>, BooleanReader> keys = new LinkedHashMap<>();
        for (String n : KEY_REQUESTS) {
            Class<?> c;
            try {
                c = Class.forName(n, false, loader);
            } catch (ClassNotFoundException e) {
                continue;
            }
            BooleanReader r = authFlagReader(c);
            if (r != null) keys.put(c, r);
        }
        if (keys.isEmpty()) {
            throw new ClassNotFoundException("no encryption request packet with an 'authentication requested' flag (looked for "
                    + String.join(", ", KEY_REQUESTS) + ")");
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

    boolean usesAuthentication() throws ReflectiveOperationException {
        return (boolean) usesAuthentication.invoke(server);
    }

    void setUsesAuthentication(boolean value) throws ReflectiveOperationException {
        if (setUsesAuthentication != null) setUsesAuthentication.invoke(server, value);
        else onlineModeField.setBoolean(server, value);
    }

    boolean isHello(Object msg) {
        return helloClass.isInstance(msg);
    }

    String helloName(Object hello) throws ReflectiveOperationException {
        return (String) helloName.invoke(hello);
    }

    UUID helloProfileId(Object hello) throws ReflectiveOperationException {
        return (UUID) helloProfileId.invoke(hello);
    }

    int keyRequestKind(Object msg) {
        if (msg == null) return -1;
        BooleanReader r = keyRequests.get(msg.getClass());
        if (r == null) return -1;
        try {
            return r.read(msg) ? 1 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    Object loginListener(Object connection) {
        if (!connectionClass.isInstance(connection)) return null;
        try {
            Object l = getPacketListener.invoke(connection);
            return loginListenerClass.isInstance(l) ? l : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    String loginState(Object listener) {
        if (loginState == null || listener == null) return null;
        try {
            Object s = loginState.get(listener);
            return s instanceof Enum<?> e ? e.name() : String.valueOf(s);
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    InetAddress remoteIp(Object connection, Channel channel) {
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

    String describe() {
        StringBuilder sb = new StringBuilder();
        for (Class<?> c : keyRequests.keySet()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(c.getSimpleName());
        }
        return sb.toString();
    }
}
