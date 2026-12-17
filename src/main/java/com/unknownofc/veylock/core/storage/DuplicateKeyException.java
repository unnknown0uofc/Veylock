// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

public class DuplicateKeyException extends StorageException {
    private final String field;

    public DuplicateKeyException(String field) {
        super("Duplicate value for " + field);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
