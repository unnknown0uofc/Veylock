// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.LoginContext;
import com.unknownofc.veylock.core.auth.Notifier;
import com.unknownofc.veylock.core.auth.PreLoginDecision;
import com.unknownofc.veylock.core.util.UuidUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class PremiumGate {
    private static final String HOOK = "premium_gate";
    public static final String HANDLER_NAME = "veylock_premium_gate";
    public static final String INSTALLER_NAME = "veylock_premium_gate_installer";
    public static final String PACKET_HANDLER = "packet_handler";
    public static final String FLOODGATE_HANDLER = "floodgate_data_handler";
    public static final String FLOODGATE_PLAYER = "floodgate-player";
    private static final boolean SHARED_KEYS = sharedKeys();
    public static final int MAX_QUEUED = 32;
    static final long DECIDE_TIMEOUT_SECONDS = 20;
    static final long RECORD_TTL_MS = 90_000;

    public record Verdict(Kind kind, LoginContext context, String messageKey, Object[] args) {
        public enum Kind { ONLINE, OFFLINE, PASSTHROUGH, DENY, MISSING }

        static Verdict deny(String key, Object... args) {
            return new Verdict(Kind.DENY, null, key, args);
        }

        static Verdict missing() {
            return new Verdict(Kind.MISSING, null, "kick-gate-missing", new Object[0]);
        }
    }

    static final class Record {
        static final int NO_REQUEST = 0;
        static final int REQUEST_WITH_AUTH = 1;
        static final int REQUEST_WITHOUT_AUTH = 2;

        final Channel channel;
        final GateHandler handler;
        final String name;
        final PreLoginDecision decision;
        final boolean online;
        final long created = System.currentTimeMillis();
        volatile int keyRequest = NO_REQUEST;

        Record(Channel channel, GateHandler handler, String name, PreLoginDecision decision, boolean online) {
            this.channel = channel;
            this.handler = handler;
            this.name = name;
            this.decision = decision;
            this.online = online;
        }
    }

    private final AuthService auth;
    private final LoginAccess nms;
    private final Logger log;
    private final ConnectionHook hook;
    private final Map<SocketAddress, Record> records = new ConcurrentHashMap<>();
    private final ReentrantLock flipLock = new ReentrantLock();
    private final AtomicBoolean warnedNoKeyRequest = new AtomicBoolean();
    private final AtomicBoolean warnedPipeline = new AtomicBoolean();
    private final AtomicBoolean warnedMissing = new AtomicBoolean();
    private volatile boolean enabled = true;
    private volatile Notifier notifier = (key, args) -> { };
    private volatile boolean installed;
    private LoginRefusal refusal;
    private Function<LoginContext, String> hint;

    public PremiumGate(AuthService auth, LoginAccess nms, Logger log, ConnectionHook hook) throws ReflectiveOperationException {
        this.auth = auth;
        this.nms = nms;
        this.log = log;
        this.hook = hook;
        if (nms.usesAuthentication()) {
            throw new IllegalStateException("the server already runs with online-mode=true");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public void notifier(Notifier n) {
        this.notifier = n == null ? (key, args) -> { } : n;
    }

    private Verdict unverified(String name) {
        try {
            notifier.notify("notify-premium-unverified", "player", name);
        } catch (RuntimeException ignored) {
        }
        return Verdict.deny("kick-premium-unverified");
    }

    public void explain(LoginRefusal packets, Function<LoginContext, String> text) {
        refusal = packets;
        hint = text;
    }

    public void install() {
        hook.add(HOOK, this::afterInitChannel);
        installed = true;
    }

    public void uninstall() {
        enabled = false;
        if (installed) {
            installed = false;
            try {
                hook.remove(HOOK);
            } catch (Throwable t) {
                log.log(Level.FINE, "Could not remove the premium gate listener", t);
            }
        }
        records.clear();
    }

    public void afterInitChannel(Channel channel) {
        if (!enabled) return;
        try {
            channel.pipeline().addLast(INSTALLER_NAME, new Installer());
        } catch (Throwable t) {
            warnPipeline("could not prepare a new connection: " + t);
        }
    }

    final class Installer extends ChannelInboundHandlerAdapter {
        @Override
        public void channelActive(ChannelHandlerContext ctx) throws Exception {
            ChannelPipeline p = ctx.pipeline();
            try {
                if (enabled && p.get(HANDLER_NAME) == null) {
                    if (p.get(PACKET_HANDLER) != null) {
                        p.addBefore(PACKET_HANDLER, HANDLER_NAME, new GateHandler());
                    } else {
                        warnPipeline("a connection has no '" + PACKET_HANDLER + "' handler (another plugin changed the network pipeline)");
                    }
                }
            } catch (Throwable t) {
                warnPipeline("could not add the gate to a connection: " + t);
            } finally {
                try {
                    p.remove(this);
                } catch (NoSuchElementException ignored) {
                }
            }
            ctx.fireChannelActive();
        }
    }

    private void warnPipeline(String what) {
        if (warnedPipeline.compareAndSet(false, true)) {
            log.warning("[premium gate] " + what + ". Such logins are refused for safety.");
        }
    }

    final class GateHandler extends ChannelDuplexHandler {
        private static final int BEFORE_HELLO = 0, DECIDING = 1, DONE = 2;
        private int phase = BEFORE_HELLO;
        private Object heldHello;
        private ArrayDeque<Object> queued;
        private SocketAddress key;
        private volatile Record record;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (phase == DONE) {
                ctx.fireChannelRead(msg);
            } else if (phase == DECIDING) {
                if (queued == null) queued = new ArrayDeque<>();
                if (queued.size() >= MAX_QUEUED) {
                    ReferenceCountUtil.release(msg);
                    ctx.close();
                    return;
                }
                queued.add(msg);
            } else if (nms.isHello(msg)) {
                onHello(this, ctx, msg);
            } else {
                ctx.fireChannelRead(msg);
            }
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            Record r = record;
            if (r != null && r.keyRequest == Record.NO_REQUEST) {
                int kind = nms.keyRequestKind(msg);
                if (kind >= 0) r.keyRequest = kind == 1 ? Record.REQUEST_WITH_AUTH : Record.REQUEST_WITHOUT_AUTH;
            }
            boolean helpful = r != null && r.online && refusal != null && r.decision.context().canRejoinOffline();
            ctx.write(helpful ? refusal.explain(msg, () -> hint.apply(r.decision.context())) : msg, promise);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            discardHeld();
            Record r = record;
            if (key != null && r != null) records.remove(key, r);
            ctx.fireChannelInactive();
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
            discardHeld();
        }

        private void discardHeld() {
            if (phase == DECIDING) phase = DONE;
            heldHello = null;
            if (queued != null) {
                for (Object o : queued) ReferenceCountUtil.release(o);
                queued = null;
            }
        }
    }

    private static boolean sharedKeys() {
        try {
            AttributeKey.class.getMethod("exists", String.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean isMemoryConnection(Channel channel) {
        return channel.getClass().getName().startsWith("io.netty.channel.local.");
    }

    private static boolean isFloodgateConnection(Channel channel) {
        if (channel.pipeline().get(FLOODGATE_HANDLER) != null) return true;
        if (!SHARED_KEYS) return false;
        AttributeKey<Object> player = AttributeKey.valueOf(FLOODGATE_PLAYER);
        return channel.attr(player).get() != null;
    }

    private void onHello(GateHandler h, ChannelHandlerContext ctx, Object hello) {
        Channel ch = ctx.channel();
        SocketAddress key = ch.remoteAddress();

        if (!enabled || key == null || !(key instanceof InetSocketAddress || isMemoryConnection(ch))) {
            h.phase = GateHandler.DONE;
            forward(ctx, hello, false);
            return;
        }
        String name;
        UUID claimed;
        try {
            name = nms.helloName(hello);
            claimed = nms.helloProfileId(hello);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.log(Level.WARNING, "[premium gate] Could not read a login packet", e);
            h.phase = GateHandler.DONE;
            forward(ctx, hello, false);
            return;
        }
        if (name == null) name = "";
        if (isMemoryConnection(ch) || isFloodgateConnection(ch)) {
            Record r = new Record(ch, h, name, null, false);
            h.key = key;
            h.record = r;
            records.put(key, r);
            h.phase = GateHandler.DONE;
            forward(ctx, hello, false);
            return;
        }
        Object connection = ctx.pipeline().get(PACKET_HANDLER);
        if (nms.loginListener(connection) == null) {
            h.phase = GateHandler.DONE;
            forward(ctx, hello, false);
            return;
        }
        InetAddress ip = nms.remoteIp(connection, ch);
        h.key = key;
        h.heldHello = hello;
        h.phase = GateHandler.DECIDING;
        final String fName = name;
        CompletableFuture<PreLoginDecision> f;
        try {
            f = auth.decide(name, claimed, ip, auth.onlineState(name), nms.host(connection));
        } catch (RuntimeException e) {
            f = CompletableFuture.failedFuture(e);
        }
        f.orTimeout(DECIDE_TIMEOUT_SECONDS, TimeUnit.SECONDS).whenComplete((d, err) -> {
            try {
                ctx.executor().execute(() -> finish(h, ctx, fName, ip, d, err));
            } catch (RejectedExecutionException ignored) {
            }
        });
    }

    private void finish(GateHandler h, ChannelHandlerContext ctx, String name, InetAddress ip, PreLoginDecision d, Throwable err) {
        if (h.phase != GateHandler.DECIDING) return;
        Object hello = h.heldHello;
        h.heldHello = null;
        Channel ch = ctx.channel();
        if (!ch.isActive() || hello == null) {
            h.discardHeld();
            return;
        }
        if (err != null || d == null) {
            Throwable e = err;
            while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
            if (!(e instanceof TimeoutException)) log.log(Level.WARNING, "[premium gate] Login check failed for " + name, e);
            d = new PreLoginDecision(PreLoginDecision.Action.DENY, "kick-busy", new Object[0], new LoginContext(name, ip));
        }
        boolean online = d.action() == PreLoginDecision.Action.FORCE_ONLINE;
        Record r = new Record(ch, h, name, d, online);
        h.record = r;
        records.put(h.key, r);
        h.phase = GateHandler.DONE;

        forward(ctx, hello, online);

        if (online && r.keyRequest == Record.NO_REQUEST) {
            Object listener = nms.loginListener(ctx.pipeline().get(PACKET_HANDLER));
            if ("HELLO".equals(nms.loginState(listener)) && warnedNoKeyRequest.compareAndSet(false, true)) {
                log.warning("[premium gate] Minecraft did not start Mojang authentication for " + name
                        + ". Premium logins are refused until this is fixed (incompatible server software, or another plugin delays login packets).");
            }
        }
        ArrayDeque<Object> q = h.queued;
        h.queued = null;
        if (q != null) {
            for (Object o : q) ctx.fireChannelRead(o);
        }
    }

    private void forward(ChannelHandlerContext ctx, Object hello, boolean online) {
        flipLock.lock();
        try {
            boolean flipped = false;
            if (online) {
                try {
                    nms.setUsesAuthentication(true);
                    flipped = true;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    log.log(Level.SEVERE, "[premium gate] Could not request Mojang authentication; premium logins will be refused", e);
                }
            }
            try {
                ctx.fireChannelRead(hello);
            } finally {
                if (flipped) restoreOfflineMode();
            }
        } finally {
            flipLock.unlock();
        }
    }

    private void restoreOfflineMode() {
        for (int i = 0; i < 3; i++) {
            try {
                nms.setUsesAuthentication(false);
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                if (i == 2) {
                    enabled = false;
                    log.log(Level.SEVERE, "[premium gate] Could not switch Mojang authentication back off! Restart the server.", e);
                }
            }
        }
    }

    public Verdict check(InetAddress raw, String eventName, UUID eventUuid) {
        boolean offline = eventUuid == null || eventName == null || eventUuid.equals(UuidUtil.offline(eventName));
        SocketAddress match = null;
        for (Map.Entry<SocketAddress, Record> e : records.entrySet()) {
            Record r = e.getValue();
            if (!(e.getKey() instanceof InetSocketAddress a) || raw == null || !raw.equals(a.getAddress())) continue;
            if (!r.channel.isActive() || eventName == null || !r.name.equalsIgnoreCase(eventName)) continue;
            boolean denied = r.decision != null && r.decision.action() == PreLoginDecision.Action.DENY;
            if (offline && r.online || !offline && !r.online && r.decision != null) continue;
            if (match == null || denied) match = e.getKey();
            if (denied) break;
        }
        return check(match, eventName, eventUuid);
    }

    public Verdict check(SocketAddress raw, String eventName, UUID eventUuid) {
        Record r = raw == null ? null : records.remove(raw);
        if (r == null) return missing(eventName);
        detach(r);

        if (!r.channel.isActive() || !raw.equals(r.channel.remoteAddress())) return missing(eventName);
        if (eventName == null || !r.name.equalsIgnoreCase(eventName)) {
            log.warning("[premium gate] Login name changed during the login (" + r.name + " -> " + eventName + "): refused");
            return unverified(eventName);
        }
        if (r.decision == null) return new Verdict(Verdict.Kind.PASSTHROUGH, null, null, new Object[0]);
        PreLoginDecision d = r.decision;
        switch (d.action()) {
            case DENY:
                return new Verdict(Verdict.Kind.DENY, d.context(), d.messageKey(), d.args());
            case FORCE_ONLINE:
                if (!r.online || r.keyRequest != Record.REQUEST_WITH_AUTH) {
                    log.warning("[premium gate] " + eventName + " needed Mojang verification but this connection was not verified: refused");
                    return unverified(eventName);
                }
                if (eventUuid == null || eventUuid.equals(UuidUtil.offline(eventName))) {
                    log.warning("[premium gate] " + eventName + " arrived without a Mojang profile: refused");
                    return unverified(eventName);
                }
                return new Verdict(Verdict.Kind.ONLINE, d.context(), null, new Object[0]);
            case FORCE_OFFLINE:
            default:
                if (r.keyRequest != Record.NO_REQUEST) {
                    log.warning("[premium gate] " + eventName + " was sent through Mojang authentication unexpectedly: refused");
                    return unverified(eventName);
                }
                return new Verdict(Verdict.Kind.OFFLINE, d.context(), null, new Object[0]);
        }
    }

    private Verdict missing(String name) {
        if (warnedMissing.compareAndSet(false, true)) {
            log.warning("[premium gate] " + name + " connected without passing the gate (joined before Veylock started,"
                    + " or another plugin changed the network pipeline): refused. Shown once.");
        }
        return Verdict.missing();
    }

    private static void detach(Record r) {
        try {
            r.channel.pipeline().remove(r.handler);
        } catch (NoSuchElementException ignored) {
        } catch (RuntimeException ignored) {
        }
    }

    public void cleanup() {
        long now = System.currentTimeMillis();
        records.values().removeIf(r -> now - r.created > RECORD_TTL_MS || !r.channel.isActive());
    }

    public int pending() {
        return records.size();
    }

    public String describe() {
        return nms.describe();
    }
}
