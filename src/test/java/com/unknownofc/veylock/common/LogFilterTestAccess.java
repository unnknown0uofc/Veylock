// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

public final class LogFilterTestAccess {
    public static boolean sensitive(String line) {
        return new LogFilter(() -> null, name -> name.equals("+Waiting")).sensitive(line);
    }
}
