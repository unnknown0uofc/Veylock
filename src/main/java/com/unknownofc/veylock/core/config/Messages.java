// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

public final class Messages {
    public static final String BUNDLED = "en";

    private final Map<String, Map<String, String>> bundles = new HashMap<>();
    private final String language;
    private final String defaultLanguage;
    private final String bedrockLanguage;

    public Messages(Path folder, Function<String, InputStream> resources, Settings settings, Logger log) throws IOException {
        this.language = settings.language;
        this.defaultLanguage = settings.defaultLanguage;
        this.bedrockLanguage = settings.bedrockLanguage;
        try (InputStream def = resources.apply("messages_en.yml")) {
            bundles.put(BUNDLED, ConfigNode.load(folder.resolve("messages_en.yml"), def).flatten());
        }
        if (java.nio.file.Files.isDirectory(folder)) {
            try (java.nio.file.DirectoryStream<Path> files = java.nio.file.Files.newDirectoryStream(folder, "messages_*.yml")) {
                for (Path f : files) {
                    String name = f.getFileName().toString();
                    String code = name.substring("messages_".length(), name.length() - ".yml".length()).toLowerCase(Locale.ROOT).replace('-', '_');
                    if (code.equals(BUNDLED) || !code.matches("[a-z]{2,3}(_[a-z0-9]{2,8})?")) continue;
                    try {
                        bundles.put(code, ConfigNode.load(f, null).flatten());
                    } catch (RuntimeException | IOException e) {
                        log.warning("Could not load " + name + ": " + e.getMessage());
                    }
                }
            }
        }
    }

    private String pick(String code) {
        if (code == null || code.isBlank()) return BUNDLED;
        String c = code.toLowerCase(Locale.ROOT).replace('-', '_').trim();
        if (bundles.containsKey(c)) return c;
        int u = c.indexOf('_');
        if (u > 0 && bundles.containsKey(c.substring(0, u))) return c.substring(0, u);
        return BUNDLED;
    }

    public String languageFor(Locale locale, boolean bedrock) {
        if (!language.equals("auto")) return pick(language);
        if (bedrock && !bedrockLanguage.isBlank()) return pick(bedrockLanguage);
        if (locale == null) return pick(defaultLanguage);
        String full = (locale.getLanguage() + "_" + locale.getCountry()).toLowerCase(Locale.ROOT);
        if (bundles.containsKey(full)) return full;
        if (bundles.containsKey(locale.getLanguage().toLowerCase(Locale.ROOT))) return locale.getLanguage().toLowerCase(Locale.ROOT);
        return pick(defaultLanguage);
    }

    public String defaultLanguage() {
        return language.equals("auto") ? pick(defaultLanguage) : pick(language);
    }

    public String format(String lang, String key, Object... args) {
        String template = raw(lang, key);
        if (template.isEmpty()) return "";
        String prefix = raw(lang, "prefix");
        template = template.replace("<prefix>", prefix);
        return fill(template, Messages::escape, args);
    }

    public String plain(String lang, String key, Object... args) {
        return fill(raw(lang, key).replace("<prefix>", ""), Messages::escape, args);
    }

    public static String fill(String template, UnaryOperator<String> transform, Object... args) {
        if (args.length < 2 || template.indexOf('<') < 0) return template;
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            values.putIfAbsent(String.valueOf(args[i]), transform.apply(String.valueOf(args[i + 1])));
        }
        StringBuilder out = new StringBuilder(template.length() + 32);
        int i = 0;
        int n = template.length();
        while (i < n) {
            char c = template.charAt(i);
            if (c == '<') {
                int end = template.indexOf('>', i + 1);
                if (end > i + 1) {
                    String v = values.get(template.substring(i + 1, end));
                    if (v != null) {
                        out.append(v);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    public String raw(String lang, String key) {
        Map<String, String> b = bundles.getOrDefault(lang, bundles.get(BUNDLED));
        String v = b == null ? null : b.get(key);
        if (v == null) {
            Map<String, String> en = bundles.get(BUNDLED);
            v = en == null ? null : en.get(key);
        }
        return v == null ? key : v;
    }

    public static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '<' || c == '\\') sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }
}
