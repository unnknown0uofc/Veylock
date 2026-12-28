// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

final class Homes implements Listener {
    private static final double CLOSE = 9;

    private final VeylockLegacy plugin;
    private final Path file;
    private final Map<UUID, String> saved = new ConcurrentHashMap<>();
    private final AtomicBoolean queued = new AtomicBoolean();
    private final Map<UUID, Location> homes = new HashMap<>();
    private final Map<UUID, Location> corrections = new HashMap<>();
    private int moving;

    Homes(VeylockLegacy plugin, Path data) {
        this.plugin = plugin;
        this.file = data.resolve("waiting.txt");
        try {
            if (!Files.exists(file)) return;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.length() > 37 && line.charAt(36) == ' ') saved.put(UUID.fromString(line.substring(0, 36)), line.substring(37));
            }
        } catch (IOException | IllegalArgumentException e) {
            plugin.getLogger().warning("Could not read " + file + ": " + e);
        }
    }

    private boolean on() {
        return plugin.settings().lockHideLocation;
    }

    private void save() {
        if (!queued.compareAndSet(false, true)) return;
        if (plugin.isEnabled()) Bukkit.getScheduler().runTaskAsynchronously(plugin, this::write);
        else write();
    }

    synchronized void write() {
        queued.set(false);
        List<String> lines = new ArrayList<>();
        for (Map.Entry<UUID, String> e : saved.entrySet()) lines.add(e.getKey() + " " + e.getValue());
        try {
            if (lines.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.write(part, lines, StandardCharsets.UTF_8);
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save " + file + ": " + e);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(PlayerSpawnLocationEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Location home = read(saved.get(id));
        if (home == null) home = e.getSpawnLocation();
        if (home == null || home.getWorld() == null) return;
        if (!on() || !plugin.waits(id)) {
            if (saved.containsKey(id)) e.setSpawnLocation(home);
            return;
        }
        Location place = target(home.getWorld());
        homes.put(id, home.clone());
        if (!near(place, home)) e.setSpawnLocation(place);
    }

    void joinedLocked(Player p) {
        if (!on()) {
            plugin.lock().settle(p, true);
            return;
        }
        UUID id = p.getUniqueId();
        Location home = read(saved.get(id));
        if (home == null) home = homes.get(id);
        if (home == null) home = p.getLocation();
        remember(p, home);
        Location own = home;
        dismount(p, own);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || !plugin.lock().isLocked(id)) return;
            dismount(p, own);
            plugin.lock().settle(p, false);
            Location place = target(p.getWorld());
            if (!near(p.getLocation(), place)) move(p, place);
        }, 1L);
    }

    private void dismount(Player p, Location home) {
        Entity root = p.getVehicle();
        if (root == null) return;
        while (root.getVehicle() != null) root = root.getVehicle();
        p.leaveVehicle();
        if (!near(root.getLocation(), home)) root.teleport(home);
        move(p, target(p.getWorld()));
    }

    private void remember(Player p, Location home) {
        homes.put(p.getUniqueId(), home);
        saved.put(p.getUniqueId(), write(home));
        save();
    }

    void release(Player p) {
        UUID id = p.getUniqueId();
        Location home = homes.remove(id);
        String text = saved.remove(id);
        if (home == null) home = read(text);
        if (home != null && home.getWorld() != null && !same(p.getLocation(), home)) {
            move(p, home);
            if (text != null) p.saveData();
        }
        if (text != null) save();
    }

    private void move(Player p, Location to) {
        moving++;
        try {
            p.teleport(to);
        } finally {
            moving--;
        }
    }

    private Location target(World world) {
        Location place = configured();
        return place != null ? place : world.getSpawnLocation().add(0.5, 0, 0.5);
    }

    private static boolean near(Location a, Location b) {
        return a.getWorld() == b.getWorld() && a.distanceSquared(b) < CLOSE;
    }

    private static boolean same(Location a, Location b) {
        return a.getWorld() == b.getWorld() && a.distanceSquared(b) < 0.05;
    }

    void correcting(UUID id, Location to) {
        if (homes.containsKey(id)) corrections.put(id, to);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!on() || !homes.containsKey(p.getUniqueId()) || !plugin.lock().isLocked(p.getUniqueId())) return;
        Location bed = e.getRespawnLocation();
        remember(p, bed.clone());
        e.setRespawnLocation(target(bed.getWorld()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Location to = e.getTo();
        Location corrected = corrections.remove(id);
        if (to == null || to.getWorld() == null || corrected != null && corrected.getWorld() == to.getWorld() && corrected.distanceSquared(to) < 0.001) return;
        if (moving > 0 || !homes.containsKey(id) || !plugin.lock().isLocked(id)) return;
        switch (e.getCause()) {
            case UNKNOWN -> {
                Location place = target(to.getWorld());
                if (!near(to, place)) e.setTo(place);
            }
            case PLUGIN, COMMAND, ENDER_PEARL -> {
                remember(e.getPlayer(), to.clone());
                e.setCancelled(true);
            }
            default -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        homes.remove(e.getPlayer().getUniqueId());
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
            return w == null ? null : new Location(w, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]), Float.parseFloat(p[4]), Float.parseFloat(p[5]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
