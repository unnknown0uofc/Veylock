// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Driver;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.logging.Logger;

public final class JdbcDriverLoader {
    public record Artifact(String group, String artifact, String version, String driverClass) {
        String fileName() {
            return artifact + "-" + version + ".jar";
        }

        String url(String ext) {
            return "https://repo1.maven.org/maven2/" + group.replace('.', '/') + "/" + artifact + "/" + version + "/" + artifact + "-" + version + ext;
        }
    }

    public static final Artifact MYSQL = new Artifact("com.mysql", "mysql-connector-j", "8.4.0", "com.mysql.cj.jdbc.Driver");
    public static final Artifact MARIADB = new Artifact("org.mariadb.jdbc", "mariadb-java-client", "3.4.1", "org.mariadb.jdbc.Driver");
    public static final Artifact SQLITE = new Artifact("org.xerial", "sqlite-jdbc", "3.50.3.0", "org.sqlite.JDBC");

    private JdbcDriverLoader() {
    }

    public static Driver load(Artifact a, Path libs, boolean download, ClassLoader pluginLoader, Logger log) throws StorageException {
        for (ClassLoader cl : new ClassLoader[]{pluginLoader, Thread.currentThread().getContextClassLoader()}) {
            if (cl == null) continue;
            try {
                Class<?> c = Class.forName(a.driverClass, true, cl);
                return (Driver) c.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }
        }
        try {
            Files.createDirectories(libs);
        } catch (IOException e) {
            throw new StorageException("Cannot create " + libs + ": " + e.getMessage(), e);
        }

        Path jar = findLocal(libs, a.artifact);

        if (jar == null) {
            if (!download) {
                throw new StorageException("JDBC driver " + a.driverClass + " not found. Put " + a.fileName()
                        + " into " + libs + " or enable storage.download-drivers");
            }
            jar = libs.resolve(a.fileName());
            log.info("Downloading database driver " + a.fileName() + " from Maven Central (one time)...");
            downloadVerified(a, jar);
        }
        try {
            URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, JdbcDriverLoader.class.getClassLoader());
            Class<?> c = Class.forName(a.driverClass, true, loader);
            return (Driver) c.getDeclaredConstructor().newInstance();
        } catch (Exception | LinkageError e) {
            throw new StorageException("Could not load driver from " + jar.getFileName() + ": " + e, e);
        }
    }

    private static Path findLocal(Path libs, String artifact) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(libs, "*.jar")) {
            for (Path p : ds) {
                if (p.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(artifact.toLowerCase(Locale.ROOT))) return p;
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static void downloadVerified(Artifact a, Path target) throws StorageException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        try {
            String expectedSha1 = http.send(HttpRequest.newBuilder(URI.create(a.url(".jar.sha1"))).timeout(Duration.ofSeconds(20)).build(),
                    HttpResponse.BodyHandlers.ofString()).body().trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
            if (!expectedSha1.matches("[0-9a-f]{40}")) throw new IOException("bad checksum file");
            HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(URI.create(a.url(".jar"))).timeout(Duration.ofSeconds(120)).build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode());
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            try (InputStream in = res.body(); var out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    sha1.update(buf, 0, n);
                    out.write(buf, 0, n);
                }
            }
            String actual = HexFormat.of().formatHex(sha1.digest());
            if (!actual.equals(expectedSha1)) throw new IOException("checksum mismatch (expected " + expectedSha1 + ", got " + actual + ")");
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new StorageException("Could not download " + a.fileName() + " (" + e.getMessage() + "). Download it manually from "
                    + a.url(".jar") + " into " + target.getParent(), e);
        }
    }
}
