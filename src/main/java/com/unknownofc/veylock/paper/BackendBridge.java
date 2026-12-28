// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.common.BridgeProtocol;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.crypto.Hmac;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class BackendBridge implements PluginMessageListener, Listener, VeylockApi {
    private final VeylockPaper plugin;
    private final LockManager lock;
    private final Map<UUID, BridgeProtocol.State> states = new ConcurrentHashMap<>();
    private final Map<UUID, Long> waitingSince = new ConcurrentHashMap<>();
    private volatile BridgeProtocol protocol;

    BackendBridge(VeylockPaper plugin, LockManager lock) {
        this.plugin = plugin;
        this.lock = lock;
        reloadSecret();
    }

    void reloadSecret() {
        String secret = plugin.settings().proxySecret;
        if (secret == null || secret.length() < 16) {
            protocol = null;
            plugin.getLogger().severe("backend.proxy-secret is empty or too short! Copy plugins/veylock/proxy-secret.txt from the Velocity proxy "
                    + "into this server's config.yml. Until then no player can log in here.");
        } else {
            protocol = new BridgeProtocol(new Hmac(secret));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        onJoin(e.getPlayer());
    }

    void onJoin(Player p) {
        lock.onJoin(p);
        BridgeProtocol.State known = states.get(p.getUniqueId());
        if (known != null && known.authenticated()) {
            lock.welcome(p);
            return;
        }
        lock.lock(p, false);
        lock.settle(p, true);
        waitingSince.put(p.getUniqueId(), System.currentTimeMillis());
        request(p);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuitEarly(PlayerQuitEvent e) {
        lock.leave(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        states.remove(id);
        waitingSince.remove(id);
    }

    private void request(Player p) {
        try {
            p.sendPluginMessage(plugin, BridgeProtocol.CHANNEL, BridgeProtocol.encodeRequest(p.getUniqueId()));
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!BridgeProtocol.CHANNEL.equals(channel)) return;
        BridgeProtocol bp = protocol;
        if (bp == null) return;
        BridgeProtocol.State st = bp.decodeState(message);
        if (st == null) {
            plugin.getLogger().warning("Rejected an invalid Veylock message for " + player.getName()
                    + " (forged, replayed, or proxy-secret does not match the proxy).");
            return;
        }
        if (!st.uuid().equals(player.getUniqueId())) return;
        BridgeProtocol.State previous = states.put(st.uuid(), st);
        waitingSince.remove(st.uuid());
        if (previous == null) {
            request(player);
        }
        if (st.authenticated()) {
            if (lock.isLocked(player.getUniqueId())) plugin.unlockAndAnnounce(player);
            else lock.welcome(player);
            if (previous == null || !previous.authenticated()) plugin.loggedIn(player, st.type(), st.method(), st.fresh() || previous != null);
        } else if (previous == null || previous.authenticated()) {
            plugin.lockWaiting(player);
            player.updateCommands();
        } else {
            lock.refresh(player);
        }
    }

    boolean waiting(UUID id) {
        BridgeProtocol.State s = states.get(id);
        return s != null && !s.authenticated();
    }

    private String stage(Player p) {
        BridgeProtocol.State s = states.get(p.getUniqueId());
        String stage = s == null ? "login" : s.stage();
        return stage.equals("register") || stage.equals("2fa") || stage.equals("2fa-setup") ? stage : "login";
    }

    void tick() {
        if (protocol != null) protocol.cleanup();
        long now = System.currentTimeMillis();
        long timeout = plugin.settings().stateTimeoutSeconds * 1000L;
        for (Map.Entry<UUID, Long> e : waitingSince.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) {
                waitingSince.remove(e.getKey());
                continue;
            }
            if (now - e.getValue() > timeout) {
                waitingSince.remove(e.getKey());
                plugin.getLogger().warning(p.getName() + " was disconnected: no login state from the Veylock proxy (is Veylock installed on Velocity with the same proxy-secret?)");
                plugin.tasks().player(p, () -> p.kick(Text.parse(plugin.messageFor(p, "kick-proxy-timeout"))));
            } else {
                plugin.tasks().player(p, () -> request(p));
            }
        }
    }

    LockManager.Visuals visuals() {
        return new LockManager.Visuals() {
            @Override
            public String look(Player p) {
                return states.containsKey(p.getUniqueId()) ? stage(p) : "waiting";
            }

            @Override
            public String title(Player p) {
                return plugin.messageFor(p, "title-" + stage(p));
            }

            @Override
            public String subtitle(Player p) {
                return plugin.messageFor(p, states.containsKey(p.getUniqueId()) ? "subtitle-" + stage(p) : "lock-waiting");
            }

            @Override
            public String bossbar(Player p) {
                return subtitle(p);
            }

            @Override
            public String actionbar(Player p) {
                return subtitle(p);
            }

            @Override
            public float progress(Player p) {
                return 1f;
            }
        };
    }

    @Override
    public boolean isAuthenticated(UUID player) {
        BridgeProtocol.State s = states.get(player);
        return s != null && s.authenticated();
    }

    @Override
    public Optional<AccountType> getAccountType(UUID player) {
        BridgeProtocol.State s = states.get(player);
        return s == null ? Optional.empty() : Optional.ofNullable(s.type());
    }

    @Override
    public Optional<LoginMethod> getLoginMethod(UUID player) {
        BridgeProtocol.State s = states.get(player);
        return s == null || !s.authenticated() ? Optional.empty() : Optional.ofNullable(s.method());
    }

    @Override
    public boolean isAuthority() {
        return false;
    }
}
