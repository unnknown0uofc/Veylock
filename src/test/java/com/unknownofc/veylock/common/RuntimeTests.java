// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.core.VeylockCore;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.auth.ProfileResolution;
import com.unknownofc.veylock.core.auth.TestSupport;

import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class RuntimeTests {
    static final class FakeAdapter implements PlatformAdapter {
        final List<String> sent = new CopyOnWriteArrayList<>();
        final List<String> kicked = new CopyOnWriteArrayList<>();
        final List<String> admin = new CopyOnWriteArrayList<>();
        volatile Set<String> denied = Set.of();

        @Override
        public void send(UUID player, String miniMessage) {
            sent.add(miniMessage);
        }

        @Override
        public void kick(UUID player, String miniMessage) {
            kicked.add(miniMessage);
        }

        @Override
        public Locale locale(UUID player) {
            return Locale.ENGLISH;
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
            return !denied.contains(permission);
        }

        @Override
        public void notifyAdmins(String miniMessage) {
            admin.add(miniMessage);
        }
    }

    static final class FakeSender implements Sender {
        final Set<String> perms;
        final List<String> got = new CopyOnWriteArrayList<>();

        FakeSender(String... perms) {
            this.perms = Set.of(perms);
        }

        @Override
        public UUID uuid() {
            return null;
        }

        @Override
        public String name() {
            return "tester";
        }

        @Override
        public boolean hasPermission(String permission) {
            return perms.contains(permission);
        }

        @Override
        public void send(String miniMessage) {
            got.add(miniMessage);
        }

        @Override
        public Locale locale() {
            return Locale.ENGLISH;
        }
    }

    static void waitFor(java.util.function.BooleanSupplier cond) throws InterruptedException {
        for (int i = 0; i < 100 && !cond.getAsBoolean(); i++) Thread.sleep(30);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("== runtime: permissions, notifications, about");
        Path dir = Files.createTempDirectory("veylock-runtime");
        Files.writeString(dir.resolve("config.yml"), "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\nlogin:\n  max-attempts: 2\n");
        Logger log = TestSupport.log();
        VeylockCore core = VeylockCore.configOnly(dir, log, name -> {
            try {
                InputStream in = Files.newInputStream(Path.of("src/main/resources/" + name));
                return in;
            } catch (Exception e) {
                return null;
            }
        });
        core.startServices(RuntimeTests.class.getClassLoader(), true);
        check(!Files.exists(dir.resolve("messages_ar.yml")) && Files.exists(dir.resolve("messages_en.yml")), "runtime: English files only");
        FakeAdapter adapter = new FakeAdapter();
        AuthRuntime rt = new AuthRuntime(core, adapter, RuntimeTests.class.getClassLoader());
        InetAddress ip = InetAddress.getByName("203.0.113.120");

        ProfileResolution r = core.auth().resolveCracked(null, "RunGuy", ip).get(5, TimeUnit.SECONDS);
        check("+RunGuy".equals(r.name()), "runtime: default config uses the offline prefix");
        AuthSession s = core.auth().openSession(r, ip);
        rt.playerCommand("register", s.uuid, new String[]{"Sup3rSecret", "Sup3rSecret"});
        waitFor(s::isAuthenticated);
        check(s.isAuthenticated(), "runtime: /register");

        Thread.sleep(300);
        adapter.denied = Set.of("veylock.command.email");
        int before = adapter.sent.size();
        rt.playerCommand("email", s.uuid, new String[]{"show"});
        Thread.sleep(200);
        check(adapter.sent.size() == before + 1 && adapter.sent.get(before).contains("permission"), "runtime: denied command permission is respected");
        adapter.denied = Set.of();
        before = adapter.sent.size();
        rt.playerCommand("email", s.uuid, new String[]{"add", "x@example.com"});
        waitFor(() -> adapter.sent.size() > 0);
        Thread.sleep(200);
        check(adapter.sent.get(adapter.sent.size() - 1).contains("not enabled"), "runtime: email off until configured");
        rt.playerCommand("discord", s.uuid, new String[]{"link"});
        Thread.sleep(200);
        check(adapter.sent.get(adapter.sent.size() - 1).contains("not enabled"), "runtime: discord off until configured");

        core.auth().closeSession(s);
        AuthSession s2 = core.auth().openSession(core.auth().resolveCracked(null, "RunGuy", InetAddress.getByName("198.51.100.120")).get(5, TimeUnit.SECONDS),
                InetAddress.getByName("198.51.100.120"));
        rt.playerCommand("login", s2.uuid, new String[]{"wrong1"});
        Thread.sleep(300);
        rt.playerCommand("login", s2.uuid, new String[]{"wrong2"});
        waitFor(() -> !adapter.admin.isEmpty());
        check(adapter.admin.stream().anyMatch(m -> m.contains("+RunGuy") && m.contains("wrong passwords")), "runtime: lockout notification for admins");

        FakeSender nobody = new FakeSender();
        rt.adminCommand(nobody, new String[]{"setpassword", "+RunGuy", "x"});
        check(nobody.got.size() == 1 && nobody.got.get(0).contains("unknown") && nobody.got.get(0).contains("https://unknownofc.com/"),
                "runtime: players without permission only see the credits");
        FakeSender helper = new FakeSender("veylock.admin.info");
        rt.adminCommand(helper, new String[]{"setpassword", "+RunGuy", "x"});
        check(helper.got.get(helper.got.size() - 1).contains("do not have permission"), "runtime: per-command admin permission enforced");
        rt.adminCommand(helper, new String[]{"info", "RunGuy"});
        waitFor(() -> helper.got.size() >= 2);
        Thread.sleep(200);
        check(helper.got.get(helper.got.size() - 1).contains("+RunGuy"), "runtime: veylock.admin.info alone allows /veylock info (finds +RunGuy from RunGuy)");
        FakeSender full = new FakeSender("veylock.admin");
        rt.adminCommand(full, new String[]{"about"});
        check(full.got.get(0).contains("unknown"), "runtime: /veylock about");
        core.shutdown();
        System.out.println("\nRESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }
}
