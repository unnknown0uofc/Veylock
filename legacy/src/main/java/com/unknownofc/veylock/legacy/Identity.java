// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.bukkit.PacketGuard;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

final class Identity {
    private final Object server;
    private final Logger log;
    private Method getProfile;
    private Method setProfile;
    private Method setId;
    private Method setName;

    Identity(Object server, Logger log) {
        this.server = server;
        this.log = log;
        try {
            Class<?> profile = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            setProfile = AsyncPlayerPreLoginEvent.class.getMethod("setPlayerProfile", profile);
            getProfile = AsyncPlayerPreLoginEvent.class.getMethod("getPlayerProfile");
            setId = profile.getMethod("setId", UUID.class);
            setName = profile.getMethod("setName", String.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            setProfile = null;
        }
    }

    boolean change(AsyncPlayerPreLoginEvent e, UUID id, String name) {
        if (setProfile != null) {
            try {
                Object profile = getProfile.invoke(e);
                setId.invoke(profile, id);
                setName.invoke(profile, name);
                setProfile.invoke(e, profile);
                return true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
                log.fine("Paper's profile could not be changed: " + x);
            }
        }
        try {
            int changed = 0;
            for (Object connection : connections()) if (change(connection, e, id, name)) changed++;
            if (changed > 0) return true;
            log.warning("The connection of " + e.getName() + " was not found, so the name could not become " + name + ". Refused.");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            log.warning("The name " + e.getName() + " could not become " + name + " on this server version (" + x + "). Refused.");
        }
        return false;
    }

    private static boolean change(Object connection, AsyncPlayerPreLoginEvent e, UUID id, String name) throws ReflectiveOperationException {
        Object listener = PacketGuard.field(connection.getClass(), t -> t.getSimpleName().equals("PacketListener")).get(connection);
        if (listener == null || !listener.getClass().getSimpleName().equals("LoginListener")) return false;
        Field own = PacketGuard.field(listener.getClass(), t -> t == GameProfile.class);
        if (!(own.get(listener) instanceof GameProfile old) || !e.getUniqueId().equals(old.getId()) || !e.getName().equals(old.getName())
                || !e.getAddress().equals(address(connection))) return false;
        GameProfile now = new GameProfile(id, name);
        now.getProperties().putAll(old.getProperties());
        own.set(listener, now);
        return true;
    }

    private static InetAddress address(Object connection) throws ReflectiveOperationException {
        return PacketGuard.field(connection.getClass(), t -> t == SocketAddress.class).get(connection) instanceof InetSocketAddress a ? a.getAddress() : null;
    }

    private List<Object> connections() throws ReflectiveOperationException {
        Object network = PacketGuard.field(server.getClass(), t -> t.getSimpleName().equals("ServerConnection")).get(server);
        List<Object> out = new ArrayList<>();
        for (Class<?> c = network.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !Collection.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                if (!(f.get(network) instanceof Collection<?> all)) continue;
                synchronized (all) {
                    for (Object o : all) if (o != null && o.getClass().getSimpleName().startsWith("NetworkManager")) out.add(o);
                }
            }
        }
        return out;
    }
}
