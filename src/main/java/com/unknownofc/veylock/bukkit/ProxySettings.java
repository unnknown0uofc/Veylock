// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.core.config.Settings;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class ProxySettings {
    private static final List<String> PAPER = List.of("config/paper-global.yml", "config/paper.yml", "paper.yml");

    private ProxySettings() {
    }

    private static Object read(String file, String... path) throws IOException {
        Path p = Paths.get(file);
        if (!Files.exists(p)) return null;
        Object at;
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            at = new Yaml().load(r);
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        for (String key : path) at = at instanceof Map<?, ?> m ? m.get(key) : null;
        return at;
    }

    public static boolean backend(Settings s, Logger log) {
        if (s.paperMode != Settings.PaperMode.AUTO) return s.paperMode == Settings.PaperMode.BACKEND;
        if (velocity(log)) {
            log.info("Velocity forwarding is enabled in Paper's config: running in backend mode.");
            return true;
        }
        if (s.proxySecret == null || s.proxySecret.isEmpty() || !bungeeCord(log)) return false;
        log.info("spigot.yml has settings.bungeecord: true and backend.proxy-secret is set: running in backend mode.");
        return true;
    }

    public static boolean velocity(Logger log) {
        for (String file : PAPER) {
            try {
                if (Boolean.TRUE.equals(read(file, "proxies", "velocity", "enabled")) || Boolean.TRUE.equals(read(file, "settings", "velocity-support", "enabled"))) return true;
            } catch (IOException e) {
                log.fine("Could not read " + file + ": " + e);
            }
        }
        return false;
    }

    public static boolean bungeeCord(Logger log) {
        try {
            return Boolean.TRUE.equals(read("spigot.yml", "settings", "bungeecord"));
        } catch (IOException e) {
            log.warning("Could not read spigot.yml (" + e + "): for safety bungeecord counts as enabled");
            return true;
        }
    }

    public static String warning() {
        return "spigot.yml has settings.bungeecord: true: anyone who reaches this port directly can pretend to have another address or UUID."
                + " Let only your proxy through the firewall. Login sessions and remembered 2FA addresses stay off on this server.";
    }
}
