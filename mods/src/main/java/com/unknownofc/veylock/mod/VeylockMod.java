// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.api.VeylockApi;
import com.unknownofc.veylock.common.AuthRuntime;
import com.unknownofc.veylock.common.ClientSupport;
import com.unknownofc.veylock.common.FloodgateHook;
import com.unknownofc.veylock.common.LuckPermsHook;
import com.unknownofc.veylock.common.PlatformAdapter;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.auth.PreLoginDecision;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.util.UuidUtil;
import io.netty.channel.Channel;
import io.netty.channel.EventLoop;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class VeylockMod {
    static final Logger LOG = Native.logger();

    private static final ThreadLocal<LoginState> ASKING = new ThreadLocal<>();
    private static volatile VeylockMod instance;
    private static volatile boolean failed;

    final MinecraftServer server;
    private final VeylockCore core;
    private final AuthRuntime runtime;
    private final Permissions permissions = new Permissions(LOG);
    private final Map<UUID, LoginState> online = new ConcurrentHashMap<>();
    private volatile FloodgateHook floodgate;
    private volatile ClientSupport clients;
    private int ticks;

    private VeylockMod(MinecraftServer server, VeylockCore core) {
        this.server = server;
        this.core = core;
        this.runtime = new AuthRuntime(core, new Adapter(), VeylockMod.class.getClassLoader());
    }

    public static void start(MinecraftServer server) {
        if (instance != null) return;
        try {
            Path dir = Native.directory(server).resolve("config").resolve("veylock");
            VeylockCore core = VeylockCore.configOnly(dir, LOG, name -> VeylockMod.class.getResourceAsStream("/veylock/" + name));
            if (behindProxy(core.settings(), dir.getParent())) return;
            core.startServices(VeylockMod.class.getClassLoader(), false);
            VeylockMod mod = new VeylockMod(server, core);
            VeylockApi.Holder.register(mod.runtime);
            instance = mod;
            LOG.info("Veylock " + VeylockCore.VERSION + " by " + AuthRuntime.AUTHOR + " (" + AuthRuntime.WEBSITE + ")");
            LOG.info("Veylock " + VeylockCore.VERSION + " enabled on " + Loader.name() + " | storage: " + core.auth().store().describe()
                    + " | " + Native.LOGIN);
        } catch (Throwable t) {
            failed = true;
            LOG.log(Level.SEVERE, "Veylock failed to start. For safety nobody can join until this is fixed.", t);
        }
    }

    private static boolean behindProxy(Settings s, Path config) {
        String mod = Proxies.installed();
        boolean protects = mod != null && Proxies.protects(mod, config);
        if (s.paperMode == Settings.PaperMode.BACKEND) {
            LOG.info("Veylock is off on this server (mode: backend). Install Veylock on Velocity; players log in there before they get here.");
            if (!protects) {
                LOG.warning("Veylock protects nobody here and no forwarding mod refuses direct connections: anybody who reaches this port can join with any name."
                        + " Close it with a firewall, or set up FabricProxy-Lite, NeoVelocity or Proxy-Compatible-Forge.");
            }
            return true;
        }
        if (mod == null || s.paperMode != Settings.PaperMode.AUTO) return false;
        if (!protects) {
            LOG.warning(mod + " is installed but does not protect this server yet (no secret, or forwarding is off), so Veylock stays on."
                    + " If this server is behind Velocity, finish the setup of " + mod + " and restart.");
            return false;
        }
        LOG.warning("Veylock is off on this server: " + mod + " only lets players in through your proxy. Install Veylock on Velocity;"
                + " players log in there before they get here. To use Veylock here instead, remove " + mod + ".");
        return true;
    }

    public static void stop() {
        VeylockMod m = instance;
        if (m == null) return;
        instance = null;
        failed = true;
        for (LoginState s : m.online.values()) if (s.waiting != null) s.waiting.refuse("kick-restarting");
        m.core.shutdown();
        VeylockApi.Holder.unregister(m.runtime);
    }

    public static void tick() {
        VeylockMod m = instance;
        if (m == null) return;
        if (m.ticks++ == 0) m.hooks();
        if (m.ticks % 20 != 0) return;
        try {
            m.runtime.tick();
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Veylock tick failed", e);
        }
    }

    private void hooks() {
        ClassLoader loader = VeylockMod.class.getClassLoader();
        floodgate = FloodgateHook.tryCreate(loader, LOG);
        FloodgateHook.checkPrefixes(floodgate, core.settings(), LOG);
        clients = ClientSupport.detect(loader);
        permissions.connect(loader);
        LuckPermsHook.install(loader, null, core::settings, LOG);
        if (server.usesAuthentication()) {
            LOG.info("server.properties has online-mode=true: every Java player is verified by Mojang. Set it to false to let offline players join with a password.");
        }
    }

    static LoginState state(Connection connection) {
        return ((VeylockConnection) connection).veylock$state();
    }

    AuthRuntime runtime() {
        return runtime;
    }

    Settings settings() {
        return core.settings();
    }

    Permissions permissions() {
        return permissions;
    }

    static VeylockMod instance() {
        return instance;
    }

    private Component message(String key, Object... args) {
        return Native.text(runtime.msgDefault(key, args));
    }

    Component message(AuthSession s, String key, Object... args) {
        return Native.text(runtime.msg(s, key, args));
    }

    static Component broken() {
        return Native.text("<red>The login system is not running. Please try again later.");
    }

    private static InetAddress address(Connection c) {
        return c.getRemoteAddress() instanceof InetSocketAddress a ? a.getAddress() : InetAddress.getLoopbackAddress();
    }

    public static void host(Connection connection, ClientIntentionPacket packet) {
        state(connection).host = Native.host(packet);
    }

    public static boolean hello(Connection connection, String name, UUID claimed, Runnable again, Consumer<Component> refuse) {
        VeylockMod m = instance;
        LoginState s = state(connection);
        if (m == null) {
            if (!failed) return false;
            refuse.accept(broken());
            return true;
        }
        if (s.decision != null) return s.refused;
        if (s.asked) {
            s.refused = true;
            refuse.accept(broken());
            return true;
        }
        s.asked = true;
        InetAddress ip = address(connection);
        AuthService auth = m.runtime.auth();
        CompletableFuture<PreLoginDecision> f;
        if (m.server.usesAuthentication()) {
            f = CompletableFuture.completedFuture(new PreLoginDecision(PreLoginDecision.Action.FORCE_ONLINE, null, new Object[0], new LoginContext(name, ip)));
        } else {
            f = auth.decide(name, claimed, ip, auth.onlineState(name), s.host);
        }
        f.whenComplete((d, err) -> {
            try {
                ((VeylockConnection) connection).veylock$channel().eventLoop().execute(() -> m.decided(s, d, err, again, refuse));
            } catch (RejectedExecutionException ignored) {
            }
        });
        return true;
    }

    private void decided(LoginState s, PreLoginDecision d, Throwable err, Runnable again, Consumer<Component> refuse) {
        if (s.refused) return;
        if (err != null || d == null || d.action() == PreLoginDecision.Action.DENY) {
            if (err != null) LOG.log(Level.WARNING, "Login check failed", err);
            s.refused = true;
            refuse.accept(d == null ? message("kick-busy") : message(d.messageKey(), d.args()));
            return;
        }
        s.decision = d;
        ASKING.set(s);
        try {
            again.run();
        } finally {
            ASKING.remove();
        }
    }

    public static Component reason(Connection connection, Component reason) {
        VeylockMod m = instance;
        LoginState s = state(connection);
        if (m == null || !s.verified || s.refused || s.session != null || s.resolution != null || !String.valueOf(reason).contains("unverified_username")) return reason;
        String hint = m.runtime.rejoinHint(s.decision.context());
        return hint == null ? reason : Native.text(hint);
    }

    public static Boolean verify() {
        LoginState s = ASKING.get();
        if (s == null) return null;
        s.verified = s.decision.action() == PreLoginDecision.Action.FORCE_ONLINE;
        return s.verified;
    }

    public static GameProfile identity(Connection connection, GameProfile profile, Consumer<Component> refuse) {
        VeylockMod m = instance;
        LoginState s = state(connection);
        if (m == null) {
            if (!failed) return profile;
            if (!s.refused) refuse.accept(broken());
            s.refused = true;
            return null;
        }
        if (s.session != null) return profile;
        if (s.refused) return null;
        CompletableFuture<ProfileResolution> f = s.resolution;
        if (f == null) {
            if (s.verified) s.mojang = Native.id(profile);
            f = m.resolve(connection, s, profile);
            s.resolution = f;
        }
        if (!f.isDone()) return null;
        ProfileResolution r;
        try {
            r = f.join();
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Login check failed for " + Native.name(profile), e);
            r = null;
        }
        if (r == null || r.denied()) {
            s.refused = true;
            refuse.accept(r == null ? m.message("kick-internal") : m.message(r.denyKey(), r.denyArgs()));
            return null;
        }
        LoginState old = m.online.get(r.uuid());
        if (old != null && old != s && old.waiting != null && !old.waiting.passed()) old.waiting.refuse("kick-replaced");
        AuthSession session = m.runtime.auth().openSession(r, address(connection));
        s.session = session;
        m.online.put(session.uuid, s);
        boolean same = r.uuid().equals(Native.id(profile)) && r.name().equals(Native.name(profile));
        return same ? profile : Native.profile(r.uuid(), r.name(), profile);
    }

    private CompletableFuture<ProfileResolution> resolve(Connection connection, LoginState s, GameProfile p) {
        AuthService auth = runtime.auth();
        InetAddress ip = address(connection);
        UUID id = Native.id(p);
        String name = Native.name(p);
        FloodgateHook fg = floodgate;
        if (fg != null && id != null && fg.isBedrock(id)) return auth.resolveBedrock(id, name, fg.xuid(id), fg.linked(id), ip);
        PreLoginDecision d = s.decision;
        if (d == null) {
            LOG.warning(name + " arrived without passing Veylock (another mod changed the login): refused");
            return CompletableFuture.completedFuture(null);
        }
        if (!s.verified && d.action() == PreLoginDecision.Action.FORCE_ONLINE) {
            LOG.warning(name + " was not sent to Mojang (another mod changed the login): refused");
            return CompletableFuture.completedFuture(ProfileResolution.deny("kick-premium-unverified"));
        }
        if (!s.verified) return auth.resolveCracked(d.context(), name, ip);
        if (id == null || id.equals(UuidUtil.offline(name))) {
            LOG.warning(name + " arrived without a Mojang profile: refused");
            runtime.notifyAdmins("notify-premium-unverified", "player", name);
            return CompletableFuture.completedFuture(null);
        }
        return auth.resolvePremium(d.context(), id, name, ip);
    }

    public static boolean keepsChatKey(Connection connection, UUID id) {
        LoginState s = state(connection);
        return instance == null && !failed || s.verified && id != null && id.equals(s.mojang);
    }

    boolean canShowWindows(UUID id) {
        ClientSupport c = clients;
        return c == null || c.dialogs(id);
    }

    private static boolean artificial(Connection connection) {
        Channel channel = ((VeylockConnection) connection).veylock$channel();
        return channel == null || channel.getClass().getName().startsWith("io.netty.channel.embedded.");
    }

    public static void entering(Connection connection, ServerPlayer player) {
        VeylockMod m = instance;
        if (m == null && !failed || artificial(connection)) return;
        LoginState s = state(connection);
        if (m == null || s.session == null || !s.session.isAuthenticated() || s.waiting == null || !s.waiting.passed()) {
            LOG.severe(Native.name(player.getGameProfile()) + " reached the world without a finished login (another mod changed the login): refused");
            throw new IllegalStateException("Veylock: not logged in");
        }
    }

    public static void joined(Connection connection, ServerPlayer player) {
        VeylockMod m = instance;
        if (m == null) return;
        LoginState state = state(connection);
        AuthSession s = state.session;
        if (s == null) return;
        wake(connection);
        List<Component> texts = state.texts();
        if (texts == null) m.runtime.joined(s);
        else for (Component text : texts) Native.send(player, text);
        Settings st = m.settings();
        if (s.method() == LoginMethod.REGISTER) Actions.run(m, player, st.afterRegisterActions);
        Actions.run(m, player, st.afterLoginActions);
    }

    static void wake(Connection connection) {
        if (artificial(connection)) return;
        Channel channel = ((VeylockConnection) connection).veylock$channel();
        inOrder(connection, () -> {
            if (channel.config().isAutoRead()) channel.read();
        });
    }

    static void inOrder(Connection connection, Runnable task) {
        EventLoop loop = ((VeylockConnection) connection).veylock$channel().eventLoop();
        if (loop.inEventLoop()) {
            task.run();
            return;
        }
        try {
            loop.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    public static void left(Connection connection) {
        VeylockMod m = instance;
        LoginState s = state(connection);
        AuthSession session = s.session;
        if (session == null) return;
        if (s.waiting != null) s.waiting.end();
        if (m == null) return;
        m.online.remove(session.uuid, s);
        m.runtime.auth().closeSession(session);
    }

    private ServerPlayer player(UUID id) {
        return server.getPlayerList().getPlayer(id);
    }

    Windows.View view(AuthSession s) {
        ServerPlayer p = player(s.uuid);
        return p == null || s.bedrock || !canShowWindows(s.uuid) ? null : Native.view(this, s, p);
    }

    Locale locale(UUID id) {
        LoginState s = online.get(id);
        String tag = s == null ? null : s.language;
        return tag == null || tag.isEmpty() ? null : Locale.forLanguageTag(tag.replace('_', '-'));
    }

    public static boolean receive(Connection connection, Packet<?> packet) {
        LoginState s = state(connection);
        String language = Native.language(packet);
        if (language != null && language.length() <= 16) s.language = language;
        return s.waiting != null && s.waiting.receive(packet);
    }

    boolean granted(UUID id, String name, String permission) {
        Boolean set = permissions.check(id, permission);
        if (set != null) return set;
        return permission.startsWith(AuthRuntime.ADMIN_PERMISSION) || permission.equals(AuthRuntime.NOTIFY_PERMISSION) ? Native.operator(server, id, name) : false;
    }

    private final class Adapter implements PlatformAdapter {
        @Override
        public void send(UUID id, String mini) {
            if (mini == null || mini.isEmpty()) return;
            ServerPlayer p = player(id);
            LoginState s = p == null ? online.get(id) : null;
            if (p != null) Native.send(p, Native.text(mini));
            else if (s != null && s.waiting != null) s.waiting.send(Native.text(mini));
        }

        @Override
        public void kick(UUID id, String mini) {
            Component reason = Native.text(mini);
            server.execute(() -> {
                ServerPlayer p = player(id);
                LoginState s = online.get(id);
                if (p != null) p.connection.disconnect(reason);
                else if (s != null) s.close(reason);
            });
        }

        @Override
        public Locale locale(UUID id) {
            return VeylockMod.this.locale(id);
        }

        @Override
        public boolean isOnline(UUID id) {
            return online.containsKey(id);
        }

        @Override
        public int onlineCount() {
            return server.getPlayerCount();
        }

        @Override
        public void onAuthenticated(AuthSession session) {
            LoginState s = online.get(session.uuid);
            if (s != null && s.waiting != null) s.waiting.authenticated();
        }

        @Override
        public void onLocked(AuthSession session) {
            LoginState s = online.get(session.uuid);
            if (s != null && s.waiting != null) s.waiting.locked();
        }

        @Override
        public boolean allowed(UUID id, String permission) {
            return !Boolean.FALSE.equals(permissions.check(id, permission));
        }

        @Override
        public boolean granted(UUID id, String permission) {
            LoginState s = online.get(id);
            return s != null && s.session != null && VeylockMod.this.granted(id, s.session.name, permission);
        }

        @Override
        public void notifyAdmins(String mini) {
            if (mini == null || mini.isEmpty()) return;
            server.execute(() -> {
                Component text = Native.text(mini);
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (granted(p.getUUID(), AuthRuntime.NOTIFY_PERMISSION)) Native.send(p, text);
                }
            });
        }

        @Override
        public void run(UUID id, Runnable task) {
            server.execute(task);
        }

        @Override
        public Windows.View view(AuthSession session) {
            return VeylockMod.this.view(session);
        }
    }
}
