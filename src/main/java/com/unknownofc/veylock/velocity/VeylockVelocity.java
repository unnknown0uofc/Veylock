// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Continuation;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.InboundConnection;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.util.GameProfile;
import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.BridgeProtocol;
import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.common.PlatformAdapter;
import com.unknownofc.veylock.common.Sender;
import com.unknownofc.veylock.common.Text;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.auth.PreLoginDecision;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.Hmac;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class VeylockVelocity {
    private record Pending(LoginContext ctx, long created) {
    }

    private record Resolved(ProfileResolution res, InetAddress ip, long created) {
    }

    private record Denial(String key, Object[] args, long created) {
    }

    private record BackendWait(long deadline, String server) {
    }

    private final ProxyServer proxy;
    private final Logger slf4j;
    private final Path dataDir;
    private final MinecraftChannelIdentifier channel = MinecraftChannelIdentifier.create("veylock", "main");
    private final Map<InboundConnection, Pending> contexts = new ConcurrentHashMap<>();
    private final Map<UUID, Resolved> resolutions = new ConcurrentHashMap<>();
    private final Map<UUID, Denial> denials = new ConcurrentHashMap<>();
    private final Map<UUID, BackendWait> awaitingBackend = new ConcurrentHashMap<>();
    private final Set<UUID> welcomed = ConcurrentHashMap.newKeySet();

    private final Map<Player, AuthSession> byConnection = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
    private final Adapter adapter = new Adapter();

    private java.util.logging.Logger log;
    private VeylockCore core;
    private AuthRuntime runtime;
    private FloodgateHook floodgate;
    private BridgeProtocol bridge;
    private ScheduledTask ticker;
    private volatile boolean ready;
    private volatile Set<String> allowedCommands = Set.of();

    @Inject
    public VeylockVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path dataDir) {
        this.proxy = proxy;
        this.slf4j = logger;
        this.dataDir = dataDir;
    }

    @Subscribe
    public void onInit(ProxyInitializeEvent event) {
        log = JulBridge.create(slf4j);
        try {
            ClassLoader cl = getClass().getClassLoader();
            core = VeylockCore.configOnly(dataDir, log, cl::getResourceAsStream);
            core.startServices(cl, false);
            bridge = new BridgeProtocol(new Hmac(loadOrCreateSecret()));
            floodgate = FloodgateHook.tryCreate(cl, log);
            FloodgateHook.checkPrefixes(floodgate, core.settings(), log);
            runtime = new AuthRuntime(core, adapter, cl);
            VeylockApi.Holder.register(runtime);
            proxy.getChannelRegistrar().register(channel);
            registerCommands();
            ticker = proxy.getScheduler().buildTask(this, this::tick).delay(1, TimeUnit.SECONDS).repeat(1, TimeUnit.SECONDS).schedule();
            ready = true;
            if (proxy.getConfiguration().isOnlineMode()) {
                log.info("velocity.toml has online-mode = true. That works (Veylock decides online/offline for every player), "
                        + "but online-mode = false is the recommended setting.");
            }
            Settings s = core.settings();
            log.info("Veylock " + VeylockCore.VERSION + " by " + AuthRuntime.AUTHOR + " (" + AuthRuntime.WEBSITE + ")");
            log.info("Veylock " + VeylockCore.VERSION + " ready on Velocity | storage: " + core.auth().store().describe()
                    + " | premium uuid: " + s.premiumUuidMode + " | auth servers: " + (s.authServers.isEmpty() ? "none (in-place lock on backends)" : s.authServers));
            log.info("Backend secret: copy the content of " + dataDir.resolve("proxy-secret.txt") + " to backend.proxy-secret on every Paper server.");
        } catch (Throwable t) {
            ready = false;
            log.log(Level.SEVERE, "Veylock failed to start. For safety every login is refused until this is fixed.", t);
        }
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        ready = false;
        if (ticker != null) ticker.cancel();
        if (core != null) core.shutdown();
        VeylockApi.Holder.unregister(runtime);
    }

    private String loadOrCreateSecret() throws java.io.IOException {
        Path file = dataDir.resolve("proxy-secret.txt");
        if (Files.exists(file)) {
            String s = Files.readString(file, StandardCharsets.UTF_8).trim();
            if (s.length() >= 16) return s;
        }
        String secret = Hmac.randomSecret();
        Files.writeString(file, secret + "\n", StandardCharsets.UTF_8);
        return secret;
    }

    private void registerCommands() {
        Settings s = core.settings();
        Set<String> allowed = new HashSet<>();
        registerPlayerCommand("login", s.loginAliases, allowed);
        registerPlayerCommand("register", s.registerAliases, allowed);
        registerPlayerCommand("premium", List.of("premium"), allowed);
        registerPlayerCommand("changepassword", List.of("changepassword", "changepass"), null);
        registerPlayerCommand("logout", List.of("logout"), null);
        registerPlayerCommand("unregister", List.of("unregister"), null);
        registerPlayerCommand("cracked", List.of("cracked"), null);
        registerPlayerCommand("email", List.of("email"), allowed);
        registerPlayerCommand("discord", List.of("discord"), null);
        CommandMeta adminMeta = proxy.getCommandManager().metaBuilder("veylock").aliases("vlock").plugin(this).build();
        proxy.getCommandManager().register(adminMeta, new AdminCommand());
        allowedCommands = Set.copyOf(allowed);
    }

    private void registerPlayerCommand(String canonical, List<String> aliases, Set<String> allowed) {
        String primary = aliases.get(0);
        String[] rest = aliases.subList(1, aliases.size()).toArray(new String[0]);
        CommandMeta meta = proxy.getCommandManager().metaBuilder(primary).aliases(rest).plugin(this).build();
        proxy.getCommandManager().register(meta, new PlayerCommand(canonical));
        if (allowed != null) allowed.addAll(aliases);
    }

    private void tick() {
        try {
            if (!ready) return;
            runtime.tick();
            bridge.cleanup();
            long now = System.currentTimeMillis();
            contexts.values().removeIf(p -> now - p.created > 60_000);
            resolutions.values().removeIf(r -> now - r.created > 60_000);
            denials.values().removeIf(d -> now - d.created > 60_000);
            for (Map.Entry<UUID, BackendWait> e : awaitingBackend.entrySet()) {
                if (now < e.getValue().deadline) continue;
                awaitingBackend.remove(e.getKey());
                AuthSession s = runtime.auth().session(e.getKey());
                if (s == null || s.isAuthenticated()) continue;
                log.severe("Server '" + e.getValue().server + "' did not answer Veylock: install Veylock there (mode: backend) with the same proxy-secret, "
                        + "or configure proxy.auth-servers. The player was disconnected so they cannot play without logging in.");
                proxy.getPlayer(e.getKey()).ifPresent(p -> p.disconnect(Text.parse(runtime.msg(s, "kick-backend-missing"))));
            }
        } catch (Throwable t) {
            log.log(Level.WARNING, "Veylock tick failed", t);
        }
    }

    private Component kickText(String key, Object... args) {
        return Text.parse(runtime == null ? "<red>Veylock is not ready, please try again later." : runtime.msgDefault(key, args));
    }

    private static InetAddress address(InboundConnection c) {
        InetSocketAddress a = c.getRemoteAddress();
        return a == null ? null : a.getAddress();
    }

    private boolean isAuthServer(RegisteredServer server) {
        return server != null && core.settings().authServers.stream().anyMatch(n -> n.equalsIgnoreCase(server.getServerInfo().getName()));
    }

    private RegisteredServer pickAuthServer() {
        for (String name : core.settings().authServers) {
            Optional<RegisteredServer> s = proxy.getServer(name);
            if (s.isPresent()) return s.get();
        }
        return null;
    }

    private void sendState(Player player, AuthSession s) {
        if (bridge == null) return;
        Optional<ServerConnection> conn = player.getCurrentServer();
        if (conn.isEmpty()) return;
        BridgeProtocol.State state = new BridgeProtocol.State(player.getUniqueId(), s != null && s.isAuthenticated(),
                s == null ? null : (s.bedrock ? AccountType.BEDROCK : s.type()), s == null ? null : s.method(), player.getUsername());
        conn.get().sendPluginMessage(channel, bridge.encodeState(state));
    }

    private void routeAfterLogin(Player p) {
        Settings s = core.settings();
        if (s.authServers.isEmpty()) return;
        Optional<ServerConnection> current = p.getCurrentServer();
        if (current.isPresent() && !isAuthServer(current.get().getServer())) return;
        RegisteredServer target = null;
        if (!s.afterLoginServer.isEmpty()) target = proxy.getServer(s.afterLoginServer).orElse(null);
        if (target == null) {
            for (String name : proxy.getConfiguration().getAttemptConnectionOrder()) {
                if (s.authServers.stream().anyMatch(a -> a.equalsIgnoreCase(name))) continue;
                Optional<RegisteredServer> rs = proxy.getServer(name);
                if (rs.isPresent()) {
                    target = rs.get();
                    break;
                }
            }
        }
        if (target != null) p.createConnectionRequest(target).fireAndForget();
        else log.warning("No server to send " + p.getUsername() + " to after login: set proxy.after-login-server or Velocity's try list.");
    }

    @Subscribe(order = PostOrder.LATE)
    public void onPreLogin(PreLoginEvent event, Continuation continuation) {
        try {
            if (!ready) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(kickText("kick-internal")));
                continuation.resume();
                return;
            }
            PreLoginEvent.PreLoginComponentResult current = event.getResult();
            if (!current.isAllowed() || current.isForceOfflineMode()) {
                continuation.resume();
                return;
            }
            InboundConnection conn = event.getConnection();
            String name = event.getUsername();
            AuthService auth = runtime.auth();
            auth.decide(name, event.getUniqueId(), address(conn), auth.onlineState(name)).whenComplete((d, err) -> {
                try {
                    if (err != null || d == null) {
                        if (err != null) log.log(Level.WARNING, "Pre-login failed for " + name, err);
                        event.setResult(PreLoginEvent.PreLoginComponentResult.denied(kickText("kick-internal")));
                        return;
                    }
                    switch (d.action()) {
                        case FORCE_ONLINE -> {
                            event.setResult(PreLoginEvent.PreLoginComponentResult.forceOnlineMode());
                            contexts.put(conn, new Pending(d.context(), System.currentTimeMillis()));
                        }
                        case FORCE_OFFLINE -> {
                            event.setResult(PreLoginEvent.PreLoginComponentResult.forceOfflineMode());
                            contexts.put(conn, new Pending(d.context(), System.currentTimeMillis()));
                        }
                        default -> event.setResult(PreLoginEvent.PreLoginComponentResult.denied(kickText(d.messageKey(), d.args())));
                    }
                } catch (Throwable t) {
                    log.log(Level.WARNING, "Pre-login handling failed for " + name, t);
                    event.setResult(PreLoginEvent.PreLoginComponentResult.denied(kickText("kick-internal")));
                } finally {
                    continuation.resume();
                }
            });
        } catch (Throwable t) {
            log.log(Level.WARNING, "Pre-login failed", t);
            event.setResult(PreLoginEvent.PreLoginComponentResult.denied(kickText("kick-internal")));
            continuation.resume();
        }
    }

    @Subscribe(order = PostOrder.LAST)
    public void onGameProfile(GameProfileRequestEvent event, Continuation continuation) {
        try {
            if (!ready) {
                continuation.resume();
                return;
            }
            InboundConnection conn = event.getConnection();
            Pending pending = contexts.remove(conn);
            LoginContext ctx = pending == null ? null : pending.ctx;
            GameProfile profile = event.getGameProfile();
            InetAddress ip = address(conn);
            AuthService auth = runtime.auth();
            UUID id = profile.getId();
            boolean bedrock = floodgate != null && floodgate.isBedrock(id);
            CompletableFuture<ProfileResolution> future;
            if (bedrock) {
                future = auth.resolveBedrock(id, profile.getName(), floodgate.xuid(id), floodgate.linked(id), ip);
            } else if (event.isOnlineMode()) {
                GameProfile mojang = event.getOriginalProfile();
                future = auth.resolvePremium(ctx, mojang.getId(), mojang.getName(), ip);
            } else {
                future = auth.resolveCracked(ctx, event.getUsername(), ip);
            }
            future.whenComplete((r, err) -> {
                try {
                    if (err != null || r == null) {
                        if (err != null) log.log(Level.WARNING, "Profile resolution failed for " + event.getUsername(), err);
                        denials.put(id, new Denial("kick-internal", new Object[0], System.currentTimeMillis()));
                    } else if (r.denied()) {
                        denials.put(id, new Denial(r.denyKey(), r.denyArgs(), System.currentTimeMillis()));
                    } else {
                        if (!r.bedrock()) {
                            event.setGameProfile(profile.withId(r.uuid()).withName(r.name()));
                        }
                        resolutions.put(r.uuid(), new Resolved(r, ip, System.currentTimeMillis()));
                    }
                } catch (Throwable t) {
                    log.log(Level.WARNING, "Profile handling failed", t);
                    denials.put(id, new Denial("kick-internal", new Object[0], System.currentTimeMillis()));
                } finally {
                    continuation.resume();
                }
            });
        } catch (Throwable t) {
            log.log(Level.WARNING, "Game profile request failed", t);
            continuation.resume();
        }
    }

    @Subscribe(order = PostOrder.LAST)
    public void onLogin(LoginEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        Denial denial = denials.remove(id);
        Resolved resolved = resolutions.remove(id);
        if (!ready) {
            event.setResult(ResultedEvent.ComponentResult.denied(kickText("kick-internal")));
            return;
        }
        if (!event.getResult().isAllowed()) return;
        if (denial != null) {
            event.setResult(ResultedEvent.ComponentResult.denied(kickText(denial.key, denial.args)));
            return;
        }
        if (resolved == null) {
            log.warning("No Veylock identity for " + p.getUsername() + " (" + id + "): another plugin probably replaced the game profile "
                    + "after Veylock (GameProfileRequestEvent). Refusing the login for safety.");
            event.setResult(ResultedEvent.ComponentResult.denied(kickText("kick-internal")));
            return;
        }
        AuthService auth = runtime.auth();
        if (resolved.res.type() == AccountType.PREMIUM) {
            AuthSession other = auth.sessionByName(resolved.res.name());
            if (other != null && !other.isAuthenticated() && !other.uuid.equals(id)) {
                proxy.getPlayer(other.uuid).ifPresent(op -> op.disconnect(Text.parse(runtime.msg(other, "kick-name-claimed"))));
            }
        }
        byConnection.put(p, auth.openSession(resolved.res, resolved.ip));
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        Player p = event.getPlayer();
        AuthSession own = byConnection.remove(p);
        if (runtime == null || own == null) return;

        if (runtime.auth().session(p.getUniqueId()) == own) {
            welcomed.remove(p.getUniqueId());
            awaitingBackend.remove(p.getUniqueId());
        }
        runtime.auth().closeSession(own);
    }

    @Subscribe(order = PostOrder.LATE)
    public void onChooseInitialServer(PlayerChooseInitialServerEvent event) {
        if (!ready) return;
        AuthSession s = runtime.auth().session(event.getPlayer().getUniqueId());
        if (s != null && s.isAuthenticated()) return;
        if (core.settings().authServers.isEmpty()) return;
        RegisteredServer auth = pickAuthServer();
        if (auth != null) event.setInitialServer(auth);
        else log.warning("None of proxy.auth-servers " + core.settings().authServers + " exists in velocity.toml.");
    }

    @Subscribe(order = PostOrder.LATE)
    public void onServerPreConnect(ServerPreConnectEvent event) {
        if (!ready) {
            event.setResult(ServerPreConnectEvent.ServerResult.denied());
            return;
        }
        AuthSession s = runtime.auth().session(event.getPlayer().getUniqueId());
        if (s != null && s.isAuthenticated()) return;
        Optional<RegisteredServer> target = event.getResult().getServer();
        if (target.isEmpty()) return;
        Settings st = core.settings();
        boolean initial = event.getPreviousServer() == null;
        if (!st.authServers.isEmpty()) {
            if (!isAuthServer(target.get())) {
                RegisteredServer auth = pickAuthServer();
                if (initial && auth != null) event.setResult(ServerPreConnectEvent.ServerResult.allowed(auth));
                else event.setResult(ServerPreConnectEvent.ServerResult.denied());
            }
        } else if (!initial && st.blockServerSwitchBeforeLogin) {
            event.setResult(ServerPreConnectEvent.ServerResult.denied());
        }
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        if (!ready) return;
        Player p = event.getPlayer();
        AuthSession s = runtime.auth().session(p.getUniqueId());
        sendState(p, s);
        if (s == null) return;
        if (welcomed.add(p.getUniqueId())) runtime.joined(s);
        else if (!s.isAuthenticated()) adapter.onLocked(s);
        if (!s.isAuthenticated() && core.settings().authServers.isEmpty()) {
            String server = p.getCurrentServer().map(c -> c.getServerInfo().getName()).orElse("?");
            awaitingBackend.put(p.getUniqueId(), new BackendWait(System.currentTimeMillis() + core.settings().backendCheckSeconds * 1000L, server));
        }
    }

    @Subscribe(order = PostOrder.FIRST)
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().getId().equals(BridgeProtocol.CHANNEL)) return;

        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!ready || !(event.getSource() instanceof ServerConnection sc)) return;
        UUID requested = BridgeProtocol.decodeRequest(event.getData());
        Player p = sc.getPlayer();
        if (requested != null && p.getUniqueId().equals(requested)) {
            awaitingBackend.remove(requested);
            sendState(p, runtime.auth().session(requested));
        }
    }

    @Subscribe(order = PostOrder.FIRST)
    public void onCommand(CommandExecuteEvent event) {
        if (!(event.getCommandSource() instanceof Player p)) return;
        AuthSession s = ready ? runtime.auth().session(p.getUniqueId()) : null;
        if (s != null && s.isAuthenticated()) return;
        String root = event.getCommand().trim();
        int space = root.indexOf(' ');
        if (space >= 0) root = root.substring(0, space);
        root = root.toLowerCase(Locale.ROOT);
        if (root.startsWith("/")) root = root.substring(1);
        if (root.startsWith("veylock:")) root = root.substring("veylock:".length());
        if (s != null && allowedCommands.contains(root)) return;
        event.setResult(CommandExecuteEvent.CommandResult.denied());
        if (s != null) p.sendMessage(Text.parse(runtime.msg(s, "blocked-command")));
    }

    @Subscribe(order = PostOrder.FIRST)
    public void onChat(PlayerChatEvent event) {
        Player p = event.getPlayer();
        AuthSession s = ready ? runtime.auth().session(p.getUniqueId()) : null;
        if (s != null && s.isAuthenticated()) return;
        event.setResult(PlayerChatEvent.ChatResult.denied());
        if (s != null) p.sendMessage(Text.parse(runtime.msg(s, "blocked-chat")));
    }

    private final class PlayerCommand implements SimpleCommand {
        private final String canonical;

        PlayerCommand(String canonical) {
            this.canonical = canonical;
        }

        @Override
        public void execute(Invocation invocation) {
            if (!(invocation.source() instanceof Player p)) {
                invocation.source().sendMessage(kickText("player-only"));
                return;
            }
            if (!ready) return;
            runtime.playerCommand(canonical, p.getUniqueId(), invocation.arguments());
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            String[] a = invocation.arguments();
            if (a.length > 1) return List.of();
            String typed = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
            List<String> options = switch (canonical) {
                case "email" -> List.of("add", "verify", "remove", "show", "recover", "reset");
                case "discord" -> List.of("link", "unlink", "status");
                default -> List.of();
            };
            List<String> out = new ArrayList<>();
            for (String o : options) if (o.startsWith(typed)) out.add(o);
            return out;
        }
    }

    private final class AdminCommand implements SimpleCommand {
        @Override
        public void execute(Invocation invocation) {
            if (!ready) return;
            runtime.adminCommand(new VelocitySender(invocation.source()), invocation.arguments());
        }

        @Override
        public boolean hasPermission(Invocation invocation) {
            return true;
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            String[] a = invocation.arguments();
            if (a.length <= 1) {
                String prefix = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
                VelocitySender vs = new VelocitySender(invocation.source());
                List<String> subs = new ArrayList<>(List.of("about"));
                if (AuthRuntime.isAnyAdmin(vs)) subs.add("help");
                for (String sub : AuthRuntime.ADMIN_SUBCOMMANDS) if (AuthRuntime.canUseAdmin(vs, sub)) subs.add(sub);
                List<String> out = new ArrayList<>();
                for (String s : subs) {
                    if (s.startsWith(prefix)) out.add(s);
                }
                return out;
            }
            return List.of();
        }
    }

    private final class VelocitySender implements Sender {
        private final CommandSource source;

        VelocitySender(CommandSource source) {
            this.source = source;
        }

        @Override
        public UUID uuid() {
            return source instanceof Player p ? p.getUniqueId() : null;
        }

        @Override
        public String name() {
            return source instanceof Player p ? p.getUsername() : "CONSOLE";
        }

        @Override
        public boolean hasPermission(String permission) {
            return source.hasPermission(permission);
        }

        @Override
        public void send(String miniMessage) {
            source.sendMessage(Text.parse(miniMessage));
        }

        @Override
        public Locale locale() {
            return source instanceof Player p ? p.getEffectiveLocale() : null;
        }
    }

    private final class Adapter implements PlatformAdapter {
        @Override
        public void send(UUID player, String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            proxy.getPlayer(player).ifPresent(p -> p.sendMessage(Text.parse(miniMessage)));
        }

        @Override
        public void kick(UUID player, String miniMessage) {
            proxy.getPlayer(player).ifPresent(p -> p.disconnect(Text.parse(miniMessage)));
        }

        @Override
        public Locale locale(UUID player) {
            return proxy.getPlayer(player).map(Player::getEffectiveLocale).orElse(null);
        }

        @Override
        public boolean isOnline(UUID player) {
            return proxy.getPlayer(player).isPresent();
        }

        @Override
        public int onlineCount() {
            return proxy.getPlayerCount();
        }

        @Override
        public void onAuthenticated(AuthSession s) {
            awaitingBackend.remove(s.uuid);
            proxy.getPlayer(s.uuid).ifPresent(p -> {
                sendState(p, s);
                if (!core.settings().authServers.isEmpty()) {
                    p.clearTitle();
                    routeAfterLogin(p);
                }
            });
        }

        @Override
        public void onLocked(AuthSession s) {
            if (core.settings().authServers.isEmpty() || !core.settings().lockTitle) return;
            proxy.getPlayer(s.uuid).ifPresent(p -> {
                boolean login = s.state() == com.unknownofc.veylock.api.AuthState.NEED_LOGIN;
                Title title = Title.title(Text.parse(runtime.msg(s, login ? "title-login" : "title-register")),
                        Text.parse(runtime.msg(s, login ? "subtitle-login" : "subtitle-register")),
                        Title.Times.times(Duration.ZERO, Duration.ofSeconds(core.settings().loginTimeoutSeconds), Duration.ofMillis(500)));
                p.showTitle(title);
            });
        }

        @Override
        public boolean allowed(UUID player, String permission) {
            return proxy.getPlayer(player).map(p -> p.getPermissionValue(permission) != com.velocitypowered.api.permission.Tristate.FALSE).orElse(false);
        }

        @Override
        public void notifyAdmins(String miniMessage) {
            if (miniMessage == null || miniMessage.isEmpty()) return;
            for (Player p : proxy.getAllPlayers()) {
                if (p.hasPermission(AuthRuntime.NOTIFY_PERMISSION)) p.sendMessage(Text.parse(miniMessage));
            }
        }
    }
}
