// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.RootCommandNode;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.config.Settings;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class ChatLogin implements Waiting {
    interface Room {
        void show(Packet<?> packet);

        void leave();

        boolean take(Packet<?> packet);
    }

    static final int TELEPORT = 1_000_000;
    private static final int MAX_TEXTS = 100;

    private final VeylockMod mod;
    private final LoginState state;
    private final AuthSession session;
    private final List<Component> later = new ArrayList<>();
    private final boolean direct;
    private volatile Room room;
    private volatile boolean passed;
    private volatile boolean ended;
    private Bar bar;
    private String look = "";
    private int ticks;
    private long lastCommand;
    private long lastRefusal;

    private ChatLogin(VeylockMod mod, LoginState state, boolean direct) {
        this.mod = mod;
        this.state = state;
        this.session = state.session;
        this.direct = direct;
        this.passed = direct;
    }

    static ChatLogin needed(VeylockMod mod, LoginState state) {
        if (state.waiting != null && state.waiting.passed()) return null;
        AuthSession s = state.session;
        boolean in = s.isAuthenticated() && !mod.runtime().needsSecondFactorSetup(s);
        ChatLogin login = new ChatLogin(mod, state, in);
        state.waiting = login;
        return in ? null : login;
    }

    void open(Room room) {
        this.room = room;
    }

    Room room() {
        return room;
    }

    void begin() {
        show(Native.commands(commands()));
        mod.runtime().joined(session);
    }

    private RootCommandNode<SharedSuggestionProvider> commands() {
        Settings s = mod.settings();
        Set<String> names = new LinkedHashSet<>(List.of("login", "register", "2fa"));
        names.addAll(s.loginAliases);
        names.addAll(s.registerAliases);
        if (s.emailEnabled) names.add("email");
        RootCommandNode<SharedSuggestionProvider> root = new RootCommandNode<>();
        for (String name : names) {
            root.addChild(LiteralArgumentBuilder.<SharedSuggestionProvider>literal(name).executes(c -> 1)
                    .then(RequiredArgumentBuilder.<SharedSuggestionProvider, String>argument("text", StringArgumentType.greedyString()).executes(c -> 1)).build());
        }
        return root;
    }

    private void show(Packet<?> packet) {
        Room r = room;
        if (r != null && packet != null && !ended) r.show(packet);
    }

    void tick() {
        if (passed || ended || ticks++ % 20 != 0) return;
        AuthRuntime runtime = mod.runtime();
        Settings s = mod.settings();
        String key = runtime.visualKey(session);
        long left = session.secondsLeft(s.loginTimeoutSeconds);
        if (!look.equals(key)) {
            look = key;
            if (s.lockTitle) {
                for (Packet<?> p : Native.title(text("title-" + key, left), text("subtitle-" + key, left), s.loginTimeoutSeconds + 5)) show(p);
            }
            if (s.lockBossbar && bar == null) {
                bar = new Bar();
                show(bar.add(text("bossbar-" + key, left), progress(left, s)));
            }
        }
        if (bar != null) for (Packet<?> p : bar.update(text("bossbar-" + key, left), progress(left, s))) show(p);
        if (s.lockActionbar) show(Native.actionbar(text("actionbar-" + key, left)));
    }

    private Component text(String key, long seconds) {
        return mod.message(session, key, "seconds", seconds);
    }

    private static float progress(long left, Settings s) {
        return Math.max(0f, Math.min(1f, left / (float) s.loginTimeoutSeconds));
    }

    void command(String line) {
        long now = System.currentTimeMillis();
        if (now - lastCommand < 200) return;
        lastCommand = now;
        mod.server.execute(() -> run(line));
    }

    private void run(String line) {
        if (passed || ended) return;
        String[] parts = line.trim().split(" +");
        String name = parts[0].toLowerCase(Locale.ROOT);
        name = name.substring(name.indexOf(':') + 1);
        Settings s = mod.settings();
        String command = switch (name) {
            case "login", "l", "log" -> "login";
            case "register", "reg" -> "register";
            case "2fa", "twofactor" -> "2fa";
            case "email" -> "email";
            default -> s.loginAliases.contains(name) ? "login" : s.registerAliases.contains(name) ? "register" : null;
        };
        if (command == null) refused(session.state() == AuthState.NEED_LOGIN ? "blocked-command" : "blocked-command-" + mod.runtime().visualKey(session));
        else mod.runtime().playerCommand(command, session.uuid, Arrays.copyOfRange(parts, 1, parts.length));
    }

    void refused(String key) {
        long now = System.currentTimeMillis();
        if (now - lastRefusal < 500) return;
        lastRefusal = now;
        show(Native.chat(mod.message(session, key)));
    }

    void leftRoom() {
        room = null;
    }

    @Override
    public boolean passed() {
        return passed;
    }

    @Override
    public void refuse(String key, Object... args) {
        if (!ended) state.close(mod.message(session, key, args));
    }

    @Override
    public void end() {
        ended = true;
    }

    @Override
    public void send(Component text) {
        if (!session.isAuthenticated()) {
            show(Native.chat(text));
            return;
        }
        synchronized (later) {
            if (later.size() < MAX_TEXTS) later.add(text);
        }
    }

    @Override
    public boolean receive(Packet<?> packet) {
        Room r = room;
        return r != null && r.take(packet);
    }

    @Override
    public List<Component> texts() {
        if (direct) return null;
        synchronized (later) {
            List<Component> out = new ArrayList<>(later);
            later.clear();
            return out;
        }
    }

    @Override
    public void locked() {
        ticks = 0;
    }

    @Override
    public void authenticated() {
        if (passed || ended) return;
        if (bar != null) show(bar.remove());
        show(Native.clearTitle());
        passed = true;
        Room r = room;
        if (r != null) r.leave();
    }
}
