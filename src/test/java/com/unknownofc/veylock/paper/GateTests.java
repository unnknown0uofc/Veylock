// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.bukkit.LoginRefusal;
import com.unknownofc.veylock.bukkit.PremiumGate;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import com.unknownofc.veylock.core.auth.TestSupport;
import com.unknownofc.veylock.core.util.UuidUtil;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.login.ClientboundHelloPacket;
import net.minecraft.network.protocol.login.ClientboundKeyPacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.bukkit.craftbukkit.FakeCraftServer;
import org.bukkit.craftbukkit.util.CraftChatMessage;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class GateTests {
    static final FakeMinecraftServer SERVER = FakeMinecraftServer.INSTANCE;
    static PremiumGate gate;
    static AuthService auth;
    static final AtomicInteger PORT = new AtomicInteger(40000);

    static final class TestChannel extends EmbeddedChannel {
        volatile SocketAddress remote;

        @Override
        protected SocketAddress remoteAddress0() {
            return remote;
        }
    }

    record Conn(TestChannel ch, Connection conn, InetSocketAddress remote) {
        ServerLoginPacketListenerImpl listener() {
            return conn.listener;
        }
    }

    static Conn open(String ip) throws Exception {
        return open(ip, null);
    }

    static Conn open(String ip, ChannelHandler first) throws Exception {
        TestChannel ch = new TestChannel();
        InetSocketAddress remote = new InetSocketAddress(InetAddress.getByName(ip), PORT.incrementAndGet());
        ch.remote = remote;
        Connection c = new Connection();
        c.address = remote;
        if (first != null) ch.pipeline().addLast("floodgate-injector", first);
        ch.pipeline().addLast(PremiumGate.PACKET_HANDLER, c);
        gate.afterInitChannel(ch);
        ch.pipeline().fireChannelActive();
        return new Conn(ch, c, remote);
    }

    static void hello(Conn c, String name, UUID claimed) {
        c.ch.writeInbound(new ServerboundHelloPacket(name, claimed));
        c.ch.runPendingTasks();
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-gate");
        auth = TestSupport.directService(tmp.resolve("auth"),
                "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\n");
        auth.standalone(false);
        LoginInternals nms = LoginInternals.resolve(SERVER, GateTests.class.getClassLoader(), null);
        check(nms.describe().contains("ClientboundHelloPacket") && nms.describe().contains("ClientboundKeyPacket"),
                "both encryption request shapes (<=26.3 and 26.4) recognised");
        gate = new PremiumGate(auth, nms, TestSupport.log(), new PaperChannelHook());

        testPipelinePlacement();
        testPremiumAutoLogin();
        testCrackedPlayer();
        testImpersonationOfPremiumAccount();
        testUnregisteredPremiumName();
        testNewKeyPacket();
        testFailClosed();
        testBedrockPassthrough();
        testQueuedPackets();
        testClosedWhileDeciding();
        testRecordIdentity();
        testRealAddress();
        testFlipIsolationUnderLoad();
        testOfflinePrefixGate(tmp);
        testRejoinHint(tmp);
        testFlagReaders();

        check(!SERVER.usesAuthentication(), "server is back in offline mode at the end");
        check(SERVER.switchedOn.get() == SERVER.switchedOff.get(), "every switch-on was switched off again ("
                + SERVER.switchedOn.get() + "/" + SERVER.switchedOff.get() + ")");
        System.out.println("\nRESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }

    static void testPipelinePlacement() throws Exception {
        System.out.println("== pipeline placement");

        ChannelHandler floodgateInjector = new ChannelInboundHandlerAdapter() {
            @Override
            public void channelActive(ChannelHandlerContext ctx) throws Exception {
                ctx.pipeline().addBefore(PremiumGate.PACKET_HANDLER, PremiumGate.FLOODGATE_HANDLER, new ChannelInboundHandlerAdapter());
                ctx.pipeline().remove(this);
                super.channelActive(ctx);
            }
        };
        Conn c = open("203.0.113.1", floodgateInjector);
        List<String> names = c.ch.pipeline().names();
        int fg = names.indexOf(PremiumGate.FLOODGATE_HANDLER);
        int g = names.indexOf(PremiumGate.HANDLER_NAME);
        int ph = names.indexOf(PremiumGate.PACKET_HANDLER);
        check(fg >= 0 && g == fg + 1 && ph == g + 1, "gate sits after Floodgate and right before the vanilla handler: " + names);
        check(!names.contains(PremiumGate.INSTALLER_NAME), "installer removed itself");
        c.ch.finishAndReleaseAll();
    }

    static void testPremiumAutoLogin() throws Exception {
        System.out.println("== premium auto-login");
        UUID notch = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        TestSupport.premium("Notch", notch);
        Conn c = open("203.0.113.2");
        int on = SERVER.switchedOn.get();
        hello(c, "Notch", notch);
        check(Boolean.TRUE.equals(c.listener().authFlagSeenInHello), "vanilla saw authentication ON while handling this login");
        check(!SERVER.usesAuthentication(), "authentication switched back OFF right after");
        check(SERVER.switchedOn.get() == on + 1, "switched on exactly once");
        check(c.listener().state == ServerLoginPacketListenerImpl.State.KEY, "vanilla started the encryption handshake");
        Object out = c.ch.readOutbound();
        check(out instanceof ClientboundHelloPacket p && p.shouldAuthenticate(), "client was asked to authenticate with Mojang");
        check(gate.pending() >= 1, "record kept until pre-login");

        PremiumGate.Verdict v = gate.check(c.remote, "Notch", notch);
        check(v.kind() == PremiumGate.Verdict.Kind.ONLINE, "pre-login: verified premium (" + v.kind() + ")");
        ProfileResolution r = auth.resolvePremium(v.context(), notch, "Notch", c.remote.getAddress()).get(5, TimeUnit.SECONDS);
        check(!r.denied() && r.state() == AuthState.AUTHENTICATED && r.type() == AccountType.PREMIUM, "premium account logged in automatically");
        check(r.uuid().equals(UuidUtil.offline("Notch")), "premium player keeps the server's offline-style uuid (uuid-mode OFFLINE)");
        check(!c.ch.pipeline().names().contains(PremiumGate.HANDLER_NAME), "gate removed from the connection after the check");
        check(gate.check(c.remote, "Notch", notch).kind() == PremiumGate.Verdict.Kind.MISSING, "a record can be used only once");
        c.ch.finishAndReleaseAll();
    }

    static ClientboundLoginDisconnectPacket refused(Conn c, String reason) {
        c.ch.releaseOutbound();
        c.ch.writeOutbound(new ClientboundLoginDisconnectPacket(new CraftChatMessage.Line(reason)));
        return c.ch.readOutbound();
    }

    static void testRejoinHint(Path tmp) throws Exception {
        System.out.println("== hint for offline players with a premium name");
        String vanilla = "translation{key='multiplayer.disconnect.unverified_username', args=[]}";
        PremiumGate saved = gate;
        AuthService prefixed = TestSupport.directService(tmp.resolve("hint"), "names:\n  offline-prefix:\n    enabled: true\n    prefix: '+'\nsecurity:\n  max-joins-per-ip-per-minute: 0\n");
        gate = new PremiumGate(prefixed, LoginInternals.resolve(SERVER, GateTests.class.getClassLoader(), null), TestSupport.log(), new PaperChannelHook());
        LoginRefusal packets = LoginRefusal.find(new FakeCraftServer(), "net.minecraft.network.protocol.login.PacketLoginOutDisconnect", "net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket");
        check(packets != null, "hint: the refusal packet is found");
        gate.explain(packets, login -> "join again as +" + login.typedName);
        UUID owner = UUID.randomUUID();
        TestSupport.premium("HintName", owner);
        Conn first = open("203.0.113.77");
        hello(first, "HintName", null);
        check(Boolean.TRUE.equals(first.listener().authFlagSeenInHello), "hint: the first try goes to Mojang");
        check(refused(first, vanilla).reason().text().equals("join again as +HintName"), "hint: a failed check explains how to join");
        check(refused(first, "You are banned").reason().text().equals("You are banned"), "hint: other reasons stay as they are");
        Conn second = open("203.0.113.77");
        hello(second, "HintName", null);
        check(Boolean.FALSE.equals(second.listener().authFlagSeenInHello), "hint: the second try joins as an offline player");
        check(refused(second, vanilla).reason().text().equals(vanilla), "hint: nothing changes for offline logins");
        check(LoginRefusal.find(new Object(), "nothing") == null, "hint: missing on unknown servers, the server's own text stays");
        first.ch.finishAndReleaseAll();
        second.ch.finishAndReleaseAll();
        gate = saved;
    }

    static void testCrackedPlayer() throws Exception {
        System.out.println("== cracked player");
        Conn c = open("203.0.113.3");
        int on = SERVER.switchedOn.get();
        hello(c, "Ahmad_77", UuidUtil.offline("Ahmad_77"));
        check(SERVER.switchedOn.get() == on, "no authentication switch for a cracked name");
        check(Boolean.FALSE.equals(c.listener().authFlagSeenInHello) && c.listener().offlineStarted, "vanilla continued in offline mode");
        check(c.ch.readOutbound() == null, "no encryption request sent");
        PremiumGate.Verdict v = gate.check(c.remote, "Ahmad_77", UuidUtil.offline("Ahmad_77"));
        check(v.kind() == PremiumGate.Verdict.Kind.OFFLINE, "pre-login: cracked");
        ProfileResolution r = auth.resolveCracked(v.context(), "Ahmad_77", c.remote.getAddress()).get(5, TimeUnit.SECONDS);
        check(r.state() == AuthState.NEED_REGISTER, "cracked player must /register");
        c.ch.finishAndReleaseAll();
    }

    static void testImpersonationOfPremiumAccount() throws Exception {
        System.out.println("== impersonation of a premium account (Ali)");
        UUID ali = UUID.fromString("11111111-2222-4333-8444-555555555555");
        TestSupport.premium("Ali", ali);

        Conn real = open("203.0.113.4");
        hello(real, "Ali", ali);
        PremiumGate.Verdict v = gate.check(real.remote, "Ali", ali);
        auth.resolvePremium(v.context(), ali, "Ali", real.remote.getAddress()).get(5, TimeUnit.SECONDS);
        real.ch.finishAndReleaseAll();

        for (String typed : new String[]{"Ali", "ali", "ALI", "aLi"}) {
            Conn fake = open("198.51.100.20");
            hello(fake, typed, UuidUtil.offline(typed));
            check(Boolean.TRUE.equals(fake.listener().authFlagSeenInHello) && fake.listener().state == ServerLoginPacketListenerImpl.State.KEY,
                    "'" + typed + "' must prove the premium account to Mojang (a cracked client cannot)");
            Object out = fake.ch.readOutbound();
            check(out instanceof ClientboundHelloPacket p && p.shouldAuthenticate(), "'" + typed + "' got a Mojang authentication request");
            fake.ch.close();
            check(gate.check(fake.remote, typed, UuidUtil.offline(typed)).kind() == PremiumGate.Verdict.Kind.MISSING,
                    "nothing left behind for a failed attempt");
            fake.ch.finishAndReleaseAll();
        }

        Conn odd = open("198.51.100.21");
        odd.conn.ignoreHello = true;
        hello(odd, "Ali", UuidUtil.offline("Ali"));
        PremiumGate.Verdict ov = gate.check(odd.remote, "Ali", UuidUtil.offline("Ali"));
        check(ov.kind() == PremiumGate.Verdict.Kind.DENY && "kick-premium-unverified".equals(ov.messageKey()),
                "premium name without proof is refused at pre-login (" + ov.kind() + ")");
        odd.ch.finishAndReleaseAll();
    }

    static void testUnregisteredPremiumName() throws Exception {
        System.out.println("== premium name that never joined");
        UUID dream = UUID.fromString("ec70bcaf-702f-4bb8-b48d-276fa52a780c");
        TestSupport.premium("Dream", dream);
        Conn c = open("198.51.100.30");
        hello(c, "Dream", UuidUtil.offline("Dream"));
        check(Boolean.FALSE.equals(c.listener().authFlagSeenInHello), "cracked client with a premium name is not sent to Mojang (client uuid hint)");
        PremiumGate.Verdict v = gate.check(c.remote, "Dream", UuidUtil.offline("Dream"));
        check(v.kind() == PremiumGate.Verdict.Kind.OFFLINE, "allowed as cracked (allow-cracked-on-premium-names: true)");
        ProfileResolution r = auth.resolveCracked(v.context(), "Dream", c.remote.getAddress()).get(5, TimeUnit.SECONDS);
        check(r.notices().contains("notice-premium-name"), "with a warning that the owner can reclaim the name");
        c.ch.finishAndReleaseAll();

        Conn spoof = open("198.51.100.31");
        hello(spoof, "Dream", dream);
        check(Boolean.TRUE.equals(spoof.listener().authFlagSeenInHello), "spoofed uuid hint => must authenticate with Mojang");
        spoof.ch.close();
        spoof.ch.finishAndReleaseAll();

        AuthService strict = TestSupport.directService(Files.createTempDirectory("veylock-strict"),
                "premium:\n  allow-cracked-on-premium-names: false\nsecurity:\n  max-joins-per-ip-per-minute: 0\n");
        strict.standalone(false);
        PremiumGate strictGate = new PremiumGate(strict, LoginInternals.resolve(SERVER, GateTests.class.getClassLoader(), null), TestSupport.log(), new PaperChannelHook());
        PremiumGate saved = gate;
        gate = strictGate;
        Conn s = open("198.51.100.32");
        hello(s, "Dream", UuidUtil.offline("Dream"));
        PremiumGate.Verdict sv = gate.check(s.remote, "Dream", UuidUtil.offline("Dream"));
        check(sv.kind() == PremiumGate.Verdict.Kind.DENY && "kick-premium-name".equals(sv.messageKey()), "strict mode: premium names are reserved for their owners");
        s.ch.finishAndReleaseAll();
        gate = saved;
    }

    static void testNewKeyPacket() throws Exception {
        System.out.println("== 26.4 encryption request (ClientboundKeyPacket)");
        UUID u = UUID.fromString("22222222-3333-4444-8555-666666666666");
        TestSupport.premium("Steve_26", u);
        SERVER.newKeyPacket = true;
        try {
            Conn c = open("203.0.113.40");
            hello(c, "Steve_26", u);
            check(c.ch.readOutbound() instanceof ClientboundKeyPacket k && k.authenticationRequested(), "26.4 key request seen");
            check(gate.check(c.remote, "Steve_26", u).kind() == PremiumGate.Verdict.Kind.ONLINE, "26.4: verified premium");
            c.ch.finishAndReleaseAll();
        } finally {
            SERVER.newKeyPacket = false;
        }
    }

    static void testFailClosed() throws Exception {
        System.out.println("== fail closed");
        UUID u = UUID.fromString("33333333-4444-4555-8666-777777777777");
        TestSupport.premium("Jeb_Test", u);

        SERVER.requestAuthFlag = false;
        try {
            Conn c = open("203.0.113.50");
            hello(c, "Jeb_Test", u);
            check(gate.check(c.remote, "Jeb_Test", u).kind() == PremiumGate.Verdict.Kind.DENY, "encryption without Mojang authentication is not accepted as premium");
            c.ch.finishAndReleaseAll();
        } finally {
            SERVER.requestAuthFlag = true;
        }

        Conn t = open("203.0.113.51");
        t.conn.throwInHello = true;
        boolean surfaced = false;
        try {
            hello(t, "Jeb_Test", u);
            t.ch.checkException();
        } catch (IllegalStateException expected) {
            surfaced = "boom".equals(expected.getMessage());
        }
        check(surfaced, "vanilla's exception went through Netty's normal error handling");
        check(!SERVER.usesAuthentication(), "switch restored after an exception inside vanilla");
        check(gate.check(t.remote, "Jeb_Test", u).kind() == PremiumGate.Verdict.Kind.DENY, "no proof after the exception => refused");
        t.ch.finishAndReleaseAll();

        SERVER.setUsesAuthentication(true);
        try {
            Conn o = open("203.0.113.52");
            hello(o, "Plain_Guy", UuidUtil.offline("Plain_Guy"));
            check(gate.check(o.remote, "Plain_Guy", UuidUtil.offline("Plain_Guy")).kind() == PremiumGate.Verdict.Kind.DENY,
                    "unexpected Mojang handshake for a cracked decision => refused");
            o.ch.finishAndReleaseAll();
        } finally {
            SERVER.setUsesAuthentication(false);
        }

        Conn bad = open("203.0.113.53");
        hello(bad, "bad name!", null);
        PremiumGate.Verdict bv = gate.check(bad.remote, "bad name!", UUID.randomUUID());
        check(bv.kind() == PremiumGate.Verdict.Kind.DENY && "kick-invalid-name".equals(bv.messageKey()), "invalid name refused");
        bad.ch.finishAndReleaseAll();

        Conn n = open("203.0.113.54");
        hello(n, "Name_One", UuidUtil.offline("Name_One"));
        check(gate.check(n.remote, "Name_Two", UuidUtil.offline("Name_Two")).kind() == PremiumGate.Verdict.Kind.DENY, "name changed during login => refused");
        n.ch.finishAndReleaseAll();

        check(gate.check(new InetSocketAddress("192.0.2.99", 1234), "Nobody", UUID.randomUUID()).kind() == PremiumGate.Verdict.Kind.MISSING,
                "connection that never passed the gate => refused");
        check(gate.check((java.net.SocketAddress) null, "Nobody", UUID.randomUUID()).kind() == PremiumGate.Verdict.Kind.MISSING, "unknown address => refused");
    }

    static void testBedrockPassthrough() throws Exception {
        System.out.println("== Bedrock (Floodgate) passthrough");
        Conn c = open("203.0.113.60");
        c.ch.attr(AttributeKey.<Object>valueOf(PremiumGate.FLOODGATE_PLAYER)).set("floodgate-player");
        int on = SERVER.switchedOn.get();
        hello(c, ".BedrockGuy", UUID.randomUUID());
        check(SERVER.switchedOn.get() == on && c.listener().offlineStarted, "Bedrock player never sent to Mojang");
        check(gate.check(c.remote, ".BedrockGuy", UUID.randomUUID()).kind() == PremiumGate.Verdict.Kind.PASSTHROUGH, "Bedrock connection passes through");
        c.ch.finishAndReleaseAll();
    }

    static void testQueuedPackets() throws Exception {
        System.out.println("== packets after the login packet");
        Conn c = open("203.0.113.70");

        c.ch.writeInbound(new ServerboundHelloPacket("Queue_Guy", UuidUtil.offline("Queue_Guy")), "extra-1", "extra-2");
        c.ch.runPendingTasks();
        check(c.conn.received.size() == 3 && c.conn.received.get(0) instanceof ServerboundHelloPacket
                && "extra-1".equals(c.conn.received.get(1)) && "extra-2".equals(c.conn.received.get(2)), "order kept after the decision");
        c.ch.finishAndReleaseAll();

        Conn f = open("203.0.113.71");
        Object[] flood = new Object[PremiumGate.MAX_QUEUED + 2];
        flood[0] = new ServerboundHelloPacket("Flood_Guy", UuidUtil.offline("Flood_Guy"));
        for (int i = 1; i < flood.length; i++) flood[i] = "x" + i;
        f.ch.writeInbound(flood);
        check(!f.ch.isActive(), "connection closed when flooding during the decision");
        f.ch.runPendingTasks();
        f.ch.finishAndReleaseAll();
    }

    static void testClosedWhileDeciding() throws Exception {
        System.out.println("== closed while deciding");
        Conn c = open("203.0.113.80");
        int on = SERVER.switchedOn.get();
        UUID u = UUID.fromString("44444444-5555-4666-8777-888888888888");
        TestSupport.premium("Gone_Guy", u);
        c.ch.pipeline().fireChannelRead(new ServerboundHelloPacket("Gone_Guy", u));
        c.ch.pipeline().fireChannelInactive();
        c.ch.runPendingTasks();
        check(SERVER.switchedOn.get() == on && c.conn.received.isEmpty(), "nothing forwarded, no switch, after the client left");
        check(gate.check(c.remote, "Gone_Guy", u).kind() == PremiumGate.Verdict.Kind.MISSING, "no record left");
        c.ch.finishAndReleaseAll();
    }

    static void testRecordIdentity() throws Exception {
        System.out.println("== record bound to the live connection");
        UUID u = UUID.fromString("55555555-6666-4777-8888-999999999999");
        TestSupport.premium("Same_Port", u);
        Conn a = open("203.0.113.90");
        hello(a, "Same_Port", u);
        a.ch.close();

        Conn b = open("203.0.113.91");
        b.ch.remote = a.remote;
        check(gate.check(a.remote, "Same_Port", u).kind() == PremiumGate.Verdict.Kind.MISSING, "closed connection's record is gone");
        a.ch.finishAndReleaseAll();
        b.ch.finishAndReleaseAll();
        gate.cleanup();
    }

    static void testRealAddress() throws Exception {
        System.out.println("== real address behind HAProxy");
        Conn c = open("10.0.0.5");
        c.conn.address = new InetSocketAddress(InetAddress.getByName("203.0.113.150"), 5555);
        hello(c, "Proxy_Guy", UuidUtil.offline("Proxy_Guy"));
        PremiumGate.Verdict v = gate.check(c.remote, "Proxy_Guy", UuidUtil.offline("Proxy_Guy"));
        check(v.kind() == PremiumGate.Verdict.Kind.OFFLINE && v.context().ip.getHostAddress().equals("203.0.113.150"),
                "decision uses the player's real address");
        c.ch.finishAndReleaseAll();
    }

    static void testFlipIsolationUnderLoad() throws Exception {
        System.out.println("== switch isolation under load (2 threads)");
        UUID u = UUID.fromString("66666666-7777-4888-8999-aaaaaaaaaaaa");
        TestSupport.premium("Load_Prem", u);
        Conn first = open("203.0.113.100");
        hello(first, "Load_Prem", u);
        PremiumGate.Verdict fv = gate.check(first.remote, "Load_Prem", u);
        auth.resolvePremium(fv.context(), u, "Load_Prem", first.remote.getAddress()).get(5, TimeUnit.SECONDS);
        first.ch.finishAndReleaseAll();

        int rounds = 300;
        AtomicInteger wrong = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        Thread premium = new Thread(() -> {
            try {
                start.await();
                for (int i = 0; i < rounds; i++) {
                    Conn c = open("203.0.113.101");
                    hello(c, "Load_Prem", u);
                    if (!Boolean.TRUE.equals(c.listener().authFlagSeenInHello)) wrong.incrementAndGet();
                    c.ch.close();
                    c.ch.finishAndReleaseAll();
                }
            } catch (Throwable t) {
                errors.incrementAndGet();
                t.printStackTrace();
            }
        });
        Thread cracked = new Thread(() -> {
            try {
                start.await();
                for (int i = 0; i < rounds; i++) {
                    Conn c = open("203.0.113.102");
                    String n = "Load_Cr" + (i % 7);
                    hello(c, n, UuidUtil.offline(n));
                    if (!Boolean.FALSE.equals(c.listener().authFlagSeenInHello)) wrong.incrementAndGet();
                    gate.check(c.remote, n, UuidUtil.offline(n));
                    c.ch.finishAndReleaseAll();
                }
            } catch (Throwable t) {
                errors.incrementAndGet();
                t.printStackTrace();
            }
        });
        premium.start();
        cracked.start();
        start.countDown();
        premium.join(60_000);
        cracked.join(60_000);
        check(errors.get() == 0, "no errors under load");
        check(wrong.get() == 0, "a cracked login never saw authentication ON and a premium login always did (" + wrong.get() + " wrong)");
        check(!SERVER.usesAuthentication(), "offline mode restored after load");
    }

    static void testOfflinePrefixGate(Path tmp) throws Exception {
        System.out.println("== gate with the offline prefix");
        AuthService prefixed = TestSupport.directService(tmp.resolve("prefixgate"),
                "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\nnames:\n  offline-prefix:\n    enabled: true\n");
        prefixed.standalone(false);
        PremiumGate saved = gate;
        gate = new PremiumGate(prefixed, LoginInternals.resolve(SERVER, GateTests.class.getClassLoader(), null), TestSupport.log(), new PaperChannelHook());
        UUID owner = UUID.fromString("77777777-1111-4222-8333-444455556666");
        TestSupport.premium("PrefAli", owner);
        Conn real = open("203.0.113.160");
        hello(real, "PrefAli", owner);
        PremiumGate.Verdict v = gate.check(real.remote, "PrefAli", owner);
        check(v.kind() == PremiumGate.Verdict.Kind.ONLINE, "prefix gate: owner verified");
        prefixed.resolvePremium(v.context(), owner, "PrefAli", real.remote.getAddress()).get(5, TimeUnit.SECONDS);
        real.ch.finishAndReleaseAll();
        int on = SERVER.switchedOn.get();
        Conn fake = open("198.51.100.160");
        hello(fake, "PrefAli", UuidUtil.offline("PrefAli"));
        check(SERVER.switchedOn.get() == on && Boolean.FALSE.equals(fake.listener().authFlagSeenInHello), "prefix gate: offline client is not sent to Mojang");
        PremiumGate.Verdict fv = gate.check(fake.remote, "PrefAli", UuidUtil.offline("PrefAli"));
        check(fv.kind() == PremiumGate.Verdict.Kind.OFFLINE, "prefix gate: offline verdict");
        ProfileResolution r = prefixed.resolveCracked(fv.context(), "PrefAli", fake.remote.getAddress()).get(5, TimeUnit.SECONDS);
        check("+PrefAli".equals(r.name()) && r.state() == AuthState.NEED_REGISTER, "prefix gate: joins as +PrefAli, separate from the premium account");
        fake.ch.finishAndReleaseAll();
        gate = saved;
    }

    static void testFlagReaders() throws Exception {
        System.out.println("== server switch access + encryption request flag readers");
        FakeServerNoSetter noSetter = new FakeServerNoSetter();
        LoginInternals viaField = LoginInternals.resolve(noSetter, GateTests.class.getClassLoader(), null);
        viaField.setUsesAuthentication(true);
        boolean on = noSetter.usesAuthentication();
        viaField.setUsesAuthentication(false);
        check(on && !noSetter.usesAuthentication(), "switch works through the private field when there is no setter");
        boolean refused = false;
        try {
            LoginInternals.resolve(new FakeServerBroken(), GateTests.class.getClassLoader(), null);
        } catch (IllegalStateException expected) {
            refused = true;
        }
        check(refused, "a switch that does not work => the gate refuses to start");
        check(LoginInternals.authFlagReader(ClientboundHelloPacket.class) != null, "reads shouldAuthenticate");
        check(LoginInternals.authFlagReader(ClientboundKeyPacket.class) != null, "reads authenticationRequested");
        record NoFlag(String a, byte[] b) {
        }
        record TwoFlags(boolean a, boolean b) {
        }
        record OneUnnamed(String s, boolean x) {
        }
        check(LoginInternals.authFlagReader(NoFlag.class) == null, "no boolean => unusable");
        check(LoginInternals.authFlagReader(TwoFlags.class) == null, "ambiguous booleans => unusable");
        check(LoginInternals.authFlagReader(OneUnnamed.class) != null, "single boolean => used");
    }
}
