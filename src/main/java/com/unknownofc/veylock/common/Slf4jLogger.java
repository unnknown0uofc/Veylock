// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import org.slf4j.Logger;

import java.util.logging.Level;
import java.util.logging.LogRecord;

public final class Slf4jLogger extends java.util.logging.Logger {
    private final Logger target;

    public Slf4jLogger(Logger target) {
        super("Veylock", null);
        this.target = target;
    }

    @Override
    public boolean isLoggable(Level level) {
        return level.intValue() >= Level.INFO.intValue() || target.isDebugEnabled();
    }

    @Override
    public void log(LogRecord r) {
        if (r == null || !isLoggable(r.getLevel())) return;
        String msg = String.valueOf(r.getMessage());
        Throwable t = r.getThrown();
        int level = r.getLevel().intValue();
        if (level >= Level.SEVERE.intValue()) {
            if (t != null) target.error(msg, t);
            else target.error(msg);
        } else if (level >= Level.WARNING.intValue()) {
            if (t != null) target.warn(msg, t);
            else target.warn(msg);
        } else if (level >= Level.INFO.intValue()) {
            target.info(msg);
        } else {
            target.debug(msg);
        }
    }
}
