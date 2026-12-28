// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.bukkit.JoinCheck;
import com.unknownofc.veylock.bukkit.PremiumGate;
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
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class Joins implements Listener {
    private static final long PATIENCE_MS = 60_000;

    private record Key(UUID uuid, InetAddress ip) {
    }

    private record Pending(ProfileResolution res, long since) {
    }

    private final VeylockLegacy plugin;
    private final JoinCheck check;
    private final Identity identity;
    private final Map<Key, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Player, AuthSession> joined = new IdentityHashMap<>();

    Joins(VeylockLegacy plugin) {
        this.plugin = plugin;
        this.check = new JoinCheck(plugin.runtime().auth(), plugin.floodgate(), plugin::settings, plugin.getLogger());
        this.identity = new Identity(plugin.minecraft(), plugin.getLogger());
    }

    boolean waiting(UUID id) {
        for (Map.Entry<Key, Pending> e : pending.entrySet()) {
            if (e.getKey().uuid.equals(id) && e.getValue().res.state() != AuthState.AUTHENTICATED) return true;
        }
        return false;
    }

    void cleanup() {
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> now - p.since > PATIENCE_MS);
    }

    private void deny(AsyncPlayerPreLoginEvent e, String key, Object... args) {
        e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, OldText.legacy(plugin.runtime().msgDefault(key, args)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        UUID uuid = e.getUniqueId();
        String name = e.getName();
        InetAddress ip = e.getAddress();
        PremiumGate gate = plugin.gate();
        ProfileResolution r = check.check(uuid, name, ip, Bukkit.getOnlineMode(),
                gate == null || !gate.enabled() ? null : () -> gate.check(ip, name, uuid));
        if (r.denied()) {
            deny(e, r.denyKey(), r.denyArgs());
            return;
        }
        if (!r.bedrock() && (!r.uuid().equals(uuid) || !r.name().equals(name)) && !identity.change(e, r.uuid(), r.name())) {
            deny(e, "kick-internal");
            return;
        }
        pending.put(new Key(r.uuid(), ip), new Pending(r, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        AuthService auth = plugin.runtime().auth();
        plugin.lock().onJoin(p);
        InetSocketAddress client = p.getAddress();
        Pending found = client == null || client.getAddress() == null ? null : pending.remove(new Key(p.getUniqueId(), client.getAddress()));
        if (found == null || !found.res.name().equals(p.getName())) {
            plugin.getLogger().warning("No Veylock identity for " + p.getName() + " (another plugin changed the profile?). Kicking for safety.");
            plugin.lock().lock(p, false);
            p.kickPlayer(OldText.legacy(plugin.runtime().msgDefault("kick-internal")));
            return;
        }
        AuthSession s = auth.attach(auth.newSession(found.res, client.getAddress()));
        joined.put(p, s);
        if (s.isAuthenticated()) plugin.homes().release(p);
        else plugin.lockWaiting(p);
        plugin.runtime().joined(s);
        plugin.lock().welcome(p);
        if (s.isAuthenticated()) {
            AccountType type = s.bedrock ? AccountType.BEDROCK : s.type();
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.loggedIn(p, type, s.method(), true), 1L);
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
