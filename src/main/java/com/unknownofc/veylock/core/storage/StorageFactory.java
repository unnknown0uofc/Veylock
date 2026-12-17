// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import com.unknownofc.veylock.core.config.Settings;

import java.nio.file.Path;
import java.sql.Driver;
import java.util.Properties;
import java.util.logging.Logger;

public final class StorageFactory {
    private StorageFactory() {
    }

    public static AccountStore create(Settings s, Path dataFolder, ClassLoader pluginLoader, Logger log) throws StorageException {
        Path libs = dataFolder.resolve("libs");
        switch (s.storageType) {
            case FILE:
                return new FileAccountStore(dataFolder.resolve("data"), log);
            case SQLITE: {
                Driver d = JdbcDriverLoader.load(JdbcDriverLoader.SQLITE, libs, s.downloadDrivers, pluginLoader, log);
                Path db = dataFolder.resolve("data").resolve("accounts.db");
                try {
                    java.nio.file.Files.createDirectories(db.getParent());
                } catch (java.io.IOException e) {
                    throw new StorageException("Cannot create data folder: " + e.getMessage(), e);
                }
                return new SqlAccountStore(SqlAccountStore.Dialect.SQLITE, d, "jdbc:sqlite:" + db.toAbsolutePath(), new Properties(),
                        s.tablePrefix, 1, "SQLITE (data/accounts.db)", log);
            }
            case MYSQL:
            case MARIADB: {
                boolean maria = s.storageType == Settings.StorageType.MARIADB;
                Driver d = JdbcDriverLoader.load(maria ? JdbcDriverLoader.MARIADB : JdbcDriverLoader.MYSQL, libs, s.downloadDrivers, pluginLoader, log);
                String params = s.mysqlParameters == null || s.mysqlParameters.isBlank() ? "" : "?" + s.mysqlParameters.replaceFirst("^\\?", "");
                String url = "jdbc:" + (maria ? "mariadb" : "mysql") + "://" + s.mysqlHost + ":" + s.mysqlPort + "/" + s.mysqlDatabase + params;
                Properties p = new Properties();
                p.setProperty("user", s.mysqlUser);
                p.setProperty("password", s.mysqlPassword);
                return new SqlAccountStore(SqlAccountStore.Dialect.MYSQL, d, url, p, s.tablePrefix, s.mysqlPoolSize,
                        s.storageType + " (" + s.mysqlHost + ":" + s.mysqlPort + "/" + s.mysqlDatabase + ")", log);
            }
            default:
                throw new StorageException("Unknown storage type " + s.storageType);
        }
    }
}
