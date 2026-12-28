// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.core.util.Json;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

public final class FileAccountStore implements AccountStore {
    private static final int COMPACT_AFTER = 5000;

    private final Path snapshot;
    private final Path journal;
    private final Logger log;

    private final Map<Long, Account> byId = new HashMap<>();
    private final Map<String, Long> byName = new HashMap<>();
    private final Map<UUID, Long> byServerUuid = new HashMap<>();
    private final Map<UUID, Long> byPremiumUuid = new HashMap<>();
    private final Map<String, Integer> registerIpCount = new HashMap<>();
    private final Map<String, Integer> emailCount = new HashMap<>();
    private final Map<String, java.util.Set<Long>> byDiscord = new HashMap<>();
    private long nextId = 1;
    private int journalOps;
    private Writer journalWriter;
    private FileOutputStream journalStream;

    public FileAccountStore(Path folder, Logger log) {
        this.snapshot = folder.resolve("accounts.json");
        this.journal = folder.resolve("accounts.journal");
        this.log = log;
    }

    @Override
    public synchronized void init() throws StorageException {
        try {
            Files.createDirectories(snapshot.getParent());
            Path tmp = snapshot.resolveSibling("accounts.json.tmp");
            Files.deleteIfExists(tmp);
            int loaded = 0, replayed = 0;
            if (Files.exists(snapshot)) {
                try (BufferedReader r = Files.newBufferedReader(snapshot, StandardCharsets.UTF_8)) {
                    String line;
                    int lineNo = 0;
                    while ((line = r.readLine()) != null) {
                        lineNo++;
                        if (line.isBlank()) continue;
                        try {
                            putInternal(fromJson(Json.parseObject(line)));
                            loaded++;
                        } catch (RuntimeException e) {
                            throw new StorageException("Corrupt line " + lineNo + " in " + snapshot.getFileName() + ": " + e.getMessage());
                        }
                    }
                }
            }
            if (Files.exists(journal)) {
                List<String> lines = Files.readAllLines(journal, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (line.isBlank()) continue;
                    try {
                        Map<String, Object> op = Json.parseObject(line);
                        String kind = Json.str(op, "op");
                        if ("u".equals(kind)) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> a = (Map<String, Object>) op.get("a");
                            Account acc = fromJson(a);
                            Account old = byId.get(acc.id);
                            if (old != null) removeIndexes(old);
                            putInternal(acc);
                        } else if ("d".equals(kind)) {
                            Account old = byId.remove(Json.num(op, "id", -1));
                            if (old != null) removeIndexes(old);
                        }
                        replayed++;
                    } catch (RuntimeException e) {
                        if (i == lines.size() - 1) log.warning("Ignoring incomplete last journal line (previous crash?)");
                        else throw new StorageException("Corrupt journal line " + (i + 1) + ": " + e.getMessage());
                    }
                }
            }
            compact();
            log.info("Storage: loaded " + loaded + " accounts" + (replayed > 0 ? " (+" + replayed + " journal changes)" : ""));
        } catch (IOException e) {
            throw new StorageException("Could not load accounts: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized Account findById(long id) {
        Account a = byId.get(id);
        return a == null ? null : a.copy();
    }

    @Override
    public synchronized Account findByName(String nameLower) {
        Long id = byName.get(nameLower);
        return id == null ? null : findById(id);
    }

    @Override
    public synchronized Account findByServerUuid(UUID uuid) {
        Long id = byServerUuid.get(uuid);
        return id == null ? null : findById(id);
    }

    @Override
    public synchronized Account findByPremiumUuid(UUID uuid) {
        Long id = byPremiumUuid.get(uuid);
        return id == null ? null : findById(id);
    }

    @Override
    public synchronized int countByEmail(String email) {
        return email == null ? 0 : emailCount.getOrDefault(email.toLowerCase(java.util.Locale.ROOT), 0);
    }

    @Override
    public synchronized List<Account> findByDiscordId(String discordId) {
        List<Account> out = new java.util.ArrayList<>();
        if (discordId == null) return out;
        for (Long id : byDiscord.getOrDefault(discordId, java.util.Set.of())) {
            Account a = byId.get(id);
            if (a != null) out.add(a.copy());
        }
        return out;
    }

    @Override
    public synchronized List<Account> findByAddress(String ip, int limit) {
        List<Account> out = new ArrayList<>();
        if (ip == null) return out;
        for (Account a : byId.values()) {
            if (ip.equals(a.lastIp) || ip.equals(a.registerIp)) out.add(a.copy());
        }
        out.sort(Comparator.comparingLong((Account a) -> a.lastLoginAt).reversed());
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    @Override
    public synchronized int countByRegisterIp(String ip) {
        return ip == null ? 0 : registerIpCount.getOrDefault(Account.network(ip), 0);
    }

    @Override
    public synchronized long count() {
        return byId.size();
    }

    @Override
    public synchronized List<Account> listAll() {
        List<Account> out = new ArrayList<>(byId.size());
        for (Account a : byId.values()) out.add(a.copy());
        out.sort(Comparator.comparingLong(a -> a.id));
        return out;
    }

    @Override
    public synchronized Account insert(Account account) throws StorageException {
        Account a = account.copy();
        a.id = nextId;
        checkUnique(a, null);
        writeJournal(upsertOp(a));
        nextId++;
        putInternal(a);
        return a.copy();
    }

    @Override
    public synchronized void update(Account account) throws StorageException {
        Account old = byId.get(account.id);
        if (old == null) throw new StorageException("Account #" + account.id + " does not exist");
        Account a = account.copy();
        checkUnique(a, old);
        writeJournal(upsertOp(a));
        removeIndexes(old);
        putInternal(a);
    }

    @Override
    public synchronized boolean delete(long id) throws StorageException {
        Account old = byId.get(id);
        if (old == null) return false;
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("op", "d");
        op.put("id", id);
        writeJournal(op);
        byId.remove(id);
        removeIndexes(old);
        return true;
    }

    private void checkUnique(Account a, Account old) throws DuplicateKeyException {
        if (a.serverUuid == null) throw new IllegalArgumentException("serverUuid is required");
        if (a.nameLower != null) {
            Long other = byName.get(a.nameLower);
            if (other != null && other != a.id) throw new DuplicateKeyException("name");
        }
        Long other = byServerUuid.get(a.serverUuid);
        if (other != null && other != a.id) throw new DuplicateKeyException("server_uuid");
        if (a.premiumUuid != null) {
            other = byPremiumUuid.get(a.premiumUuid);
            if (other != null && other != a.id) throw new DuplicateKeyException("premium_uuid");
        }
    }

    private void putInternal(Account a) {
        byId.put(a.id, a);
        if (a.nameLower != null) byName.put(a.nameLower, a.id);
        byServerUuid.put(a.serverUuid, a.id);
        if (a.premiumUuid != null) byPremiumUuid.put(a.premiumUuid, a.id);
        if (a.registerIp != null) registerIpCount.merge(Account.network(a.registerIp), 1, Integer::sum);
        if (a.email != null) emailCount.merge(a.email.toLowerCase(java.util.Locale.ROOT), 1, Integer::sum);
        if (a.discordId != null) byDiscord.computeIfAbsent(a.discordId, k -> new java.util.HashSet<>()).add(a.id);
        if (a.id >= nextId) nextId = a.id + 1;
    }

    private void removeIndexes(Account a) {
        if (a.nameLower != null) byName.remove(a.nameLower, a.id);
        byServerUuid.remove(a.serverUuid, a.id);
        if (a.premiumUuid != null) byPremiumUuid.remove(a.premiumUuid, a.id);
        if (a.registerIp != null) registerIpCount.computeIfPresent(Account.network(a.registerIp), (k, v) -> v <= 1 ? null : v - 1);
        if (a.email != null) emailCount.computeIfPresent(a.email.toLowerCase(java.util.Locale.ROOT), (k, v) -> v <= 1 ? null : v - 1);
        if (a.discordId != null) {
            java.util.Set<Long> ids = byDiscord.get(a.discordId);
            if (ids != null) {
                ids.remove(a.id);
                if (ids.isEmpty()) byDiscord.remove(a.discordId);
            }
        }
    }

    private Map<String, Object> upsertOp(Account a) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("op", "u");
        op.put("a", toJson(a));
        return op;
    }

    private void writeJournal(Map<String, Object> op) throws StorageException {
        try {
            if (journalWriter == null) openJournal(false);
            journalWriter.write(Json.write(op));
            journalWriter.write('\n');
            journalWriter.flush();
            journalStream.getChannel().force(false);
            if (++journalOps >= COMPACT_AFTER) compact();
        } catch (IOException e) {
            throw new StorageException("Could not write to " + journal.getFileName() + ": " + e.getMessage(), e);
        }
    }

    private void openJournal(boolean truncate) throws IOException {
        closeJournal();
        journalStream = new FileOutputStream(journal.toFile(), !truncate);
        journalWriter = new BufferedWriter(new OutputStreamWriter(journalStream, StandardCharsets.UTF_8));
    }

    private void closeJournal() {
        try {
            if (journalWriter != null) journalWriter.close();
        } catch (IOException ignored) {
        }
        journalWriter = null;
        journalStream = null;
    }

    public synchronized void compact() throws IOException {
        Path tmp = snapshot.resolveSibling("accounts.json.tmp");
        List<Account> all = new ArrayList<>(byId.values());
        all.sort(Comparator.comparingLong(a -> a.id));
        try (FileOutputStream fos = new FileOutputStream(tmp.toFile());
             Writer w = new BufferedWriter(new OutputStreamWriter(fos, StandardCharsets.UTF_8))) {
            for (Account a : all) {
                w.write(Json.write(toJson(a)));
                w.write('\n');
            }
            w.flush();
            fos.getChannel().force(true);
        }
        try {
            Files.move(tmp, snapshot, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, snapshot, StandardCopyOption.REPLACE_EXISTING);
        }
        openJournal(true);
        journalOps = 0;
    }

    static Map<String, Object> toJson(Account a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.id);
        m.put("n", a.name);
        m.put("nl", a.nameLower);
        m.put("su", a.serverUuid.toString());
        m.put("pu", a.premiumUuid == null ? null : a.premiumUuid.toString());
        m.put("t", a.type.name());
        m.put("ph", a.passwordHash);
        m.put("x", a.xuid);
        m.put("ra", a.registeredAt);
        m.put("la", a.lastLoginAt);
        m.put("ri", a.registerIp);
        m.put("li", a.lastIp);
        if (a.email != null) m.put("em", a.email);
        if (a.discordId != null) m.put("dc", a.discordId);
        if (!a.extras().isEmpty()) m.put("ex", a.extras());
        return m;
    }

    static Account fromJson(Map<String, Object> m) {
        Account a = new Account();
        a.id = Json.num(m, "id", -1);
        if (a.id <= 0) throw new IllegalArgumentException("missing id");
        a.name = Json.str(m, "n");
        a.nameLower = Json.str(m, "nl");
        a.serverUuid = UuidUtil.parse(Json.str(m, "su"));
        if (a.serverUuid == null) throw new IllegalArgumentException("missing server uuid");
        a.premiumUuid = UuidUtil.parse(Json.str(m, "pu"));
        a.type = AccountType.valueOf(Json.str(m, "t"));
        a.passwordHash = Json.str(m, "ph");
        a.xuid = Json.str(m, "x");
        a.registeredAt = Json.num(m, "ra", 0);
        a.lastLoginAt = Json.num(m, "la", 0);
        a.registerIp = Json.str(m, "ri");
        a.lastIp = Json.str(m, "li");
        a.email = Json.str(m, "em");
        a.discordId = Json.str(m, "dc");
        if (m.get("ex") instanceof Map<?, ?> ex) a.extras(Json.object(ex));
        if (a.name == null) a.name = a.nameLower != null ? a.nameLower : "?";
        return a;
    }

    @Override
    public String describe() {
        return "FILE (" + snapshot.getParent().getFileName() + "/accounts.json)";
    }

    @Override
    public synchronized void close() {
        try {
            if (journalWriter != null) compact();
        } catch (IOException e) {
            log.warning("Could not compact accounts on shutdown (journal kept, nothing lost): " + e.getMessage());
        }
        closeJournal();
    }
}
