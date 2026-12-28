// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

final class Proxies {
    private static final List<String> STRICT = List.of("fabricproxy-lite", "neovelocity");
    private static final List<String> OPTIONAL = List.of("pcf", "neoforwarding");
    private static final List<String> FILES = List.of("proxy-compatible-forge.toml", "pcf-common.toml", "neoforwarding-server.toml");

    private Proxies() {
    }

    static String installed() {
        String strict = Loader.firstOf(STRICT);
        return strict != null ? strict : Loader.firstOf(OPTIONAL);
    }

    static boolean protects(String mod, Path config) {
        if (STRICT.contains(mod)) return true;
        for (String name : FILES) {
            Path file = config.resolve(name);
            try {
                if (Files.isRegularFile(file) && configured(Files.readAllLines(file, StandardCharsets.UTF_8))) return true;
            } catch (IOException e) {
                VeylockMod.LOG.fine("Could not read " + file + ": " + e);
            }
        }
        return false;
    }

    static boolean configured(List<String> lines) {
        boolean secret = false;
        String section = "";
        for (String line : lines) {
            String text = line.trim();
            int equals = text.indexOf('=');
            if (text.startsWith("#")) continue;
            if (text.startsWith("[")) section = text.toLowerCase(Locale.ROOT);
            if (text.startsWith("[") || equals < 1 || section.contains("cross") || section.contains("debug")) continue;
            String key = text.substring(0, equals).replace("\"", "").trim().toLowerCase(Locale.ROOT);
            String value = value(text.substring(equals + 1).trim());
            if (key.contains("enable") && value.equalsIgnoreCase("false")) return false;
            if (key.endsWith("mode") && value.equalsIgnoreCase("legacy")) return false;
            if (key.endsWith("secret") && !value.isEmpty()) secret = true;
        }
        return secret;
    }

    private static String value(String text) {
        char quote = text.isEmpty() ? 0 : text.charAt(0);
        int end = quote == '"' || quote == '\'' ? text.indexOf(quote, 1) : text.indexOf('#');
        return (quote == '"' || quote == '\'' ? text.substring(1, end < 0 ? text.length() : end) : end < 0 ? text : text.substring(0, end)).trim();
    }
}
