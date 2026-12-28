// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.config;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class Settings {
    public enum StorageType { FILE, MYSQL, MARIADB, SQLITE }

    public enum UuidMode { OFFLINE, MOJANG }

    public enum ApiFailurePolicy { CRACKED, DENY }

    public enum PaperMode { AUTO, STANDALONE, BACKEND }

    public final String language;
    public final String defaultLanguage;
    public final String bedrockLanguage;
    public final PaperMode paperMode;
    public final boolean debug;

    public final StorageType storageType;
    public final String mysqlHost;
    public final int mysqlPort;
    public final String mysqlDatabase;
    public final String mysqlUser;
    public final String mysqlPassword;
    public final String mysqlParameters;
    public final int mysqlPoolSize;
    public final String tablePrefix;
    public final boolean downloadDrivers;

    public final boolean premiumAutoLogin;
    public final boolean verifyWithoutProxy;
    public final UuidMode premiumUuidMode;
    public final boolean clientUuidHint;
    public final boolean allowCrackedOnPremiumNames;
    public final int secondAttemptSeconds;
    public final boolean allowNameClaim;
    public final boolean premiumReconnect;
    public final Set<String> premiumHosts;
    public final Set<String> offlineHosts;
    public final ApiFailurePolicy apiFailurePolicy;
    public final int lookupCacheMinutes;
    public final int negativeCacheMinutes;

    public final boolean bedrockAutoLogin;

    public final int sessionMinutes;
    public final boolean strictNameCase;

    public final int loginTimeoutSeconds;
    public final int maxAttempts;
    public final int lockoutAfterKicks;
    public final int lockoutMinutes;
    public final int reminderSeconds;
    public final boolean loginWindow;
    public final boolean lastLoginNotice;
    public final List<String> allowedCommands;

    public final boolean twoFactorEnabled;
    public final String twoFactorIssuer;
    public final int twoFactorTrustMinutes;
    public final boolean twoFactorAskVerified;

    public final boolean confirmPassword;
    public final int minPasswordLength;
    public final int maxPasswordLength;
    public final int maxAccountsPerIp;
    public final Set<String> blockedPasswords;
    public final boolean passwordNeedsLetter;
    public final boolean passwordNeedsDigit;
    public final boolean passwordNeedsUppercase;
    public final boolean passwordNeedsSymbol;
    public final boolean passwordLeakCheck;

    public final Pattern nameRegex;
    public final boolean blockLookalikeNames;

    public final int bcryptCost;
    public final int hashThreads;
    public final int maxJoinsPerIpPerMinute;

    public final List<String> authServers;
    public final List<String> afterLoginServers;
    public final boolean afterLoginLeastPlayers;
    public final boolean returnToLastServer;
    public final boolean blockServerSwitchBeforeLogin;
    public final int backendCheckSeconds;

    public final String proxySecret;
    public final int stateTimeoutSeconds;

    public final boolean lockBlindness;
    public final boolean lockTitle;
    public final boolean lockBossbar;
    public final boolean lockHideFromOthers;
    public final boolean lockProtectFromDamage;
    public final boolean lockActionbar;
    public final boolean lockSounds;
    public final boolean lockHideLocation;
    public final String lockLocation;
    public final boolean lockDelayJoinMessage;

    public final List<String> afterLoginActions;
    public final List<String> afterRegisterActions;
    public final Map<String, String> serverLinks;
    public final boolean updateCheck;

    public final List<String> loginAliases;
    public final List<String> registerAliases;

    public static final String PREFIX_CHARS = "+-.";
    public final boolean offlinePrefixEnabled;
    public final String offlinePrefix;

    public final boolean notifyLockouts;
    public final boolean notifyLookalikes;
    public final boolean notifyNameChanges;
    public final boolean notifyRegistrations;
    public final boolean notifyPremiumVerification;
    public final boolean notifyPasswordRecovery;

    public enum SmtpSecurity { SSL, STARTTLS, NONE }

    public final boolean emailEnabled;
    public final String smtpHost;
    public final int smtpPort;
    public final SmtpSecurity smtpSecurity;
    public final String smtpUsername;
    public final String smtpPassword;
    public final String mailFromAddress;
    public final String mailFromName;
    public final String mailServerName;
    public final int emailCodeMinutes;
    public final int maxAccountsPerEmail;
    public final Set<String> emailAllowedDomains;
    public final Set<String> emailBlockedDomains;
    public final boolean emailReminder;

    public final boolean discordEnabled;
    public final String discordToken;
    public final String discordGuildId;
    public final int discordCodeMinutes;
    public final int maxAccountsPerDiscord;

    public Settings(ConfigNode c, Logger log) {
        language = c.getString("language", "en").toLowerCase(Locale.ROOT).trim();
        defaultLanguage = c.getString("default-language", "en").toLowerCase(Locale.ROOT).trim();
        bedrockLanguage = c.getString("bedrock-language", "en").toLowerCase(Locale.ROOT).trim();
        paperMode = parseEnum(PaperMode.class, c.getString("mode", "auto"), PaperMode.AUTO, "mode", log);
        debug = c.getBoolean("debug", false);
        updateCheck = c.getBoolean("update-check", true);

        storageType = parseEnum(StorageType.class, c.getString("storage.type", "FILE"), StorageType.FILE, "storage.type", log);
        mysqlHost = c.getString("storage.mysql.host", "localhost");
        mysqlPort = c.getInt("storage.mysql.port", 3306);
        mysqlDatabase = c.getString("storage.mysql.database", "veylock");
        mysqlUser = c.getString("storage.mysql.username", "root");
        mysqlPassword = c.getString("storage.mysql.password", "");
        mysqlParameters = c.getString("storage.mysql.parameters", "useSSL=false&characterEncoding=utf8");
        mysqlPoolSize = clamp(c.getInt("storage.mysql.pool-size", 4), 1, 16);
        String prefix = c.getString("storage.table-prefix", "veylock_");
        tablePrefix = prefix.matches("[A-Za-z0-9_]{0,32}") ? prefix : "veylock_";
        if (!prefix.equals(tablePrefix)) log.warning("storage.table-prefix contains invalid characters, using 'veylock_'");
        downloadDrivers = c.getBoolean("storage.download-drivers", true);

        premiumAutoLogin = c.getBoolean("premium.auto-login", true);
        verifyWithoutProxy = c.getBoolean("premium.verify-without-proxy", false);
        premiumUuidMode = parseEnum(UuidMode.class, c.getString("premium.uuid-mode", "OFFLINE"), UuidMode.OFFLINE, "premium.uuid-mode", log);
        clientUuidHint = c.getBoolean("premium.client-uuid-hint", true);
        allowCrackedOnPremiumNames = c.getBoolean("premium.allow-cracked-on-premium-names", true);
        secondAttemptSeconds = clamp(c.getInt("premium.second-attempt-seconds", 180), 10, 3600);
        allowNameClaim = c.getBoolean("premium.allow-name-claim", true);
        premiumReconnect = c.getBoolean("premium.allow-reconnect", true);
        premiumHosts = lower(c.getStringList("premium.premium-only-domains"));
        offlineHosts = lower(c.getStringList("premium.offline-domains"));
        apiFailurePolicy = parseEnum(ApiFailurePolicy.class, c.getString("premium.on-api-failure", "CRACKED"), ApiFailurePolicy.CRACKED, "premium.on-api-failure", log);
        lookupCacheMinutes = clamp(c.getInt("premium.lookup-cache-minutes", 360), 1, 10080);
        negativeCacheMinutes = clamp(c.getInt("premium.negative-cache-minutes", 30), 1, 10080);

        bedrockAutoLogin = c.getBoolean("bedrock.auto-login", true);

        sessionMinutes = clamp(c.getInt("cracked.session-minutes", 0), 0, 43200);
        strictNameCase = c.getBoolean("cracked.strict-name-case", false);

        loginTimeoutSeconds = clamp(c.getInt("login.timeout-seconds", 90), 15, 3600);
        maxAttempts = clamp(c.getInt("login.max-attempts", 5), 1, 50);
        lockoutAfterKicks = clamp(c.getInt("login.lockout-after-kicks", 3), 1, 100);
        lockoutMinutes = clamp(c.getInt("login.lockout-minutes", 10), 1, 1440);
        reminderSeconds = clamp(c.getInt("login.reminder-seconds", 10), 2, 600);
        loginWindow = c.getBoolean("login.window", true);
        lastLoginNotice = c.getBoolean("login.last-login-notice", true);
        allowedCommands = c.getStringList("login.allowed-commands").stream().map(s -> s.toLowerCase(Locale.ROOT).replace("/", "").trim())
                .filter(s -> !s.isEmpty() && s.indexOf(' ') < 0).distinct().toList();

        twoFactorEnabled = c.getBoolean("two-factor.enabled", true);
        twoFactorIssuer = c.getString("two-factor.issuer", "Minecraft Server").replaceAll("[:\\r\\n]", " ").trim();
        twoFactorTrustMinutes = clamp(c.getInt("two-factor.trust-minutes", 720), 0, 43200);
        twoFactorAskVerified = c.getBoolean("two-factor.ask-premium-and-bedrock", true);

        confirmPassword = c.getBoolean("register.confirm-password", true);
        minPasswordLength = clamp(c.getInt("register.min-password-length", 6), 3, 64);
        maxPasswordLength = clamp(c.getInt("register.max-password-length", 64), minPasswordLength, 72);
        maxAccountsPerIp = clamp(c.getInt("register.max-accounts-per-ip", 3), 0, 1000);
        Set<String> bp = new LinkedHashSet<>();
        for (String s : c.getStringList("register.blocked-passwords")) bp.add(s.toLowerCase(Locale.ROOT));
        blockedPasswords = Set.copyOf(bp);
        passwordNeedsLetter = c.getBoolean("register.require-letter", false);
        passwordNeedsDigit = c.getBoolean("register.require-digit", false);
        passwordNeedsUppercase = c.getBoolean("register.require-uppercase", false);
        passwordNeedsSymbol = c.getBoolean("register.require-symbol", false);
        passwordLeakCheck = c.getBoolean("register.check-leaked-passwords", false);

        Pattern p;
        String regex = c.getString("names.regex", "^[a-zA-Z0-9_]{3,16}$");
        try {
            p = Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            log.warning("names.regex is invalid (" + e.getDescription() + "), using the default");
            p = Pattern.compile("^[a-zA-Z0-9_]{3,16}$");
        }
        nameRegex = p;
        blockLookalikeNames = c.getBoolean("names.block-lookalikes", true);

        bcryptCost = clamp(c.getInt("security.bcrypt-cost", 10), 8, 14);
        hashThreads = clamp(c.getInt("security.hash-threads", 2), 1, 8);
        maxJoinsPerIpPerMinute = clamp(c.getInt("security.max-joins-per-ip-per-minute", 12), 0, 1000);

        authServers = List.copyOf(c.getStringList("proxy.auth-servers"));
        afterLoginServers = c.getStringList("proxy.after-login-server").stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        afterLoginLeastPlayers = c.getString("proxy.after-login-choice", "first").trim().equalsIgnoreCase("least-players");
        returnToLastServer = c.getBoolean("proxy.return-to-last-server", false);
        blockServerSwitchBeforeLogin = c.getBoolean("proxy.block-server-switch-before-login", true);
        backendCheckSeconds = clamp(c.getInt("proxy.backend-check-seconds", 6), 2, 60);

        proxySecret = c.getString("backend.proxy-secret", "").trim();
        stateTimeoutSeconds = clamp(c.getInt("backend.state-timeout-seconds", 15), 3, 120);

        lockBlindness = c.getBoolean("lock.blindness", true);
        lockTitle = c.getBoolean("lock.title", true);
        lockBossbar = c.getBoolean("lock.bossbar", true);
        lockHideFromOthers = c.getBoolean("lock.hide-from-others", false);
        lockProtectFromDamage = c.getBoolean("lock.protect-from-damage", true);
        lockActionbar = c.getBoolean("lock.actionbar", false);
        lockSounds = c.getBoolean("lock.sounds", true);
        lockHideLocation = c.getBoolean("lock.hide-location", true);
        lockLocation = c.getString("lock.location", "").trim();
        lockDelayJoinMessage = c.getBoolean("lock.delay-join-message", true);

        afterLoginActions = List.copyOf(c.getStringList("actions.login"));
        afterRegisterActions = List.copyOf(c.getStringList("actions.register"));
        serverLinks = java.util.Collections.unmodifiableMap(c.getStringMap("links"));

        loginAliases = aliases(c.getStringList("commands.login"), List.of("login", "l", "log"));
        registerAliases = aliases(c.getStringList("commands.register"), List.of("register", "reg"));

        offlinePrefixEnabled = c.getBoolean("names.offline-prefix.enabled", true);
        String op = c.getString("names.offline-prefix.prefix", "+");
        if (!validPrefix(op)) {
            log.warning("names.offline-prefix.prefix '" + op + "' is not allowed (1-3 of these characters: " + PREFIX_CHARS + "), using '+'");
            op = "+";
        }
        offlinePrefix = op;

        notifyLockouts = c.getBoolean("notifications.lockouts", true);
        notifyLookalikes = c.getBoolean("notifications.look-alike-names", true);
        notifyNameChanges = c.getBoolean("notifications.name-changes", true);
        notifyRegistrations = c.getBoolean("notifications.registrations", false);
        notifyPremiumVerification = c.getBoolean("notifications.premium-verification", true);
        notifyPasswordRecovery = c.getBoolean("notifications.password-recovery", true);

        emailEnabled = c.getBoolean("email.enabled", false);
        smtpHost = c.getString("email.smtp.host", "").trim();
        smtpPort = clamp(c.getInt("email.smtp.port", 587), 1, 65535);
        smtpSecurity = parseEnum(SmtpSecurity.class, c.getString("email.smtp.security", "STARTTLS"), SmtpSecurity.STARTTLS, "email.smtp.security", log);
        smtpUsername = c.getString("email.smtp.username", "").trim();
        smtpPassword = c.getString("email.smtp.password", "");
        mailFromAddress = c.getString("email.from-address", "").trim();
        mailFromName = c.getString("email.from-name", "Minecraft Server").replaceAll("[\\r\\n\"<>]", "").trim();
        mailServerName = c.getString("email.server-name", "our Minecraft server").replaceAll("[\\r\\n]", "").trim();
        emailCodeMinutes = clamp(c.getInt("email.code-minutes", 10), 2, 60);
        maxAccountsPerEmail = clamp(c.getInt("email.max-accounts-per-email", 3), 1, 100);
        emailAllowedDomains = lower(c.getStringList("email.allowed-domains"));
        emailBlockedDomains = lower(c.getStringList("email.blocked-domains"));
        emailReminder = c.getBoolean("email.remind-to-link", true);

        discordEnabled = c.getBoolean("discord.enabled", false);
        discordToken = c.getString("discord.bot-token", "").trim();
        String guild = c.getString("discord.guild-id", "").trim();
        discordGuildId = guild.matches("\\d{5,25}") ? guild : "";
        discordCodeMinutes = clamp(c.getInt("discord.code-minutes", 10), 2, 60);
        maxAccountsPerDiscord = clamp(c.getInt("discord.max-accounts-per-discord", 1), 1, 100);
    }

    public static boolean validPrefix(String p) {
        if (p == null || p.isEmpty() || p.length() > 3) return false;
        for (int i = 0; i < p.length(); i++) if (PREFIX_CHARS.indexOf(p.charAt(i)) < 0) return false;
        return true;
    }

    public boolean emailConfigured() {
        return emailEnabled && !smtpHost.isEmpty() && !mailFromAddress.isEmpty();
    }

    public boolean discordConfigured() {
        return discordEnabled && discordToken.length() > 20;
    }

    private static Set<String> lower(List<String> values) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : values) if (!v.isBlank()) out.add(v.trim().toLowerCase(Locale.ROOT));
        return Set.copyOf(out);
    }

    private static List<String> aliases(List<String> configured, List<String> def) {
        List<String> out = configured.stream().map(s -> s.toLowerCase(Locale.ROOT).replace("/", "").trim())
                .filter(s -> s.matches("[a-z0-9_\\-]{1,32}")).distinct().toList();
        return out.isEmpty() ? def : out;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E def, String key, Logger log) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warning("Invalid value '" + value + "' for " + key + ", using " + def);
            return def;
        }
    }
}
