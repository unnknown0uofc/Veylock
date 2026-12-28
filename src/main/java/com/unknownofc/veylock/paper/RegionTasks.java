// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.CompletableFuture;

final class RegionTasks implements Tasks {
    private final Plugin plugin;

    RegionTasks(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void global(Runnable task) {
        if (plugin.isEnabled()) Bukkit.getGlobalRegionScheduler().execute(plugin, task);
    }

    @Override
    public void timer(Runnable task, long delayTicks, long periodTicks) {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> task.run(), delayTicks, periodTicks);
    }

    @Override
    public void player(Player player, Runnable task) {
        if (Bukkit.isOwnedByCurrentRegion(player)) task.run();
        else if (plugin.isEnabled()) player.getScheduler().run(plugin, t -> task.run(), null);
    }

    @Override
    public void playerLater(Player player, Runnable task, long delayTicks) {
        if (plugin.isEnabled()) player.getScheduler().runDelayed(plugin, t -> task.run(), null, Math.max(1, delayTicks));
    }

    @Override
    public void send(Entity entity, Location to) {
        try {
            entity.teleportAsync(to, PlayerTeleportEvent.TeleportCause.PLUGIN, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        } catch (LinkageError e) {
            entity.teleportAsync(to);
        }
    }

    @Override
    public CompletableFuture<Boolean> back(Player player, Location to) {
        return player.teleportAsync(to);
    }
}
