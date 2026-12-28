// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.common.LogFilter;
import com.unknownofc.veylock.core.config.Settings;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.message.Message;

import java.util.function.Predicate;
import java.util.function.Supplier;

final class OldLogFilter extends LogFilter {
    private OldLogFilter(Supplier<Settings> settings, Predicate<String> waiting) {
        super(settings, waiting);
    }

    static void hook(Supplier<Settings> settings, Predicate<String> waiting, java.util.logging.Logger log) {
        try {
            install(new OldLogFilter(settings, waiting), log);
        } catch (LinkageError e) {
            log.warning("Could not hide passwords from the console log (" + e + "). Commands still work.");
        }
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        return decide(msg);
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return decide(msg == null ? null : String.valueOf(msg));
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return decide(msg == null ? null : msg.getFormattedMessage());
    }
}
