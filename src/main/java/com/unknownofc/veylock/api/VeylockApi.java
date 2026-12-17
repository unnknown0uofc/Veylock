// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.api;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

public interface VeylockApi {
    static VeylockApi get() {
        return Holder.INSTANCE.get();
    }

    boolean isAuthenticated(UUID player);

    Optional<AccountType> getAccountType(UUID player);

    Optional<LoginMethod> getLoginMethod(UUID player);

    boolean isAuthority();

    default CompletableFuture<Optional<String>> getLinkedDiscordId(UUID player) {
        return CompletableFuture.completedFuture(Optional.empty());
    }

    default CompletableFuture<Boolean> hasVerifiedEmail(UUID player) {
        return CompletableFuture.completedFuture(false);
    }

    final class Holder {
        private static final AtomicReference<VeylockApi> INSTANCE = new AtomicReference<>();

        private Holder() {
        }

        public static boolean register(VeylockApi api) {
            return api != null && INSTANCE.compareAndSet(null, api);
        }

        public static void unregister(VeylockApi api) {
            if (api != null) INSTANCE.compareAndSet(api, null);
        }
    }
}
