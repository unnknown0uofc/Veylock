// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.config;

import com.unknownofc.veylock.core.auth.TestSupport;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public final class FeatureConfigTests {
    private FeatureConfigTests() {
    }

    private static Settings load(Path f, String template) throws Exception {
        return new Settings(ConfigNode.load(f, new ByteArrayInputStream(template.getBytes(StandardCharsets.UTF_8))), TestSupport.log());
    }

    public static void run(Path dir) throws Exception {
        Files.createDirectories(dir);
        String template = Files.readString(Path.of("src/main/resources/config.yml"));
        Path f = dir.resolve("config.yml");
        check(!ConfigUpgrader.upgrade(f, template, TestSupport.log()), "update: no file, nothing to do");
        String old = "config-version: 2\nlanguage: auto\ndefault-language: en\nmode: standalone\nstorage:\n  type: MYSQL\n  mysql:\n    host: \"db.example.com\" # my db\n"
                + "    port: 3307\n    password: 'p#a\"s''s: \\w{o}rd'\npremium:\n  verify-without-proxy: true\n  second-attempt-seconds: 60\nregister:\n  max-accounts-per-ip: 0\n"
                + "  blocked-passwords:\n    - \"hunter2\"\n    - 'it''s'\nnames:\n  offline-prefix:\n    enabled: true\n    prefix: \"-\"\nemail:\n  from-name: \"\u0633\u064a\u0631\u0641\u0631 \u0639\u0644\u064a\"\n"
                + "proxy:\n  auth-servers: [auth1, auth2]\n  after-login-server: lobby\nmy-own-note: 5\n";
        Files.writeString(f, old);
        Settings before = load(f, template);
        check(ConfigUpgrader.upgrade(f, template, TestSupport.log()), "update: an old file is updated");
        String now = Files.readString(f);
        Settings after = load(f, template);
        check(after.mysqlPassword.equals("p#a\"s's: \\w{o}rd") && after.mysqlPassword.equals(before.mysqlPassword), "update: difficult passwords survive");
        check(after.mysqlHost.equals("db.example.com") && after.mysqlPort == 3307 && after.storageType == Settings.StorageType.MYSQL, "update: storage kept");
        check(after.verifyWithoutProxy && after.secondAttemptSeconds == 60 && after.maxAccountsPerIp == 0 && after.offlinePrefix.equals("-"), "update: numbers, switches and prefix kept");
        check(after.blockedPasswords.equals(java.util.Set.of("hunter2", "it's")) && after.authServers.equals(java.util.List.of("auth1", "auth2")), "update: lists kept");
        check(after.mailFromName.equals("\u0633\u064a\u0631\u0641\u0631 \u0639\u0644\u064a") && after.language.equals("auto") && after.afterLoginServers.equals(java.util.List.of("lobby")), "update: text kept");
        check(now.contains("config-version: 3") && now.contains("two-factor:") && now.contains("# STARTTLS (port 587)") && now.contains("trust-minutes: 720"), "update: new options and explanations added");
        check(Files.readString(dir.resolve("config.yml.v2.bak")).equals(old), "update: the old file is kept as a backup");
        check(!ConfigUpgrader.upgrade(f, template, TestSupport.log()) && Files.readString(f).equals(now), "update: runs once");
        check(ConfigNode.load(f, new ByteArrayInputStream(template.getBytes(StandardCharsets.UTF_8))).missingKeys().isEmpty(), "update: nothing is missing afterwards");

        Path bad = dir.resolve("bad.yml");
        Files.writeString(bad, "config-version: 2\nstorage: [oops\n");
        check(!ConfigUpgrader.upgrade(bad, template, TestSupport.log()) && Files.readString(bad).contains("oops"), "update: a broken file is left alone");
        Path newer = dir.resolve("newer.yml");
        Files.writeString(newer, "config-version: 9\nlanguage: es\n");
        check(!ConfigUpgrader.upgrade(newer, template, TestSupport.log()), "update: a newer file is left alone");
        Path links = dir.resolve("links.yml");
        Files.writeString(links, "config-version: 2\nlinks:\n  website: \"https://example.com/?a=1&b=#x\"\n  My Shop: https://shop.example.com\nactions:\n  login:\n    - \"console: give <player> bread\"\n    - 'message: <green>hi: \"you\"'\n");
        check(ConfigUpgrader.upgrade(links, template, TestSupport.log()), "update: maps and action lists");
        Settings l = load(links, template);
        check(l.serverLinks.size() == 2 && l.serverLinks.get("website").equals("https://example.com/?a=1&b=#x") && l.serverLinks.containsKey("My Shop")
                && l.afterLoginActions.size() == 2 && l.afterLoginActions.get(1).equals("message: <green>hi: \"you\""), "update: links and actions kept");
        Path same = dir.resolve("same.yml");
        Files.writeString(same, template.replace("config-version: 3", "config-version: 2"));
        check(ConfigUpgrader.upgrade(same, template, TestSupport.log()) && Files.readString(same).equals(template), "update: an untouched file becomes the new default file");
    }
}
