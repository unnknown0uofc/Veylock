// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import java.util.Locale;
import java.util.UUID;

public interface Sender {
    UUID uuid();

    String name();

    boolean hasPermission(String permission);

    void send(String miniMessage);

    Locale locale();
}
