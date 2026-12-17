// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.common.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class LockManager {
    interface Visuals {
        String title(Player p);

        String subtitle(Player p);

        String bossbar(Player p);

        float progress(Player p);
    }

    private static final class State {
        final long since = System.currentTimeMillis();
        boolean visualsShown;
        boolean blindApplied;
        BossBar bar;
        boolean hidden;
    }

    private static final int BLIND_TICKS = 60;

    private final VeylockPaper plugin;
    private final Set<UUID> locked = ConcurrentHashMap.newKeySet();
    private final Map<UUID, State> states = new HashMap<>();
    private Visuals visuals;

    LockManager(VeylockPaper plugin) {
        this.plugin = plugin;
    }

    void visuals(Visuals v) {
        this.visuals = v;
    }

    boolean isLocked(UUID uuid) {
        return locked.contains(uuid);
    }

    boolean anyLocked() {
        return !locked.isEmpty();
    }

    void lock(Player p, boolean visualsNow) {
        UUID id = p.getUniqueId();
        locked.add(id);
        State st = states.computeIfAbsent(id, k -> new State());
        if (visualsNow) showVisuals(p, st);
        if (plugin.settings().lockHideFromOthers && !st.hidden) {
            for (Player other : Bukkit.getOnlinePlayers()) if (other != p) other.hidePlayer(plugin, p);
            st.hidden = true;
        }
    }

    void unlock(Player p) {
        UUID id = p.getUniqueId();
        locked.remove(id);
        State st = states.remove(id);
        if (st == null) return;
        if (st.blindApplied) p.removePotionEffect(PotionEffectType.BLINDNESS);
        if (st.bar != null) p.hideBossBar(st.bar);
        if (st.visualsShown) p.clearTitle();
        if (st.hidden) for (Player other : Bukkit.getOnlinePlayers()) if (other != p) other.showPlayer(plugin, p);
    }

    void onJoin(Player joined) {
        if (!plugin.settings().lockHideFromOthers) return;
        for (UUID id : locked) {
            Player lockedPlayer = Bukkit.getPlayer(id);
            if (lockedPlayer != null && lockedPlayer != joined) joined.hidePlayer(plugin, lockedPlayer);
        }
    }

    private void showVisuals(Player p, State st) {
        if (visuals == null || st.visualsShown) return;
        st.visualsShown = true;
        var s = plugin.settings();
        if (s.lockTitle) {
            p.showTitle(Title.title(Text.parse(visuals.title(p)), Text.parse(visuals.subtitle(p)),
                    Title.Times.times(Duration.ZERO, Duration.ofSeconds(s.loginTimeoutSeconds + 5L), Duration.ofMillis(300))));
        }
        if (s.lockBossbar) {
            st.bar = BossBar.bossBar(Text.parse(visuals.bossbar(p)), clamp(visuals.progress(p)), BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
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
        long now = System.currentTimeMillis();
        for (UUID id : locked) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            State st = states.computeIfAbsent(id, k -> new State());
            if (!st.visualsShown) {
                if (now - st.since >= 1500) showVisuals(p, st);
                continue;
            }
            refreshBlindness(p, st);
            if (st.bar != null && visuals != null) {
                st.bar.name(Text.parse(visuals.bossbar(p)));
                st.bar.progress(clamp(visuals.progress(p)));
            }
        }
    }

    void unlockAll() {
        for (UUID id : Set.copyOf(locked)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) unlock(p);
        }
        locked.clear();
        states.clear();
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }
}
