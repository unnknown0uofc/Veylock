// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthResult;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.TestSupport;
import com.unknownofc.veylock.core.crypto.Totp;
import com.unknownofc.veylock.core.util.Json;
import com.unknownofc.veylock.core.util.Nbt;

import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class WindowTests {
    static final class FakeView implements Windows.View {
        final List<Window> shown = new CopyOnWriteArrayList<>();
        final List<AuthResult> results = new CopyOnWriteArrayList<>();
        volatile int closed;

        @Override
        public void show(Window window) {
            shown.add(window);
            byte[] nbt = Nbt.write(window.json());
            String json = Json.write(window.json());
            if (nbt.length > 60_000 || json.contains("<") && json.matches("(?s).*<(player|min|max|left|codes?|raw|secret|email|minutes|seconds|discord|type|twofactor)>.*")) {
                check(false, "window has an unfilled word: " + json);
            }
        }

        @Override
        public void close() {
            closed++;
        }

        @Override
        public void finished(AuthResult result) {
            results.add(result);
        }

        Window last() {
            return shown.get(shown.size() - 1);
        }

        String text() {
            return MiniText.plain(last().title() + " | " + String.join(" | ", last().body()));
        }

        boolean has(String action) {
            return last().buttons().stream().anyMatch(b -> b.action().equals(action));
        }
    }

    static final class WindowAdapter extends DelegatingAdapter {
        final Map<UUID, FakeView> views = new HashMap<>();
        final List<String> locked = new CopyOnWriteArrayList<>();
        final List<UUID> authenticated = new CopyOnWriteArrayList<>();
        volatile String granted = "";

        @Override
        public Windows.View view(AuthSession session) {
            return views.get(session.uuid);
        }

        @Override
        public boolean granted(UUID player, String permission) {
            return permission.equals(granted);
        }

        @Override
        public void onLocked(AuthSession session) {
            locked.add(session.state().name());
        }

        @Override
        public void onAuthenticated(AuthSession session) {
            authenticated.add(session.uuid);
        }
    }

    static class DelegatingAdapter implements PlatformAdapter {
        private final RuntimeTests.FakeAdapter base = new RuntimeTests.FakeAdapter();

        List<String> sent() {
            return base.sent;
        }

        List<String> kicked() {
            return base.kicked;
        }

        @Override
        public void send(UUID player, String m) {
            base.send(player, m);
        }

        @Override
        public void kick(UUID player, String m) {
            base.kick(player, m);
        }

        @Override
        public java.util.Locale locale(UUID player) {
            return base.locale(player);
        }

        @Override
        public boolean isOnline(UUID player) {
            return true;
        }

        @Override
        public int onlineCount() {
            return 1;
        }

        @Override
        public void onAuthenticated(AuthSession session) {
        }

        @Override
        public void onLocked(AuthSession session) {
        }

        @Override
        public boolean allowed(UUID player, String permission) {
            return true;
        }

        @Override
        public void notifyAdmins(String m) {
            base.notifyAdmins(m);
        }
    }

    private static VeylockCore core;
    private static AuthRuntime rt;
    private static WindowAdapter adapter;

    public static void main(String[] args) throws Exception {
        System.out.println("== text converter");
        testText();
        System.out.println("== windows");
        start();
        testEntry();
        testAccount();
        testAutomatic();
        testStaff();
        testInGameSecondStep();
        System.out.println("== helpers");
        check(LuckPermsHook.accepts(core.settings(), "+Steve") && !LuckPermsHook.accepts(core.settings(), "Steve") && !LuckPermsHook.accepts(core.settings(), "+bad name")
                && !LuckPermsHook.accepts(core.settings(), "+") && !LuckPermsHook.accepts(core.settings(), null), "LuckPerms: only valid prefixed names are accepted");
        ClientSupport cs = ClientSupport.detect(WindowTests.class.getClassLoader());
        check(!cs.translated() && cs.dialogs(UUID.randomUUID()) && !cs.bedrock(UUID.randomUUID()), "clients: without ViaVersion and Geyser everyone is native");
        check(Window.actionOf("veylock:w/login").equals("login") && Window.actionOf("other:w/login") == null && Window.actionOf(null) == null && Window.actionOf("veylock:x") == null, "window ids");
        core.shutdown();
        System.out.println("\nRESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }

    private static void testText() {
        check(MiniText.plain("<red>a<bold>b</bold>c</red> d").equals("abc d"), "text: tags are removed");
        check(MiniText.plain("1 < 2 > 3 <unknown> <3").equals("1 < 2 > 3 <unknown> <3"), "text: other signs stay");
        check(MiniText.plain("\\<red>x\\\\y").equals("<red>x\\y"), "text: escaped tags are text");
        check(MiniText.plain("a<newline>b<br>c").equals("a\nb\nc"), "text: new lines");
        check(MiniText.legacy("<red>a<bold>b</bold>c").equals("\u00a7ca\u00a7c\u00a7lb\u00a7cc"), "text: old color codes: " + MiniText.legacy("<red>a<bold>b</bold>c"));
        check(MiniText.legacy("<#ff5555>a</#ff5555>b").equals("\u00a7ca\u00a7rb"), "text: nearest old color");
        List<MiniText.Run> g = MiniText.parse("<gradient:#000000:#0000ff>abc</gradient>");
        check(g.size() == 3 && g.get(0).color.equals("#000000") && g.get(1).color.equals("#000080") && g.get(2).color.equals("#0000ff"), "text: gradient");
        String modern = Json.write(MiniText.json("<click:suggest_command:'/login '><hover:show_text:'<gray>Click'>x</hover></click><click:open_url:'https://e.x/a:b'>y</click><click:copy_to_clipboard:'z z'>w</click>"));
        check(modern.contains("\"click_event\":{\"action\":\"suggest_command\",\"command\":\"/login \"}") && modern.contains("\"hover_event\":{\"action\":\"show_text\",\"value\":{")
                && modern.contains("\"url\":\"https://e.x/a:b\"") && modern.contains("\"action\":\"copy_to_clipboard\",\"value\":\"z z\""), "text: events for 1.21.5 and newer");
        String classic = Json.write(MiniText.json(MiniText.parse("<click:run_command:'/a'><hover:show_text:'h'>x"), false));
        check(classic.contains("\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/a\"}") && classic.contains("\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{"), "text: events for older versions");
        check(Json.write(MiniText.json("<red>a</red><!i>b")).equals("{\"text\":\"\",\"extra\":[{\"text\":\"a\",\"color\":\"red\"},{\"text\":\"b\",\"italic\":false}]}"), "text: colors and styles");
        check(MiniText.plain("<hover:show_text:'it\\'s <red>x'>ok").equals("ok"), "text: quotes in quotes");
        check(MiniText.json("").equals(Map.of("text", "")), "text: empty");
        check(MiniText.plain("<red").equals("<red") && MiniText.plain("</red>").equals("</red>") && MiniText.plain("<click:x>a").equals("<click:x>a"), "text: broken tags are text");
    }

    private static void start() throws Exception {
        Path dir = Files.createTempDirectory("veylock-windows");
        Files.writeString(dir.resolve("config.yml"), "config-version: 3\nupdate-check: false\nsecurity:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\nlogin:\n  max-attempts: 3\ncracked:\n  session-minutes: 30\n");
        core = VeylockCore.configOnly(dir, TestSupport.log(), name -> {
            try {
                return Files.newInputStream(Path.of("src/main/resources/" + name));
            } catch (Exception e) {
                return null;
            }
        });
        core.startServices(WindowTests.class.getClassLoader(), true);
        adapter = new WindowAdapter();
        rt = new AuthRuntime(core, adapter, WindowTests.class.getClassLoader());
    }

    private static AuthSession arrive(String name, String ip) throws Exception {
        InetAddress a = InetAddress.getByName(ip);
        return core.auth().newSession(core.auth().resolveCracked(null, name, a).get(5, TimeUnit.SECONDS), a);
    }

    private static void waitFor(java.util.function.BooleanSupplier c) throws InterruptedException {
        for (int i = 0; i < 200 && !c.getAsBoolean(); i++) Thread.sleep(20);
    }

    private static void click(AuthSession s, FakeView v, String action, String... kv) throws Exception {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        int before = v.shown.size() + v.results.size() + v.closed;
        rt.windows().click(s, action, m, v);
        waitFor(() -> v.shown.size() + v.results.size() + v.closed > before);
        Thread.sleep(60);
    }

    private static void testEntry() throws Exception {
        AuthSession s = arrive("Winny", "203.0.113.200");
        FakeView v = new FakeView();
        rt.windows().open(s, v);
        waitFor(() -> !v.shown.isEmpty());
        check(v.has("register") && v.has("leave") && !v.last().closable() && v.last().inputs().size() == 2 && v.text().contains("+Winny"), "window: register");
        check(s.noticesShown(), "window: notices are shown inside it");
        click(s, v, "register", "password", "short", "repeat", "short");
        check(v.text().contains("too short") && !v.text().contains("\u00bb"), "window: errors are shown inside it, without the chat prefix");
        click(s, v, "register", "password", "Sup3rSecret", "repeat", "Different1");
        check(v.text().contains("do not match"), "window: passwords must match");
        click(s, v, "register");
        check(v.has("register") && v.results.isEmpty(), "window: empty answer shows it again");
        click(s, v, "login", "password", "Sup3rSecret");
        check(!s.isAuthenticated() && v.results.isEmpty(), "window: cannot log in without an account");
        click(s, v, "account");
        click(s, v, "password-save", "old", "a", "password", "Sup3rSecret");
        check(v.has("register") && !s.isAuthenticated(), "window: account actions do nothing before login");
        click(s, v, "register", "password", "Sup3rSecret", "repeat", "Sup3rSecret");
        check(v.results.size() == 1 && v.results.get(0).action() == AuthResult.Action.AUTHENTICATED && s.method() == LoginMethod.REGISTER, "window: registered");

        AuthSession l = arrive("Winny", "198.51.100.200");
        FakeView lv = new FakeView();
        rt.windows().open(l, lv);
        waitFor(() -> !lv.shown.isEmpty());
        check(lv.has("login") && !lv.has("recover") && lv.last().inputs().size() == 1, "window: login, no recovery button without an email");
        click(l, lv, "login", "password", "nope");
        check(lv.text().contains("Wrong password") && lv.text().contains("2"), "window: wrong password");
        click(l, lv, "leave");
        check(lv.results.get(0).key().equals("kick-left"), "window: leave button");
        AuthSession bad = arrive("Winny", "198.51.100.201");
        FakeView bv = new FakeView();
        for (int i = 0; i < 3; i++) click(bad, bv, "login", "password", "nope" + i);
        check(bv.results.size() == 1 && bv.results.get(0).key().equals("kick-wrong-password"), "window: too many tries end it");
        AuthSession ok = arrive("Winny", "198.51.100.202");
        FakeView ov = new FakeView();
        click(ok, ov, "login", "password", "Sup3rSecret");
        check(ok.isAuthenticated() && ov.results.get(0).key().equals("login-success"), "window: logged in");
    }

    private static AuthSession inGame(String name, String ip, String password) throws Exception {
        AuthSession s = arrive(name, ip);
        AuthResult r = s.state() == AuthState.NEED_REGISTER ? core.auth().register(s, password, password).get(5, TimeUnit.SECONDS)
                : s.isAuthenticated() ? null : core.auth().login(s, password).get(5, TimeUnit.SECONDS);
        if (r != null && !r.success()) throw new IllegalStateException(r.key());
        core.auth().attach(s);
        return s;
    }

    private static String secret(FakeView v) {
        Matcher m = Pattern.compile("([A-Z2-7]{4} ){7}[A-Z2-7]{4}").matcher(v.text());
        return m.find() ? m.group().replace(" ", "") : null;
    }

    private static String recoveryCode(FakeView v) {
        Matcher m = Pattern.compile("[A-Z2-9]{5}-[A-Z2-9]{5}").matcher(v.text());
        return m.find() ? m.group() : "";
    }

    private static void testAutomatic() throws Exception {
        core.auth().closeSession(inGame("Autoo", "203.0.113.215", "Sup3rSecret"));
        AuthSession s = arrive("Autoo", "203.0.113.215");
        core.auth().attach(s);
        FakeView v = new FakeView();
        adapter.views.put(s.uuid, v);
        check(s.isAuthenticated() && s.automatic(), "automatic login: in without a password");
        rt.playerCommand("account", s.uuid, new String[0]);
        waitFor(() -> !v.shown.isEmpty());
        click(s, v, "twofactor");
        check(v.has("app"), "automatic login: the menu can be read");
        click(s, v, "app");
        check(v.has("confirm") && v.has("account") && secret(v) == null && v.text().contains("logged in automatically"), "automatic login: a change asks for the password");
        click(s, v, "app-confirm", "code", "123456");
        check(v.has("confirm"), "automatic login: no way around it");
        click(s, v, "confirm", "password", "nope");
        check(v.has("confirm") && v.text().contains("Wrong password") && s.automatic(), "automatic login: wrong password");
        click(s, v, "confirm", "password", "Sup3rSecret");
        check(v.has("twofactor") && v.text().contains("Confirmed") && !s.automatic(), "automatic login: confirmed");
        click(s, v, "app");
        check(secret(v) != null, "automatic login: then the key is shown");
        core.auth().closeSession(s);
    }

    private static String code(String secret, int offset) {
        return Totp.code(Totp.fromBase32(secret), Totp.step(System.currentTimeMillis()) + offset);
    }

    private static void testAccount() throws Exception {
        AuthSession s = inGame("Menu", "203.0.113.210", "Sup3rSecret");
        FakeView v = new FakeView();
        adapter.views.put(s.uuid, v);
        rt.playerCommand("account", s.uuid, new String[0]);
        waitFor(() -> !v.shown.isEmpty());
        check(v.has("password") && v.has("twofactor") && v.has("logout") && !v.has("discord") && v.last().closable() && v.text().contains("+Menu"), "account: menu");
        click(s, v, "password");
        check(v.last().inputs().size() == 3, "account: password window");
        click(s, v, "password-save", "old", "wrong", "password", "N3wSecret!", "repeat", "N3wSecret!");
        check(v.text().contains("current password is wrong"), "account: wrong old password");
        click(s, v, "password-save", "old", "Sup3rSecret", "password", "N3wSecret!", "repeat", "N3wSecret?");
        check(v.text().contains("do not match"), "account: new passwords must match");
        click(s, v, "password-save", "old", "Sup3rSecret", "password", "N3wSecret!", "repeat", "N3wSecret!");
        check(v.text().contains("Password changed") && v.has("password"), "account: password changed, back to the menu");
        click(s, v, "twofactor");
        check(v.has("app") && !v.has("app-off") && !v.has("new-codes") && !v.has("discord-on"), "account: two-factor is off");
        click(s, v, "app");
        String key = secret(v);
        check(key != null && v.has("app-confirm") && v.has("twofactor"), "account: the key is shown");
        click(s, v, "app-confirm", "code", "12");
        check(v.text().contains("not right") && key.equals(secret(v)), "account: wrong code shows the same key again");
        click(s, v, "app-confirm", "code", code(key, 0));
        check(v.text().matches("(?s).*([A-Z2-9]{5}-[A-Z2-9]{5}\\s*){8}.*") && v.has("close"), "account: on, recovery codes shown");
        String recovery = recoveryCode(v);
        click(s, v, "twofactor");
        check(v.has("app-off") && v.has("new-codes") && !v.has("app") && v.last().inputs().size() == 1 && v.text().contains("8"), "account: two-factor is on");
        click(s, v, "app-off", "proof", "wrong");
        check(v.text().contains("Wrong code") && v.has("app-off"), "account: needs a proof to turn it off");
        click(s, v, "new-codes", "proof", recovery);
        check(v.text().contains("no longer work"), "account: new recovery codes");
        click(s, v, "app-off", "proof", recoveryCode(v));
        check(v.text().contains("now off") && v.has("app"), "account: turned off");
        click(s, v, "close");
        check(v.closed == 1, "account: close");
        click(s, v, "logout");
        check(v.results.size() == 1 && v.results.get(0).key().equals("kick-logged-out"), "account: log out");
        core.auth().closeSession(s);
    }

    private static void testStaff() throws Exception {
        AuthSession s = arrive("Staffy", "203.0.113.220");
        core.auth().register(s, "Sup3rSecret", "Sup3rSecret").get(5, TimeUnit.SECONDS);
        core.auth().attach(s);
        FakeView v = new FakeView();
        adapter.views.put(s.uuid, v);
        adapter.granted = AuthRuntime.REQUIRE_2FA_PERMISSION;
        rt.joined(s);
        waitFor(() -> !v.shown.isEmpty());
        check(s.state() == AuthState.NEED_SECOND_FACTOR_SETUP && adapter.locked.contains("NEED_SECOND_FACTOR_SETUP"), "staff: locked until two-factor is on");
        String key = secret(v);
        check(key != null && v.has("leave") && !v.last().closable(), "staff: the window asks for it");
        click(s, v, "password");
        click(s, v, "logout");
        check(s.state() == AuthState.NEED_SECOND_FACTOR_SETUP, "staff: nothing else is possible");
        click(s, v, "app-confirm", "code", code(key, 0));
        waitFor(() -> !v.results.isEmpty());
        check(s.isAuthenticated() && v.results.get(0).action() == AuthResult.Action.AUTHENTICATED && v.text().contains("recovery codes"), "staff: done, recovery codes shown");
        adapter.granted = "";
        core.auth().closeSession(s);
    }

    private static void testInGameSecondStep() throws Exception {
        AuthSession s = inGame("Chatty", "203.0.113.230", "Sup3rSecret");
        rt.playerCommand("2fa", s.uuid, new String[]{"setup"});
        List<String> sent = adapter.sent();
        waitFor(() -> !sent.isEmpty() && sent.get(sent.size() - 1).contains("copy_to_clipboard"));
        Matcher m = Pattern.compile("copy_to_clipboard:'([A-Z2-7]{32})'").matcher(sent.get(sent.size() - 1));
        check(m.find(), "chat: /2fa setup shows the key");
        String key = m.group(1);
        rt.playerCommand("2fa", s.uuid, new String[]{"confirm", code(key, 0)});
        waitFor(() -> s.secondFactor());
        core.auth().closeSession(s);
        AuthSession a = arrive("Chatty", "198.51.100.230");
        core.auth().attach(a);
        rt.playerCommand("login", a.uuid, new String[]{"Sup3rSecret"});
        waitFor(() -> sent.get(sent.size() - 1).contains("authenticator app"));
        check(a.state() == AuthState.NEED_SECOND_FACTOR && rt.promptKey(a).equals("2fa-prompt-app") && rt.visualKey(a).equals("2fa"), "chat: second step asked");
        rt.playerCommand("2fa", a.uuid, new String[]{code(key, 1).substring(0, 3), code(key, 1).substring(3)});
        waitFor(() -> adapter.authenticated.contains(a.uuid));
        check(a.isAuthenticated() && adapter.authenticated.contains(a.uuid), "chat: /2fa 123 456 finishes the login");
        waitFor(() -> sent.stream().anyMatch(x -> x.contains("Last login")));
        check(sent.stream().anyMatch(x -> x.contains("Last login") && x.contains("203.0.113.230")), "chat: last login notice");
        rt.playerCommand("2fa", a.uuid, new String[]{"status"});
        waitFor(() -> sent.get(sent.size() - 1).contains("Two-factor login"));
        check(sent.get(sent.size() - 1).contains("app"), "chat: /2fa status");
        List<String> left = new ArrayList<>();
        for (String x : sent) if (x.matches("(?s).*<(player|left|codes|secret|raw|min|max|email|minutes|date|ip|methods|method|name)>.*")) left.add(x);
        check(left.isEmpty(), "chat: every word is filled in " + left);
    }
}
