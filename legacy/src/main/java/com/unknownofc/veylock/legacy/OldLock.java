// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.bukkit.PacketGuard;
import com.unknownofc.veylock.core.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings("deprecation")
final class OldLock {
    interface Visuals {
        String look(Player p);

        String text(Player p, String kind);

        float progress(Player p);
    }

    private static final class State {
        final long since = System.currentTimeMillis();
        boolean shown;
        boolean repeat;
        String look = "";
        boolean blind;
        boolean hidden;
        Extras.Bar bar;
        String joinMessage;
        int ticks;
    }

    private static final int BLIND_TICKS = 60;

    private final VeylockLegacy plugin;
    private final PacketGuard guard;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private Visuals visuals;

    OldLock(VeylockLegacy plugin, PacketGuard guard) {
        this.plugin = plugin;
        this.guard = guard;
    }

    void visuals(Visuals v) {
        visuals = v;
    }

    boolean isLocked(UUID id) {
        return states.containsKey(id);
    }

    boolean anyLocked() {
        return !states.isEmpty();
    }

    void lock(Player p, boolean showNow) {
        State st = states.computeIfAbsent(p.getUniqueId(), k -> new State());
        if (!guard.close(p) && p.isOp()) {
            p.kickPlayer(OldText.legacy(plugin.messageFor(p, "kick-internal")));
            return;
        }
        if (showNow) show(p, st);
        if (plugin.settings().lockHideFromOthers && !st.hidden) {
            st.hidden = true;
            for (Player other : Bukkit.getOnlinePlayers()) if (other != p) other.hidePlayer(p);
        }
    }

    void settle(Player p, boolean showPlace) {
        guard.settle(p, showPlace);
    }

    void welcome(Player p) {
        if (!isLocked(p.getUniqueId())) guard.open(p);
    }

    void refresh(Player p) {
        State st = states.get(p.getUniqueId());
        if (st == null || st.shown && st.look.equals(visuals.look(p))) return;
        if (st.bar != null) st.bar.hide();
        st.bar = null;
        st.shown = false;
        show(p, st);
    }

    boolean holdJoinMessage(Player p, String message) {
        State st = states.get(p.getUniqueId());
        if (st == null) return false;
        st.joinMessage = message;
        return true;
    }

    void leave(Player p) {
        State st = states.remove(p.getUniqueId());
        if (st != null) clear(p, st);
    }

    String unlock(Player p) {
        State st = states.remove(p.getUniqueId());
        if (st == null) return null;
        if (guard.open(p)) p.updateInventory();
        clear(p, st);
        return st.joinMessage;
    }

    private void clear(Player p, State st) {
        if (st.blind) p.removePotionEffect(PotionEffectType.BLINDNESS);
        if (st.bar != null) st.bar.hide();
        if (st.shown) p.resetTitle();
        if (st.hidden) for (Player other : Bukkit.getOnlinePlayers()) if (other != p) other.showPlayer(p);
    }

    void onJoin(Player joined) {
        for (int ticks : PacketGuard.WAKE_TICKS) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (joined.isOnline()) guard.wake(joined);
            }, ticks);
        }
        if (!plugin.settings().lockHideFromOthers) return;
        for (UUID id : states.keySet()) {
            Player waiting = Bukkit.getPlayer(id);
            if (waiting != null && waiting != joined) joined.hidePlayer(waiting);
        }
    }

    private String text(Player p, String kind) {
        return OldText.legacy(visuals.text(p, kind));
    }

    private void show(Player p, State st) {
        if (st.shown) return;
        st.shown = true;
        st.look = visuals.look(p);
        Settings s = plugin.settings();
        if (s.lockTitle) st.repeat = !Extras.title(p, text(p, "title-"), text(p, "subtitle-"), s.loginTimeoutSeconds + 5);
        if (s.lockBossbar) st.bar = Extras.bar(p, text(p, "bossbar-"), progress(p));
        blind(p, st);
    }

    private float progress(Player p) {
        return Math.max(0f, Math.min(1f, visuals.progress(p)));
    }

    private void blind(Player p, State st) {
        if (!plugin.settings().lockBlindness || !st.blind && p.hasPotionEffect(PotionEffectType.BLINDNESS)) return;
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, BLIND_TICKS, 0, false, false), true);
        st.blind = true;
    }

    void tick() {
        for (Map.Entry<UUID, State> e : states.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            State st = e.getValue();
            if (p == null) continue;
            if (!st.shown) {
                if (System.currentTimeMillis() - st.since >= 1500) show(p, st);
                continue;
            }
            blind(p, st);
            Settings s = plugin.settings();
            if (st.bar != null) st.bar.update(text(p, "bossbar-"), progress(p));
            if (st.repeat && ++st.ticks % 3 == 0) p.sendTitle(text(p, "title-"), text(p, "subtitle-"));
            if (s.lockActionbar) Extras.actionbar(p, text(p, "actionbar-"));
        }
    }

    void shutdown() {
        for (UUID id : states.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.kickPlayer(OldText.legacy(plugin.messageFor(p, "kick-restarting")));
        }
        states.clear();
    }
}
