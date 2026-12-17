// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.mojang.MojangClient;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.FileAccountStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

public final class TestSupport {
    private TestSupport() {
    }

    public static final class DirectExecutor extends AbstractExecutorService {
        private volatile boolean shut;

        @Override
        public void execute(Runnable r) {
            r.run();
        }

        @Override
        public void shutdown() {
            shut = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shut = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return shut;
        }

        @Override
        public boolean isTerminated() {
            return shut;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    public static AuthService directService(Path dir, String yaml) throws Exception {
        Files.createDirectories(dir);
        Settings s = CoreTests.settings(dir, yaml);
        AccountStore store = new FileAccountStore(dir.resolve("data"), CoreTests.LOG);
        store.init();
        ExecutorService direct = new DirectExecutor();
        MojangClient mc = new MojangClient(CoreTests.fakeTransport(), direct, CoreTests.LOG, 60, 30);
        return new AuthService(s, store, direct, direct, mc, CoreTests.LOG);
    }

    public static void premium(String name, UUID uuid) {
        CoreTests.premium(name, uuid);
    }

    public static void check(boolean cond, String name) {
        CoreTests.check(cond, name);
    }

    public static int passed() {
        return CoreTests.passed;
    }

    public static int failed() {
        return CoreTests.failed;
    }

    public static java.util.logging.Logger log() {
        return CoreTests.LOG;
    }
}
