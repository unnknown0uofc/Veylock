// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.unknownofc.veylock.common.Window;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthSession;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.util.List;
import java.util.Queue;
import java.util.function.Consumer;

public final class LoginTask implements ConfigurationTask, Windows.View, Waiting {
    private static final Type TYPE = new Type("veylock:login");

    private final VeylockMod mod;
    private final LoginState state;
    private volatile Consumer<Packet<?>> sender;
    private volatile boolean passed;
    private volatile boolean ended;
    private volatile boolean shown;

    private LoginTask(VeylockMod mod, LoginState state) {
        this.mod = mod;
        this.state = state;
    }

    public static void add(Connection connection, ServerConfigurationPacketListenerImpl listener, Queue<ConfigurationTask> tasks) {
        VeylockMod mod = VeylockMod.instance();
        if (mod == null) return;
        LoginState state = VeylockMod.state(connection);
        LoginTask task = new LoginTask(mod, state);
        state.closer = listener::disconnect;
        state.waiting = task;
        tasks.add(task);
    }

    @Override
    public boolean passed() {
        return passed;
    }

    @Override
    public void end() {
        ended = true;
    }

    @Override
    public void send(Component text) {
    }

    @Override
    public boolean receive(Packet<?> packet) {
        return false;
    }

    @Override
    public List<Component> texts() {
        return null;
    }

    @Override
    public void locked() {
    }

    @Override
    public void authenticated() {
    }

    @Override
    public Type type() {
        return TYPE;
    }

    @Override
    public boolean tick() {
        return passed;
    }

    @Override
    public void start(Consumer<Packet<?>> sender) {
        this.sender = sender;
        AuthSession s = state.session;
        if (s == null) {
            refuse("kick-internal");
            return;
        }
        s.finisher(this::finished);
        if (s.isAuthenticated()) {
            finished(null);
        } else if (!mod.canShowWindows(s.uuid)) {
            refuse("kick-no-window");
        } else {
            mod.runtime().windows().open(s, this);
        }
    }

    @Override
    public void refuse(String key, Object... args) {
        if (ended) return;
        AuthSession s = state.session;
        state.close(s == null ? Native.text(mod.runtime().msgDefault(key, args)) : mod.message(s, key, args));
    }

    @Override
    public void show(Window window) {
        if (ended || passed) return;
        shown = true;
        sender.accept(Screens.packet(window));
    }

    @Override
    public void close() {
        if (shown) sender.accept(ClientboundClearDialogPacket.INSTANCE);
        shown = false;
    }

    @Override
    public synchronized void finished(AuthResult result) {
        if (ended || passed) return;
        AuthSession s = state.session;
        boolean in = s.isAuthenticated() && (result == null || result.action() == AuthResult.Action.AUTHENTICATED);
        if (!in) {
            boolean kick = result != null && result.action() == AuthResult.Action.KICK;
            refuse(kick ? result.key() : "kick-internal", kick ? result.args() : new Object[0]);
            return;
        }
        if (mod.runtime().needsSecondFactorSetup(s)) {
            if (mod.canShowWindows(s.uuid)) mod.runtime().windows().open(s, this);
            else refuse("kick-no-window");
            return;
        }
        if (result != null) s.outcome(result);
        s.finisher(null);
        close();
        passed = true;
    }
}
