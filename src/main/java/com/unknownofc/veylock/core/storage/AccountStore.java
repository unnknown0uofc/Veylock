// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AccountStore extends AutoCloseable {
    void init() throws StorageException;

    Account findById(long id) throws StorageException;

    Account findByName(String nameLower) throws StorageException;

    Account findByServerUuid(UUID uuid) throws StorageException;

    Account findByPremiumUuid(UUID uuid) throws StorageException;

    Account insert(Account account) throws StorageException;

    void update(Account account) throws StorageException;

    boolean delete(long id) throws StorageException;

    int countByRegisterIp(String ip) throws StorageException;

    long count() throws StorageException;

    List<Account> listAll() throws StorageException;

    int countByEmail(String email) throws StorageException;

    List<Account> findByDiscordId(String discordId) throws StorageException;

    List<Account> findByAddress(String ip, int limit) throws StorageException;

    default List<Account> findByNames(Collection<String> nameLowers) throws StorageException {
        List<Account> out = new ArrayList<>();
        for (String n : nameLowers) {
            Account a = findByName(n);
            if (a != null) out.add(a);
        }
        return out;
    }

    String describe();

    @Override
    void close();
}
