// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.config;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class ConfigNode {
    private final Map<String, Object> values;
    private final Map<String, Object> defaults;
    private final Set<String> missing = new TreeSet<>();

    public ConfigNode(Map<String, Object> values, Map<String, Object> defaults) {
        this.values = values == null ? Map.of() : values;
        this.defaults = defaults == null ? Map.of() : defaults;
    }

    public static ConfigNode load(Path file, InputStream defaultsStream) throws IOException {
        Map<String, Object> defaults = defaultsStream == null ? Map.of() : read(new InputStreamReader(defaultsStream, StandardCharsets.UTF_8));
        Map<String, Object> values = Map.of();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values = read(r);
            } catch (RuntimeException e) {
                throw new IOException("Invalid YAML in " + file.getFileName() + ": " + e.getMessage(), e);
            }
        }
        return new ConfigNode(values, defaults);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> read(Reader reader) {
        Object o = new Yaml().load(reader);
        if (o == null) return new LinkedHashMap<>();
        if (!(o instanceof Map)) throw new IllegalArgumentException("Root of YAML document must be a map");
        return (Map<String, Object>) o;
    }

    public Set<String> missingKeys() {
        return Collections.unmodifiableSet(missing);
    }

    private static Object lookup(Map<String, Object> root, String path) {
        Object cur = root;
        for (String part : path.split("\\.")) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = m.get(part);
            if (cur == null) return null;
        }
        return cur;
    }

    private Object raw(String path) {
        Object v = lookup(values, path);
        if (v == null) {
            v = lookup(defaults, path);
            if (v != null) missing.add(path);
        }
        return v;
    }

    public boolean contains(String path) {
        return lookup(values, path) != null || lookup(defaults, path) != null;
    }

    public String getString(String path, String def) {
        Object v = raw(path);
        return v == null ? def : String.valueOf(v);
    }

    public int getInt(String path, int def) {
        Object v = raw(path);
        if (v instanceof Number n) return n.intValue();
        if (v != null) {
            try {
                return Integer.parseInt(v.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public long getLong(String path, long def) {
        Object v = raw(path);
        if (v instanceof Number n) return n.longValue();
        if (v != null) {
            try {
                return Long.parseLong(v.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public boolean getBoolean(String path, boolean def) {
        Object v = raw(path);
        if (v instanceof Boolean b) return b;
        if (v != null) {
            String s = v.toString().trim().toLowerCase();
            if (s.equals("true") || s.equals("yes") || s.equals("on")) return true;
            if (s.equals("false") || s.equals("no") || s.equals("off")) return false;
        }
        return def;
    }

    public List<String> getStringList(String path) {
        Object v = raw(path);
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) {
            for (Object o : l) if (o != null) out.add(String.valueOf(o));
        } else if (v != null && !v.toString().isBlank()) {
            for (String s : v.toString().split(",")) if (!s.isBlank()) out.add(s.trim());
        }
        return out;
    }

    public Map<String, String> getStringMap(String path) {
        Object v = raw(path);
        Map<String, String> out = new LinkedHashMap<>();
        if (v instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !(e.getValue() instanceof Map) && !(e.getValue() instanceof List)) {
                    out.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
        }
        return out;
    }

    public Map<String, String> flatten() {
        Map<String, String> out = new LinkedHashMap<>();
        flattenInto("", defaults, out);
        flattenInto("", values, out);
        return out;
    }

    private static void flattenInto(String prefix, Map<?, ?> map, Map<String, String> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
            Object v = e.getValue();
            if (v instanceof Map<?, ?> m) flattenInto(key, m, out);
            else if (v instanceof List<?> l) {
                StringBuilder sb = new StringBuilder();
                for (Object o : l) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(o);
                }
                out.put(key, sb.toString());
            } else if (v != null) out.put(key, String.valueOf(v));
        }
    }
}
