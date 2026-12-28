// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.core.config.Settings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

public class LogFilter extends AbstractFilter {
    private static final String[] MARKS = {"issued server command: /", "-> executed command /"};
    private static final Set<String> SENSITIVE = Set.of("login", "l", "log", "register", "reg", "changepassword", "changepass",
            "unregister", "cracked", "email", "2fa", "twofactor");

    private final Supplier<Settings> settings;
    private final Predicate<String> waiting;

    protected LogFilter(Supplier<Settings> settings, Predicate<String> waiting) {
        this.settings = settings;
        this.waiting = waiting;
    }

    public static void install(Supplier<Settings> settings, Predicate<String> waiting, Logger log) {
        install(new LogFilter(settings, waiting), log);
    }

    protected static void install(LogFilter filter, Logger log) {
        try {
            ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).addFilter(filter);
        } catch (Throwable t) {
            log.warning("Could not hide passwords from the console log (" + t + "). Commands still work.");
        }
    }

    protected final Filter.Result decide(String line) {
        return sensitive(line) ? Filter.Result.DENY : Filter.Result.NEUTRAL;
    }

    final boolean sensitive(String line) {
        if (line == null) return false;
        for (String mark : MARKS) {
            int at = line.indexOf(mark);
            if (at >= 0) return secret(line.substring(at + mark.length()).trim().toLowerCase(Locale.ROOT)) || notLoggedIn(line.substring(0, at));
        }
        return false;
    }

    private boolean secret(String command) {
        int space = command.indexOf(' ');
        String root = space < 0 ? command : command.substring(0, space);
        root = root.substring(root.indexOf(':') + 1);
        if (SENSITIVE.contains(root)) return true;
        Settings s = settings.get();
        if (s != null && (s.loginAliases.contains(root) || s.registerAliases.contains(root))) return true;
        return (root.equals("veylock") || root.equals("vlock"))
                && (command.contains(" setpassword ") || command.contains(" register ") || command.contains(" email ") || command.contains(" import "));
    }

    private boolean notLoggedIn(String who) {
        for (String word : who.split(" ")) if (!word.isEmpty() && word.length() <= 16 && waiting.test(word)) return true;
        return false;
    }

    @Override
    public Filter.Result filter(LogEvent event) {
        if (event == null) return Filter.Result.NEUTRAL;
        try {
            Message m = event.getMessage();
            return m == null ? Filter.Result.NEUTRAL : decide(m.getFormattedMessage());
        } catch (RuntimeException e) {
            return Filter.Result.NEUTRAL;
        }
    }
}
