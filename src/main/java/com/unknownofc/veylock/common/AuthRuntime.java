// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.auth.TwoFactorService;
import com.unknownofc.veylock.core.config.Messages;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.PasswordHasher;
import com.unknownofc.veylock.core.migrate.Importer;
import com.unknownofc.veylock.core.mojang.MojangClient;
import com.unknownofc.veylock.core.storage.Account;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class AuthRuntime implements VeylockApi {
    public static final String ADMIN_PERMISSION = "veylock.admin";
    public static final String NOTIFY_PERMISSION = "veylock.notify";
    public static final String AUTHOR = "unknown";
    public static final String WEBSITE = "https://unknownofc.com/";
    public static final List<String> ADMIN_SUBCOMMANDS = List.of("info", "lookup", "stats", "register", "setpassword", "unregister", "forcelogin",
            "setpremium", "setcracked", "rename", "release", "unlock", "alts", "2fa", "email", "discord", "import", "reload");
    public static final List<String> PLAYER_COMMANDS = List.of("login", "register", "changepassword", "logout", "unregister",
            "premium", "cracked", "email", "discord", "2fa", "account");
    public static final String REQUIRE_2FA_PERMISSION = "veylock.2fa.required";
    private static final String UPDATE_PAGE = com.unknownofc.veylock.core.net.UpdateChecker.PAGE;

    public static String adminPermission(String sub) {
        return ADMIN_PERMISSION + "." + sub;
    }

    public static String commandPermission(String command) {
        return "veylock.command." + command;
    }

    public static boolean canUseAdmin(Sender sender, String sub) {
        return sender.hasPermission(ADMIN_PERMISSION) || sender.hasPermission(adminPermission(sub));
    }

    public static boolean isAnyAdmin(Sender sender) {
        if (sender.hasPermission(ADMIN_PERMISSION)) return true;
        for (String sub : ADMIN_SUBCOMMANDS) if (sender.hasPermission(adminPermission(sub))) return true;
        return false;
    }
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final VeylockCore core;
    private final PlatformAdapter adapter;
    private final ClassLoader classLoader;
    private final Windows windows = new Windows(this);

    public AuthRuntime(VeylockCore core, PlatformAdapter adapter, ClassLoader classLoader) {
        this.core = core;
        this.adapter = adapter;
        this.classLoader = classLoader;
        core.auth().notifier(this::notifyAdmins);
        if (core.discordLinks() != null) {
            core.discordLinks().listener((player, account, discordName) -> {
                AuthSession s = auth().session(player);
                if (s != null) adapter.send(player, msg(s, "discord-linked", "discord", discordName));
            });
        }
        if (core.twoFactor() != null) {
            core.twoFactor().listener((session, result) -> {
                var finisher = session.finisher();
                if (finisher != null) finisher.accept(result);
                else apply(session, result);
            });
        }
    }

    public Windows windows() {
        return windows;
    }

    public void notifyAdmins(String key, Object... args) {
        Settings s = settings();
        boolean on = switch (key) {
            case "notify-lockout", "notify-2fa-denied", "notify-2fa-recovery" -> s.notifyLockouts;
            case "notify-lookalike" -> s.notifyLookalikes;
            case "notify-name-moved", "notify-name-released", "notify-premium-merged" -> s.notifyNameChanges;
            case "notify-register" -> s.notifyRegistrations;
            case "notify-premium-unverified" -> s.notifyPremiumVerification;
            case "notify-password-recovered" -> s.notifyPasswordRecovery;
            default -> true;
        };
        if (on) adapter.notifyAdmins(msgDefault(key, args));
    }

    public VeylockCore core() {
        return core;
    }

    public AuthService auth() {
        return core.auth();
    }

    private Settings settings() {
        return core.settings();
    }

    public String lang(AuthSession s) {
        Locale l = adapter.locale(s.uuid);
        if (l != null) s.locale(l);
        return core.messages().languageFor(s.locale(), s.bedrock);
    }

    public String msg(AuthSession s, String key, Object... args) {
        return core.messages().format(lang(s), key, withPlayer(args, s.name));
    }

    public String plain(AuthSession s, String key, Object... args) {
        return core.messages().plain(lang(s), key, withPlayer(args, s.name));
    }

    private Object[] noticeArgs(AuthSession s) {
        return new Object[]{"offline", auth().offlineName(auth().baseName(s.name))};
    }

    public String notice(AuthSession s, String key) {
        return plain(s, key, noticeArgs(s));
    }

    public String msgDefault(String key, Object... args) {
        return core.messages().format(core.messages().defaultLanguage(), key, args);
    }

    public String msg(Sender sender, String key, Object... args) {
        Messages m = core.messages();
        return m.format(m.languageFor(sender.locale(), false), key, args);
    }

    private static Object[] withPlayer(Object[] args, String player) {
        Object[] out = Arrays.copyOf(args, args.length + 2);
        out[args.length] = "player";
        out[args.length + 1] = player;
        return out;
    }

    public String rejoinHint(LoginContext login) {
        Settings st = settings();
        if (!st.offlinePrefixEnabled && !st.allowCrackedOnPremiumNames || !login.canRejoinOffline()) return null;
        return msgDefault("kick-rejoin-offline", "player", login.typedName, "offline", auth().offlineName(login.typedName), "seconds", st.secondAttemptSeconds);
    }

    public String promptKey(AuthSession s) {
        return switch (s.state()) {
            case NEED_LOGIN -> "login-prompt";
            case NEED_SECOND_FACTOR -> "2fa-prompt-app";
            case NEED_SECOND_FACTOR_SETUP -> "2fa-required";
            default -> settings().confirmPassword ? "register-prompt" : "register-prompt-single";
        };
    }

    public String prompt(AuthSession s) {
        AuthResult p = s.prompt();
        if (s.state() == AuthState.NEED_SECOND_FACTOR && p != null) return msg(s, p.key(), p.args());
        return msg(s, promptKey(s));
    }

    public String visualKey(AuthSession s) {
        if (s == null) return "register";
        return switch (s.state()) {
            case NEED_LOGIN -> "login";
            case NEED_SECOND_FACTOR -> "2fa";
            case NEED_SECOND_FACTOR_SETUP -> "2fa-setup";
            default -> "register";
        };
    }

    public void joined(AuthSession s) {
        if (s.isAuthenticated()) {
            LoginMethod m = s.method();
            AuthResult outcome = s.outcome();
            if (outcome != null) adapter.send(s.uuid, msg(s, outcome.key(), outcome.args()));
            else if (m == LoginMethod.PREMIUM_AUTO) adapter.send(s.uuid, msg(s, "welcome-premium"));
            else if (m == LoginMethod.BEDROCK_AUTO) adapter.send(s.uuid, msg(s, "welcome-bedrock"));
            else if (m == LoginMethod.SESSION) adapter.send(s.uuid, msg(s, "welcome-session"));
            if (!requireSetup(s)) welcome(s);
        } else {
            s.lastReminder = System.currentTimeMillis();
            adapter.onLocked(s);
            if (s.state() == AuthState.NEED_SECOND_FACTOR) secondStep(s);
            else adapter.send(s.uuid, prompt(s));
        }
        if (!s.noticesShown()) for (String notice : s.notices()) adapter.send(s.uuid, msg(s, notice, noticeArgs(s)));
    }

    public boolean needsSecondFactorSetup(AuthSession s) {
        if (!settings().twoFactorEnabled || s.secondFactor() || s.accountId() == null || s.method() == LoginMethod.ADMIN_FORCE) return false;
        if (!core.twoFactor().askedFor(s.type()) || !adapter.granted(s.uuid, REQUIRE_2FA_PERMISSION)) return false;
        return s.requireSecondFactorSetup();
    }

    private boolean requireSetup(AuthSession s) {
        if (!needsSecondFactorSetup(s)) return false;
        s.lastReminder = System.currentTimeMillis();
        adapter.onLocked(s);
        Windows.View view = settings().loginWindow ? adapter.view(s) : null;
        if (view != null) windows.open(s, view);
        else adapter.send(s.uuid, prompt(s));
        return true;
    }

    private void secondStep(AuthSession s) {
        if (!s.startSecondFactor()) {
            adapter.send(s.uuid, prompt(s));
            return;
        }
        ask(s);
    }

    private void ask(AuthSession s) {
        core.twoFactor().begin(s).whenComplete((r, err) -> {
            if (err != null || r == null) {
                adapter.send(s.uuid, msg(s, "error-storage"));
                return;
            }
            if (r.action() == AuthResult.Action.STEP) s.prompt(r);
            if (r.action() == AuthResult.Action.AUTHENTICATED || r.action() == AuthResult.Action.KICK) apply(s, r);
            else adapter.send(s.uuid, msg(s, r.key(), r.args()));
        });
    }

    private void welcome(AuthSession s) {
        Settings st = settings();
        boolean typed = s.method() == LoginMethod.PASSWORD || s.method() == LoginMethod.EMAIL_RECOVERY;
        if (typed && st.lastLoginNotice && s.previousLoginAt() > 0) {
            adapter.send(s.uuid, msg(s, "last-login", "date", DATE.format(Instant.ofEpochMilli(s.previousLoginAt())),
                    "ip", s.previousIp() == null ? "-" : s.previousIp()));
        }
        if (s.method() == LoginMethod.PASSWORD && st.emailReminder && core.email().enabled() && s.type() == AccountType.CRACKED) {
            auth().findAccount("#" + s.accountId()).thenAccept(a -> {
                if (a != null && a.email == null) adapter.send(s.uuid, msg(s, "email-reminder"));
            });
        }
        String newer = core.updates() == null ? null : core.updates().newer();
        if (newer != null && st.updateCheck && adapter.granted(s.uuid, NOTIFY_PERMISSION)) {
            adapter.send(s.uuid, msg(s, "admin-update", "version", newer, "link", UPDATE_PAGE));
        }
    }

    private void checkUpdates(long now) {
        if (!settings().updateCheck || core.updates() == null) return;
        CompletableFuture<String> f = core.updates().tick(now);
        if (f != null) f.thenAccept(v -> {
            if (v == null) return;
            core.log().info("Version " + v + " is available (you use " + VeylockCore.VERSION + "): " + UPDATE_PAGE);
            adapter.notifyAdmins(msgDefault("admin-update", "version", v, "link", UPDATE_PAGE));
        });
    }

    public void tick() {
        core.tick();
        Settings st = settings();
        long now = System.currentTimeMillis();
        checkUpdates(now);
        for (AuthSession s : new ArrayList<>(auth().sessions())) {
            if (!adapter.isOnline(s.uuid)) {
                if (now - s.joinedAt > 60_000) auth().closeSession(s);
                continue;
            }
            if (s.isAuthenticated()) continue;
            var finisher = s.finisher();
            if (s.secondsLeft(st.loginTimeoutSeconds) <= 0) {
                if (finisher != null) finisher.accept(AuthResult.kick("kick-timeout"));
                else adapter.kick(s.uuid, msg(s, "kick-timeout"));
                continue;
            }
            if (finisher != null) continue;
            if (now - Math.max(s.lastReminder, s.joinedAt) >= st.reminderSeconds * 1000L) {
                s.lastReminder = now;
                adapter.send(s.uuid, prompt(s));
            }
        }
    }

    public void playerCommand(String command, UUID player, String[] args) {
        AuthSession s = auth().session(player);
        if (s == null) {
            adapter.send(player, msgDefault("kick-internal"));
            return;
        }
        if (!adapter.allowed(player, commandPermission(command))) {
            adapter.send(player, msg(s, "no-permission"));
            return;
        }
        Settings st = settings();
        CompletableFuture<AuthResult> f;
        switch (command) {
            case "email":
                f = emailCommand(s, args);
                if (f == null) return;
                break;
            case "discord":
                f = discordCommand(s, args);
                if (f == null) return;
                break;
            case "2fa":
                f = twoFactorCommand(s, args);
                if (f == null) return;
                break;
            case "account": {
                Windows.View view = s.isAuthenticated() ? adapter.view(s) : null;
                if (view != null) windows.menu(s, view, null);
                else adapter.send(player, msg(s, s.isAuthenticated() ? "account-commands" : "not-logged-in"));
                return;
            }
            case "login":
                if (args.length < 1) {
                    adapter.send(player, msg(s, "usage-login"));
                    return;
                }
                f = auth().login(s, args[0]);
                break;
            case "register":
                if (args.length < (st.confirmPassword ? 2 : 1)) {
                    adapter.send(player, msg(s, st.confirmPassword ? "usage-register" : "usage-register-single"));
                    return;
                }
                f = auth().register(s, args[0], st.confirmPassword ? args[1] : args[0]);
                break;
            case "changepassword":
                if (args.length < 2) {
                    adapter.send(player, msg(s, "usage-changepassword"));
                    return;
                }
                f = auth().changePassword(s, args[0], args[1]);
                break;
            case "unregister":
                if (args.length < 1) {
                    adapter.send(player, msg(s, "usage-unregister"));
                    return;
                }
                f = auth().unregister(s, args[0]);
                break;
            case "logout":
                f = CompletableFuture.completedFuture(auth().logout(s));
                break;
            case "premium":
                f = auth().requestPremium(s, args.length > 0 && args[0].equalsIgnoreCase("confirm"));
                break;
            case "cracked":
                if (args.length < (st.confirmPassword ? 2 : 1)) {
                    adapter.send(player, msg(s, "usage-cracked"));
                    return;
                }
                f = auth().toCracked(s, args[0], st.confirmPassword ? args[1] : args[0]);
                break;
            default:
                return;
        }
        f.whenComplete((res, err) -> {
            if (err != null || res == null) {
                core.log().log(Level.WARNING, "Command " + command + " failed for " + s.name, err);
                adapter.send(player, msg(s, "error-storage"));
                return;
            }
            apply(s, res);
        });
    }

    private CompletableFuture<AuthResult> emailCommand(AuthSession s, String[] args) {
        var email = core.email();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (email == null) return CompletableFuture.completedFuture(AuthResult.fail("email-disabled"));
        switch (sub) {
            case "add", "set", "link" -> {
                if (args.length < 2) break;
                return email.add(s, args[1]);
            }
            case "verify", "code", "confirm" -> {
                if (args.length < 2) break;
                return email.verify(s, args[1]);
            }
            case "remove", "unlink" -> {
                if (args.length < 2) break;
                return email.remove(s, args[1]);
            }
            case "show", "status" -> {
                return email.show(s);
            }
            case "recover", "forgot" -> {
                return email.recover(s);
            }
            case "reset" -> {
                boolean confirm = settings().confirmPassword;
                if (args.length < (confirm ? 4 : 3)) break;
                return email.reset(s, args[1], args[2], confirm ? args[3] : args[2]);
            }
            default -> {
            }
        }
        adapter.send(s.uuid, msg(s, s.isAuthenticated() ? "email-usage" : (settings().confirmPassword ? "email-usage-recover" : "email-usage-recover-single")));
        return null;
    }

    private CompletableFuture<AuthResult> twoFactorCommand(AuthSession s, String[] args) {
        var tf = core.twoFactor();
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String second = args.length > 1 ? args[1] : null;
        if (!settings().twoFactorEnabled) return CompletableFuture.completedFuture(AuthResult.fail("2fa-disabled"));
        if (s.state() == AuthState.NEED_SECOND_FACTOR) {
            if (sub.isEmpty()) adapter.send(s.uuid, prompt(s));
            else if (sub.equals("resend") || sub.equals("discord") || sub.equals("email")) ask(s);
            else return tf.verify(s, String.join("", args));
            return null;
        }
        if (s.state() == AuthState.NEED_SECOND_FACTOR_SETUP) {
            if (sub.equals("confirm")) return tf.confirmApp(s, second);
            if (sub.matches("[0-9]{6}")) return tf.confirmApp(s, sub);
            return tf.setupApp(s);
        }
        if (!s.isAuthenticated()) return CompletableFuture.completedFuture(AuthResult.fail("not-logged-in"));
        TwoFactorService.Method method = second == null ? null : TwoFactorService.Method.parse(second);
        switch (sub) {
            case "setup", "app", "on" -> {
                return tf.setupApp(s);
            }
            case "confirm" -> {
                return tf.confirmApp(s, second);
            }
            case "discord" -> {
                return tf.enableDiscord(s, second);
            }
            case "email" -> {
                return tf.enableEmail(s, second);
            }
            case "off", "disable", "remove" -> {
                if (method != null && args.length > 2) return tf.disable(s, method, args[2]);
                if (method == null && second != null) return tf.disable(s, null, second);
            }
            case "codes" -> {
                if (second != null) return tf.newRecoveryCodes(s, second);
            }
            case "", "status" -> {
                Windows.View view = sub.isEmpty() ? adapter.view(s) : null;
                if (view != null) windows.click(s, "twofactor", java.util.Map.of(), view);
                else tf.status(s).whenComplete((st, err) -> adapter.send(s.uuid, err != null ? msg(s, "error-storage")
                        : msg(s, st.enabled().isEmpty() ? "2fa-status-off" : "2fa-status-on", "methods",
                        st.enabled().toString().toLowerCase(Locale.ROOT).replaceAll("[\\[\\]]", ""), "codes", st.recoveryCodes())));
                return null;
            }
            default -> {
            }
        }
        adapter.send(s.uuid, msg(s, "2fa-usage"));
        return null;
    }

    private CompletableFuture<AuthResult> discordCommand(AuthSession s, String[] args) {
        var links = core.discordLinks();
        if (links == null) return CompletableFuture.completedFuture(AuthResult.fail("discord-disabled"));
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "link" -> links.createCode(s);
            case "unlink" -> links.unlink(s);
            case "status", "info" -> links.status(s);
            default -> {
                adapter.send(s.uuid, msg(s, "discord-usage"));
                yield null;
            }
        };
    }

    public void apply(AuthSession s, AuthResult res) {
        String m = msg(s, res.key(), res.args());
        switch (res.action()) {
            case KICK -> adapter.kick(s.uuid, m);
            case AUTHENTICATED -> adapter.run(s.uuid, () -> {
                adapter.send(s.uuid, m);
                adapter.sound(s.uuid, true);
                if (requireSetup(s)) return;
                adapter.onAuthenticated(s);
                welcome(s);
            });
            case STEP -> {
                s.lastReminder = System.currentTimeMillis();
                adapter.onLocked(s);
                secondStep(s);
            }
            default -> {
                adapter.send(s.uuid, m);
                if (!s.isAuthenticated()) adapter.sound(s.uuid, res.success());
            }
        }
    }

    public void adminCommand(Sender sender, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("about") || sub.equals("version") || !isAnyAdmin(sender)) {
            sender.send(msg(sender, "about", "version", VeylockCore.VERSION, "author", AUTHOR, "website", WEBSITE));
            return;
        }
        if (sub.equals("help")) {
            sender.send(msg(sender, "admin-help", "version", VeylockCore.VERSION));
            return;
        }
        if (!canUseAdmin(sender, sub)) {
            sender.send(msg(sender, "admin-no-permission"));
            return;
        }
        try {
            switch (sub) {
                case "reload" -> {
                    try {
                        core.reload();
                        sender.send(msg(sender, "admin-reloaded"));
                    } catch (Exception e) {
                        sender.send(msg(sender, "admin-reload-failed", "error", String.valueOf(e.getMessage())));
                    }
                }
                case "stats" -> auth().stats().whenComplete((st, err) -> {
                    if (err != null) {
                        sender.send(msg(sender, "error-storage"));
                        return;
                    }
                    sender.send(msg(sender, "admin-stats", "total", st[0], "premium", st[1], "cracked", st[2], "bedrock", st[3],
                            "online", adapter.onlineCount(), "storage", auth().store().describe()));
                });
                case "lookup" -> {
                    if (need(sender, args, 2, "/veylock lookup [name]")) return;
                    auth().mojang().lookup(args[1]).thenAccept(l -> sender.send(msg(sender, "admin-lookup", "name",
                            l.name() != null ? l.name() : args[1],
                            "status", l.status() == MojangClient.Status.PREMIUM ? "PREMIUM" : l.status() == MojangClient.Status.NOT_PREMIUM ? "NOT PREMIUM" : "ERROR",
                            "uuid", l.uuid() == null ? "" : l.uuid().toString())));
                }
                case "info" -> {
                    if (need(sender, args, 2, "/veylock info [name|uuid]")) return;
                    withAccount(sender, args[1], a -> {
                        AuthSession s = auth().session(a.serverUuid);
                        String online = s == null ? "-" : (s.isAuthenticated() ? "✔ " + s.method() : "… " + s.state());
                        sender.send(msg(sender, "admin-info", "name", a.name + (a.nameLower == null ? " (released)" : ""), "id", a.id,
                                "type", a.type, "online", online, "uuid", a.serverUuid,
                                "premium", a.premiumUuid == null ? "-" : a.premiumUuid,
                                "password", a.hasPassword() ? PasswordHasher.detect(a.passwordHash).name() : "-",
                                "registered", a.registeredAt > 0 ? DATE.format(Instant.ofEpochMilli(a.registeredAt)) : "-",
                                "lastlogin", a.lastLoginAt > 0 ? DATE.format(Instant.ofEpochMilli(a.lastLoginAt)) : "-",
                                "lastip", a.lastIp == null ? "-" : a.lastIp,
                                "email", a.email == null ? "-" : a.email,
                                "discord", a.discordId == null ? "-" : a.discordId,
                                "twofactor", core.twoFactor().describe(a)));
                    });
                }
                case "register" -> {
                    if (need(sender, args, 3, "/veylock register [name] [password]")) return;
                    auth().adminRegister(args[1], args[2]).thenAccept(r -> sender.send(msg(sender, r.key(), r.args())));
                }
                case "setpassword" -> {
                    if (need(sender, args, 3, "/veylock setpassword [name] [password]")) return;
                    withAccount(sender, args[1], a -> auth().adminSetPassword(a, args[2]).thenAccept(r -> {
                        AuthSession s = auth().session(a.serverUuid);
                        if (r.success() && s != null && s.isAuthenticated()) kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, r.key(), r.args()));
                    }));
                }
                case "unregister" -> {
                    if (need(sender, args, 2, "/veylock unregister [name]")) return;
                    withAccount(sender, args[1], a -> auth().adminDelete(a).thenAccept(ok -> {
                        kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, ok ? "admin-deleted" : "admin-not-found", "name", a.name));
                    }));
                }
                case "forcelogin" -> {
                    if (need(sender, args, 2, "/veylock forcelogin [player]")) return;
                    AuthSession s = auth().sessionByName(args[1]);
                    if (s == null) {
                        sender.send(msg(sender, "admin-player-offline", "name", args[1]));
                    } else if (auth().forceLogin(s)) {
                        var finisher = s.finisher();
                        if (finisher != null) finisher.accept(AuthResult.authenticated("login-success"));
                        else apply(s, AuthResult.authenticated("login-success"));
                        sender.send(msg(sender, "admin-forcelogin", "name", s.name));
                    } else {
                        sender.send(msg(sender, "admin-forcelogin-failed", "name", s.name));
                    }
                }
                case "setpremium" -> {
                    if (need(sender, args, 2, "/veylock setpremium [name]")) return;
                    withAccount(sender, args[1], a -> auth().adminSetPremium(a).thenAccept(r -> {
                        if (r.success()) kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, r.key(), r.args()));
                    }));
                }
                case "setcracked" -> {
                    if (need(sender, args, 2, "/veylock setcracked [name]")) return;
                    withAccount(sender, args[1], a -> auth().adminSetCracked(a).thenAccept(r -> {
                        if (r.success()) kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, r.key(), r.args()));
                    }));
                }
                case "rename" -> {
                    if (need(sender, args, 3, "/veylock rename [name] [newName]")) return;
                    withAccount(sender, args[1], a -> auth().adminRename(a, args[2]).thenAccept(r -> {
                        if (r.success()) kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, r.key(), r.args()));
                    }));
                }
                case "release" -> {
                    if (need(sender, args, 2, "/veylock release [name]")) return;
                    withAccount(sender, args[1], a -> auth().adminRelease(a).thenAccept(r -> {
                        if (r.success()) kickIfOnline(a.serverUuid);
                        sender.send(msg(sender, r.key(), r.args()));
                    }));
                }
                case "unlock" -> {
                    if (need(sender, args, 2, "/veylock unlock [name]")) return;
                    withAccount(sender, args[1], a -> {
                        auth().adminUnlock(a);
                        sender.send(msg(sender, "admin-unlocked", "name", a.name));
                    });
                }
                case "alts" -> {
                    if (need(sender, args, 2, "/veylock alts [name|address]")) return;
                    auth().alts(args[1]).whenComplete((list, err) -> {
                        if (err != null) {
                            sender.send(msg(sender, "error-storage"));
                            return;
                        }
                        if (list == null || list.isEmpty()) {
                            sender.send(msg(sender, list == null ? "admin-not-found" : "admin-alts-none", "name", args[1]));
                            return;
                        }
                        sender.send(msg(sender, "admin-alts", "name", args[1], "count", list.size()));
                        for (Account a : list) {
                            sender.send(msg(sender, "admin-alts-line", "name", a.name, "type", a.type, "ip", a.lastIp == null ? "-" : a.lastIp,
                                    "lastlogin", a.lastLoginAt > 0 ? DATE.format(Instant.ofEpochMilli(a.lastLoginAt)) : "-"));
                        }
                    });
                }
                case "2fa" -> {
                    if (need(sender, args, 2, "/veylock 2fa [name] [off]")) return;
                    withAccount(sender, args[1], a -> {
                        if (args.length >= 3 && args[2].equalsIgnoreCase("off")) {
                            core.twoFactor().adminReset(a).thenAccept(r -> {
                                AuthSession s = auth().session(a.serverUuid);
                                if (r.success() && s != null && s.state() == AuthState.NEED_SECOND_FACTOR) kickIfOnline(a.serverUuid);
                                sender.send(msg(sender, r.key(), r.args()));
                            });
                        } else {
                            sender.send(msg(sender, "admin-2fa-show", "name", a.name, "methods", core.twoFactor().describe(a)));
                        }
                    });
                }
                case "email" -> {
                    if (need(sender, args, 2, "/veylock email [name] [address|none]")) return;
                    withAccount(sender, args[1], a -> {
                        if (args.length < 3) {
                            sender.send(msg(sender, "admin-email-show", "name", a.name, "email", a.email == null ? "-" : a.email));
                        } else if (core.email() != null) {
                            core.email().adminSet(a, args[2]).thenAccept(r -> sender.send(msg(sender, r.key(), r.args())));
                        }
                    });
                }
                case "discord" -> {
                    if (need(sender, args, 2, "/veylock discord [name] [unlink]")) return;
                    withAccount(sender, args[1], a -> {
                        if (args.length >= 3 && args[2].equalsIgnoreCase("unlink") && core.discordLinks() != null) {
                            core.discordLinks().adminUnlink(a).thenAccept(r -> sender.send(msg(sender, r.key(), r.args())));
                        } else {
                            sender.send(msg(sender, "admin-discord-show", "name", a.name, "discord", a.discordId == null ? "-" : a.discordId));
                        }
                    });
                }
                case "import" -> importCommand(sender, args);
                default -> sender.send(msg(sender, "admin-help", "version", VeylockCore.VERSION));
            }
        } catch (RuntimeException e) {
            core.log().log(Level.WARNING, "Admin command failed", e);
            sender.send(msg(sender, "error-storage"));
        }
    }

    private boolean need(Sender sender, String[] args, int n, String usage) {
        if (args.length >= n) return false;
        sender.send(msg(sender, "admin-usage", "usage", usage));
        return true;
    }

    private void withAccount(Sender sender, String query, java.util.function.Consumer<Account> action) {
        auth().findAccount(query).whenComplete((a, err) -> {
            if (err != null) {
                sender.send(msg(sender, "error-storage"));
                return;
            }
            if (a == null) {
                sender.send(msg(sender, "admin-not-found", "name", query));
                return;
            }
            action.accept(a);
        });
    }

    private void kickIfOnline(UUID serverUuid) {
        AuthSession s = auth().session(serverUuid);
        if (s != null) adapter.kick(s.uuid, msg(s, "kick-admin"));
    }

    private void importCommand(Sender sender, String[] args) {
        if (args.length < 3) {
            sender.send(msg(sender, "admin-usage", "usage", "/veylock import authme|fastlogin|nlogin sqlite [file] | mysql host port db user password [table]"));
            return;
        }
        String what = args[1].toLowerCase(Locale.ROOT);
        String kind = args[2].toLowerCase(Locale.ROOT);
        if (!what.equals("authme") && !what.equals("fastlogin") && !what.equals("nlogin")) {
            sender.send(msg(sender, "admin-usage", "usage", "/veylock import authme|fastlogin|nlogin ..."));
            return;
        }
        Importer.Source src;
        Path data = core.dataFolder();
        if (kind.equals("sqlite")) {
            Path file;
            if (args.length >= 4) file = Path.of(args[3]);
            else {
                List<Path> candidates = switch (what) {
                    case "authme" -> List.of(data.resolve("authme.db"), data.resolveSibling("AuthMe").resolve("authme.db"));
                    case "nlogin" -> List.of(data.resolve("nlogin.db"), data.resolveSibling("nLogin").resolve("nlogin.db"),
                            data.resolveSibling("nlogin").resolve("nlogin.db"));
                    default -> List.of(data.resolve("FastLogin.db"), data.resolveSibling("FastLogin").resolve("FastLogin.db"));
                };
                file = candidates.stream().filter(java.nio.file.Files::exists).findFirst().orElse(candidates.get(0));
            }
            src = new Importer.Source(true, file, null, 0, null, null, null, null);
        } else if (kind.equals("mysql")) {
            if (args.length < 8) {
                sender.send(msg(sender, "admin-usage", "usage", "/veylock import " + what + " mysql host port db user password [table]"));
                return;
            }
            int port;
            try {
                port = Integer.parseInt(args[4]);
            } catch (NumberFormatException e) {
                sender.send(msg(sender, "admin-usage", "usage", "port must be a number"));
                return;
            }
            src = new Importer.Source(false, null, args[3], port, args[5], args[6], args[7], args.length > 8 ? args[8] : null);
        } else {
            sender.send(msg(sender, "admin-usage", "usage", "sqlite | mysql"));
            return;
        }
        sender.send(msg(sender, "admin-import-started"));
        CompletableFuture<Importer.Report> f = switch (what) {
            case "authme" -> Importer.importAuthMe(auth(), settings(), data, src, classLoader, core.log());
            case "nlogin" -> Importer.importNLogin(auth(), settings(), data, src, classLoader, core.log());
            default -> Importer.importFastLogin(auth(), settings(), data, src, classLoader, core.log());
        };
        f.whenComplete((rep, err) -> {
            if (err != null) {
                Throwable e = err.getCause() != null ? err.getCause() : err;
                sender.send(msg(sender, "admin-import-failed", "error", String.valueOf(e.getMessage())));
                core.log().log(Level.WARNING, "Import failed", e);
            } else {
                core.log().info(what + " import: " + rep.summary());
                sender.send(msg(sender, "admin-import-done", "summary", rep.summary()));
            }
        });
    }

    @Override
    public boolean isAuthenticated(UUID player) {
        AuthSession s = auth().session(player);
        return s != null && s.isAuthenticated();
    }

    @Override
    public Optional<AccountType> getAccountType(UUID player) {
        AuthSession s = auth().session(player);
        return s == null ? Optional.empty() : Optional.ofNullable(s.bedrock ? AccountType.BEDROCK : s.type());
    }

    @Override
    public Optional<LoginMethod> getLoginMethod(UUID player) {
        AuthSession s = auth().session(player);
        return s == null || !s.isAuthenticated() ? Optional.empty() : Optional.ofNullable(s.method());
    }

    @Override
    public boolean isAuthority() {
        return true;
    }

    @Override
    public CompletableFuture<Optional<String>> getLinkedDiscordId(UUID player) {
        AuthSession s = auth().session(player);
        if (s == null || s.accountId() == null) return CompletableFuture.completedFuture(Optional.empty());
        long id = s.accountId();
        return auth().withStore(st -> {
            Account a = st.findById(id);
            return Optional.ofNullable(a == null ? null : a.discordId);
        });
    }

    @Override
    public CompletableFuture<Boolean> hasVerifiedEmail(UUID player) {
        AuthSession s = auth().session(player);
        if (s == null || s.accountId() == null) return CompletableFuture.completedFuture(false);
        long id = s.accountId();
        return auth().withStore(st -> {
            Account a = st.findById(id);
            return a != null && a.email != null;
        });
    }
}
