// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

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
import com.unknownofc.veylock.common.ClientSupport;
import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.common.LogFilter;
import com.unknownofc.veylock.common.LuckPermsHook;
import com.unknownofc.veylock.common.MiniText;
import com.unknownofc.veylock.common.PlatformAdapter;
import com.unknownofc.veylock.common.Sender;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.paper.api.VeylockLoginEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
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

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
    private Tasks tasks;
    private StandaloneListener standalone;
    private WaitingPlace place;
    private PacketGuard guard;
    private LockListener lockListener;
    private WindowSupport windows;
    private volatile boolean ready;
    private volatile Set<String> allowedWhileLocked = Set.of();

    @Override
    public void onEnable() {
        try {
            tasks = Tasks.create(this);
            core = VeylockCore.configOnly(getDataFolder().toPath(), getLogger(), this::getResource);
            mode = ProxySettings.backend(core.settings(), getLogger()) ? Mode.BACKEND : Mode.STANDALONE;
            place = new WaitingPlace(this);
            guard = new PacketGuard(getLogger(), new PaperChannelHook());
            guard.install();
            lock = new LockManager(this, guard);
            floodgate = FloodgateHook.tryCreate(getClassLoader(), getLogger());
            FloodgateHook.checkPrefixes(floodgate, core.settings(), getLogger());
            if (mode == Mode.STANDALONE) {
                core.startServices(getClassLoader(), true);
                if (ProxySettings.bungeeCord(getLogger())) {
                    core.auth().forgeableAddresses(true);
                    getLogger().warning(ProxySettings.warning());
                }
                runtime = new AuthRuntime(core, new Adapter(), getClassLoader());
                VeylockApi.Holder.register(runtime);
                standalone = new StandaloneListener(this);
                getServer().getPluginManager().registerEvents(standalone, this);
                getServer().getPluginManager().registerEvents(spawnListener(), this);
                windows = createWindows();
                if (windows != null) getServer().getPluginManager().registerEvents(windows, this);
                lock.visuals(new StandaloneVisuals());
                LogFilter.install(this::settings, this::notLoggedIn, getLogger());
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
            lockListener = new LockListener(this, lock);
            getServer().getPluginManager().registerEvents(lockListener, this);
            getServer().getPluginManager().registerEvents(place, this);
            place.checkConfig();
            registerCommands();
            hookPlaceholderApi();
            LuckPermsHook.install(getClassLoader(), this, this::settings, getLogger());
            applyLinks();
            tasks.timer(this::tick, 20L, 20L);
            ready = true;
            restarted();
            getLogger().info("Veylock " + VeylockCore.VERSION + " by " + AuthRuntime.AUTHOR + " (" + AuthRuntime.WEBSITE + ")");
            getLogger().info("Veylock " + VeylockCore.VERSION + " enabled in " + mode + " mode"
                    + (mode == Mode.STANDALONE ? " | storage: " + core.auth().store().describe()
                    + " | login window: " + (windows == null ? "not available on this version (chat commands are used)" : core.settings().loginWindow ? "on (Minecraft 1.21.6+ clients)" : "off") : ""));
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
        if (windows != null) windows.shutdown();
        if (lock != null) lock.shutdown();
        if (guard != null) guard.uninstall();
        if (core != null) core.shutdown();
        VeylockApi.Holder.unregister(runtime);
        VeylockApi.Holder.unregister(backend);
    }

    private void restarted() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (mode == Mode.BACKEND) backend.onJoin(p);
            else p.kick(Text.parse(messageFor(p, "kick-restarting")));
        }
    }

    private static boolean present(String... classes) {
        try {
            for (String c : classes) Class.forName(c, false, VeylockPaper.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private Listener spawnListener() {
        return present("io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent") ? new AsyncSpawnListener(this) : new SpawnListener(this);
    }

    private WindowSupport createWindows() {
        if (!present("io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent",
                "io.papermc.paper.event.player.PlayerCustomClickEvent", "io.papermc.paper.dialog.Dialog")) return null;
        try {
            return new PaperWindows(this, ClientSupport.detect(getClassLoader()));
        } catch (RuntimeException | LinkageError e) {
            getLogger().warning("The login window cannot be used on this server version (" + e + "): players log in with chat commands.");
            return null;
        }
    }

    private boolean notLoggedIn(String name) {
        AuthSession s = core.auth().sessionByName(name);
        return s != null && !s.isAuthenticated();
    }

    private void applyLinks() {
        if (!present("org.bukkit.ServerLinks")) return;
        try {
            LinkMenu.apply(core.settings(), getLogger());
        } catch (RuntimeException | LinkageError e) {
            getLogger().warning("Could not set the pause menu links: " + e);
        }
    }

    Tasks tasks() {
        return tasks;
    }

    StandaloneListener standalone() {
        return standalone;
    }

    WaitingPlace place() {
        return place;
    }

    private static final class FailSafe implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreLogin(AsyncPlayerPreLoginEvent e) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.parse("<red>The login system failed to start. Please try again later."));
        }
    }

    private void startPremiumGate() {
        if (ProxySettings.velocity(getLogger())) {
            getLogger().severe("premium.verify-without-proxy stays OFF: Velocity forwarding is enabled in Paper's config (this server is meant to run behind a proxy).");
            return;
        }
        if (ProxySettings.bungeeCord(getLogger())) {
            getLogger().severe("premium.verify-without-proxy stays OFF: spigot.yml has settings.bungeecord: true, which lets any client fake its UUID"
                    + " when there is no proxy in front. Set it to false on a server players join directly.");
            return;
        }
        try {
            Object craftServer = Bukkit.getServer();
            Object minecraftServer = craftServer.getClass().getMethod("getServer").invoke(craftServer);
            LoginInternals nms = LoginInternals.resolve(minecraftServer, minecraftServer.getClass().getClassLoader(), Bukkit.getMinecraftVersion());
            PremiumGate g = new PremiumGate(core.auth(), nms, getLogger(), new PaperChannelHook());
            g.notifier(runtime::notifyAdmins);
            g.explain(LoginRefusal.find(craftServer, "net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket", "net.minecraft.network.protocol.login.PacketLoginOutDisconnect"), this::rejoinHint);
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

    private String rejoinHint(LoginContext login) {
        String hint = runtime.rejoinHint(login);
        return hint == null ? null : MiniText.legacy(hint);
    }

    PremiumGate gate() {
        return gate;
    }

    private void tick() {
        try {
            if (!ready) return;
            if (runtime != null) runtime.tick();
            if (standalone != null) standalone.cleanup();
            PremiumGate g = gate;
            if (g != null) g.cleanup();
            if (backend != null) backend.tick();
            lock.tick();
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Veylock tick failed", t);
        }
    }

    private void reloaded() {
        place.checkConfig();
        applyLinks();
        Set<String> allowed = new HashSet<>(allowedWhileLocked);
        allowed.addAll(settings().allowedCommands);
        allowedWhileLocked = Set.copyOf(allowed);
    }

    private void hookPlaceholderApi() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) return;
        try {
            VeylockExpansion.hook();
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

    String blockedCommandKey(Player p) {
        AuthSession s = runtime == null ? null : runtime.auth().session(p.getUniqueId());
        if (s == null || s.state() == AuthState.NEED_LOGIN) return "blocked-command";
        return "blocked-command-" + runtime.visualKey(s);
    }

    void loggedIn(Player p, AccountType type, LoginMethod method, boolean here) {
        if (!p.isOnline()) return;
        Bukkit.getPluginManager().callEvent(new VeylockLoginEvent(p, type, method));
        if (!here) return;
        Settings s = settings();
        if (method == LoginMethod.REGISTER) Actions.run(this, p, s.afterRegisterActions);
        Actions.run(this, p, s.afterLoginActions);
    }

    boolean hidesCommands(UUID id) {
        return mode == Mode.BACKEND ? backend.waiting(id) : lock.isLocked(id) || standalone.waiting(id, null);
    }

    void lockWaiting(Player p) {
        lock.lock(p, true);
        place.joinedLocked(p);
    }

    void unlockAndAnnounce(Player p) {
        Component held = lock.unlock(p);
        place.release(p);
        lockListener.announced(p.getUniqueId());
        lockListener.showCommands(p);
        if (held != null) Bukkit.getServer().sendMessage(held);
    }

    private void registerCommands() {
        Set<String> allowed = new HashSet<>();
        if (mode == Mode.STANDALONE) {
            allowed.addAll(settings().loginAliases);
            allowed.addAll(settings().registerAliases);
            allowed.addAll(List.of("login", "l", "log", "register", "reg", "email", "2fa", "twofactor"));
        }
        allowed.addAll(settings().allowedCommands);
        allowedWhileLocked = Set.copyOf(allowed);
        for (String name : List.of("login", "register", "changepassword", "logout", "unregister", "premium", "cracked", "email", "discord", "2fa", "account", "veylock")) {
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
                if (args.length > 0 && args[0].equalsIgnoreCase("reload")) reloaded();
            } else if (!AuthRuntime.isAnyAdmin(new PaperSender(sender))) {
                sender.sendMessage(Text.parse(core.messages().format(core.messages().defaultLanguage(), "about",
                        "version", VeylockCore.VERSION, "author", AuthRuntime.AUTHOR, "website", AuthRuntime.WEBSITE)));
            } else if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                try {
                    core.reload();
                    backend.reloadSecret();
                    reloaded();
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
        return Completions.of(command.getName(), args, new PaperSender(sender));
    }

    private final class PaperSender implements Sender {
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
            if (sender instanceof Player p) tasks.player(p, () -> p.sendMessage(Text.parse(miniMessage)));
            else tasks.global(() -> sender.sendMessage(Text.parse(miniMessage)));
        }

        @Override
        public Locale locale() {
            return sender instanceof Player p ? p.locale() : null;
        }
    }

    private final class Adapter implements PlatformAdapter {
        private void with(UUID player, java.util.function.Consumer<Player> action) {
            Player p = Bukkit.getPlayer(player);
            if (p != null) tasks.player(p, () -> action.accept(p));
        }

        @Override
        public void send(UUID player, String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            with(player, p -> p.sendMessage(Text.parse(miniMessage)));
        }

        @Override
        public void kick(UUID player, String miniMessage) {
            with(player, p -> p.kick(Text.parse(miniMessage)));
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
        public Windows.View view(AuthSession session) {
            return windows == null ? null : windows.view(session);
        }

        @Override
        public void sound(UUID player, boolean good) {
            if (!settings().lockSounds) return;
            with(player, p -> p.playSound(good ? GOOD : BAD));
        }

        @Override
        public void notifyAdmins(String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            for (Player p : Bukkit.getOnlinePlayers()) {
                tasks.player(p, () -> {
                    if (p.hasPermission(AuthRuntime.NOTIFY_PERMISSION)) p.sendMessage(Text.parse(miniMessage));
                });
            }
        }
    }

    private static final Sound GOOD = Sound.sound(Key.key("minecraft", "entity.experience_orb.pickup"), Sound.Source.MASTER, 0.6f, 1.1f);
    private static final Sound BAD = Sound.sound(Key.key("minecraft", "block.note_block.bass"), Sound.Source.MASTER, 0.6f, 0.7f);

    private final class StandaloneVisuals implements LockManager.Visuals {
        private AuthSession session(Player p) {
            return runtime.auth().session(p.getUniqueId());
        }

        @Override
        public String look(Player p) {
            return runtime.visualKey(session(p));
        }

        private String text(Player p, String kind) {
            AuthSession s = session(p);
            long left = s == null ? 0 : s.secondsLeft(settings().loginTimeoutSeconds);
            return messageFor(p, kind + runtime.visualKey(s), "seconds", left);
        }

        @Override
        public String title(Player p) {
            return text(p, "title-");
        }

        @Override
        public String subtitle(Player p) {
            return text(p, "subtitle-");
        }

        @Override
        public String bossbar(Player p) {
            return text(p, "bossbar-");
        }

        @Override
        public String actionbar(Player p) {
            return text(p, "actionbar-");
        }

        @Override
        public float progress(Player p) {
            AuthSession s = session(p);
            if (s == null) return 0f;
            return s.secondsLeft(settings().loginTimeoutSeconds) / (float) settings().loginTimeoutSeconds;
        }
    }
}
