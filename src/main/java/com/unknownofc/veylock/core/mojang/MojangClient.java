// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.mojang;

import com.unknownofc.veylock.core.util.ExpiringMap;
import com.unknownofc.veylock.core.util.Json;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

public final class MojangClient {
    public enum Status { PREMIUM, NOT_PREMIUM, ERROR }

    public record Lookup(Status status, UUID uuid, String name) {
        public static final Lookup NOT_PREMIUM = new Lookup(Status.NOT_PREMIUM, null, null);
        public static final Lookup ERROR = new Lookup(Status.ERROR, null, null);

        public boolean premium() {
            return status == Status.PREMIUM;
        }
    }

    public interface Transport {
        CompletableFuture<int[]> get(String url, StringBuilder body);
    }

    private static final List<String> ENDPOINTS = List.of(
            "https://api.minecraftservices.com/minecraft/profile/lookup/name/",
            "https://api.mojang.com/users/profiles/minecraft/");

    private final ExpiringMap<String, Lookup> cache = new ExpiringMap<>(50_000);
    private final Map<String, CompletableFuture<Lookup>> inFlight = new ConcurrentHashMap<>();
    private static final int MAX_RUNNING = 4;
    private static final int MAX_WAITING = 256;
    private final ConcurrentLinkedDeque<Runnable> waiting = new ConcurrentLinkedDeque<>();
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger consecutiveErrors = new AtomicInteger();
    private final AtomicLong breakerUntil = new AtomicLong();
    private final Transport transport;
    private final Executor executor;
    private final Logger log;
    private volatile long positiveTtl;
    private volatile long negativeTtl;

    public MojangClient(Executor executor, Logger log, int positiveMinutes, int negativeMinutes) {
        this(null, executor, log, positiveMinutes, negativeMinutes);
    }

    public MojangClient(Transport transport, Executor executor, Logger log, int positiveMinutes, int negativeMinutes) {
        this.executor = executor;
        this.log = log;
        this.transport = transport != null ? transport : httpTransport(executor);
        setTtl(positiveMinutes, negativeMinutes);
    }

    public void setTtl(int positiveMinutes, int negativeMinutes) {
        this.positiveTtl = positiveMinutes * 60_000L;
        this.negativeTtl = negativeMinutes * 60_000L;
    }

    public void cleanup() {
        cache.cleanup();
    }

    public void clearCache() {
        cache.clear();
    }

    public void remember(String name, UUID uuid) {
        cache.put(name.toLowerCase(Locale.ROOT), new Lookup(Status.PREMIUM, uuid, name), positiveTtl);
    }

    public CompletableFuture<Lookup> lookup(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        Lookup cached = cache.get(key);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        if (System.currentTimeMillis() < breakerUntil.get()) return CompletableFuture.completedFuture(Lookup.ERROR);
        CompletableFuture<Lookup> created = new CompletableFuture<>();
        CompletableFuture<Lookup> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) return existing;
        try {
            CompletableFuture.supplyAsync(() -> null, executor)
                    .thenCompose(ignored -> query(name, 0))
                    .whenComplete((res, err) -> {
                        inFlight.remove(key, created);
                        created.complete(err != null || res == null ? Lookup.ERROR : res);
                    });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            inFlight.remove(key, created);
            created.complete(Lookup.ERROR);
        }
        return created;
    }

    private CompletableFuture<Lookup> query(String name, int endpoint) {
        if (endpoint >= ENDPOINTS.size()) return CompletableFuture.completedFuture(fail());
        String url = ENDPOINTS.get(endpoint) + URLEncoder.encode(name, StandardCharsets.UTF_8);
        StringBuilder body = new StringBuilder();
        return limited(() -> transport.get(url, body)).handle((codeArr, err) -> {
            if (err != null) return null;
            int code = codeArr[0];
            if (code == 200) {
                try {
                    Map<String, Object> json = Json.parseObject(body.toString());
                    UUID id = UuidUtil.parse(Json.str(json, "id"));
                    String correct = Json.str(json, "name");
                    if (id != null && correct != null) {
                        Lookup l = new Lookup(Status.PREMIUM, id, correct);
                        cache.put(name.toLowerCase(Locale.ROOT), l, positiveTtl);
                        consecutiveErrors.set(0);
                        return l;
                    }
                } catch (RuntimeException e) {
                    return null;
                }
                return null;
            }
            String b = body.toString();

            if (code == 204 || (code == 404 && (b.isBlank() || b.contains("errorMessage") || b.contains("NOT_FOUND")))) {
                cache.put(name.toLowerCase(Locale.ROOT), Lookup.NOT_PREMIUM, negativeTtl);
                consecutiveErrors.set(0);
                return Lookup.NOT_PREMIUM;
            }
            return null;
        }).thenCompose(res -> res != null ? CompletableFuture.completedFuture(res) : query(name, endpoint + 1));
    }

    private <T> CompletableFuture<T> limited(Supplier<CompletableFuture<T>> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        if (waiting.size() >= MAX_WAITING) {
            result.completeExceptionally(new RejectedExecutionException("lookup queue full"));
            return result;
        }
        waiting.add(() -> {
            CompletableFuture<T> f;
            try {
                f = task.get();
            } catch (RuntimeException e) {
                f = CompletableFuture.failedFuture(e);
            }
            f.whenComplete((v, e) -> {
                running.decrementAndGet();
                drain();
                if (e != null) result.completeExceptionally(e);
                else result.complete(v);
            });
        });
        drain();
        return result;
    }

    private void drain() {
        while (true) {
            int r = running.get();
            if (r >= MAX_RUNNING) return;
            Runnable next = waiting.poll();
            if (next == null) return;
            if (running.compareAndSet(r, r + 1)) next.run();
            else waiting.addFirst(next);
        }
    }

    private Lookup fail() {
        if (consecutiveErrors.incrementAndGet() >= 6) {
            breakerUntil.set(System.currentTimeMillis() + 30_000);
            consecutiveErrors.set(0);
            log.warning("Mojang API keeps failing (rate limited or down). Pausing premium lookups for 30s.");
        }
        return Lookup.ERROR;
    }

    private static Transport httpTransport(Executor executor) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .executor(executor)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return (url, body) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Veylock/1.0 (+Minecraft auth plugin)")
                    .header("Accept", "application/json")
                    .GET().build();
            return client.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
                if (res.body() != null && res.body().length() < 65536) body.append(res.body());
                return new int[]{res.statusCode()};
            });
        };
    }
}
