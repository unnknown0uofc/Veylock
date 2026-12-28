// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class LockListener implements Listener {
    private final VeylockPaper plugin;
    private final LockManager lock;
    private final Set<UUID> waiting = ConcurrentHashMap.newKeySet();
    private final Set<UUID> hiddenCommands = ConcurrentHashMap.newKeySet();
    private final Set<UUID> present = ConcurrentHashMap.newKeySet();

    LockListener(VeylockPaper plugin, LockManager lock) {
        this.plugin = plugin;
        this.lock = lock;
        for (Player p : Bukkit.getOnlinePlayers()) present.add(p.getUniqueId());
    }

    private boolean silent(Player p) {
        return !present.contains(p.getUniqueId()) || locked(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArrival(PlayerJoinEvent e) {
        present.add(e.getPlayer().getUniqueId());
    }

    private boolean locked(Entity e) {
        return e instanceof Player p && lock.anyLocked() && lock.isLocked(p.getUniqueId());
    }

    private boolean locked(UUID id) {
        return lock.anyLocked() && lock.isLocked(id);
    }

    private static void cancel(Cancellable c) {
        c.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!lock.anyLocked()) return;
        Player p = e.getPlayer();
        if (!lock.isLocked(p.getUniqueId())) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) return;
        Location back = from.clone();
        back.setYaw(to.getYaw());
        back.setPitch(to.getPitch());
        plugin.place().correcting(p.getUniqueId(), back);
        e.setTo(back);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoinMessage(PlayerJoinEvent e) {
        if (!plugin.settings().lockDelayJoinMessage || !locked(e.getPlayer().getUniqueId())) return;
        if (lock.holdJoinMessage(e.getPlayer(), e.joinMessage())) {
            waiting.add(e.getPlayer().getUniqueId());
            e.joinMessage(null);
        }
    }

    void announced(UUID id) {
        waiting.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandList(PlayerCommandSendEvent e) {
        if (!plugin.hidesCommands(e.getPlayer().getUniqueId())) return;
        e.getCommands().removeIf(c -> !plugin.allowedWhileLocked().contains(c));
        hiddenCommands.add(e.getPlayer().getUniqueId());
    }

    void showCommands(Player p) {
        if (hiddenCommands.remove(p.getUniqueId())) p.updateCommands();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        hiddenCommands.remove(e.getPlayer().getUniqueId());
        present.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractAt(PlayerInteractAtEntityEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(PlayerPortalEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBook(PlayerEditBookEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuitMessage(PlayerQuitEvent e) {
        if (waiting.remove(e.getPlayer().getUniqueId())) e.quitMessage(null);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onKick(PlayerKickEvent e) {
        if (e.getCause() == PlayerKickEvent.Cause.FLYING_PLAYER && locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        if (!silent(e.getPlayer())) return;
        e.setCancelled(true);
        plugin.sendLockMessage(e.getPlayer(), "blocked-chat");
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLegacyChat(AsyncPlayerChatEvent e) {
        if (silent(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!silent(e.getPlayer())) return;
        String msg = e.getMessage();
        String root = msg.startsWith("/") ? msg.substring(1) : msg;
        int space = root.indexOf(' ');
        if (space >= 0) root = root.substring(0, space);
        root = root.toLowerCase(Locale.ROOT);
        if (root.startsWith("veylock:")) root = root.substring("veylock:".length());
        if (plugin.allowedWhileLocked().contains(root)) return;
        e.setCancelled(true);
        plugin.sendLockMessage(e.getPlayer(), plugin.blockedCommandKey(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent e) {
        if (locked(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsume(PlayerItemConsumeEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent e) {
        HumanEntity who = e.getWhoClicked();
        if (locked(who)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(InventoryDragEvent e) {
        if (locked(e.getWhoClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(InventoryOpenEvent e) {
        if (locked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSign(SignChangeEvent e) {
        if (locked(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (plugin.settings().lockProtectFromDamage && locked(e.getEntity())) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (locked(e.getDamager())) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHunger(FoodLevelChangeEvent e) {
        if (locked(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        if (locked(e.getTarget())) e.setCancelled(true);
    }
}
