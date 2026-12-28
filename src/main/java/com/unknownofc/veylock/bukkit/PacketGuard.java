// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import com.unknownofc.veylock.common.Window;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.logging.Logger;

public final class PacketGuard {
    private static final String HOOK = "packet_guard";
    public static final String HANDLER = "veylock_packet_guard";
    static final String INSTALLER = "veylock_packet_guard_installer";
    static final String PACKETS = "net.minecraft.network.protocol.";
    static final String GAME = PACKETS + "game.";
    static final String OLD_PACKETS = "net.minecraft.server.v1_";

    static final Set<String> WHILE_WAITING = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundMovePlayerPacket", "ServerboundPlayerLoadedPacket", "ServerboundClientTickEndPacket",
            "ServerboundChunkBatchReceivedPacket", "ServerboundConfigurationAcknowledgedPacket", "ServerboundClientCommandPacket",
            "ServerboundChatPacket", "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket", "ServerboundChatAckPacket",
            "ServerboundChatSessionUpdatePacket", "ServerboundSetCarriedItemPacket", "ServerboundPlayerAbilitiesPacket",
            "ServerboundKeepAlivePacket", "ServerboundPongPacket", "ServerboundClientInformationPacket", "ServerboundResourcePackPacket",
            "PacketPlayInTeleportAccept", "PacketPlayInFlying", "PacketPlayInClientCommand", "PacketPlayInChat", "PacketPlayInHeldItemSlot",
            "PacketPlayInAbilities", "PacketPlayInKeepAlive", "PacketPlayInSettings", "PacketPlayInResourcePackStatus", "PacketPlayInTransaction");
    static final int MAX_MESSAGES = 64;
    static final int MAX_MESSAGE_BYTES = 131_072;
    static final int MAX_EARLY = 512;
    public static final int[] WAKE_TICKS = {2, 20};

    enum Kind { PASS, GAME, DROP, CLICK, MESSAGE, OLD_MESSAGE, PLAY, CONFIGURE, POSITION, CENTER }

    private static final ClassValue<Kind> KINDS = new ClassValue<>() {
        @Override
        protected Kind computeValue(Class<?> type) {
            return kind(type.getName());
        }
    };

    static Kind kind(String name) {
        boolean old = name.startsWith(OLD_PACKETS);
        if (!old && !name.startsWith(PACKETS)) return Kind.PASS;
        String simple = name.substring(name.lastIndexOf('.') + 1);
        int inner = simple.indexOf('$');
        if (inner > 0) simple = simple.substring(0, inner);
        if (simple.equals("ServerboundCustomClickActionPacket")) return Kind.CLICK;
        if (simple.equals("ServerboundFinishConfigurationPacket")) return Kind.PLAY;
        if (simple.equals("ServerboundConfigurationAcknowledgedPacket")) return Kind.CONFIGURE;
        if (simple.equals("ServerboundCustomPayloadPacket") || simple.equals("PacketPlayInCustomPayload")) {
            return old || name.startsWith(GAME) ? Kind.OLD_MESSAGE : Kind.MESSAGE;
        }
        if (old ? !simple.startsWith("PacketPlay") : !name.startsWith(GAME)) return Kind.PASS;
        if (simple.equals("ClientboundPlayerPositionPacket") || simple.equals("PacketPlayOutPosition")) return Kind.POSITION;
        if (simple.equals("ClientboundSetChunkCacheCenterPacket") || simple.equals("PacketPlayOutViewCentre")) return Kind.CENTER;
        if (simple.endsWith("KeepAlive") || simple.endsWith("KeepAlivePacket")) return Kind.PASS;
        return WHILE_WAITING.contains(simple) ? Kind.GAME : Kind.DROP;
    }

    private final Logger log;
    private final ConnectionHook hook;
    private final AtomicBoolean warned = new AtomicBoolean();
    private volatile boolean active;
    private volatile Field[] path;

    public PacketGuard(Logger log, ConnectionHook hook) {
        this.log = log;
        this.hook = hook;
    }

    public void install() {
        active = true;
        hook.add(HOOK, this::prepare);
    }

    public void uninstall() {
        if (!active) return;
        active = false;
        try {
            hook.remove(HOOK);
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    void prepare(Channel channel) {
        if (!active) return;
        try {
            channel.pipeline().addLast(INSTALLER, new Installer());
        } catch (RuntimeException e) {
            warn("a connection could not be prepared: " + e);
        }
    }

    private void warn(String what) {
        if (warned.compareAndSet(false, true)) {
            log.warning("[packet guard] " + what + ". Operators who are not logged in yet are refused on this server for safety. Shown once.");
        }
    }

    private static boolean add(Channel channel, Handler handler) {
        ChannelPipeline p = channel.pipeline();
        try {
            if (p.get(HANDLER) != null) return true;
            if (p.get(PremiumGate.PACKET_HANDLER) == null) return false;
            p.addBefore(PremiumGate.PACKET_HANDLER, HANDLER, handler);
            return true;
        } catch (IllegalArgumentException | NoSuchElementException e) {
            return p.get(HANDLER) != null;
        }
    }

    final class Installer extends ChannelInboundHandlerAdapter {
        @Override
        public void channelActive(ChannelHandlerContext ctx) throws Exception {
            if (active && !add(ctx.channel(), new Handler(false))) warn("a connection has no '" + PremiumGate.PACKET_HANDLER + "' handler (another plugin changed the network pipeline)");
            try {
                ctx.pipeline().remove(this);
            } catch (NoSuchElementException ignored) {
            }
            ctx.fireChannelActive();
        }
    }

    private record Held(Object packet, ChannelPromise promise) {
    }

    final class Handler extends ChannelDuplexHandler {
        volatile boolean open;
        volatile boolean joined;
        volatile boolean dropped;
        private boolean playing;
        private boolean settled;
        private double[] place;
        private List<Held> held;
        private List<Object> early;
        private List<Object> messages;
        private int earlyBytes;
        private int messageBytes;
        private ChannelHandlerContext context;

        Handler(boolean playing) {
            this.playing = playing;
            this.settled = playing;
            this.joined = playing;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (settled || !active || !leadsAway(msg)) {
                ctx.write(msg, promise);
                return;
            }
            if (held == null) held = new ArrayList<>();
            held.add(new Held(msg, promise));
        }

        private boolean leadsAway(Object msg) {
            Kind kind = KINDS.get(msg.getClass());
            if (kind != Kind.POSITION && kind != Kind.CENTER) return false;
            double[] at = kind == Kind.POSITION ? PacketPlaces.position(msg) : PacketPlaces.center(msg);
            if (at == null) return false;
            if (place != null) return !PacketPlaces.near(at, place);
            if (kind == Kind.POSITION) place = at;
            return false;
        }

        void settle(boolean show) {
            settled = true;
            List<Held> waiting = held;
            held = null;
            if (waiting == null) return;
            ChannelHandlerContext ctx = context;
            for (Held h : waiting) {
                if (show && ctx != null) ctx.writeAndFlush(h.packet, h.promise);
                else h.promise.trySuccess();
            }
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            context = ctx;
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            settle(false);
            discard(early);
            discard(messages);
            early = null;
            messages = null;
            ctx.fireChannelInactive();
        }

        private void discard(List<Object> packets) {
            if (packets != null) packets.forEach(PluginMessages::release);
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!joined && active && playing(msg)) {
                int size = PluginMessages.size(msg);
                if (early == null) early = new ArrayList<>();
                if (early.size() < MAX_EARLY && earlyBytes + size <= MAX_MESSAGE_BYTES) {
                    earlyBytes += size;
                    early.add(msg);
                } else {
                    dropped = true;
                    PluginMessages.release(msg);
                }
                return;
            }
            arrived();
            read(ctx, msg);
        }

        private boolean playing(Object msg) {
            Kind kind = KINDS.get(msg.getClass());
            return kind == Kind.GAME || kind == Kind.DROP || kind == Kind.OLD_MESSAGE || playing && (kind == Kind.MESSAGE || kind == Kind.CLICK);
        }

        void arrived() {
            List<Object> waiting = early;
            if (waiting == null || !joined && active) return;
            early = null;
            earlyBytes = 0;
            for (Object msg : waiting) read(context, msg);
        }

        private void read(ChannelHandlerContext ctx, Object msg) {
            if (open || !active) {
                deliver();
                ctx.fireChannelRead(msg);
            } else if (passes(msg)) {
                ctx.fireChannelRead(msg);
            } else if (!keep(msg)) {
                dropped = true;
                ReferenceCountUtil.release(msg);
            }
        }

        private boolean keep(Object msg) {
            Kind kind = KINDS.get(msg.getClass());
            if (kind != Kind.MESSAGE && kind != Kind.OLD_MESSAGE) return false;
            if (PluginMessages.game(msg)) {
                dropped = true;
                PluginMessages.release(msg);
                return true;
            }
            int size = PluginMessages.size(msg);
            if (messages == null) messages = new ArrayList<>();
            if (messages.size() >= MAX_MESSAGES || messageBytes + size > MAX_MESSAGE_BYTES) {
                PluginMessages.release(msg);
                return true;
            }
            messageBytes += size;
            messages.add(msg);
            return true;
        }

        void deliver() {
            List<Object> waiting = messages;
            if (waiting == null) return;
            messages = null;
            messageBytes = 0;
            for (Object msg : waiting) context.fireChannelRead(msg);
        }

        private boolean passes(Object msg) {
            switch (KINDS.get(msg.getClass())) {
                case DROP:
                    return false;
                case CLICK:
                    return !playing || ours(msg);
                case MESSAGE:
                    return !playing || PluginMessages.harmless(msg);
                case OLD_MESSAGE:
                    return PluginMessages.harmless(msg);
                case PLAY:
                    playing = true;
                    return true;
                case CONFIGURE:
                    playing = false;
                    return true;
                default:
                    return true;
            }
        }
    }

    static boolean ours(Object click) {
        try {
            Method id = click.getClass().getMethod("id");
            return String.valueOf(id.invoke(click)).startsWith(Window.NAMESPACE + ":");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public boolean close(Player p) {
        Channel channel = channel(p);
        if (channel == null) {
            warn("the connection of " + p.getName() + " was not found");
            return false;
        }
        if (channel.pipeline().get(HANDLER) instanceof Handler guard) {
            guard.open = false;
            guard.joined = true;
            run(channel, guard::arrived);
            return true;
        }
        boolean added = add(channel, new Handler(true));
        if (!added) warn("the connection of " + p.getName() + " has no '" + PremiumGate.PACKET_HANDLER + "' handler");
        return added;
    }

    public boolean open(Player p) {
        Channel channel = channel(p);
        if (channel == null || !(channel.pipeline().get(HANDLER) instanceof Handler guard)) return false;
        guard.open = true;
        guard.joined = true;
        run(channel, () -> {
            guard.settle(true);
            if (!guard.open) return;
            guard.arrived();
            guard.deliver();
            try {
                channel.pipeline().remove(guard);
            } catch (NoSuchElementException ignored) {
            }
        });
        return guard.dropped;
    }

    public void settle(Player p, boolean show) {
        Channel channel = channel(p);
        if (channel != null && channel.pipeline().get(HANDLER) instanceof Handler guard) run(channel, () -> guard.settle(show));
    }

    public void wake(Player p) {
        Channel channel = channel(p);
        if (channel != null) run(channel, () -> {
            if (channel.config().isAutoRead()) channel.read();
        });
    }

    private static void run(Channel channel, Runnable task) {
        try {
            channel.eventLoop().execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private Channel channel(Player p) {
        try {
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Field[] known = path;
            if (known != null && known[0].getDeclaringClass().isInstance(handle)) return channel(handle, known);
            Field listener = field(handle.getClass(), t -> t.getSimpleName().equals("ServerGamePacketListenerImpl") || t.getSimpleName().equals("PlayerConnection"));
            Object l = listener.get(handle);
            if (l == null) return null;
            Field network = field(l.getClass(), t -> t.getName().equals("net.minecraft.network.Connection") || t.getSimpleName().equals("NetworkManager"));
            Object n = network.get(l);
            if (n == null) return null;
            Field channel = field(n.getClass(), Channel.class::isAssignableFrom);
            Field[] found = {listener, network, channel};
            path = found;
            return channel(handle, found);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.fine("No channel for " + p.getName() + ": " + e);
            return null;
        }
    }

    private static Channel channel(Object handle, Field[] path) throws IllegalAccessException {
        Object at = handle;
        for (Field f : path) {
            if (at == null || !f.getDeclaringClass().isInstance(at)) return null;
            at = f.get(at);
        }
        return at instanceof Channel c ? c : null;
    }

    public static Field field(Class<?> type, Predicate<Class<?>> wanted) throws NoSuchFieldException {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !wanted.test(f.getType())) continue;
                f.setAccessible(true);
                return f;
            }
        }
        throw new NoSuchFieldException(type.getName());
    }
}
