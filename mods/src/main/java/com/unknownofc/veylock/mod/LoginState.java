// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.PreLoginDecision;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class LoginState {
    volatile String host;
    volatile String language;
    volatile boolean asked;
    volatile PreLoginDecision decision;
    volatile boolean verified;
    volatile UUID mojang;
    volatile boolean refused;
    volatile CompletableFuture<ProfileResolution> resolution;
    volatile AuthSession session;
    volatile Waiting waiting;
    volatile boolean again;
    volatile boolean ready;
    volatile Consumer<Component> closer;

    List<Component> texts() {
        return waiting == null ? null : waiting.texts();
    }

    void close(Component reason) {
        Waiting w = waiting;
        if (w != null) w.end();
        Consumer<Component> c = closer;
        if (c != null) c.accept(reason);
    }
}
