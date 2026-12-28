// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.CompletableFuture;

interface Tasks {
    void global(Runnable task);

    void timer(Runnable task, long delayTicks, long periodTicks);

    void player(Player player, Runnable task);

    void playerLater(Player player, Runnable task, long delayTicks);

    void send(Entity entity, Location to);

    CompletableFuture<Boolean> back(Player player, Location to);

    static Tasks create(Plugin plugin) {
        return regionized() ? new RegionTasks(plugin) : new MainThreadTasks(plugin);
    }

    static boolean regionized() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false, Tasks.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    final class MainThreadTasks implements Tasks {
        private final Plugin plugin;

        MainThreadTasks(Plugin plugin) {
            this.plugin = plugin;
        }

        @Override
        public void global(Runnable task) {
            if (Bukkit.isPrimaryThread()) task.run();
            else if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, task);
        }

        @Override
        public void timer(Runnable task, long delayTicks, long periodTicks) {
            Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
        }

        @Override
        public void player(Player player, Runnable task) {
            global(task);
        }

        @Override
        public void playerLater(Player player, Runnable task, long delayTicks) {
            if (plugin.isEnabled()) Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) task.run();
            }, delayTicks);
        }

        @Override
        public void send(Entity entity, Location to) {
            entity.teleportAsync(to);
        }

        @Override
        public CompletableFuture<Boolean> back(Player player, Location to) {
            return CompletableFuture.completedFuture(player.teleport(to));
        }
    }
}
