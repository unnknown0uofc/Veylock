// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class WaitingPlace implements Listener {
    private static final double CLOSE = 9;

    private final VeylockPaper plugin;
    private final NamespacedKey key;
    private final Map<UUID, Location> homes = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> moving = new ConcurrentHashMap<>();
    private final Map<UUID, Location> corrections = new ConcurrentHashMap<>();

    WaitingPlace(VeylockPaper plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "home");
    }

    private boolean on() {
        return plugin.settings().lockHideLocation;
    }

    Location spawnFor(UUID uuid, Location original) {
        if (!on() || original == null || original.getWorld() == null) return null;
        Location spawn = spawn(original.getWorld());
        if (spawn.distanceSquared(original) < CLOSE) return null;
        homes.put(uuid, original.clone());
        return spawn;
    }

    void joinedLocked(Player p) {
        if (!on()) {
            plugin.lock().settle(p, true);
            return;
        }
        PersistentDataContainer data = p.getPersistentDataContainer();
        Location saved = read(data.get(key, PersistentDataType.STRING));
        Location home = saved != null ? saved : homes.get(p.getUniqueId());
        if (home == null) home = p.getLocation();
        remember(p, home);
        Location place = home;
        dismount(p, place);
        plugin.tasks().playerLater(p, () -> {
            if (!plugin.lock().isLocked(p.getUniqueId())) return;
            dismount(p, place);
            plugin.lock().settle(p, false);
            Location target = target(p.getWorld());
            if (!near(p.getLocation(), target)) move(p, target);
        }, 1);
    }

    private void dismount(Player p, Location home) {
        Entity root = p.getVehicle();
        if (root == null) return;
        while (root.getVehicle() != null) root = root.getVehicle();
        p.leaveVehicle();
        if (!near(root.getLocation(), home)) plugin.tasks().send(root, home);
        UUID id = p.getUniqueId();
        moving.merge(id, 1, Integer::sum);
        plugin.tasks().back(p, spawn(p.getWorld())).whenComplete((ok, err) -> arrived(id));
    }

    private void arrived(UUID id) {
        moving.computeIfPresent(id, (k, n) -> n <= 1 ? null : n - 1);
    }

    private static Location spawn(World world) {
        return world.getSpawnLocation().add(0.5, 0, 0.5);
    }

    private Location target(World world) {
        Location place = configured();
        return place != null ? place : spawn(world);
    }

    private boolean waits(UUID id) {
        return homes.containsKey(id) && (plugin.lock().isLocked(id) || plugin.standalone() != null && plugin.standalone().waiting(id, null));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!on() || !waits(p.getUniqueId())) return;
        Location bed = e.getRespawnLocation();
        remember(p, bed.clone());
        e.setRespawnLocation(target(bed.getWorld()));
    }

    private static boolean near(Location a, Location b) {
        return a.getWorld() == b.getWorld() && a.distanceSquared(b) < CLOSE;
    }

    private void remember(Player p, Location home) {
        homes.put(p.getUniqueId(), home);
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, write(home));
    }

    void release(Player p) {
        Location home = homes.remove(p.getUniqueId());
        PersistentDataContainer data = p.getPersistentDataContainer();
        String saved = data.get(key, PersistentDataType.STRING);
        if (saved != null) data.remove(key);
        if (home == null) home = read(saved);
        if (home == null || home.getWorld() == null || near(p.getLocation(), home) && p.getLocation().distanceSquared(home) < 0.05) return;
        move(p, home);
    }

    private void move(Player p, Location to) {
        UUID id = p.getUniqueId();
        moving.merge(id, 1, Integer::sum);
        p.teleportAsync(to).whenComplete((ok, err) -> arrived(id));
    }

    void correcting(UUID id, Location to) {
        if (homes.containsKey(id)) corrections.put(id, to);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Location corrected = corrections.remove(id);
        if (corrected != null && e.getTo() != null && corrected.getWorld() == e.getTo().getWorld() && corrected.distanceSquared(e.getTo()) < 0.001) return;
        if (moving.containsKey(id) || !waits(id)) return;
        PlayerTeleportEvent.TeleportCause cause = e.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.UNKNOWN && e.getTo() != null && e.getTo().getWorld() != null) {
            Location place = target(e.getTo().getWorld());
            if (!near(e.getTo(), place)) e.setTo(place);
            return;
        }
        if (!plugin.lock().isLocked(id) || cause != PlayerTeleportEvent.TeleportCause.PLUGIN && cause != PlayerTeleportEvent.TeleportCause.COMMAND
                && cause != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) return;
        Location to = e.getTo();
        if (to == null || to.getWorld() == null) return;
        remember(e.getPlayer(), to.clone());
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        homes.remove(e.getPlayer().getUniqueId());
        moving.remove(e.getPlayer().getUniqueId());
        corrections.remove(e.getPlayer().getUniqueId());
    }

    private Location configured() {
        String text = plugin.settings().lockLocation;
        if (text.isEmpty()) return null;
        String[] p = text.split(",");
        World w = Bukkit.getWorld(p[0].trim());
        if (w == null || p.length != 4 && p.length != 6) return null;
        try {
            Location l = new Location(w, Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim()), Double.parseDouble(p[3].trim()));
            if (p.length == 6) {
                l.setYaw(Float.parseFloat(p[4].trim()));
                l.setPitch(Float.parseFloat(p[5].trim()));
            }
            return l;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    void checkConfig() {
        if (on() && !plugin.settings().lockLocation.isEmpty() && configured() == null) {
            plugin.getLogger().warning("lock.location '" + plugin.settings().lockLocation + "' is not a loaded world and coordinates (world, x, y, z): the world spawn is used.");
        }
    }

    static String write(Location l) {
        return l.getWorld().getUID() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch();
    }

    static Location read(String text) {
        if (text == null) return null;
        String[] p = text.split(";");
        if (p.length != 6) return null;
        try {
            World w = Bukkit.getWorld(UUID.fromString(p[0]));
            return w == null ? null : new Location(w, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                    Float.parseFloat(p[4]), Float.parseFloat(p[5]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
