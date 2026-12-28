// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import org.apache.logging.log4j.LogManager;

import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

final class Log4jLogger extends Logger {
    private final org.apache.logging.log4j.Logger to;

    Log4jLogger(String name) {
        super(name, null);
        to = LogManager.getLogger(name);
        setLevel(Level.ALL);
    }

    @Override
    public void log(LogRecord record) {
        int level = record.getLevel().intValue();
        String text = record.getMessage();
        if (level >= Level.SEVERE.intValue()) to.error(text, record.getThrown());
        else if (level >= Level.WARNING.intValue()) to.warn(text, record.getThrown());
        else if (level >= Level.INFO.intValue()) to.info(text, record.getThrown());
        else to.debug(text, record.getThrown());
    }
}
