// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.config;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ConfigUpgrader {
    private static final Pattern KEY = Pattern.compile("^( *)([A-Za-z0-9_-]+):(.*)$");
    static final String VERSION_KEY = "config-version";

    private ConfigUpgrader() {
    }

    public static boolean upgrade(Path file, String template, Logger log) throws IOException {
        if (!Files.exists(file)) return false;
        String current = Files.readString(file, StandardCharsets.UTF_8);
        Map<String, Object> user;
        try {
            user = parse(current);
        } catch (RuntimeException e) {
            return false;
        }
        int have = user.get(VERSION_KEY) instanceof Number n ? n.intValue() : 1;
        int want = parse(template).get(VERSION_KEY) instanceof Number n ? n.intValue() : 1;
        if (have >= want) return false;
        String merged = merge(template, user);
        if (merged == null) {
            log.warning(file.getFileName() + " could not be updated automatically; it still works and new options use their defaults.");
            return false;
        }
        Path backup = file.resolveSibling(file.getFileName() + ".v" + have + ".bak");
        if (!Files.exists(backup)) Files.writeString(backup, current, StandardCharsets.UTF_8);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, merged, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        log.info(file.getFileName() + " was updated to version " + want + ": your values were kept, new options were added (old file: " + backup.getFileName() + ")");
        return true;
    }

    private static Map<String, Object> parse(String text) {
        return ConfigNode.read(new StringReader(text));
    }

    static String merge(String template, Map<String, Object> user) {
        Map<String, Object> defaults = parse(template);
        List<String> out = new ArrayList<>();
        List<String> lines = Arrays.asList(template.split("\n", -1));
        List<String> path = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher m = line.stripLeading().startsWith("#") ? null : KEY.matcher(line);
            if (m == null || !m.matches()) {
                out.add(line);
                continue;
            }
            int depth = m.group(1).length() / 2;
            while (path.size() > depth) path.remove(path.size() - 1);
            path.add(m.group(2));
            String key = String.join(".", path);
            Object def = lookup(defaults, path);
            Object mine = lookup(user, path);
            boolean section = def instanceof Map<?, ?> dm && !dm.isEmpty();
            if (section || mine == null || key.equals(VERSION_KEY) || mine.equals(def)) {
                out.add(line);
                continue;
            }
            int end = i + 1;
            if (def instanceof List<?> && m.group(3).isBlank()) {
                while (end < lines.size() && lines.get(end).startsWith(m.group(1) + "  -")) end++;
            }
            String comment = trailingComment(m.group(3));
            out.add(m.group(1) + m.group(2) + ": " + write(mine) + (comment.isEmpty() ? "" : "  " + comment));
            i = end - 1;
        }
        String result = String.join("\n", out);
        return sameValues(result, defaults, user) ? result : null;
    }

    private static String trailingComment(String rest) {
        boolean single = false, twice = false;
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '\'' && !twice) single = !single;
            else if (c == '"' && !single) twice = !twice;
            else if (c == '#' && !single && !twice && i > 0 && rest.charAt(i - 1) == ' ') return rest.substring(i);
        }
        return "";
    }

    private static String write(Object v) {
        if (v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof Double) return String.valueOf(v);
        if (v instanceof Iterable<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (Object o : list) {
                if (sb.length() > 1) sb.append(", ");
                sb.append(write(o));
            }
            return sb.append(']').toString();
        }
        if (v instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (sb.length() > 1) sb.append(", ");
                sb.append(write(String.valueOf(e.getKey()))).append(": ").append(write(e.getValue()));
            }
            return sb.append('}').toString();
        }
        if (v == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        String s = String.valueOf(v);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else if (c < 0x20) sb.append(String.format("\\x%02x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static Object lookup(Map<String, Object> root, List<String> path) {
        Object cur = root;
        for (String p : path) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = m.get(p);
        }
        return cur;
    }

    private static boolean sameValues(String result, Map<String, Object> defaults, Map<String, Object> user) {
        Map<String, Object> re;
        try {
            re = parse(result);
        } catch (RuntimeException e) {
            return false;
        }
        Map<String, Object> want = new LinkedHashMap<>();
        leaves("", defaults, want);
        for (Map.Entry<String, Object> e : want.entrySet()) {
            List<String> path = Arrays.asList(e.getKey().split("\\."));
            Object mine = e.getKey().equals(VERSION_KEY) ? null : lookup(user, path);
            Object expected = mine == null ? e.getValue() : mine;
            if (!String.valueOf(expected).equals(String.valueOf(lookup(re, path)))) return false;
        }
        return true;
    }

    private static void leaves(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
            if (e.getValue() instanceof Map<?, ?> m && !m.isEmpty()) leaves(key, m, out);
            else out.put(key, e.getValue());
        }
    }
}
