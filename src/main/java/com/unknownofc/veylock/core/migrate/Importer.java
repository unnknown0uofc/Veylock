// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.migrate;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.EmailService;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.PasswordHasher;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.DuplicateKeyException;
import com.unknownofc.veylock.core.storage.JdbcDriverLoader;
import com.unknownofc.veylock.core.storage.StorageException;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

public final class Importer {
    public record Source(boolean sqlite, Path file, String host, int port, String database, String user, String password, String table) {
    }

    public record Report(int imported, int updated, int skippedExisting, int invalid, int unsupportedHash) {
        public String summary() {
            return "imported=" + imported + " updated=" + updated + " skipped(existing)=" + skippedExisting
                    + " invalid=" + invalid + " unsupported-hash=" + unsupportedHash;
        }
    }

    private record Row(String name, String realName, String hash, String ip, long lastLogin, long regDate, String regIp,
                       UUID premiumUuid, String email) {
    }

    private Importer() {
    }

    public static CompletableFuture<Report> importAuthMe(AuthService auth, Settings s, Path dataFolder, Source src, ClassLoader loader, Logger log) {
        return CompletableFuture.supplyAsync(() -> {
            List<Row> rows = new ArrayList<>();
            String table = src.table == null || src.table.isBlank() ? "authme" : src.table;
            if (!table.matches("[A-Za-z0-9_]+")) throw new IllegalArgumentException("bad table name");
            try (Connection c = connect(src, dataFolder, s, loader, log); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
                Set<String> cols = columns(rs.getMetaData());
                while (rs.next()) {
                    String name = str(rs, cols, "username");
                    if (name == null) continue;
                    rows.add(new Row(name, str(rs, cols, "realname"), str(rs, cols, "password"), str(rs, cols, "ip"),
                            num(rs, cols, "lastlogin"), num(rs, cols, "regdate"), str(rs, cols, "regip"), null, str(rs, cols, "email")));
                }
            } catch (Exception e) {
                throw new RuntimeException(e.getMessage(), e);
            }
            return rows;
        }, java.util.concurrent.ForkJoinPool.commonPool())
                .thenCompose(rows -> auth.withStore(st -> applyAuthMe(auth, st, rows)));
    }

    private static Report applyAuthMe(AuthService auth, AccountStore st, List<Row> rows) throws StorageException {
        int imported = 0, skipped = 0, invalid = 0, unsupported = 0;
        for (Row r : rows) {
            String display = r.realName != null && r.realName.equalsIgnoreCase(r.name) ? r.realName : r.name;
            if (!auth.validName(display)) {
                invalid++;
                continue;
            }
            String stored = auth.offlineName(display);
            if (stored.length() > 16) stored = display;
            String lower = stored.toLowerCase(Locale.ROOT);
            if (st.findByName(lower) != null || st.findByName(display.toLowerCase(Locale.ROOT)) != null && !stored.equals(display)) {
                skipped++;
                continue;
            }
            Account a = new Account();
            a.type = AccountType.CRACKED;
            a.name = stored;
            a.nameLower = lower;
            a.serverUuid = auth.pickServerUuid(st, AccountType.CRACKED, display, null);
            if (r.email != null && EmailService.validEmail(r.email.trim()) && !r.email.trim().equalsIgnoreCase("your@email.com")) {
                a.email = r.email.trim();
            }
            a.passwordHash = r.hash == null || r.hash.isBlank() ? null : r.hash;
            if (a.passwordHash != null && PasswordHasher.detect(a.passwordHash) == PasswordHasher.Format.UNKNOWN) unsupported++;
            a.registeredAt = r.regDate > 0 ? r.regDate : System.currentTimeMillis();
            a.lastLoginAt = Math.max(0, r.lastLogin);
            a.registerIp = r.regIp;
            a.lastIp = r.ip;
            try {
                st.insert(a);
                imported++;
            } catch (DuplicateKeyException e) {
                skipped++;
            }
        }
        return new Report(imported, 0, skipped, invalid, unsupported);
    }

    public static CompletableFuture<Report> importFastLogin(AuthService auth, Settings s, Path dataFolder, Source src, ClassLoader loader, Logger log) {
        return CompletableFuture.supplyAsync(() -> {
            List<Row> rows = new ArrayList<>();
            String table = src.table == null || src.table.isBlank() ? "premium" : src.table;
            if (!table.matches("[A-Za-z0-9_]+")) throw new IllegalArgumentException("bad table name");
            try (Connection c = connect(src, dataFolder, s, loader, log); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
                Set<String> cols = columns(rs.getMetaData());
                while (rs.next()) {
                    if (cols.contains("premium") && !rs.getBoolean("Premium")) continue;
                    UUID u = UuidUtil.parse(str(rs, cols, "uuid"));
                    String name = str(rs, cols, "name");
                    if (u == null || name == null) continue;
                    long last = 0;
                    if (cols.contains("lastlogin")) {
                        try {
                            Timestamp t = rs.getTimestamp("LastLogin");
                            if (t != null) last = t.getTime();
                        } catch (SQLException ignored) {
                            last = 0;
                        }
                    }
                    rows.add(new Row(name, name, null, str(rs, cols, "lastip"), last, 0, null, u, null));
                }
            } catch (Exception e) {
                throw new RuntimeException(e.getMessage(), e);
            }
            return rows;
        }, java.util.concurrent.ForkJoinPool.commonPool()).thenCompose(rows -> auth.withStore(st -> {
            int imported = 0, updated = 0, skipped = 0, invalid = 0;
            for (Row r : rows) {
                if (!auth.validName(r.name)) {
                    invalid++;
                    continue;
                }
                if (st.findByPremiumUuid(r.premiumUuid) != null) {
                    skipped++;
                    continue;
                }
                String lower = r.name.toLowerCase(Locale.ROOT);
                Account existing = st.findByName(lower);
                if (existing != null) {
                    if (existing.type == AccountType.CRACKED) {
                        existing.type = AccountType.PREMIUM;
                        existing.premiumUuid = r.premiumUuid;
                        st.update(existing);
                        updated++;
                    } else skipped++;
                    continue;
                }
                Account a = new Account();
                a.type = AccountType.PREMIUM;
                a.name = r.name;
                a.nameLower = lower;
                a.premiumUuid = r.premiumUuid;
                a.serverUuid = auth.pickServerUuid(st, AccountType.PREMIUM, r.name, r.premiumUuid);
                a.registeredAt = System.currentTimeMillis();
                a.lastLoginAt = r.lastLogin;
                a.lastIp = r.ip;
                try {
                    st.insert(a);
                    imported++;
                } catch (DuplicateKeyException e) {
                    skipped++;
                }
            }
            return new Report(imported, updated, skipped, invalid, 0);
        }));
    }

    private record Foreign(String name, UUID serverUuid, UUID premiumUuid, boolean premium, String hash, String ip, long lastSeen,
                           long created, String email, String discord) {
    }

    private static long time(ResultSet rs, Set<String> cols, String col) throws SQLException {
        if (!cols.contains(col)) return 0;
        String raw = rs.getString(col);
        if (raw == null || raw.isBlank()) return 0;
        if (raw.trim().matches("[0-9]{1,18}")) {
            long v = Long.parseLong(raw.trim());
            return v < 100_000_000_000L ? v * 1000 : v;
        }
        try {
            Timestamp t = rs.getTimestamp(col);
            return t == null ? 0 : t.getTime();
        } catch (SQLException | IllegalArgumentException e) {
            return 0;
        }
    }

    public static CompletableFuture<Report> importNLogin(AuthService auth, Settings s, Path dataFolder, Source src, ClassLoader loader, Logger log) {
        return CompletableFuture.supplyAsync(() -> {
            List<Foreign> rows = new ArrayList<>();
            String table = src.table == null || src.table.isBlank() ? "nlogin" : src.table;
            if (!table.matches("[A-Za-z0-9_]+")) throw new IllegalArgumentException("bad table name");
            try (Connection c = connect(src, dataFolder, s, loader, log); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
                Set<String> cols = columns(rs.getMetaData());
                while (rs.next()) {
                    String name = str(rs, cols, "last_name");
                    if (name == null || str(rs, cols, "bedrock_id") != null) continue;
                    UUID mojang = UuidUtil.parse(str(rs, cols, "mojang_id"));
                    String premium = str(rs, cols, "premium");
                    boolean isPremium = mojang != null && (premium == null || !premium.equals("0") && !premium.equalsIgnoreCase("false"));
                    rows.add(new Foreign(name, UuidUtil.parse(str(rs, cols, "unique_id")), mojang, isPremium, str(rs, cols, "password"),
                            str(rs, cols, "last_ip"), time(rs, cols, "last_seen"), time(rs, cols, "creation_date"), str(rs, cols, "email"),
                            str(rs, cols, "discord")));
                }
            } catch (Exception e) {
                throw new RuntimeException(e.getMessage(), e);
            }
            return rows;
        }, java.util.concurrent.ForkJoinPool.commonPool()).thenCompose(rows -> auth.withStore(st -> applyForeign(auth, st, rows)));
    }

    private static Report applyForeign(AuthService auth, AccountStore st, List<Foreign> rows) throws StorageException {
        int imported = 0, skipped = 0, invalid = 0, unsupported = 0;
        for (Foreign r : rows) {
            if (!auth.validName(r.name)) {
                invalid++;
                continue;
            }
            String stored = r.premium ? r.name : auth.offlineName(r.name);
            if (stored.length() > 16) stored = r.name;
            String lower = stored.toLowerCase(Locale.ROOT);
            if (st.findByName(lower) != null || r.premium && st.findByPremiumUuid(r.premiumUuid) != null) {
                skipped++;
                continue;
            }
            Account a = new Account();
            a.type = r.premium ? AccountType.PREMIUM : AccountType.CRACKED;
            a.name = stored;
            a.nameLower = lower;
            a.premiumUuid = r.premium ? r.premiumUuid : null;
            a.serverUuid = r.serverUuid != null && st.findByServerUuid(r.serverUuid) == null ? r.serverUuid
                    : auth.pickServerUuid(st, a.type, r.name, r.premiumUuid);
            a.passwordHash = r.hash;
            if (r.hash != null && PasswordHasher.detect(r.hash) == PasswordHasher.Format.UNKNOWN) unsupported++;
            if (r.email != null && EmailService.validEmail(r.email)) a.email = r.email;
            if (r.discord != null && r.discord.matches("[0-9]{5,25}")) a.discordId = r.discord;
            a.registeredAt = r.created > 0 ? r.created : System.currentTimeMillis();
            a.lastLoginAt = r.lastSeen;
            a.lastIp = r.ip;
            try {
                st.insert(a);
                imported++;
            } catch (DuplicateKeyException e) {
                skipped++;
            }
        }
        return new Report(imported, 0, skipped, invalid, unsupported);
    }

    private static Connection connect(Source src, Path dataFolder, Settings s, ClassLoader loader, Logger log) throws Exception {
        Path libs = dataFolder.resolve("libs");
        if (src.sqlite) {
            if (!Files.exists(src.file)) throw new IllegalArgumentException("File not found: " + src.file);
            Driver d = JdbcDriverLoader.load(JdbcDriverLoader.SQLITE, libs, s.downloadDrivers, loader, log);
            Connection c = d.connect("jdbc:sqlite:" + src.file.toAbsolutePath(), new Properties());
            if (c == null) throw new SQLException("SQLite driver rejected the file");
            return c;
        }
        Driver d;
        String scheme;
        try {
            d = JdbcDriverLoader.load(JdbcDriverLoader.MYSQL, libs, s.downloadDrivers, loader, log);
            scheme = "mysql";
        } catch (StorageException e) {
            d = JdbcDriverLoader.load(JdbcDriverLoader.MARIADB, libs, s.downloadDrivers, loader, log);
            scheme = "mariadb";
        }
        Properties p = new Properties();
        p.setProperty("user", src.user);
        p.setProperty("password", src.password == null ? "" : src.password);
        Connection c = d.connect("jdbc:" + scheme + "://" + src.host + ":" + src.port + "/" + src.database + "?useSSL=false&allowPublicKeyRetrieval=true", p);
        if (c == null) throw new SQLException("Driver rejected the connection URL");
        return c;
    }

    private static Set<String> columns(ResultSetMetaData md) throws SQLException {
        Set<String> s = new HashSet<>();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase(Locale.ROOT));
        return s;
    }

    private static String str(ResultSet rs, Set<String> cols, String col) throws SQLException {
        if (!cols.contains(col)) return null;
        String v = rs.getString(col);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static long num(ResultSet rs, Set<String> cols, String col) throws SQLException {
        if (!cols.contains(col)) return 0;
        try {
            return rs.getLong(col);
        } catch (SQLException e) {
            return 0;
        }
    }
}
