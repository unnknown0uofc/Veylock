// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.legacy;

import com.mojang.authlib.GameProfile;
import com.unknownofc.veylock.bukkit.PacketGuard;
import com.unknownofc.veylock.bukkit.PremiumGate;
import com.unknownofc.veylock.core.auth.AuthService;
import com.unknownofc.veylock.core.auth.TestSupport;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.util.UuidUtil;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import net.minecraft.server.v1_8_R3.LoginListener;
import net.minecraft.server.v1_8_R3.MinecraftServer;
import net.minecraft.server.v1_8_R3.NetworkManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.yaml.snakeyaml.Yaml;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.Reader;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class LegacyTests {
    public interface Handled {
        Object getHandle();
    }

    public static class PlayerConnection {
        public final NetworkManager networkManager;

        PlayerConnection(NetworkManager manager) {
            networkManager = manager;
        }
    }

    public static class EntityPlayer {
        public PlayerConnection playerConnection;
    }

    private static final String YAML = "names:\n  offline-prefix:\n    enabled: true\n    prefix: '+'\ncracked:\n  max-accounts-per-ip: 0\nsecurity:\n  max-joins-per-ip-per-minute: 0\n";

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace();
            check(false, "stopped by " + t);
        }
        System.out.println("RESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }

    private static void run(String[] args) throws Exception {
        System.setProperty("log4j.configurationFile", args[1]);
        System.setProperty("log4j.configuration", args[1]);
        testVersions();
        testTexts(Paths.get(args[0]));
        testLog();
        testSwitches();
        testConnections(false);
        testConnections(true);
    }

    private static int minor() {
        try {
            ClickEvent.Action.valueOf("COPY_TO_CLIPBOARD");
            net.md_5.bungee.api.ChatColor.class.getMethod("of", String.class);
            return 16;
        } catch (IllegalArgumentException | NoSuchMethodException e) {
            return 8;
        }
    }

    static void testVersions() {
        check(Server.minor("1.8.8-R0.1-SNAPSHOT") == 8 && Server.minor("1.12.2-R0.1-SNAPSHOT") == 12 && Server.minor("1.18.2-R0.1-SNAPSHOT") == 18, "versions: 1.8 to 1.18");
        check(Server.minor("26.4.1.build.5-stable") > Server.LAST && Server.minor("1.19.2-R0.1-SNAPSHOT") > Server.LAST, "versions: newer servers need the other file");
        check("play.example.com".equals(OldLogin.address("play.example.com:25565")) && "::1".equals(OldLogin.address("::1:25565")) && OldLogin.address("") == null, "versions: join address without the port");
    }

    static void testTexts(Path messages) throws Exception {
        Map<?, ?> all;
        try (Reader r = Files.newBufferedReader(messages, StandardCharsets.UTF_8)) {
            all = (Map<?, ?>) new Yaml().load(r);
        }
        int parsed = 0;
        int links = 0;
        for (Map.Entry<?, ?> e : all.entrySet()) {
            if (!(e.getValue() instanceof String text) || text.isEmpty()) continue;
            for (int minor : new int[]{8, 12, minor()}) {
                String json = OldText.json(text, minor);
                BaseComponent[] parts = ComponentSerializer.parse(json);
                String plain = TextComponent.toPlainText(parts);
                if (plain.isEmpty()) check(false, "texts: " + e.getKey() + " is empty: " + json);
                if (minor < 16 && json.contains("\"color\":\"#")) check(false, "texts: " + e.getKey() + " has a color that old clients do not know");
                parsed++;
                if (clicks(parts)) links++;
            }
        }
        check(parsed > 150, "texts: every message is understood by the server's own chat library (" + parsed + ")");
        check(links > 10, "texts: with clickable parts (" + links + ")");
        BaseComponent[] click = ComponentSerializer.parse(OldText.json("<click:suggest_command:'/login '><hover:show_text:'<gray>Click'><aqua>/login</aqua></hover></click>", minor()));
        ClickEvent found = null;
        for (BaseComponent c : all(click)) if (c.getClickEvent() != null) found = c.getClickEvent();
        check(found != null && found.getAction() == ClickEvent.Action.SUGGEST_COMMAND && found.getValue().equals("/login "), "texts: a click writes the command");
        String copy = "<click:copy_to_clipboard:'ABCD'>key</click>";
        check(OldText.json(copy, 8).contains("\"suggest_command\"") && OldText.json(copy, 8).contains("/2fa ABCD") && OldText.json(copy, 15).contains("copy_to_clipboard"), "texts: a key can still be copied from the chat line");
        check(!OldText.json(copy.replace("ABCD", "12345-67890 ".repeat(9)), 8).contains("clickEvent"), "texts: nothing longer than an old chat line");
        check(OldText.legacy("<red>Hi <bold>you").contains("\u00a7c") && OldText.legacy("<#ff5555>x").equals("\u00a7cx"), "texts: colors of old clients");
    }

    private static List<BaseComponent> all(BaseComponent... roots) {
        List<BaseComponent> out = new java.util.ArrayList<>();
        for (BaseComponent c : roots) {
            out.add(c);
            if (c.getExtra() != null) out.addAll(all(c.getExtra().toArray(new BaseComponent[0])));
        }
        return out;
    }

    private static boolean clicks(BaseComponent... roots) {
        for (BaseComponent c : all(roots)) if (c.getClickEvent() != null) return true;
        return false;
    }

    static void testLog() throws Exception {
        PrintStream real = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setOut(new PrintStream(bytes, true, "UTF-8"));
        Settings settings = settings();
        Logger log = LogManager.getLogger("net.minecraft.server");
        try {
            log.info("start");
            OldLogFilter.hook(() -> settings, name -> name.equals("+Waiting"), TestSupport.log());
            log.info("+Steve issued server command: /login secret123");
            log.info("+Steve issued server command: /register secret123 secret123");
            log.info("{} issued server command: {}", "+Steve", "/veylock:login secret123");
            log.info(new StringBuilder("+Steve issued server command: /changepassword secret123 other"));
            log.info("+Waiting issued server command: /secret123");
            log.info("Admin issued server command: /vlock import authme mysql host 3306 db user secret123");
            log.info("Admin issued server command: /veylock setpassword Bob secret123");
            log.info("Admin issued server command: /veylock:vlock email Bob secret123@example.com");
            log.info("+Steve issued server command: /spawn");
            LogManager.getLogger("another").warn("plain line");
        } finally {
            System.out.flush();
            System.setOut(real);
        }
        String text = bytes.toString("UTF-8");
        check(text.contains("start") && text.contains("/spawn") && text.contains("plain line"), "log: normal lines stay: " + text);
        check(!text.contains("secret123"), "log: no password reaches the console or the log file: " + text);
    }

    private static Settings settings() throws Exception {
        java.lang.reflect.Method m = Class.forName("com.unknownofc.veylock.core.auth.CoreTests").getDeclaredMethod("settings", Path.class, String.class);
        m.setAccessible(true);
        return (Settings) m.invoke(null, Files.createTempDirectory("veylock"), YAML);
    }

    static void testSwitches() throws Exception {
        for (boolean craft : new boolean[]{true, false}) {
            MinecraftServer server = new MinecraftServer(craft, true);
            OldLogin login = new OldLogin(server, server.server, "v1_8_R3", 8);
            check(!login.usesAuthentication(), "switch: off at the start");
            login.setUsesAuthentication(true);
            check(server.getOnlineMode(), "switch: turns Mojang verification on " + (craft ? "(CraftBukkit's own flag)" : "(the server's flag)"));
            login.setUsesAuthentication(false);
            check(!server.getOnlineMode(), "switch: and off again");
        }
        try {
            MinecraftServer server = new MinecraftServer(true, false);
            new OldLogin(server, server.server, "v1_8_R3", 8);
            check(false, "switch: a server without keys is refused");
        } catch (IllegalStateException e) {
            check(true, "switch: a server without keys is refused");
        }
        check(Server.knownPackets(LegacyTests.class.getClassLoader(), "v1_8_R3") && !Server.knownPackets(LegacyTests.class.getClassLoader(), "v1_7_R4"), "switch: unknown packet names are noticed");
    }

    private static final class Client implements AutoCloseable {
        final Socket socket;
        final NetworkManager manager;

        Client(MinecraftServer server, int port) throws Exception {
            int before = server.connection().managers().size();
            socket = new Socket(InetAddress.getByName("127.0.0.1"), port);
            await(() -> server.connection().managers().size() > before && server.connection().managers().get(before).channel != null);
            manager = server.connection().managers().get(before);
        }

        void send(String... lines) throws Exception {
            for (String line : lines) socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
        }

        List<String> names() {
            return manager.channel.pipeline().names();
        }

        @Override
        public void close() throws Exception {
            socket.close();
        }
    }

    interface Condition {
        boolean met() throws Exception;
    }

    static boolean await(Condition c) throws Exception {
        for (int i = 0; i < 300; i++) {
            if (c.met()) return true;
            Thread.sleep(10);
        }
        return false;
    }

    private static Player player(NetworkManager manager) {
        EntityPlayer handle = new EntityPlayer();
        handle.playerConnection = new PlayerConnection(manager);
        return (Player) Proxy.newProxyInstance(LegacyTests.class.getClassLoader(), new Class<?>[]{Player.class, Handled.class},
                (proxy, method, args) -> method.getName().equals("getHandle") ? handle : method.getName().equals("getName") ? "Steve" : null);
    }

    static void testConnections(boolean lateBind) throws Exception {
        String at = lateBind ? "late start: " : "network: ";
        MinecraftServer server = new MinecraftServer(!lateBind, true);
        int port = lateBind ? 0 : server.connection().bind();
        UUID owner = LoginListener.mojang("Notch");
        TestSupport.premium("Notch", owner);
        AuthService auth = TestSupport.directService(Files.createTempDirectory("veylock"), YAML);
        Listening listening = new Listening(server, TestSupport.log());
        PacketGuard guard = new PacketGuard(TestSupport.log(), listening);
        guard.install();
        PremiumGate gate = new PremiumGate(auth, new OldLogin(server, server.server, "v1_8_R3", 8), TestSupport.log(), listening);
        gate.install();
        Identity identity = new Identity(server, TestSupport.log());
        if (lateBind) {
            check(!listening.refresh(), at + "nothing to watch yet");
            port = server.connection().bind();
            check(listening.refresh(), at + "found on the next tick");
        }
        check(server.connection().listening().pipeline().names().contains(Listening.NAME), at + "new connections are watched");
        InetAddress ip = InetAddress.getByName("127.0.0.1");

        try (Client premium = new Client(server, port); Client cracked = new Client(server, port); Client copy = new Client(server, port)) {
            check(await(() -> premium.names().contains(PacketGuard.HANDLER) && premium.names().contains(PremiumGate.HANDLER_NAME)), at + "every connection gets both guards: " + premium.names());
            check(premium.names().indexOf(PacketGuard.HANDLER) < premium.names().indexOf("packet_handler"), at + "in front of the server");
            premium.send("hello Notch");
            check(await(() -> premium.manager.login().asked()), at + "a premium name is sent to Mojang");
            check(await(() -> !server.getOnlineMode()), at + "and the switch is off again");
            premium.send("key");
            check(await(() -> premium.manager.login().ready()), at + "verified");
            cracked.send("hello Ahmad_77");
            check(await(() -> cracked.manager.login().ready()) && !cracked.manager.login().asked(), at + "an offline name is not");

            PremiumGate.Verdict v = gate.check(ip, "Notch", premium.manager.login().profile().getId());
            check(v.kind() == PremiumGate.Verdict.Kind.ONLINE, at + "verdict for the owner: " + v.kind());
            v = gate.check(ip, "Ahmad_77", UuidUtil.offline("Ahmad_77"));
            check(v.kind() == PremiumGate.Verdict.Kind.OFFLINE, at + "verdict for the offline player: " + v.kind());
            check(gate.check(ip, "Nobody", UuidUtil.offline("Nobody")).kind() == PremiumGate.Verdict.Kind.MISSING, at + "a login the gate never saw is refused");

            UUID own = UUID.randomUUID();
            copy.send("hello Ahmad_77");
            check(await(() -> copy.manager.login().ready()), at + "a second connection");
            AsyncPlayerPreLoginEvent event = new AsyncPlayerPreLoginEvent("Ahmad_77", ip, UuidUtil.offline("Ahmad_77"));
            check(identity.change(event, own, "+Ahmad_77"), at + "the name can be changed");
            GameProfile now = cracked.manager.login().profile();
            check(own.equals(now.getId()) && now.getName().equals("+Ahmad_77"), at + "to " + now);
            check(premium.manager.login().profile().getName().equals("Notch"), at + "without touching other connections");
            event = new AsyncPlayerPreLoginEvent("Notch", ip, UuidUtil.offline("Notch"));
            check(!identity.change(event, own, "+Notch") && owner.equals(premium.manager.login().profile().getId()), at + "a verified owner is never renamed by an offline login with the same name");
            check(!identity.change(new AsyncPlayerPreLoginEvent("Ghost", ip, UuidUtil.offline("Ghost")), own, "+Ghost"), at + "an unknown login is refused");

            Player p = player(cracked.manager);
            cracked.send("chat", "creative", "fly");
            Thread.sleep(150);
            check(cracked.manager.received.size() == 1, at + "nothing is accepted before the join");
            check(guard.close(p), at + "guard found on the player");
            check(await(() -> cracked.manager.received.size() == 3), at + "chat and movement follow, items do not (" + cracked.manager.received.size() + ")");
            check(guard.open(p), at + "guard opens and says that something was refused");
            cracked.send("creative");
            check(await(() -> cracked.manager.received.size() == 4) && !cracked.names().contains(PacketGuard.HANDLER), at + "free after the login");
        }
        gate.uninstall();
        guard.uninstall();
        listening.close();
        check(!server.connection().listening().pipeline().names().contains(Listening.NAME), at + "nothing is left behind");
        server.connection().stop();
    }
}
