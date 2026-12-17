// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

final class LogFilter extends AbstractFilter {
    private static final Set<String> SENSITIVE = Set.of("login", "l", "log", "register", "reg", "changepassword", "changepass",
            "unregister", "cracked", "veylock:login", "veylock:l", "veylock:log", "veylock:register", "veylock:reg",
            "veylock:changepassword", "veylock:changepass", "veylock:unregister", "veylock:cracked", "email", "veylock:email");

    static void install(Logger log) {
        try {
            ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).addFilter(new LogFilter());
        } catch (Throwable t) {
            log.warning("Could not hide passwords from the console log (" + t + "). Commands still work.");
        }
    }

    static boolean sensitive(String line) {
        if (line == null) return false;
        String lower = line.toLowerCase(Locale.ROOT);
        int i = lower.indexOf("issued server command: /");
        if (i < 0) return false;
        String cmd = lower.substring(i + "issued server command: /".length()).trim();
        int space = cmd.indexOf(' ');
        String root = space < 0 ? cmd : cmd.substring(0, space);
        if (SENSITIVE.contains(root)) return true;

        return (root.equals("veylock") || root.equals("vlock") || root.equals("veylock:veylock") || root.equals("veylock:vlock"))
                && (cmd.contains(" setpassword ") || cmd.contains(" email "));
    }

    @Override
    public Filter.Result filter(LogEvent event) {
        if (event == null) return Filter.Result.NEUTRAL;
        Message m = event.getMessage();
        return m != null && sensitive(m.getFormattedMessage()) ? Filter.Result.DENY : Filter.Result.NEUTRAL;
    }
}
