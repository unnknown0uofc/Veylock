// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.net;

import com.unknownofc.veylock.core.util.Json;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

public final class UpdateChecker {
    public static final String PAGE = "https://github.com/unnknown0uofc/Veylock/releases/latest";
    private static final String LATEST = "https://api.github.com/repos/unnknown0uofc/Veylock/releases/latest";
    private static final long EVERY = 12 * 3_600_000L;

    private final String current;
    private final Executor executor;
    private final Supplier<CompletableFuture<String>> source;
    private volatile long next;
    private volatile String newer;

    public UpdateChecker(String current, Executor executor) {
        this(current, executor, () -> new Web(8, executor).send("GET", LATEST, 10, null, "User-Agent", "Veylock/" + current, "Accept", "application/vnd.github+json")
                .thenApply(r -> r.status() == 200 ? r.body() : null));
    }

    UpdateChecker(String current, Executor executor, Supplier<CompletableFuture<String>> source) {
        this.current = current;
        this.executor = executor;
        this.source = source;
    }

    public String newer() {
        return newer;
    }

    public CompletableFuture<String> tick(long now) {
        if (now < next) return null;
        next = now + EVERY;
        try {
            return CompletableFuture.supplyAsync(source, executor).thenCompose(f -> f).handle((body, err) -> {
                if (err != null || body == null) return null;
                Map<String, Object> m = Json.parseObject(body);
                String tag = Json.str(m, "tag_name");
                if (tag == null || Boolean.TRUE.equals(m.get("prerelease"))) return null;
                String v = tag.startsWith("v") ? tag.substring(1) : tag;
                if (!v.matches("[0-9]+(\\.[0-9]+){0,3}") || compare(v, current) <= 0 || v.equals(newer)) return null;
                newer = v;
                return v;
            }).exceptionally(t -> null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static int compare(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(part(x, i), part(y, i));
            if (d != 0) return d;
        }
        return 0;
    }

    private static int part(String[] v, int i) {
        if (i >= v.length || !v[i].matches("[0-9]{1,6}")) return 0;
        return Integer.parseInt(v[i]);
    }
}
