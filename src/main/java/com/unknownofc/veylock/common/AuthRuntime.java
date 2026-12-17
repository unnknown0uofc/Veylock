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
    public static final List<String> ADMIN_SUBCOMMANDS = List.of("info", "lookup", "stats", "setpassword", "unregister", "forcelogin",
            "setpremium", "setcracked", "rename", "release", "unlock", "email", "discord", "import", "reload");
    public static final List<String> PLAYER_COMMANDS = List.of("login", "register", "changepassword", "logout", "unregister",
            "premium", "cracked", "email", "discord");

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
    }

    public void notifyAdmins(String key, Object... args) {
        Settings s = settings();
        boolean on = switch (key) {
            case "notify-lockout" -> s.notifyLockouts;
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

    public String promptKey(AuthSession s) {
        if (s.state() == AuthState.NEED_LOGIN) return "login-prompt";
        return settings().confirmPassword ? "register-prompt" : "register-prompt-single";
    }

    public void joined(AuthSession s) {
        if (s.isAuthenticated()) {
            LoginMethod m = s.method();
            if (m == LoginMethod.PREMIUM_AUTO) adapter.send(s.uuid, msg(s, "welcome-premium"));
            else if (m == LoginMethod.BEDROCK_AUTO) adapter.send(s.uuid, msg(s, "welcome-bedrock"));
            else if (m == LoginMethod.SESSION) adapter.send(s.uuid, msg(s, "welcome-session"));
        } else {
            s.lastReminder = System.currentTimeMillis();
            adapter.send(s.uuid, msg(s, promptKey(s)));
            adapter.onLocked(s);
        }
        for (String notice : s.notices()) adapter.send(s.uuid, msg(s, notice, "offline", auth().offlineName(auth().baseName(s.name))));
    }

    public void tick() {
        core.tick();
        Settings st = settings();
        long now = System.currentTimeMillis();
        for (AuthSession s : new ArrayList<>(auth().sessions())) {
            if (!adapter.isOnline(s.uuid)) {
                if (now - s.joinedAt > 60_000) auth().closeSession(s);
                continue;
            }
            if (s.isAuthenticated()) continue;
            if (s.secondsLeft(st.loginTimeoutSeconds) <= 0) {
                adapter.kick(s.uuid, msg(s, "kick-timeout"));
                continue;
            }
            if (now - s.lastReminder >= st.reminderSeconds * 1000L) {
                s.lastReminder = now;
                adapter.send(s.uuid, msg(s, promptKey(s)));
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
            case AUTHENTICATED -> {
                adapter.send(s.uuid, m);
                adapter.onAuthenticated(s);
            }
            default -> adapter.send(s.uuid, m);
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
                                "discord", a.discordId == null ? "-" : a.discordId));
                    });
                }
                case "setpassword" -> {
                    if (need(sender, args, 3, "/veylock setpassword [name] [password]")) return;
                    withAccount(sender, args[1], a -> auth().adminSetPassword(a, args[2]).thenAccept(r -> sender.send(msg(sender, r.key(), r.args()))));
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
                        adapter.send(s.uuid, msg(s, "login-success"));
                        adapter.onAuthenticated(s);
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
            sender.send(msg(sender, "admin-usage", "usage", "/veylock import authme|fastlogin sqlite [file] | mysql host port db user password [table]"));
            return;
        }
        String what = args[1].toLowerCase(Locale.ROOT);
        String kind = args[2].toLowerCase(Locale.ROOT);
        if (!what.equals("authme") && !what.equals("fastlogin")) {
            sender.send(msg(sender, "admin-usage", "usage", "/veylock import authme|fastlogin ..."));
            return;
        }
        Importer.Source src;
        Path data = core.dataFolder();
        if (kind.equals("sqlite")) {
            Path file;
            if (args.length >= 4) file = Path.of(args[3]);
            else {
                List<Path> candidates = what.equals("authme")
                        ? List.of(data.resolve("authme.db"), data.resolveSibling("AuthMe").resolve("authme.db"))
                        : List.of(data.resolve("FastLogin.db"), data.resolveSibling("FastLogin").resolve("FastLogin.db"));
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
        CompletableFuture<Importer.Report> f = what.equals("authme")
                ? Importer.importAuthMe(auth(), settings(), data, src, classLoader, core.log())
                : Importer.importFastLogin(auth(), settings(), data, src, classLoader, core.log());
        f.whenComplete((rep, err) -> {
            if (err != null) {
                Throwable e = err.getCause() != null ? err.getCause() : err;
                sender.send(msg(sender, "admin-import-failed", "error", String.valueOf(e.getMessage())));
                core.log().log(Level.WARNING, "Import failed", e);
            } else {
                core.log().info("[Veylock] " + what + " import: " + rep.summary());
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
