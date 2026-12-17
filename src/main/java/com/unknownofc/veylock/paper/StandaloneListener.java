// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.common.FloodgateHook;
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
import java.net.SocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

final class StandaloneListener implements Listener {
    private record Pending(ProfileResolution res, InetAddress ip, long created) {
    }

    private final VeylockPaper plugin;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    StandaloneListener(VeylockPaper plugin) {
        this.plugin = plugin;
    }

    private void deny(AsyncPlayerPreLoginEvent e, String key, Object... args) {
        e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.parse(plugin.runtime().msgDefault(key, args)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> now - p.created > 60_000);
        UUID uuid = e.getUniqueId();
        String name = e.getName();
        InetAddress ip = e.getAddress();
        AuthService auth = plugin.runtime().auth();
        FloodgateHook fg = plugin.floodgate();
        ProfileResolution r;
        PremiumGate gate = plugin.gate();
        try {
            if (fg != null && fg.isBedrock(uuid)) {
                r = auth.resolveBedrock(uuid, name, fg.xuid(uuid), fg.linked(uuid), ip).get(10, TimeUnit.SECONDS);
            } else if (gate != null && gate.enabled()) {
                PremiumGate.Verdict v = gate.check(rawAddress(e), name, uuid);
                switch (v.kind()) {
                    case ONLINE:
                        r = auth.resolvePremium(v.context(), uuid, name, ip).get(10, TimeUnit.SECONDS);
                        break;
                    case OFFLINE:
                        r = auth.resolveCracked(v.context(), name, ip).get(10, TimeUnit.SECONDS);
                        break;
                    case PASSTHROUGH:
                        if (!auth.validName(name)) {
                            deny(e, "kick-invalid-name");
                            return;
                        }
                        if (!auth.allowJoin(ip)) {
                            deny(e, "kick-too-many-connections");
                            return;
                        }
                        if (auth.onlineState(name) != AuthService.OnlineState.NONE) {
                            deny(e, "kick-already-online");
                            return;
                        }
                        r = auth.resolveCracked(null, name, ip).get(10, TimeUnit.SECONDS);
                        break;
                    case DENY:
                    case MISSING:
                    default:
                        deny(e, v.messageKey(), v.args());
                        return;
                }
            } else {
                if (!auth.validName(name)) {
                    deny(e, "kick-invalid-name");
                    return;
                }
                if (!auth.allowJoin(ip)) {
                    deny(e, "kick-too-many-connections");
                    return;
                }
                if (auth.onlineState(name) != AuthService.OnlineState.NONE) {
                    deny(e, "kick-already-online");
                    return;
                }
                if (Bukkit.getOnlineMode()) {
                    r = auth.resolvePremium(null, uuid, name, ip).get(10, TimeUnit.SECONDS);
                } else {
                    r = auth.resolveCracked(null, name, ip).get(10, TimeUnit.SECONDS);
                }
            }
        } catch (TimeoutException ex) {
            deny(e, "kick-busy");
            return;
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Login check failed for " + name, ex);
            deny(e, "kick-storage");
            return;
        }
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
        pending.put(r.uuid(), new Pending(r, ip, now));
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
        plugin.lock().onJoin(p);
        Pending pd = pending.remove(p.getUniqueId());
        if (pd == null) {
            plugin.getLogger().warning("No Veylock identity for " + p.getName() + " (another plugin changed the profile?). Kicking for safety.");
            plugin.lock().lock(p, false);
            p.kick(Text.parse(plugin.runtime().msgDefault("kick-internal")));
            return;
        }
        AuthSession s = plugin.runtime().auth().openSession(pd.res, pd.ip);
        s.locale(p.locale());
        if (!s.isAuthenticated()) plugin.lock().lock(p, true);
        plugin.runtime().joined(s);
        if (s.isAuthenticated()) {
            AccountType type = s.bedrock ? AccountType.BEDROCK : s.type();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) plugin.fireLoginEvent(p, type, s.method());
            });
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuitEarly(PlayerQuitEvent e) {
        plugin.lock().unlock(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        AuthService auth = plugin.runtime().auth();
        auth.closeSession(auth.session(e.getPlayer().getUniqueId()));
    }
}
