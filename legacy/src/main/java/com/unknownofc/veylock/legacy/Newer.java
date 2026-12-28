// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class Newer {
    private Newer() {
    }

    static List<Listener> listeners(VeylockLegacy plugin, OldListener lock) {
        List<Listener> out = new ArrayList<>();
        if (Server.has("org.bukkit.event.player.PlayerSwapHandItemsEvent")) out.add(new Swap(lock));
        if (Server.has("org.bukkit.event.entity.EntityPickupItemEvent")) out.add(new Pickup(lock));
        if (Server.has("org.bukkit.event.player.PlayerCommandSendEvent")) out.add(new CommandList(plugin));
        return out;
    }

    static final class Swap implements Listener {
        private final OldListener lock;

        Swap(OldListener lock) {
            this.lock = lock;
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onSwap(PlayerSwapHandItemsEvent e) {
            lock.stop(e);
        }
    }

    static final class Pickup implements Listener {
        private final OldListener lock;

        Pickup(OldListener lock) {
            this.lock = lock;
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPickup(EntityPickupItemEvent e) {
            if (lock.locked(e.getEntity())) e.setCancelled(true);
        }
    }

    static final class CommandList implements Listener {
        private final VeylockLegacy plugin;
        private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();

        CommandList(VeylockLegacy plugin) {
            this.plugin = plugin;
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onCommandList(PlayerCommandSendEvent e) {
            if (!plugin.waits(e.getPlayer().getUniqueId())) return;
            e.getCommands().removeIf(c -> !plugin.allowedWhileLocked().contains(c));
            hidden.add(e.getPlayer().getUniqueId());
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onQuit(PlayerQuitEvent e) {
            hidden.remove(e.getPlayer().getUniqueId());
        }

        void show(Player p) {
            if (hidden.remove(p.getUniqueId())) Extras.updateCommands(p);
        }
    }
}
