// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

public final class ExpiringMap<K, V> {
    private record Entry<V>(V value, long expiresAt) {
    }

    private final Map<K, Entry<V>> map = new ConcurrentHashMap<>();
    private final int maxSize;

    public ExpiringMap(int maxSize) {
        this.maxSize = maxSize;
    }

    public void put(K key, V value, long ttlMillis) {
        if (map.size() >= maxSize) {
            cleanup();
            if (map.size() >= maxSize) {
                var it = map.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
        map.put(key, new Entry<>(value, System.currentTimeMillis() + ttlMillis));
    }

    public V get(K key) {
        Entry<V> e = map.get(key);
        if (e == null) return null;
        if (e.expiresAt < System.currentTimeMillis()) {
            map.remove(key, e);
            return null;
        }
        return e.value;
    }

    public V remove(K key) {
        Entry<V> e = map.remove(key);
        if (e == null || e.expiresAt < System.currentTimeMillis()) return null;
        return e.value;
    }

    public V compute(K key, long ttlMillis, BiFunction<K, V, V> fn) {
        long now = System.currentTimeMillis();
        Entry<V> res = map.compute(key, (k, old) -> {
            V cur = old == null || old.expiresAt < now ? null : old.value;
            V next = fn.apply(k, cur);
            if (next == null) return null;
            long exp = old != null && old.expiresAt >= now && next == cur ? old.expiresAt : now + ttlMillis;
            return new Entry<>(next, exp);
        });
        return res == null ? null : res.value;
    }

    public boolean containsKey(K key) {
        return get(key) != null;
    }

    public void removeIf(java.util.function.BiPredicate<K, V> predicate) {
        map.entrySet().removeIf(e -> predicate.test(e.getKey(), e.getValue().value));
    }

    public int size() {
        return map.size();
    }

    public void clear() {
        map.clear();
    }

    public void cleanup() {
        long now = System.currentTimeMillis();
        map.entrySet().removeIf(e -> e.getValue().expiresAt < now);
    }
}
