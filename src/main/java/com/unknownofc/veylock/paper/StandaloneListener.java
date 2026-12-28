// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.bukkit.JoinCheck;
import com.unknownofc.veylock.bukkit.PremiumGate;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class StandaloneListener implements Listener {
    static final class Pending {
        final ProfileResolution res;
        final InetAddress ip;
        final InetSocketAddress exact;
        private volatile long expires = System.currentTimeMillis() + 60_000;
        private AuthSession session;

        Pending(ProfileResolution res, InetAddress ip, InetSocketAddress exact) {
            this.res = res;
            this.ip = ip;
            this.exact = exact;
        }

        synchronized AuthSession session(AuthService auth) {
            if (session == null) session = auth.newSession(res, ip);
            expires = System.currentTimeMillis() + 3_600_000;
            return session;
        }

        synchronized boolean authenticated() {
            return session != null ? session.isAuthenticated() : res.state() == AuthState.AUTHENTICATED;
        }

        void soon() {
            expires = System.currentTimeMillis() + 60_000;
        }
    }

    private record Key(UUID uuid, Object address) {
    }

    private final VeylockPaper plugin;
    private final Map<Key, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Player, AuthSession> joined = Collections.synchronizedMap(new IdentityHashMap<>());
    private final boolean exactAddresses;
    private final JoinCheck joins;

    StandaloneListener(VeylockPaper plugin) {
        this.plugin = plugin;
        this.joins = new JoinCheck(plugin.runtime().auth(), plugin.floodgate(), plugin::settings, plugin.getLogger());
        boolean exact;
        try {
            AsyncPlayerPreLoginEvent.class.getMethod("getConnection");
            Player.class.getMethod("getConnection");
            exact = true;
        } catch (NoSuchMethodException e) {
            exact = false;
        }
        this.exactAddresses = exact;
    }

    Pending find(UUID uuid, SocketAddress exact, InetAddress ip) {
        Pending p = exact instanceof InetSocketAddress ? pending.get(new Key(uuid, exact)) : null;
        return p != null || ip == null ? p : pending.get(new Key(uuid, ip));
    }

    void forget(Pending p) {
        pending.values().remove(p);
    }

    boolean waiting(UUID uuid, SocketAddress exact) {
        if (exact != null) {
            Pending p = find(uuid, exact, null);
            if (p != null) return !p.authenticated();
        }
        for (Map.Entry<Key, Pending> e : pending.entrySet()) {
            if (e.getKey().uuid.equals(uuid) && !e.getValue().authenticated()) return true;
        }
        return false;
    }

    private Pending take(Player p) {
        InetSocketAddress client = p.getAddress();
        Pending found = find(p.getUniqueId(), exactAddresses ? Exact.of(p) : null, client == null ? null : client.getAddress());
        if (found != null) forget(found);
        return found;
    }

    private static final class Exact {
        static SocketAddress of(Player p) {
            try {
                return p.getConnection().getAddress();
            } catch (RuntimeException | LinkageError e) {
                return null;
            }
        }
    }

    void cleanup() {
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> p.expires < now);
    }

    private void deny(AsyncPlayerPreLoginEvent e, String key, Object... args) {
        e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.parse(plugin.runtime().msgDefault(key, args)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        UUID uuid = e.getUniqueId();
        String name = e.getName();
        InetAddress ip = e.getAddress();
        PremiumGate gate = plugin.gate();
        ProfileResolution r = joins.check(uuid, name, ip, Bukkit.getOnlineMode(), gate == null || !gate.enabled() ? null
                : () -> exactAddresses ? gate.check(rawAddress(e), name, uuid) : gate.check(e.getRawAddress(), name, uuid));
        if (r.denied()) {
            deny(e, r.denyKey(), r.denyArgs());
            return;
        }
        if (!r.bedrock() && (!r.uuid().equals(uuid) || !r.name().equals(name))) {
            PlayerProfile old = e.getPlayerProfile();
            PlayerProfile profile = Bukkit.createProfileExact(r.uuid(), r.name());
            profile.setProperties(old.getProperties());
            e.setPlayerProfile(profile);
        }
        InetSocketAddress exact = exactAddresses && rawAddress(e) instanceof InetSocketAddress a ? a : null;
        pending.put(new Key(r.uuid(), exact != null ? exact : ip), new Pending(r, ip, exact));
    }

    private static SocketAddress rawAddress(AsyncPlayerPreLoginEvent e) {
        try {
            return e.getConnection().getAddress();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        AuthService auth = plugin.runtime().auth();
        plugin.lock().onJoin(p);
        Pending pd = take(p);
        if (pd == null) {
            plugin.getLogger().warning("No Veylock identity for " + p.getName() + " (another plugin changed the profile?). Kicking for safety.");
            plugin.lock().lock(p, false);
            p.kick(Text.parse(plugin.runtime().msgDefault("kick-internal")));
            return;
        }
        AuthSession s = auth.attach(pd.session(auth));
        joined.put(p, s);
        s.locale(p.locale());
        if (s.isAuthenticated()) plugin.place().release(p);
        else plugin.lockWaiting(p);
        plugin.runtime().joined(s);
        plugin.lock().welcome(p);
        if (s.isAuthenticated()) {
            AccountType type = s.bedrock ? AccountType.BEDROCK : s.type();
            plugin.tasks().playerLater(p, () -> plugin.loggedIn(p, type, s.method(), true), 1);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuitEarly(PlayerQuitEvent e) {
        plugin.lock().leave(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        AuthSession own = joined.remove(e.getPlayer());
        if (own != null) plugin.runtime().auth().closeSession(own);
    }
}
