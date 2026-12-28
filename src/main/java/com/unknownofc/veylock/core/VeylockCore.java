// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core;

import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.DiscordLinkService;
import com.unknownofc.veylock.core.auth.EmailService;
import com.unknownofc.veylock.core.auth.TwoFactorService;
import com.unknownofc.veylock.core.config.ConfigNode;
import com.unknownofc.veylock.core.config.ConfigUpgrader;
import com.unknownofc.veylock.core.config.Messages;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.SecretBox;
import com.unknownofc.veylock.core.discord.DiscordBot;
import com.unknownofc.veylock.core.discord.DiscordTransport;
import com.unknownofc.veylock.core.mojang.MojangClient;
import com.unknownofc.veylock.core.net.LeakedPasswords;
import com.unknownofc.veylock.core.net.UpdateChecker;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.StorageFactory;
import com.unknownofc.veylock.core.util.Executors2;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Function;
import java.util.logging.Logger;

public final class VeylockCore {
    public static final String VERSION = "1.2.0";

    private final Path dataFolder;
    private final Logger log;
    private final Function<String, InputStream> resources;
    private volatile Settings settings;
    private volatile Messages messages;
    private ExecutorService storageExecutor;
    private ExecutorService ioExecutor;
    private ThreadPoolExecutor hashExecutor;
    private AccountStore store;
    private MojangClient mojang;
    private AuthService auth;
    private EmailService email;
    private DiscordLinkService discordLinks;
    private TwoFactorService twoFactor;
    private UpdateChecker updates;
    private boolean leakCheckReady;
    private volatile DiscordBot bot;
    private String botKey = "";

    private VeylockCore(Path dataFolder, Logger log, Function<String, InputStream> resources) {
        this.dataFolder = dataFolder;
        this.log = log;
        this.resources = resources;
    }

    public static VeylockCore configOnly(Path dataFolder, Logger log, Function<String, InputStream> resources) throws IOException {
        VeylockCore c = new VeylockCore(dataFolder, log, resources);
        c.saveDefaults();
        c.loadConfig();
        return c;
    }

    public void startServices(ClassLoader pluginLoader, boolean standalone) throws Exception {
        Settings s = settings;
        storageExecutor = Executors2.fixed("Veylock-Storage", s.storageType == Settings.StorageType.FILE || s.storageType == Settings.StorageType.SQLITE ? 1 : s.mysqlPoolSize, log);
        hashExecutor = Executors2.bounded("Veylock-Hash", s.hashThreads, 64, log);
        ioExecutor = Executors2.fixed("Veylock-IO", 2, log);
        store = StorageFactory.create(s, dataFolder, pluginLoader, log);
        try {
            storageExecutor.submit(() -> {
                store.init();
                return null;
            }).get();
        } catch (java.util.concurrent.ExecutionException e) {
            throw (e.getCause() instanceof Exception ex) ? ex : e;
        }
        mojang = new MojangClient(ioExecutor, log, s.lookupCacheMinutes, s.negativeCacheMinutes);
        auth = new AuthService(s, store, storageExecutor, hashExecutor, mojang, log);
        auth.standalone(standalone);
        email = new EmailService(auth, ioExecutor);
        discordLinks = new DiscordLinkService(auth);
        twoFactor = new TwoFactorService(auth, email, SecretBox.load(dataFolder.resolve("data").resolve("secret.key")));
        twoFactor.approver(new DiscordApprover());
        updates = new UpdateChecker(VERSION, ioExecutor);
        configureEmail();
        configureDiscord();
        configureLeakCheck();
    }

    private final class DiscordApprover implements TwoFactorService.Approver {
        @Override
        public boolean configured() {
            return settings.discordConfigured();
        }

        @Override
        public boolean online() {
            DiscordBot b = bot;
            return b != null && b.connected();
        }

        @Override
        public CompletableFuture<Boolean> ask(String discordId, String token, String player, String address) {
            DiscordBot b = bot;
            if (b == null) return CompletableFuture.completedFuture(false);
            return b.askApproval(discordId, discordText("discord-approval-text", "player", player, "ip", address, "server", settings.twoFactorIssuer),
                    token, discordText("discord-approval-yes"), discordText("discord-approval-no"));
        }
    }

    private void configureLeakCheck() {
        if (!settings.passwordLeakCheck || leakCheckReady) return;
        leakCheckReady = true;
        auth.leakCheck(new LeakedPasswords(ioExecutor));
    }

    private void configureEmail() {
        Settings s = settings;
        if (email == null) return;
        if (s.emailConfigured()) {
            Messages m = messages;
            email.configure(EmailService.smtp(s), new EmailService.Templates() {
                @Override
                public String subject(String kind) {
                    return m.raw(m.defaultLanguage(), "mail-" + kind + "-subject");
                }

                @Override
                public String body(String kind) {
                    return m.raw(m.defaultLanguage(), "mail-" + kind + "-body");
                }
            });
            if (s.smtpSecurity == Settings.SmtpSecurity.NONE && !s.smtpUsername.isEmpty()) {
                log.warning("email.smtp.security is NONE: the mail password is sent without encryption. Use SSL or STARTTLS.");
            }
        } else {
            email.configure(null, null);
            if (s.emailEnabled) log.warning("email.enabled is true but email.smtp.host or email.from-address is empty: email features stay off.");
        }
    }

    private synchronized void configureDiscord() {
        Settings s = settings;
        if (discordLinks == null) return;
        String key = s.discordConfigured() ? s.discordToken + "|" + s.discordGuildId : "";
        if (key.equals(botKey) && (bot != null || key.isEmpty())) return;
        if (bot != null) bot.stop();
        bot = null;
        botKey = key;
        if (key.isEmpty()) {
            discordLinks.available(false);
            if (s.discordEnabled) log.warning("discord.enabled is true but discord.bot-token is empty: Discord linking stays off.");
            return;
        }
        List<DiscordBot.Command> commands = List.of(
                new DiscordBot.Command("link", "Link your Minecraft account", "code", "The code shown in game by /discord link"),
                new DiscordBot.Command("unlink", "Unlink your Minecraft account(s)", null, null));
        bot = new DiscordBot(s.discordToken, s.discordGuildId, commands, new DiscordBot.Handler() {
            @Override
            public CompletableFuture<String> link(String code, String userId, String userName) {
                return discordLinks.redeem(code, userId, userName).thenApply(r -> discordText(r.key(), r.args()));
            }

            @Override
            public CompletableFuture<String> unlink(String userId, String userName) {
                return discordLinks.unlinkDiscord(userId).thenApply(r -> discordText(r.key(), r.args()));
            }

            @Override
            public CompletableFuture<String> button(String token, String userId, boolean approve) {
                return twoFactor.decide(token, userId, approve).thenApply(r -> discordText(r.key(), r.args()));
            }
        }, DiscordTransport.create(), log);
        discordLinks.available(true);
        bot.start();
    }

    public String discordText(String key, Object... args) {
        Messages m = messages;
        return Messages.fill(m.raw(m.defaultLanguage(), key), v -> v.replaceAll("([\\\\*_~`|>\\[\\]#-])", "\\\\$1"), args);
    }

    private void saveDefaults() throws IOException {
        Files.createDirectories(dataFolder);
        for (String name : new String[]{"config.yml", "messages_en.yml"}) {
            Path target = dataFolder.resolve(name);
            if (Files.exists(target)) continue;
            try (InputStream in = resources.apply(name)) {
                if (in != null) Files.copy(in, target);
            }
        }
        try (InputStream in = resources.apply("config.yml")) {
            if (in != null) ConfigUpgrader.upgrade(dataFolder.resolve("config.yml"), new String(in.readAllBytes(), StandardCharsets.UTF_8), log);
        }
    }

    private void loadConfig() throws IOException {
        ConfigNode node;
        try (InputStream def = resources.apply("config.yml")) {
            node = ConfigNode.load(dataFolder.resolve("config.yml"), def);
        }
        Settings s = new Settings(node, log);
        if (!node.missingKeys().isEmpty()) {
            List<String> missing = List.copyOf(node.missingKeys());
            log.info("config.yml does not have " + missing.size() + " option(s), their defaults are used: "
                    + String.join(", ", missing.subList(0, Math.min(8, missing.size()))) + (missing.size() > 8 ? ", ..." : ""));
        }
        Messages m = new Messages(dataFolder, resources, s, log);
        this.settings = s;
        this.messages = m;
    }

    public void reload() throws IOException {
        Settings old = settings;
        loadConfig();
        if (auth != null) auth.settings(settings);
        configureEmail();
        configureDiscord();
        if (auth != null) configureLeakCheck();
        if (old.storageType != settings.storageType) {
            log.warning("storage.type changed: restart the server to switch storage.");
        }
    }

    public void tick() {
        if (auth != null) auth.tick();
        if (email != null) email.tick();
        if (discordLinks != null) discordLinks.tick();
        if (twoFactor != null) twoFactor.tick();
    }

    public void shutdown() {
        synchronized (this) {
            if (bot != null) bot.stop();
            bot = null;
        }
        if (storageExecutor != null) Executors2.shutdown(storageExecutor, 5000);
        if (hashExecutor != null) Executors2.shutdown(hashExecutor, 2000);
        if (ioExecutor != null) Executors2.shutdown(ioExecutor, 1000);
        if (store != null) store.close();
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public AuthService auth() {
        return auth;
    }

    public EmailService email() {
        return email;
    }

    public DiscordLinkService discordLinks() {
        return discordLinks;
    }

    public TwoFactorService twoFactor() {
        return twoFactor;
    }

    public UpdateChecker updates() {
        return updates;
    }

    public DiscordBot discordBot() {
        return bot;
    }

    public Path dataFolder() {
        return dataFolder;
    }

    public Logger log() {
        return log;
    }

    public ExecutorService ioExecutor() {
        return ioExecutor;
    }
}
