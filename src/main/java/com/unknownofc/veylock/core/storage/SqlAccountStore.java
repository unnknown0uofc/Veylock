// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.core.util.Json;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Logger;

public final class SqlAccountStore implements AccountStore {
    public enum Dialect { MYSQL, SQLITE }

    private static final String COLUMNS = "id, name, name_lower, server_uuid, premium_uuid, type, password_hash, xuid, registered_at, last_login_at, register_ip, last_ip, email, discord_id, extras";

    private final Dialect dialect;
    private final String table;
    private final String url;
    private final Properties props;
    private final Driver driver;
    private final int poolSize;
    private final String label;
    private final Logger log;
    private ConnectionPool pool;

    public SqlAccountStore(Dialect dialect, Driver driver, String url, Properties props, String tablePrefix, int poolSize, String label, Logger log) {
        this.dialect = dialect;
        this.driver = driver;
        this.url = url;
        this.props = props;
        this.table = tablePrefix + "accounts";
        this.poolSize = dialect == Dialect.SQLITE ? 1 : poolSize;
        this.label = label;
        this.log = log;
    }

    @Override
    public void init() throws StorageException {
        pool = new ConnectionPool(() -> {
            Connection c = driver.connect(url, props);
            if (c == null) throw new SQLException("Driver rejected URL " + url.replaceAll("password=[^&]*", "password=***"));
            if (dialect == Dialect.SQLITE) {
                try (Statement st = c.createStatement()) {
                    st.execute("PRAGMA journal_mode=WAL");
                    st.execute("PRAGMA synchronous=NORMAL");
                    st.execute("PRAGMA busy_timeout=5000");
                }
            }
            return c;
        }, poolSize);
        try {
            pool.run(c -> {
                try (Statement st = c.createStatement()) {
                    if (dialect == Dialect.MYSQL) {
                        st.executeUpdate("CREATE TABLE IF NOT EXISTS `" + table + "` ("
                                + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                                + "`name` VARCHAR(64) NOT NULL,"
                                + "`name_lower` VARCHAR(64) NULL,"
                                + "`server_uuid` CHAR(36) NOT NULL,"
                                + "`premium_uuid` CHAR(36) NULL,"
                                + "`type` VARCHAR(16) NOT NULL,"
                                + "`password_hash` VARCHAR(255) NULL,"
                                + "`xuid` VARCHAR(32) NULL,"
                                + "`registered_at` BIGINT NOT NULL DEFAULT 0,"
                                + "`last_login_at` BIGINT NOT NULL DEFAULT 0,"
                                + "`register_ip` VARCHAR(64) NULL,"
                                + "`last_ip` VARCHAR(64) NULL,"
                                + "`email` VARCHAR(254) NULL,"
                                + "`discord_id` VARCHAR(32) NULL,"
                                + "`extras` TEXT NULL,"
                                + "UNIQUE KEY `uk_" + table + "_name_lower` (`name_lower`),"
                                + "UNIQUE KEY `uk_" + table + "_server_uuid` (`server_uuid`),"
                                + "UNIQUE KEY `uk_" + table + "_premium_uuid` (`premium_uuid`),"
                                + "KEY `idx_" + table + "_register_ip` (`register_ip`),"
                                + "KEY `idx_" + table + "_email` (`email`),"
                                + "KEY `idx_" + table + "_discord_id` (`discord_id`)"
                                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
                    } else {
                        st.executeUpdate("CREATE TABLE IF NOT EXISTS " + table + " ("
                                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                                + "name TEXT NOT NULL,"
                                + "name_lower TEXT UNIQUE,"
                                + "server_uuid TEXT NOT NULL UNIQUE,"
                                + "premium_uuid TEXT UNIQUE,"
                                + "type TEXT NOT NULL,"
                                + "password_hash TEXT,"
                                + "xuid TEXT,"
                                + "registered_at INTEGER NOT NULL DEFAULT 0,"
                                + "last_login_at INTEGER NOT NULL DEFAULT 0,"
                                + "register_ip TEXT,"
                                + "last_ip TEXT,"
                                + "email TEXT,"
                                + "discord_id TEXT,"
                                + "extras TEXT)");
                        st.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_register_ip ON " + table + "(register_ip)");
                    }
                }
                return null;
            });
            pool.run(c -> {
                addColumnIfMissing(c, "email", dialect == Dialect.MYSQL ? "VARCHAR(254) NULL" : "TEXT", true);
                addColumnIfMissing(c, "discord_id", dialect == Dialect.MYSQL ? "VARCHAR(32) NULL" : "TEXT", true);
                addColumnIfMissing(c, "extras", dialect == Dialect.MYSQL ? "TEXT NULL" : "TEXT", false);
                if (dialect == Dialect.SQLITE) {
                    try (Statement st = c.createStatement()) {
                        st.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_email ON " + table + "(email)");
                        st.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_discord_id ON " + table + "(discord_id)");
                    }
                }
                return null;
            });
            log.info("Storage: connected to " + describe() + " (" + count() + " accounts)");
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    private void addColumnIfMissing(Connection c, String column, String type, boolean index) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.executeQuery(q("SELECT " + column + " FROM {t} WHERE 1=0")).close();
            return;
        } catch (SQLException missing) {
            try (Statement st = c.createStatement()) {
                if (dialect == Dialect.MYSQL) {
                    st.executeUpdate(q("ALTER TABLE {t} ADD COLUMN `" + column + "` " + type));
                    if (index) st.executeUpdate(q("ALTER TABLE {t} ADD INDEX `idx_" + table + "_" + column + "` (`" + column + "`)"));
                } else {
                    st.executeUpdate(q("ALTER TABLE {t} ADD COLUMN " + column + " " + type));
                }
            }
        }
    }

    private String q(String sql) {
        return dialect == Dialect.MYSQL ? sql.replace("{t}", "`" + table + "`") : sql.replace("{t}", table);
    }

    private Account one(String where, Object param) throws StorageException {
        try {
            return pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("SELECT " + COLUMNS + " FROM {t} WHERE " + where))) {
                    bind(ps, 1, param);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? read(rs) : null;
                    }
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public Account findById(long id) throws StorageException {
        return one("id = ?", id);
    }

    @Override
    public Account findByName(String nameLower) throws StorageException {
        return one("name_lower = ?", nameLower);
    }

    @Override
    public Account findByServerUuid(UUID uuid) throws StorageException {
        return one("server_uuid = ?", uuid.toString());
    }

    @Override
    public Account findByPremiumUuid(UUID uuid) throws StorageException {
        return one("premium_uuid = ?", uuid.toString());
    }

    @Override
    public Account insert(Account account) throws StorageException {
        try {
            return pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("INSERT INTO {t} (name, name_lower, server_uuid, premium_uuid, type, password_hash, xuid, registered_at, last_login_at, register_ip, last_ip, email, discord_id, extras) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)"),
                        Statement.RETURN_GENERATED_KEYS)) {
                    fill(ps, account);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("No generated id returned");
                        Account a = account.copy();
                        a.id = keys.getLong(1);
                        return a;
                    }
                }
            });
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    @Override
    public void update(Account account) throws StorageException {
        try {
            int n = pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("UPDATE {t} SET name=?, name_lower=?, server_uuid=?, premium_uuid=?, type=?, password_hash=?, xuid=?, registered_at=?, last_login_at=?, register_ip=?, last_ip=?, email=?, discord_id=?, extras=? WHERE id=?"))) {
                    fill(ps, account);
                    ps.setLong(15, account.id);
                    return ps.executeUpdate();
                }
            });
            if (n == 0) throw new StorageException("Account #" + account.id + " does not exist");
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    @Override
    public boolean delete(long id) throws StorageException {
        try {
            return pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("DELETE FROM {t} WHERE id=?"))) {
                    ps.setLong(1, id);
                    return ps.executeUpdate() > 0;
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public int countByRegisterIp(String ip) throws StorageException {
        if (ip == null) return 0;
        String net = Account.network(ip);
        boolean prefix = !net.equals(ip);
        try {
            return pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("SELECT COUNT(*) FROM {t} WHERE register_ip" + (prefix ? " LIKE ?" : "=?")))) {
                    ps.setString(1, prefix ? net + "%" : ip);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getInt(1) : 0;
                    }
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public long count() throws StorageException {
        try {
            return pool.run(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(q("SELECT COUNT(*) FROM {t}"))) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public int countByEmail(String email) throws StorageException {
        if (email == null) return 0;
        try {
            return pool.run(c -> {
                try (PreparedStatement ps = c.prepareStatement(q("SELECT COUNT(*) FROM {t} WHERE LOWER(email)=?"))) {
                    ps.setString(1, email.toLowerCase(Locale.ROOT));
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getInt(1) : 0;
                    }
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public List<Account> findByDiscordId(String discordId) throws StorageException {
        if (discordId == null) return new ArrayList<>();
        try {
            return pool.run(c -> {
                List<Account> out = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(q("SELECT " + COLUMNS + " FROM {t} WHERE discord_id=?"))) {
                    ps.setString(1, discordId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) out.add(read(rs));
                    }
                }
                return out;
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public List<Account> findByAddress(String ip, int limit) throws StorageException {
        if (ip == null) return new ArrayList<>();
        try {
            return pool.run(c -> {
                List<Account> out = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(q("SELECT " + COLUMNS + " FROM {t} WHERE last_ip=? OR register_ip=? ORDER BY last_login_at DESC LIMIT " + Math.max(1, limit)))) {
                    ps.setString(1, ip);
                    ps.setString(2, ip);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) out.add(read(rs));
                    }
                }
                return out;
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public List<Account> findByNames(Collection<String> nameLowers) throws StorageException {
        List<String> all = new ArrayList<>(nameLowers);
        List<Account> out = new ArrayList<>();
        for (int from = 0; from < all.size(); from += 100) {
            List<String> chunk = all.subList(from, Math.min(all.size(), from + 100));
            String marks = String.join(",", Collections.nCopies(chunk.size(), "?"));
            try {
                out.addAll(pool.run(c -> {
                    List<Account> part = new ArrayList<>();
                    try (PreparedStatement ps = c.prepareStatement(q("SELECT " + COLUMNS + " FROM {t} WHERE name_lower IN (" + marks + ")"))) {
                        for (int i = 0; i < chunk.size(); i++) ps.setString(i + 1, chunk.get(i));
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) part.add(read(rs));
                        }
                    }
                    return part;
                }));
            } catch (SQLException e) {
                throw new StorageException("Database error: " + e.getMessage(), e);
            }
        }
        return out;
    }

    @Override
    public List<Account> listAll() throws StorageException {
        try {
            return pool.run(c -> {
                List<Account> out = new ArrayList<>();
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(q("SELECT " + COLUMNS + " FROM {t} ORDER BY id"))) {
                    while (rs.next()) out.add(read(rs));
                }
                return out;
            });
        } catch (SQLException e) {
            throw new StorageException("Database error: " + e.getMessage(), e);
        }
    }

    private static void bind(PreparedStatement ps, int i, Object v) throws SQLException {
        if (v instanceof Long l) ps.setLong(i, l);
        else ps.setString(i, (String) v);
    }

    private static void fill(PreparedStatement ps, Account a) throws SQLException {
        ps.setString(1, a.name);
        setNullable(ps, 2, a.nameLower);
        ps.setString(3, a.serverUuid.toString());
        setNullable(ps, 4, a.premiumUuid == null ? null : a.premiumUuid.toString());
        ps.setString(5, a.type.name());
        setNullable(ps, 6, a.passwordHash);
        setNullable(ps, 7, a.xuid);
        ps.setLong(8, a.registeredAt);
        ps.setLong(9, a.lastLoginAt);
        setNullable(ps, 10, a.registerIp);
        setNullable(ps, 11, a.lastIp);
        setNullable(ps, 12, a.email);
        setNullable(ps, 13, a.discordId);
        setNullable(ps, 14, a.extras().isEmpty() ? null : Json.write(a.extras()));
    }

    private static void setNullable(PreparedStatement ps, int i, String v) throws SQLException {
        if (v == null) ps.setNull(i, Types.VARCHAR);
        else ps.setString(i, v);
    }

    private static Account read(ResultSet rs) throws SQLException {
        Account a = new Account();
        a.id = rs.getLong("id");
        a.name = rs.getString("name");
        a.nameLower = rs.getString("name_lower");
        a.serverUuid = UuidUtil.parse(rs.getString("server_uuid"));
        a.premiumUuid = UuidUtil.parse(rs.getString("premium_uuid"));
        a.type = AccountType.valueOf(rs.getString("type"));
        a.passwordHash = rs.getString("password_hash");
        a.xuid = rs.getString("xuid");
        a.registeredAt = rs.getLong("registered_at");
        a.lastLoginAt = rs.getLong("last_login_at");
        a.registerIp = rs.getString("register_ip");
        a.lastIp = rs.getString("last_ip");
        a.email = rs.getString("email");
        a.discordId = rs.getString("discord_id");
        String extras = rs.getString("extras");
        if (extras != null && !extras.isBlank()) {
            try {
                a.extras(Json.parseObject(extras));
            } catch (IllegalArgumentException e) {
                throw new SQLException("Damaged 'extras' value of account #" + a.id, e);
            }
        }
        return a;
    }

    private static StorageException translate(SQLException e) {
        String state = e.getSQLState();
        String msg = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        boolean dup = (state != null && state.startsWith("23")) || e.getErrorCode() == 19 || msg.contains("unique") || msg.contains("duplicate");
        if (dup) {
            if (msg.contains("premium_uuid")) return new DuplicateKeyException("premium_uuid");
            if (msg.contains("server_uuid")) return new DuplicateKeyException("server_uuid");
            if (msg.contains("name_lower")) return new DuplicateKeyException("name");
            return new DuplicateKeyException("unknown");
        }
        return new StorageException("Database error: " + e.getMessage(), e);
    }

    @Override
    public String describe() {
        return label;
    }

    @Override
    public void close() {
        if (pool != null) pool.close();
    }
}
