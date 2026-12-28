// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.bukkit.PacketGuard;
import com.unknownofc.veylock.common.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class LockManager {
    interface Visuals {
        String look(Player p);

        String title(Player p);

        String subtitle(Player p);

        String bossbar(Player p);

        String actionbar(Player p);

        float progress(Player p);
    }

    private static final class State {
        final long since = System.currentTimeMillis();
        boolean visualsShown;
        String look = "";
        boolean blindApplied;
        BossBar bar;
        boolean hidden;
        volatile Component joinMessage;
    }

    private static final int BLIND_TICKS = 60;

    private final VeylockPaper plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final PacketGuard guard;
    private volatile Visuals visuals;

    LockManager(VeylockPaper plugin, PacketGuard guard) {
        this.plugin = plugin;
        this.guard = guard;
    }

    void visuals(Visuals v) {
        this.visuals = v;
    }

    boolean isLocked(UUID uuid) {
        return states.containsKey(uuid);
    }

    boolean anyLocked() {
        return !states.isEmpty();
    }

    void lock(Player p, boolean visualsNow) {
        State st = states.computeIfAbsent(p.getUniqueId(), k -> new State());
        if (!guard.close(p) && p.isOp()) {
            p.kick(Text.parse(plugin.messageFor(p, "kick-internal")));
            return;
        }
        if (visualsNow) showVisuals(p, st);
        if (plugin.settings().lockHideFromOthers && !st.hidden) {
            st.hidden = true;
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p) plugin.tasks().player(other, () -> other.hidePlayer(plugin, p));
            }
        }
    }

    void refresh(Player p) {
        State st = states.get(p.getUniqueId());
        Visuals v = visuals;
        if (st == null || v == null || st.visualsShown && st.look.equals(v.look(p))) return;
        st.visualsShown = false;
        if (st.bar != null) p.hideBossBar(st.bar);
        st.bar = null;
        showVisuals(p, st);
    }

    void settle(Player p, boolean showPlace) {
        guard.settle(p, showPlace);
    }

    void welcome(Player p) {
        if (!isLocked(p.getUniqueId())) guard.open(p);
    }

    boolean holdJoinMessage(Player p, Component message) {
        State st = states.get(p.getUniqueId());
        if (st == null) return false;
        st.joinMessage = message;
        return true;
    }

    void leave(Player p) {
        State st = states.remove(p.getUniqueId());
        if (st != null) clear(p, st);
    }

    Component unlock(Player p) {
        State st = states.remove(p.getUniqueId());
        if (st == null) return null;
        if (guard.open(p)) p.updateInventory();
        clear(p, st);
        return st.joinMessage;
    }

    private void clear(Player p, State st) {
        if (st.blindApplied) p.removePotionEffect(PotionEffectType.BLINDNESS);
        if (st.bar != null) p.hideBossBar(st.bar);
        if (st.visualsShown) p.clearTitle();
        if (st.hidden) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p) plugin.tasks().player(other, () -> other.showPlayer(plugin, p));
            }
        }
    }

    void onJoin(Player joined) {
        for (int ticks : PacketGuard.WAKE_TICKS) plugin.tasks().playerLater(joined, () -> guard.wake(joined), ticks);
        if (!plugin.settings().lockHideFromOthers) return;
        for (UUID id : states.keySet()) {
            Player waiting = Bukkit.getPlayer(id);
            if (waiting != null && waiting != joined) joined.hidePlayer(plugin, waiting);
        }
    }

    private void showVisuals(Player p, State st) {
        Visuals v = visuals;
        if (v == null || st.visualsShown) return;
        st.visualsShown = true;
        st.look = v.look(p);
        var s = plugin.settings();
        if (s.lockTitle) {
            p.showTitle(Title.title(Text.parse(v.title(p)), Text.parse(v.subtitle(p)),
                    Title.Times.times(Duration.ZERO, Duration.ofSeconds(s.loginTimeoutSeconds + 5L), Duration.ofMillis(300))));
        }
        if (s.lockBossbar) {
            st.bar = BossBar.bossBar(Text.parse(v.bossbar(p)), clamp(v.progress(p)), BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
            p.showBossBar(st.bar);
        }
        refreshBlindness(p, st);
    }

    private void refreshBlindness(Player p, State st) {
        if (!plugin.settings().lockBlindness) return;
        if (!st.blindApplied && p.hasPotionEffect(PotionEffectType.BLINDNESS)) return;
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, BLIND_TICKS, 0, false, false, false));
        st.blindApplied = true;
    }

    void tick() {
        if (states.isEmpty()) return;
        for (UUID id : states.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.tasks().player(p, () -> tick(p));
        }
    }

    private void tick(Player p) {
        State st = states.get(p.getUniqueId());
        if (st == null) return;
        if (!st.visualsShown) {
            if (System.currentTimeMillis() - st.since >= 1500) showVisuals(p, st);
            return;
        }
        refreshBlindness(p, st);
        Visuals v = visuals;
        if (v == null) return;
        if (st.bar != null) {
            st.bar.name(Text.parse(v.bossbar(p)));
            st.bar.progress(clamp(v.progress(p)));
        }
        if (plugin.settings().lockActionbar) p.sendActionBar(Text.parse(v.actionbar(p)));
    }

    void shutdown() {
        if (!Tasks.regionized()) {
            for (UUID id : states.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.kick(Text.parse(plugin.messageFor(p, "kick-restarting")));
            }
        }
        states.clear();
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }
}
