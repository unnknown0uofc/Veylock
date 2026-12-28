// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.UUID;

final class AsyncSpawnListener implements Listener {
    private final VeylockPaper plugin;

    AsyncSpawnListener(VeylockPaper plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(AsyncPlayerSpawnLocationEvent e) {
        UUID id = e.getConnection().getProfile().getId();
        if (id == null || !plugin.standalone().waiting(id, e.getConnection().getAddress())) return;
        Location l = plugin.place().spawnFor(id, e.getSpawnLocation());
        if (l != null) e.setSpawnLocation(l);
    }
}
