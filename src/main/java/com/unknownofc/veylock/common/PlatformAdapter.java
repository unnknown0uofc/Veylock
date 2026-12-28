// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.core.auth.AuthSession;

import java.util.Locale;
import java.util.UUID;

public interface PlatformAdapter {
    void send(UUID player, String miniMessage);

    void kick(UUID player, String miniMessage);

    Locale locale(UUID player);

    boolean isOnline(UUID player);

    int onlineCount();

    void onAuthenticated(AuthSession session);

    void onLocked(AuthSession session);

    boolean allowed(UUID player, String permission);

    void notifyAdmins(String miniMessage);

    default boolean granted(UUID player, String permission) {
        return false;
    }

    default void run(UUID player, Runnable task) {
        task.run();
    }

    default Windows.View view(AuthSession session) {
        return null;
    }

    default void sound(UUID player, boolean good) {
    }
}
