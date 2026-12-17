// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.BridgeProtocol;
import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.common.PlatformAdapter;
import com.unknownofc.veylock.common.Sender;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.paper.api.VeylockLoginEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.Yaml;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

public final class VeylockPaper extends JavaPlugin implements CommandExecutor, TabCompleter {
    enum Mode { STANDALONE, BACKEND }

    private VeylockCore core;
    private Mode mode;
    private AuthRuntime runtime;
    private BackendBridge backend;
    private LockManager lock;
    private FloodgateHook floodgate;
    private volatile PremiumGate gate;
    private volatile boolean ready;
    private volatile Set<String> allowedWhileLocked = Set.of();

    @Override
    public void onEnable() {
        try {
            core = VeylockCore.configOnly(getDataFolder().toPath(), getLogger(), this::getResource);
            mode = resolveMode(core.settings());
            lock = new LockManager(this);
            floodgate = FloodgateHook.tryCreate(getClassLoader(), getLogger());
            FloodgateHook.checkPrefixes(floodgate, core.settings(), getLogger());
            if (mode == Mode.STANDALONE) {
                core.startServices(getClassLoader(), true);
                runtime = new AuthRuntime(core, new Adapter(), getClassLoader());
                VeylockApi.Holder.register(runtime);
                getServer().getPluginManager().registerEvents(new StandaloneListener(this), this);
                lock.visuals(new StandaloneVisuals());
                LogFilter.install(getLogger());
                if (Bukkit.getOnlineMode()) {
                    getLogger().info("server.properties has online-mode=true: every Java player is verified by Mojang and logged in automatically.");
                } else if (core.settings().verifyWithoutProxy) {
                    startPremiumGate();
                }
            } else {
                backend = new BackendBridge(this, lock);
                VeylockApi.Holder.register(backend);
                getServer().getMessenger().registerIncomingPluginChannel(this, BridgeProtocol.CHANNEL, backend);
                getServer().getMessenger().registerOutgoingPluginChannel(this, BridgeProtocol.CHANNEL);
                getServer().getPluginManager().registerEvents(backend, this);
                lock.visuals(backend.visuals());
            }
            getServer().getPluginManager().registerEvents(new LockListener(this, lock), this);
            registerCommands();
            hookPlaceholderApi();
            getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
            ready = true;
            getLogger().info("Veylock " + VeylockCore.VERSION + " by " + AuthRuntime.AUTHOR + " (" + AuthRuntime.WEBSITE + ")");
            getLogger().info("Veylock " + VeylockCore.VERSION + " enabled in " + mode + " mode"
                    + (mode == Mode.STANDALONE ? " | storage: " + core.auth().store().describe() : ""));
            if (mode == Mode.STANDALONE && gate == null && !Bukkit.getOnlineMode()) {
                getLogger().info("Premium auto-login is off on this standalone server: use the Veylock Velocity proxy,"
                        + " or set premium.verify-without-proxy: true (Mojang verification on this server).");
            }
        } catch (Throwable t) {
            ready = false;
            getLogger().log(Level.SEVERE, "Veylock failed to start. For safety nobody can join until this is fixed.", t);
            getServer().getPluginManager().registerEvents(new FailSafe(), this);
        }
    }

    @Override
    public void onDisable() {
        ready = false;
        PremiumGate g = gate;
        gate = null;
        if (g != null) g.uninstall();
        if (lock != null) lock.unlockAll();
        if (core != null) core.shutdown();
        VeylockApi.Holder.unregister(runtime);
        VeylockApi.Holder.unregister(backend);
    }

    private static final class FailSafe implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreLogin(AsyncPlayerPreLoginEvent e) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.parse("<red>The login system failed to start. Please try again later."));
        }
    }

    private void startPremiumGate() {
        if (velocityForwardingEnabled()) {
            getLogger().severe("premium.verify-without-proxy stays OFF: Velocity forwarding is enabled in Paper's config (this server is meant to run behind a proxy).");
            return;
        }
        if (bungeeCordEnabled()) {
            getLogger().severe("premium.verify-without-proxy stays OFF: spigot.yml has settings.bungeecord: true, which lets any client fake its UUID"
                    + " when there is no proxy in front. Set it to false on a server players join directly.");
            return;
        }
        try {
            Object craftServer = Bukkit.getServer();
            Object minecraftServer = craftServer.getClass().getMethod("getServer").invoke(craftServer);
            LoginInternals nms = LoginInternals.resolve(minecraftServer, minecraftServer.getClass().getClassLoader());
            PremiumGate g = new PremiumGate(core.auth(), nms, getLogger());
            g.notifier(runtime::notifyAdmins);
            g.install();
            gate = g;
            core.auth().standalone(false);
            getLogger().info("Premium auto-login without proxy is ON: Minecraft asks Mojang to verify premium players on this server ("
                    + nms.describe() + "). Cracked players use /register and /login, Bedrock players join through Floodgate.");
        } catch (Throwable t) {
            gate = null;
            getLogger().log(Level.SEVERE, "premium.verify-without-proxy could not start on this server version (" + t
                    + "). It stays OFF: premium accounts keep logging in with a password, nothing is left open.", t);
        }
    }

    PremiumGate gate() {
        return gate;
    }

    @SuppressWarnings("unchecked")
    private boolean bungeeCordEnabled() {
        Path p = Path.of("spigot.yml");
        if (!Files.exists(p)) return false;
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(r);
            return root instanceof Map<?, ?> m && m.get("settings") instanceof Map<?, ?> sm && Boolean.TRUE.equals(sm.get("bungeecord"));
        } catch (Exception e) {
            getLogger().warning("Could not read spigot.yml (" + e + "): assuming bungeecord is enabled, premium.verify-without-proxy stays off");
            return true;
        }
    }

    private Mode resolveMode(Settings s) {
        if (s.paperMode == Settings.PaperMode.BACKEND) return Mode.BACKEND;
        if (s.paperMode == Settings.PaperMode.STANDALONE) return Mode.STANDALONE;
        if (velocityForwardingEnabled()) {
            getLogger().info("Velocity forwarding is enabled in Paper's config: running in backend mode.");
            return Mode.BACKEND;
        }
        return Mode.STANDALONE;
    }

    @SuppressWarnings("unchecked")
    private boolean velocityForwardingEnabled() {
        for (String file : List.of("config/paper-global.yml", "config/paper.yml", "paper.yml")) {
            Path p = Path.of(file);
            if (!Files.exists(p)) continue;
            try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                Object root = new Yaml().load(r);
                if (!(root instanceof Map<?, ?> m)) continue;
                Object proxies = m.get("proxies");
                if (proxies instanceof Map<?, ?> pm && pm.get("velocity") instanceof Map<?, ?> vm && Boolean.TRUE.equals(vm.get("enabled"))) return true;
                Object settings = m.get("settings");
                if (settings instanceof Map<?, ?> sm && sm.get("velocity-support") instanceof Map<?, ?> vs && Boolean.TRUE.equals(vs.get("enabled"))) return true;
            } catch (Exception e) {
                getLogger().fine("Could not read " + file + ": " + e);
            }
        }
        return false;
    }

    private void tick() {
        try {
            if (!ready) return;
            if (runtime != null) runtime.tick();
            PremiumGate g = gate;
            if (g != null) g.cleanup();
            if (backend != null) backend.tick();
            lock.tick();
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Veylock tick failed", t);
        }
    }

    private void hookPlaceholderApi() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) return;
        try {
            PlaceholderRegistrar.register(this);
            getLogger().info("PlaceholderAPI hooked: %veylock_authenticated%, %veylock_type%, %veylock_method%");
        } catch (Throwable t) {
            getLogger().warning("Could not register PlaceholderAPI placeholders: " + t);
        }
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

    LockManager lock() {
        return lock;
    }

    Set<String> allowedWhileLocked() {
        return allowedWhileLocked;
    }

    boolean ready() {
        return ready;
    }

    String messageFor(Player p, String key, Object... args) {
        if (runtime != null) {
            AuthSession s = runtime.auth().session(p.getUniqueId());
            if (s != null) return runtime.msg(s, key, args);
        }
        boolean bedrock = floodgate != null && floodgate.isBedrock(p.getUniqueId());
        String lang = core.messages().languageFor(p.locale(), bedrock);
        Object[] all = java.util.Arrays.copyOf(args, args.length + 2);
        all[args.length] = "player";
        all[args.length + 1] = p.getName();
        return core.messages().format(lang, key, all);
    }

    void sendLockMessage(Player p, String key) {
        p.sendMessage(Text.parse(messageFor(p, key)));
    }

    void runSync(Runnable r) {
        if (Bukkit.isPrimaryThread()) r.run();
        else if (isEnabled()) Bukkit.getScheduler().runTask(this, r);
    }

    void fireLoginEvent(Player p, AccountType type, LoginMethod method) {
        Bukkit.getPluginManager().callEvent(new VeylockLoginEvent(p, type, method));
    }

    private void registerCommands() {
        Set<String> allowed = new HashSet<>();
        if (mode == Mode.STANDALONE) {
            allowed.addAll(settings().loginAliases);
            allowed.addAll(settings().registerAliases);
            allowed.addAll(List.of("login", "l", "log", "register", "reg", "email"));
        }
        allowedWhileLocked = Set.copyOf(allowed);
        for (String name : List.of("login", "register", "changepassword", "logout", "unregister", "premium", "cracked", "email", "discord", "veylock")) {
            PluginCommand cmd = getCommand(name);
            if (cmd == null) {
                getLogger().warning("Command /" + name + " missing from plugin.yml");
                continue;
            }
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!ready) {
            sender.sendMessage(Text.parse("<red>Veylock is not running (check the console)."));
            return true;
        }
        if (name.equals("veylock")) {
            if (mode == Mode.STANDALONE) {
                runtime.adminCommand(new PaperSender(sender), args);
            } else if (!AuthRuntime.isAnyAdmin(new PaperSender(sender))) {
                sender.sendMessage(Text.parse(core.messages().format(core.messages().defaultLanguage(), "about",
                        "version", VeylockCore.VERSION, "author", AuthRuntime.AUTHOR, "website", AuthRuntime.WEBSITE)));
            } else if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                try {
                    core.reload();
                    backend.reloadSecret();
                    sender.sendMessage(Text.parse(core.messages().format(core.messages().defaultLanguage(), "admin-reloaded")));
                } catch (Exception e) {
                    sender.sendMessage(Text.parse(core.messages().format(core.messages().defaultLanguage(), "admin-reload-failed", "error", String.valueOf(e.getMessage()))));
                }
            } else {
                sender.sendMessage(Text.parse("<gray>Veylock " + VeylockCore.VERSION + " runs in <white>backend</white> mode: accounts are managed on the proxy (<aqua>/veylock</aqua> there). Here: <aqua>/veylock reload</aqua>"));
            }
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Text.parse(core.messages().format(core.messages().defaultLanguage(), "player-only")));
            return true;
        }
        if (mode == Mode.BACKEND) {
            p.sendMessage(Text.parse(messageFor(p, "premium-needs-proxy")));
            return true;
        }
        runtime.playerCommand(name, p.getUniqueId(), args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        String typed = args[0].toLowerCase(Locale.ROOT);
        List<String> options = switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "email" -> List.of("add", "verify", "remove", "show", "recover", "reset");
            case "discord" -> List.of("link", "unlink", "status");
            case "veylock" -> {
                List<String> subs = new ArrayList<>(List.of("about"));
                PaperSender ps = new PaperSender(sender);
                if (AuthRuntime.isAnyAdmin(ps)) subs.add("help");
                for (String sub : AuthRuntime.ADMIN_SUBCOMMANDS) if (AuthRuntime.canUseAdmin(ps, sub)) subs.add(sub);
                yield subs;
            }
            default -> List.of();
        };
        List<String> out = new ArrayList<>();
        for (String o : options) if (o.startsWith(typed)) out.add(o);
        return out;
    }

    private static final class PaperSender implements Sender {
        private final CommandSender sender;

        PaperSender(CommandSender sender) {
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
            if (Bukkit.isPrimaryThread()) sender.sendMessage(Text.parse(miniMessage));
            else Bukkit.getScheduler().runTask(Bukkit.getPluginManager().getPlugin("Veylock"), () -> sender.sendMessage(Text.parse(miniMessage)));
        }

        @Override
        public Locale locale() {
            return sender instanceof Player p ? p.locale() : null;
        }
    }

    private final class Adapter implements PlatformAdapter {
        @Override
        public void send(UUID player, String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            runSync(() -> {
                Player p = Bukkit.getPlayer(player);
                if (p != null) p.sendMessage(Text.parse(miniMessage));
            });
        }

        @Override
        public void kick(UUID player, String miniMessage) {
            runSync(() -> {
                Player p = Bukkit.getPlayer(player);
                if (p != null) p.kick(Text.parse(miniMessage));
            });
        }

        @Override
        public Locale locale(UUID player) {
            Player p = Bukkit.getPlayer(player);
            return p == null ? null : p.locale();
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
            runSync(() -> {
                Player p = Bukkit.getPlayer(s.uuid);
                if (p == null) return;
                lock.unlock(p);
                fireLoginEvent(p, s.bedrock ? AccountType.BEDROCK : s.type(), s.method());
            });
        }

        @Override
        public void onLocked(AuthSession s) {
            runSync(() -> {
                Player p = Bukkit.getPlayer(s.uuid);
                if (p != null) lock.lock(p, true);
            });
        }

        @Override
        public boolean allowed(UUID player, String permission) {
            Player p = Bukkit.getPlayer(player);
            return p != null && p.hasPermission(permission);
        }

        @Override
        public void notifyAdmins(String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            runSync(() -> {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission(AuthRuntime.NOTIFY_PERMISSION)) p.sendMessage(Text.parse(miniMessage));
                }
            });
        }
    }

    private final class StandaloneVisuals implements LockManager.Visuals {
        private AuthSession session(Player p) {
            return runtime.auth().session(p.getUniqueId());
        }

        private boolean login(Player p) {
            AuthSession s = session(p);
            return s != null && s.state() == AuthState.NEED_LOGIN;
        }

        @Override
        public String title(Player p) {
            return messageFor(p, login(p) ? "title-login" : "title-register");
        }

        @Override
        public String subtitle(Player p) {
            return messageFor(p, login(p) ? "subtitle-login" : "subtitle-register");
        }

        @Override
        public String bossbar(Player p) {
            AuthSession s = session(p);
            long left = s == null ? 0 : s.secondsLeft(settings().loginTimeoutSeconds);
            return messageFor(p, login(p) ? "bossbar-login" : "bossbar-register", "seconds", left);
        }

        @Override
        public float progress(Player p) {
            AuthSession s = session(p);
            if (s == null) return 0f;
            return s.secondsLeft(settings().loginTimeoutSeconds) / (float) settings().loginTimeoutSeconds;
        }
    }
}
