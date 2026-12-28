// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.bukkit.Completions;
import com.unknownofc.veylock.bukkit.LoginRefusal;
import com.unknownofc.veylock.bukkit.PacketGuard;
import com.unknownofc.veylock.bukkit.PremiumGate;
import com.unknownofc.veylock.bukkit.ProxySettings;
import com.unknownofc.veylock.bukkit.VeylockExpansion;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.BridgeProtocol;
import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.common.LuckPermsHook;
import com.unknownofc.veylock.common.PlatformAdapter;
import com.unknownofc.veylock.common.Sender;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.config.Messages;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.paper.api.VeylockLoginEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

public final class VeylockLegacy extends JavaPlugin {
    private static final List<String> COMMANDS = List.of("login", "register", "changepassword", "logout", "unregister", "premium", "cracked", "email", "discord", "2fa", "account", "veylock");

    private Object minecraft;
    private VeylockCore core;
    private AuthRuntime runtime;
    private OldBridge bridge;
    private Joins joins;
    private Homes homes;
    private OldLock lock;
    private OldListener listener;
    private Newer.CommandList commandList;
    private PacketGuard guard;
    private Listening listening;
    private FloodgateHook floodgate;
    private volatile PremiumGate gate;
    private volatile boolean ready;
    private volatile Set<String> allowedWhileLocked = Set.of();

    @Override
    public void onEnable() {
        try {
            if (Server.minor() > Server.LAST || Server.minor() < 8) {
                throw new IllegalStateException("this file is for Minecraft 1.8 to 1.18.2. Use Veylock-" + VeylockCore.VERSION + ".jar on this server");
            }
            core = VeylockCore.configOnly(getDataFolder().toPath(), getLogger(), this::getResource);
            homes = new Homes(this, getDataFolder().toPath());
            minecraft = Server.handle();
            if (!Server.knownPackets(minecraft.getClass().getClassLoader(), Server.revision())) {
                throw new IllegalStateException("this server does not use Spigot's names (a hybrid of plugins and mods?), so Veylock cannot protect it");
            }
            listening = new Listening(minecraft, getLogger());
            guard = new PacketGuard(getLogger(), listening);
            guard.install();
            lock = new OldLock(this, guard);
            floodgate = FloodgateHook.tryCreate(getClassLoader(), getLogger());
            FloodgateHook.checkPrefixes(floodgate, settings(), getLogger());
            if (ProxySettings.backend(settings(), getLogger())) startBackend();
            else startStandalone();
            listener = new OldListener(this, lock);
            register(listener);
            register(homes);
            for (Listener l : Newer.listeners(this, listener)) {
                if (l instanceof Newer.CommandList c) commandList = c;
                register(l);
            }
            homes.checkConfig();
            registerCommands();
            hookPlaceholders();
            LuckPermsHook.install(getClassLoader(), this, this::settings, getLogger());
            Bukkit.getScheduler().runTaskTimer(this, this::tick, 1L, 20L);
            ready = true;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (bridge != null) bridge.onJoin(p);
                else p.kickPlayer(OldText.legacy(messageFor(p, "kick-restarting")));
            }
            getLogger().info("Veylock " + VeylockCore.VERSION + " by " + AuthRuntime.AUTHOR + " (" + AuthRuntime.WEBSITE + ")");
            getLogger().info("Veylock " + VeylockCore.VERSION + " enabled in " + (bridge != null ? "BACKEND mode" : "STANDALONE mode | storage: " + core.auth().store().describe())
                    + " | edition for Minecraft 1.8 to 1.18.2");
            if (bridge == null && gate == null && !Bukkit.getOnlineMode()) {
                getLogger().info("Premium auto-login is off on this standalone server: use the Veylock Velocity proxy,"
                        + " or set premium.verify-without-proxy: true (Mojang verification on this server).");
            }
        } catch (Throwable t) {
            ready = false;
            getLogger().log(Level.SEVERE, "Veylock failed to start. For safety nobody can join until this is fixed.", t);
            register(new FailSafe());
        }
    }

    @Override
    public void onDisable() {
        ready = false;
        PremiumGate g = gate;
        gate = null;
        if (g != null) g.uninstall();
        if (lock != null) lock.shutdown();
        if (guard != null) guard.uninstall();
        if (listening != null) listening.close();
        if (core != null) core.shutdown();
        if (homes != null) homes.write();
        VeylockApi.Holder.unregister(runtime);
        VeylockApi.Holder.unregister(bridge);
    }

    private void register(Listener l) {
        getServer().getPluginManager().registerEvents(l, this);
    }

    private void startStandalone() throws Exception {
        core.startServices(getClassLoader(), true);
        boolean forgeable = ProxySettings.bungeeCord(getLogger());
        if (forgeable) {
            core.auth().forgeableAddresses(true);
            getLogger().warning(ProxySettings.warning());
        }
        runtime = new AuthRuntime(core, new Adapter(), getClassLoader());
        VeylockApi.Holder.register(runtime);
        joins = new Joins(this);
        register(joins);
        lock.visuals(new StandaloneVisuals());
        OldLogFilter.hook(this::settings, name -> {
            AuthSession s = core.auth().sessionByName(name);
            return s != null && !s.isAuthenticated();
        }, getLogger());
        if (Bukkit.getOnlineMode()) {
            getLogger().info("server.properties has online-mode=true: every Java player is verified by Mojang and logged in automatically.");
        } else if (settings().verifyWithoutProxy) {
            if (forgeable) {
                getLogger().severe("premium.verify-without-proxy stays OFF: set settings.bungeecord to false in spigot.yml on a server players join directly.");
            } else if (ProxySettings.velocity(getLogger())) {
                getLogger().severe("premium.verify-without-proxy stays OFF: Velocity forwarding is enabled in Paper's config (this server is meant to run behind a proxy).");
            } else {
                startGate();
            }
        }
    }

    private void startGate() {
        try {
            OldLogin login = new OldLogin(minecraft, Bukkit.getServer(), Server.revision(), Server.minor());
            PremiumGate g = new PremiumGate(core.auth(), login, getLogger(), listening);
            g.notifier(runtime::notifyAdmins);
            g.explain(LoginRefusal.find(Bukkit.getServer(), "net.minecraft.server." + Server.revision() + ".PacketLoginOutDisconnect", "net.minecraft.network.protocol.login.PacketLoginOutDisconnect"), this::rejoinHint);
            g.install();
            gate = g;
            core.auth().standalone(false);
            getLogger().info("Premium auto-login without proxy is ON: Minecraft asks Mojang to verify premium players on this server ("
                    + login.describe() + "). Cracked players use /register and /login, Bedrock players join through Floodgate.");
        } catch (Throwable t) {
            gate = null;
            getLogger().log(Level.SEVERE, "premium.verify-without-proxy could not start on this server version (" + Server.cause(t)
                    + "). It stays OFF: premium accounts keep logging in with a password, nothing is left open.", t);
        }
    }

    private String rejoinHint(LoginContext login) {
        String hint = runtime.rejoinHint(login);
        return hint == null ? null : OldText.legacy(hint);
    }

    private void startBackend() {
        bridge = new OldBridge(this, lock);
        VeylockApi.Holder.register(bridge);
        getServer().getMessenger().registerIncomingPluginChannel(this, BridgeProtocol.CHANNEL, bridge);
        getServer().getMessenger().registerOutgoingPluginChannel(this, BridgeProtocol.CHANNEL);
        register(bridge);
        lock.visuals(bridge);
        if (refusesPrefixes()) {
            getLogger().warning("Paper refuses names like +Steve that come from the proxy. In paper.yml set settings.bungee-online-mode: false"
                    + " and settings.velocity-support.online-mode: false (the proxy also lets offline players in), then restart.");
        }
    }

    private static boolean refusesPrefixes() {
        try {
            Class<?> config = Class.forName("com.destroystokyo.paper.PaperConfig");
            return (boolean) config.getMethod("isProxyOnlineMode").invoke(null) && config.getField("performUsernameValidation").getBoolean(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static final class FailSafe implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreLogin(AsyncPlayerPreLoginEvent e) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, OldText.legacy("<red>The login system failed to start. Please try again later."));
        }
    }

    private void hookPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) return;
        try {
            VeylockExpansion.hook();
            getLogger().info("PlaceholderAPI hooked: %veylock_authenticated%, %veylock_type%, %veylock_method%");
        } catch (Throwable t) {
            getLogger().warning("Could not register PlaceholderAPI placeholders: " + t);
        }
    }

    private void registerCommands() {
        allow(Set.of());
        for (String name : COMMANDS) {
            PluginCommand cmd = getCommand(name);
            if (cmd != null) continue;
            getLogger().warning("Command /" + name + " missing from plugin.yml");
        }
    }

    private void allow(Set<String> before) {
        Set<String> allowed = new HashSet<>(before);
        Settings s = settings();
        if (bridge == null) {
            allowed.addAll(s.loginAliases);
            allowed.addAll(s.registerAliases);
            allowed.addAll(List.of("login", "l", "log", "register", "reg", "email", "2fa", "twofactor"));
        }
        allowed.addAll(s.allowedCommands);
        allowedWhileLocked = Set.copyOf(allowed);
    }

    private void tick() {
        try {
            if (!ready) return;
            listening.refresh();
            if (runtime != null) runtime.tick();
            if (joins != null) joins.cleanup();
            PremiumGate g = gate;
            if (g != null) g.cleanup();
            if (bridge != null) bridge.tick();
            lock.tick();
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Veylock tick failed", t);
        }
    }

    Object minecraft() {
        return minecraft;
    }

    Settings settings() {
        return core.settings();
    }

    VeylockCore core() {
        return core;
    }

    AuthRuntime runtime() {
        return runtime;
    }

    FloodgateHook floodgate() {
        return floodgate;
    }

    PremiumGate gate() {
        return gate;
    }

    OldLock lock() {
        return lock;
    }

    Homes homes() {
        return homes;
    }

    Set<String> allowedWhileLocked() {
        return allowedWhileLocked;
    }

    boolean waits(UUID id) {
        return bridge != null ? bridge.waiting(id) : lock.isLocked(id) || joins.waiting(id);
    }

    String messageFor(Player p, String key, Object... args) {
        AuthSession s = runtime == null ? null : runtime.auth().session(p.getUniqueId());
        if (s != null) return runtime.msg(s, key, args);
        boolean bedrock = floodgate != null && floodgate.isBedrock(p.getUniqueId());
        Object[] all = Arrays.copyOf(args, args.length + 2);
        all[args.length] = "player";
        all[args.length + 1] = p.getName();
        return core.messages().format(core.messages().languageFor(Extras.locale(p), bedrock), key, all);
    }

    void sendLockMessage(Player p, String key) {
        OldText.send(p, messageFor(p, key));
    }

    String blockedCommandKey(Player p) {
        AuthSession s = runtime == null ? null : runtime.auth().session(p.getUniqueId());
        return s == null || s.state() == AuthState.NEED_LOGIN ? "blocked-command" : "blocked-command-" + runtime.visualKey(s);
    }

    void loggedIn(Player p, AccountType type, LoginMethod method, boolean here) {
        if (!p.isOnline()) return;
        Bukkit.getPluginManager().callEvent(new VeylockLoginEvent(p, type, method));
        if (!here) return;
        if (method == LoginMethod.REGISTER) act(p, settings().afterRegisterActions);
        act(p, settings().afterLoginActions);
    }

    private void act(Player p, List<String> actions) {
        for (String line : actions) {
            int colon = line.indexOf(':');
            String kind = colon <= 0 ? "" : line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String text = colon <= 0 ? "" : line.substring(colon + 1).trim();
            String command = text.replace("<player>", p.getName());
            if (command.startsWith("/")) command = command.substring(1);
            switch (kind) {
                case "console" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                case "player" -> p.performCommand(command);
                case "message" -> OldText.send(p, text.replace("<player>", Messages.escape(p.getName())));
                default -> getLogger().warning("Unknown action '" + line + "' (use console: ..., player: ... or message: ...)");
            }
        }
    }

    void lockWaiting(Player p) {
        lock.lock(p, true);
        homes.joinedLocked(p);
    }

    void unlockAndAnnounce(Player p) {
        String held = lock.unlock(p);
        homes.release(p);
        listener.announced(p.getUniqueId());
        if (commandList != null) commandList.show(p);
        if (held != null) Bukkit.broadcastMessage(held);
    }

    private String text(String key, Object... args) {
        return core.messages().format(core.messages().defaultLanguage(), key, args);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!ready) {
            sender.sendMessage(OldText.legacy("<red>Veylock is not running (check the console)."));
            return true;
        }
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("veylock")) {
            admin(new OldSender(sender), args);
        } else if (!(sender instanceof Player p)) {
            OldText.send(sender, text("player-only"));
        } else if (bridge != null) {
            OldText.send(p, messageFor(p, "premium-needs-proxy"));
        } else {
            runtime.playerCommand(name, p.getUniqueId(), args);
        }
        return true;
    }

    private void admin(OldSender sender, String[] args) {
        boolean reload = args.length > 0 && args[0].equalsIgnoreCase("reload");
        if (bridge == null) {
            runtime.adminCommand(sender, args);
        } else if (!AuthRuntime.isAnyAdmin(sender)) {
            sender.send(text("about", "version", VeylockCore.VERSION, "author", AuthRuntime.AUTHOR, "website", AuthRuntime.WEBSITE));
        } else if (reload) {
            try {
                core.reload();
                bridge.reloadSecret();
                sender.send(text("admin-reloaded"));
            } catch (Exception e) {
                sender.send(text("admin-reload-failed", "error", String.valueOf(e.getMessage())));
            }
        } else {
            sender.send("<gray>Veylock " + VeylockCore.VERSION + " runs in <white>backend</white> mode: accounts are managed on the proxy (<aqua>/veylock</aqua> there). Here: <aqua>/veylock reload</aqua>");
        }
        if (reload) {
            homes.checkConfig();
            allow(allowedWhileLocked);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Completions.of(command.getName(), args, new OldSender(sender));
    }

    private void main(Runnable task) {
        if (Bukkit.isPrimaryThread()) task.run();
        else if (isEnabled()) Bukkit.getScheduler().runTask(this, task);
    }

    private final class OldSender implements Sender {
        private final CommandSender sender;

        OldSender(CommandSender sender) {
            this.sender = sender;
        }

        @Override
        public UUID uuid() {
            return sender instanceof Player p ? p.getUniqueId() : null;
        }

        @Override
        public String name() {
            return sender.getName();
        }

        @Override
        public boolean hasPermission(String permission) {
            return sender.hasPermission(permission);
        }

        @Override
        public void send(String miniMessage) {
            main(() -> OldText.send(sender, miniMessage));
        }

        @Override
        public Locale locale() {
            return sender instanceof Player p ? Extras.locale(p) : null;
        }
    }

    private final class Adapter implements PlatformAdapter {
        private void with(UUID id, Consumer<Player> action) {
            main(() -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null) action.accept(p);
            });
        }

        @Override
        public void send(UUID player, String miniMessage) {
            if (miniMessage != null && !miniMessage.isEmpty()) with(player, p -> OldText.send(p, miniMessage));
        }

        @Override
        public void kick(UUID player, String miniMessage) {
            with(player, p -> p.kickPlayer(OldText.legacy(miniMessage)));
        }

        @Override
        public Locale locale(UUID player) {
            Player p = Bukkit.getPlayer(player);
            return p == null ? null : Extras.locale(p);
        }

        @Override
        public boolean isOnline(UUID player) {
            return Bukkit.getPlayer(player) != null;
        }

        @Override
        public int onlineCount() {
            return Bukkit.getOnlinePlayers().size();
        }

        @Override
        public void onAuthenticated(AuthSession s) {
            with(s.uuid, p -> {
                unlockAndAnnounce(p);
                loggedIn(p, s.bedrock ? AccountType.BEDROCK : s.type(), s.method(), true);
            });
        }

        @Override
        public void onLocked(AuthSession s) {
            with(s.uuid, p -> {
                if (lock.isLocked(p.getUniqueId())) lock.refresh(p);
                else lockWaiting(p);
            });
        }

        @Override
        public boolean allowed(UUID player, String permission) {
            Player p = Bukkit.getPlayer(player);
            return p != null && p.hasPermission(permission);
        }

        @Override
        public boolean granted(UUID player, String permission) {
            return allowed(player, permission);
        }

        @Override
        public void run(UUID player, Runnable task) {
            with(player, p -> task.run());
        }

        @Override
        public void sound(UUID player, boolean good) {
            if (settings().lockSounds) with(player, p -> Extras.sound(p, good));
        }

        @Override
        public void notifyAdmins(String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            main(() -> {
                for (Player p : Bukkit.getOnlinePlayers()) if (p.hasPermission(AuthRuntime.NOTIFY_PERMISSION)) OldText.send(p, miniMessage);
            });
        }
    }

    private final class StandaloneVisuals implements OldLock.Visuals {
        private AuthSession session(Player p) {
            return runtime.auth().session(p.getUniqueId());
        }

        @Override
        public String look(Player p) {
            return runtime.visualKey(session(p));
        }

        @Override
        public String text(Player p, String kind) {
            AuthSession s = session(p);
            return messageFor(p, kind + runtime.visualKey(s), "seconds", s == null ? 0 : s.secondsLeft(settings().loginTimeoutSeconds));
        }

        @Override
        public float progress(Player p) {
            AuthSession s = session(p);
            return s == null ? 0f : s.secondsLeft(settings().loginTimeoutSeconds) / (float) settings().loginTimeoutSeconds;
        }
    }
}
