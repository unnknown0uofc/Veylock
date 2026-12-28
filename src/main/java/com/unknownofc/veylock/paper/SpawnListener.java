// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

@SuppressWarnings("deprecation")
final class SpawnListener implements Listener {
    private final VeylockPaper plugin;

    SpawnListener(VeylockPaper plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(PlayerSpawnLocationEvent e) {
        if (!plugin.standalone().waiting(e.getPlayer().getUniqueId(), null)) return;
        Location l = plugin.place().spawnFor(e.getPlayer().getUniqueId(), e.getSpawnLocation());
        if (l != null) e.setSpawnLocation(l);
    }
}
