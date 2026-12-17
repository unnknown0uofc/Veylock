// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import org.slf4j.Logger;

import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

final class JulBridge {
    private JulBridge() {
    }

    static java.util.logging.Logger create(Logger slf4j) {
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("Veylock-" + UUID.randomUUID());
        jul.setUseParentHandlers(false);
        jul.setLevel(Level.INFO);
        jul.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                if (r == null) return;
                String msg = String.valueOf(r.getMessage());
                Throwable t = r.getThrown();
                int lvl = r.getLevel().intValue();
                if (lvl >= Level.SEVERE.intValue()) {
                    if (t != null) slf4j.error(msg, t);
                    else slf4j.error(msg);
                } else if (lvl >= Level.WARNING.intValue()) {
                    if (t != null) slf4j.warn(msg, t);
                    else slf4j.warn(msg);
                } else if (lvl >= Level.INFO.intValue()) {
                    slf4j.info(msg);
                } else {
                    slf4j.debug(msg);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return jul;
    }
}
