// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.auth.TwoFactorService.Method;
import com.unknownofc.veylock.core.config.FeatureConfigTests;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.SecretBox;
import com.unknownofc.veylock.core.crypto.Totp;
import com.unknownofc.veylock.core.crypto.TotpVectors;
import com.unknownofc.veylock.core.migrate.Importer;
import com.unknownofc.veylock.core.net.NetTests;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.JdbcDriverLoader;
import com.unknownofc.veylock.core.util.Nbt;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.unknownofc.veylock.core.auth.CoreTests.check;
import static com.unknownofc.veylock.core.auth.CoreTests.get;

public class FeatureTests {
    private static final String BASE = "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\n  confirm-password: false\n";
    private static final UUID ZERO = new UUID(0, 0);

    record Rig(AuthService auth, EmailService email, DiscordLinkService links, TwoFactorService tf, FakeApprover approver, List<LinkTests.Mail> outbox,
               List<AuthResult> finished) {
    }

    static final class FakeApprover implements TwoFactorService.Approver {
        volatile boolean online = true;
        volatile boolean configured = true;
        volatile boolean reachable = true;
        final List<String> tokens = new ArrayList<>();
        final List<String> users = new ArrayList<>();

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public boolean online() {
            return online;
        }

        @Override
        public CompletableFuture<Boolean> ask(String discordId, String token, String player, String address) {
            tokens.add(token);
            users.add(discordId);
            return CompletableFuture.completedFuture(reachable);
        }

        String last() {
            return tokens.get(tokens.size() - 1);
        }
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-features");
        System.out.println("== authenticator codes (RFC 6238, RFC 4648)");
        TotpVectors.run();
        System.out.println("== secret box");
        testBox(tmp.resolve("box"));
        System.out.println("== two-factor login: app");
        testApp(tmp.resolve("app"));
        System.out.println("== two-factor login: discord");
        testDiscord(tmp.resolve("discord"));
        System.out.println("== two-factor login: email");
        testEmail(tmp.resolve("email"));
        System.out.println("== two-factor login: premium");
        testPremium(tmp.resolve("premium"));
        System.out.println("== join rules");
        testJoinRules(tmp.resolve("rules"));
        System.out.println("== lockout");
        testLockout(tmp.resolve("lock"));
        System.out.println("== passwords");
        testPasswords(tmp.resolve("pw"));
        System.out.println("== shared addresses");
        testAlts(tmp.resolve("alts"));
        System.out.println("== config update");
        FeatureConfigTests.run(tmp.resolve("config"));
        System.out.println("== leaked passwords + update check");
        NetTests.run();
        System.out.println("== binary tags");
        testNbt();
        System.out.println("== nLogin import");
        testNLogin(tmp.resolve("nlogin"), Path.of(args[0]));
        System.out.println("\nRESULT: passed=" + CoreTests.passed + " failed=" + CoreTests.failed);
        System.exit(CoreTests.failed == 0 ? 0 : 1);
    }

    static Rig rig(Path dir, String yaml) throws Exception {
        Files.createDirectories(dir);
        AuthService auth = CoreTests.service(dir, yaml);
        EmailService email = new EmailService(auth, Runnable::run);
        List<LinkTests.Mail> outbox = new ArrayList<>();
        email.configure((to, subject, body) -> outbox.add(new LinkTests.Mail(to, subject, body)), new EmailService.Templates() {
            @Override
            public String subject(String kind) {
                return kind;
            }

            @Override
            public String body(String kind) {
                return kind + " code <code> for <player>";
            }
        });
        DiscordLinkService links = new DiscordLinkService(auth);
        links.available(true);
        TwoFactorService tf = new TwoFactorService(auth, email, SecretBox.load(dir.resolve("data").resolve("secret.key")));
        FakeApprover approver = new FakeApprover();
        tf.approver(approver);
        List<AuthResult> finished = new ArrayList<>();
        tf.listener((s, r) -> finished.add(r));
        return new Rig(auth, email, links, tf, approver, outbox, finished);
    }

    static InetAddress ip(String s) throws Exception {
        return InetAddress.getByName(s);
    }

    static AuthSession join(Rig r, String name, String ip) throws Exception {
        return r.auth.openSession(get(r.auth.resolveCracked(null, name, ip(ip))), ip(ip));
    }

    static AuthSession registered(Rig r, String name, String ip) throws Exception {
        AuthSession s = join(r, name, ip);
        AuthResult a = get(r.auth.register(s, "Sup3rSecret", null));
        if (!a.success()) throw new IllegalStateException(a.key());
        return s;
    }

    static AuthSession again(Rig r, String name, String ip) throws Exception {
        AuthSession s = join(r, name, ip);
        if (s.state() == AuthState.AUTHENTICATED) {
            r.auth.logout(s);
            r.auth.guard.forgetSession(s.accountId());
            s = join(r, name, ip);
        }
        return s;
    }

    static String arg(AuthResult r, String key) {
        for (int i = 0; i + 1 < r.args().length; i += 2) if (key.equals(r.args()[i])) return String.valueOf(r.args()[i + 1]);
        return null;
    }

    static Account account(Rig r, String name) throws Exception {
        return get(r.auth.findAccount(name));
    }

    static String now(String secret, int offset) {
        return Totp.code(Totp.fromBase32(secret), Totp.step(System.currentTimeMillis()) + offset);
    }

    private static void testBox(Path dir) throws Exception {
        Files.createDirectories(dir);
        Path key = dir.resolve("secret.key");
        SecretBox a = SecretBox.load(key);
        SecretBox b = SecretBox.load(key);
        String sealed = a.seal("JBSWY3DPEHPK3PXP");
        check(!sealed.contains("JBSWY3DP") && "JBSWY3DPEHPK3PXP".equals(b.open(sealed)), "box: another start of the server can read the secret");
        check(!a.seal("x").equals(a.seal("x")), "box: same text never looks the same twice");
        String broken = sealed.substring(0, sealed.length() - 2) + (sealed.endsWith("AA") ? "BB" : "AA");
        check(a.open(broken) == null, "box: a changed value is refused");
        check(new SecretBox(new byte[32]).open(sealed) == null, "box: another key cannot read it");
        check(a.open(null) == null && a.open("") == null && a.open("v1:") == null && a.open("v1:%%%") == null && a.open("plain") == null, "box: junk is refused");
        check(a.fingerprint("ABC").equals(b.fingerprint("ABC")) && !a.fingerprint("ABC").equals(a.fingerprint("ABD")) && a.fingerprint("ABC").length() == 32, "box: fingerprints");
        if (Files.getFileStore(key).supportsFileAttributeView("posix")) {
            check(java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(key)).equals("rw-------"), "box: only the server user can read the key file");
        }
        Files.writeString(dir.resolve("bad.key"), "not a key");
        boolean refused = false;
        try {
            SecretBox.load(dir.resolve("bad.key"));
        } catch (IOException e) {
            refused = true;
        }
        check(refused && Files.readString(dir.resolve("bad.key")).equals("not a key"), "box: a damaged key file is never replaced silently");
    }

    private static void testApp(Path dir) throws Exception {
        Rig r = rig(dir, BASE);
        String home = "203.0.113.10";
        AuthSession s = registered(r, "Appy", home);
        check(!s.secondFactor(), "2fa: off for a new account");
        check(get(r.tf.confirmApp(s, "123456")).key().equals("2fa-setup-first"), "2fa: confirm needs setup first");
        AuthResult setup = get(r.tf.setupApp(s));
        String secret = arg(setup, "raw");
        check(setup.success() && secret.length() == 32 && arg(setup, "secret").replace(" ", "").equals(secret), "2fa: setup shows the key");
        check(arg(setup, "uri").startsWith("otpauth://totp/Minecraft%20Server:Appy?secret=" + secret), "2fa: setup link");
        check(arg(get(r.tf.setupApp(s)), "raw").equals(secret), "2fa: asking again shows the same key");
        check(get(r.tf.confirmApp(s, "000000")).key().equals("2fa-setup-wrong") || now(secret, 0).equals("000000"), "2fa: wrong setup code refused");
        check(!r.tf.on(account(r, "Appy")), "2fa: nothing changes before the code is confirmed");
        AuthResult on = get(r.tf.confirmApp(s, now(secret, -1)));
        String[] codes = arg(on, "codes").trim().split("\\s+");
        check(on.key().equals("2fa-app-on-codes") && codes.length == TwoFactorService.RECOVERY_CODES, "2fa: on, with recovery codes");
        String raw = String.valueOf(account(r, "Appy").extras());
        check(!raw.contains(secret) && !raw.contains(codes[0]) && !raw.contains(codes[0].replace("-", "")), "2fa: key and recovery codes are never stored readable");

        AuthSession trusted = again(r, "Appy", home);
        AuthResult t = get(r.auth.login(trusted, "Sup3rSecret"));
        check(t.action() == AuthResult.Action.AUTHENTICATED, "2fa: the address where it was set up is trusted for a while");

        String away = "198.51.100.20";
        AuthSession a = again(r, "Appy", away);
        AuthResult step = get(r.auth.login(a, "Sup3rSecret"));
        check(step.action() == AuthResult.Action.STEP && a.state() == AuthState.NEED_SECOND_FACTOR && !a.isAuthenticated(), "2fa: right password is not enough from another address");
        check(a.method() == null, "2fa: no login method before the second step");
        check(get(r.auth.login(a, "Sup3rSecret")).key().equals("2fa-needed"), "2fa: cannot start over with the password");
        check(get(r.auth.register(a, "Oth3rSecret", null)).key().equals("2fa-needed"), "2fa: cannot register over it");
        check(get(r.auth.changePassword(a, "Sup3rSecret", "Oth3rSecret")).key().equals("not-logged-in"), "2fa: cannot change the password at the second step");
        check(get(r.tf.disable(a, null, "Sup3rSecret")).key().equals("not-logged-in"), "2fa: cannot be turned off at the second step");
        check(get(r.tf.setupApp(a)).key().equals("not-logged-in"), "2fa: cannot set up a new key at the second step");
        check(get(r.email.reset(a, "123456", "Oth3rSecret", null)).key().equals("not-registered"), "2fa: cannot use the email reset at the second step");
        check(get(r.tf.begin(a)).key().equals("2fa-prompt-app"), "2fa: asks for the app code");
        AuthResult wrong = get(r.tf.verify(a, "000000"));
        check(wrong.key().equals("2fa-wrong-code"), "2fa: wrong code refused");
        String code = now(secret, 0);
        AuthResult good = get(r.tf.verify(a, code));
        check(good.action() == AuthResult.Action.AUTHENTICATED && a.isAuthenticated() && a.method() == LoginMethod.PASSWORD, "2fa: right code logs in");

        String third = "198.51.100.30";
        AuthSession b = again(r, "Appy", third);
        get(r.auth.login(b, "Sup3rSecret"));
        check(get(r.tf.verify(b, code)).key().equals("2fa-wrong-code"), "2fa: the same code cannot be used twice");
        AuthResult rec = get(r.tf.verify(b, codes[0].toLowerCase()));
        check(rec.key().equals("2fa-recovery-used") && arg(rec, "left").equals("7") && b.isAuthenticated(), "2fa: recovery code logs in once");
        AuthSession c = again(r, "Appy", "198.51.100.31");
        get(r.auth.login(c, "Sup3rSecret"));
        check(get(r.tf.verify(c, codes[0])).key().equals("2fa-wrong-code"), "2fa: a used recovery code is refused");
        AuthResult last = null;
        for (int i = 0; i < 4; i++) last = get(r.tf.verify(c, "00000" + i));
        check(last.action() == AuthResult.Action.KICK && last.key().equals("kick-wrong-code"), "2fa: too many wrong codes end the connection");

        AuthSession local = again(r, "Appy", "127.0.0.1");
        get(r.auth.login(local, "Sup3rSecret"));
        get(r.tf.verify(local, codes[1]));
        AuthSession local2 = again(r, "Appy", "127.0.0.1");
        check(get(r.auth.login(local2, "Sup3rSecret")).action() == AuthResult.Action.STEP, "2fa: shared addresses (tunnels, LAN) are never trusted");

        check(get(r.tf.setupApp(b)).key().equals("2fa-app-already"), "2fa: an active key cannot be read or replaced");
        check(get(r.tf.newRecoveryCodes(b, "nope")).key().equals("2fa-wrong-proof-app"), "2fa: new recovery codes need a proof");
        AuthResult fresh = get(r.tf.newRecoveryCodes(b, codes[3]));
        String[] newer = arg(fresh, "codes").trim().split("\\s+");
        check(fresh.key().equals("2fa-new-codes") && !arg(fresh, "codes").contains(codes[2]), "2fa: new recovery codes");
        AuthSession d = again(r, "Appy", "198.51.100.32");
        get(r.auth.login(d, "Sup3rSecret"));
        check(get(r.tf.verify(d, codes[2])).key().equals("2fa-wrong-code"), "2fa: old recovery codes stop working");
        check(get(r.auth.changePassword(b, "Sup3rSecret", "N3wSecret!")).success(), "2fa: password change");
        AuthSession e = again(r, "Appy", third);
        check(get(r.auth.login(e, "N3wSecret!")).action() == AuthResult.Action.STEP, "2fa: a password change ends the trust of every address");
        check(get(r.tf.disable(b, null, "wrong")).key().equals("2fa-wrong-proof-app") && r.tf.on(account(r, "Appy")), "2fa: cannot be turned off without a proof");
        check(get(r.tf.disable(b, null, newer[0])).key().equals("2fa-off") && !r.tf.on(account(r, "Appy")) && account(r, "Appy").extras().isEmpty(), "2fa: turned off, nothing left behind");
        AuthSession f = again(r, "Appy", "198.51.100.33");
        check(get(r.auth.login(f, "N3wSecret!")).action() == AuthResult.Action.AUTHENTICATED, "2fa: normal login afterwards");

        AuthSession staff = again(r, "Appy", "198.51.100.34");
        get(r.auth.login(staff, "N3wSecret!"));
        check(staff.requireSecondFactorSetup() && staff.state() == AuthState.NEED_SECOND_FACTOR_SETUP && !staff.isAuthenticated(), "2fa: staff must set it up first");
        String s2 = arg(get(r.tf.setupApp(staff)), "raw");
        AuthResult forced = get(r.tf.confirmApp(staff, now(s2, 0)));
        check(forced.action() == AuthResult.Action.AUTHENTICATED && staff.isAuthenticated() && staff.method() == LoginMethod.PASSWORD && staff.secondFactor(), "2fa: staff can play after setting it up");
        check(!staff.requireSecondFactorSetup(), "2fa: not asked again when it is on");
        get(r.tf.adminReset(account(r, "Appy")));
        check(!r.tf.on(account(r, "Appy")) && r.tf.describe(account(r, "Appy")).equals("-"), "2fa: an admin can remove it");

        Rig off = rig(dir.resolve("off"), BASE + "two-factor:\n  enabled: false\n");
        check(get(off.tf.setupApp(registered(off, "Nope", home))).key().equals("2fa-disabled"), "2fa: can be disabled in the config");

        Path lost = dir.resolve("lost");
        Rig k = rig(lost, BASE);
        AuthSession ks = registered(k, "Keyy", home);
        String ksec = arg(get(k.tf.setupApp(ks)), "raw");
        get(k.tf.confirmApp(ks, now(ksec, 0)));
        TwoFactorService other = new TwoFactorService(k.auth, k.email, new SecretBox(new byte[32]));
        AuthSession kl = again(k, "Keyy", away);
        check(get(k.auth.login(kl, "Sup3rSecret")).action() == AuthResult.Action.STEP && get(other.verify(kl, now(ksec, 0))).key().equals("2fa-wrong-code"),
                "2fa: a lost key file never opens the account");
    }

    private static void testDiscord(Path dir) throws Exception {
        Rig r = rig(dir, BASE);
        AuthSession s = registered(r, "Disco", "203.0.113.11");
        check(get(r.tf.enableDiscord(s, null)).key().equals("discord-not-linked"), "discord 2fa: needs a linked account");
        String code = arg(get(r.links.createCode(s)), "code");
        get(r.links.redeem(code, "123456789012345678", "ali"));
        AuthResult on = get(r.tf.enableDiscord(s, null));
        String[] codes = arg(on, "codes").trim().split("\\s+");
        check(on.key().equals("2fa-discord-on-codes") && codes.length == 8, "discord 2fa: on");
        check(get(r.links.unlink(s)).key().equals("2fa-turn-off-first"), "discord 2fa: cannot unlink in game while it protects the account");
        check(get(r.links.unlinkDiscord("123456789012345678")).key().equals("discord-reply-guarded"), "discord 2fa: cannot unlink from Discord either");

        AuthSession a = again(r, "Disco", "198.51.100.40");
        get(r.auth.login(a, "Sup3rSecret"));
        check(get(r.tf.begin(a)).key().equals("2fa-prompt-discord") && r.approver.users.get(0).equals("123456789012345678"), "discord 2fa: message sent to the linked user");
        String token = r.approver.last();
        check(token.matches("[0-9a-f]{32}"), "discord 2fa: random token");
        check(get(r.tf.decide(token, "999999999999999999", true)).key().equals("discord-approval-expired") && !a.isAuthenticated(), "discord 2fa: another user cannot approve");
        check(get(r.tf.decide(token, "123456789012345678", true)).key().equals("discord-approval-done") && a.isAuthenticated(), "discord 2fa: approve logs in");
        check(r.finished.size() == 1 && r.finished.get(0).action() == AuthResult.Action.AUTHENTICATED, "discord 2fa: the game is told");
        check(get(r.tf.decide(token, "123456789012345678", true)).key().equals("discord-approval-expired"), "discord 2fa: a button works once");

        Thread.sleep(5100);
        AuthSession b = again(r, "Disco", "198.51.100.41");
        get(r.auth.login(b, "Sup3rSecret"));
        get(r.tf.begin(b));
        check(get(r.tf.decide(r.approver.last(), "123456789012345678", false)).key().equals("discord-approval-denied"), "discord 2fa: refuse");
        AuthResult kicked = r.finished.get(r.finished.size() - 1);
        check(kicked.action() == AuthResult.Action.KICK && kicked.key().equals("kick-2fa-denied") && !b.isAuthenticated(), "discord 2fa: refused login ends");

        r.approver.online = false;
        AuthSession c = again(r, "Disco", "198.51.100.42");
        check(get(r.auth.login(c, "Sup3rSecret")).action() == AuthResult.Action.STEP, "discord 2fa: still needed when the bot is offline");
        check(get(r.tf.begin(c)).key().equals("2fa-discord-failed") && !c.isAuthenticated(), "discord 2fa: a clear message when Discord is not reachable");
        check(get(r.tf.verify(c, codes[0])).success() && c.isAuthenticated(), "discord 2fa: recovery code works meanwhile");
        r.approver.configured = false;
        AuthSession d = again(r, "Disco", "198.51.100.43");
        check(get(r.auth.login(d, "Sup3rSecret")).action() == AuthResult.Action.AUTHENTICATED, "discord 2fa: ignored when an admin switched Discord off");
        r.approver.configured = true;
        check(get(r.tf.disable(d, Method.DISCORD, "Sup3rSecret")).key().equals("2fa-off"), "discord 2fa: turned off");
        check(get(r.links.unlink(d)).key().equals("discord-unlinked"), "discord 2fa: unlink works afterwards");
    }

    private static void testEmail(Path dir) throws Exception {
        Rig r = rig(dir, BASE + "email:\n  blocked-domains: [mailinator.com]\n");
        AuthSession s = registered(r, "Maily", "203.0.113.12");
        check(get(r.email.add(s, "x@Mailinator.com")).key().equals("email-domain"), "email: blocked domain refused");
        check(get(r.tf.enableEmail(s, null)).key().equals("email-none"), "email 2fa: needs a linked address");
        get(r.email.adminSet(account(r, "Maily"), "maily@example.com"));
        check(get(r.tf.enableEmail(s, null)).key().equals("2fa-email-on-codes"), "email 2fa: on");
        check(get(r.email.remove(s, "Sup3rSecret")).key().equals("2fa-turn-off-first"), "email 2fa: the address cannot be removed while it protects the account");
        AuthSession a = again(r, "Maily", "198.51.100.50");
        get(r.auth.login(a, "Sup3rSecret"));
        AuthResult sent = get(r.tf.begin(a));
        check(sent.key().equals("2fa-prompt-email") && r.outbox.size() == 1 && arg(sent, "email").equals("m***y@e***.com"), "email 2fa: code sent, address masked");
        String code = LinkTests.code(r.outbox.get(0));
        AuthSession thief = again(r, "Maily", "198.51.100.51");
        get(r.auth.login(thief, "Sup3rSecret"));
        check(get(r.tf.verify(thief, code)).key().equals("2fa-wrong-code"), "email 2fa: a code only works from the address that asked for it");
        AuthSession a2 = again(r, "Maily", "198.51.100.50");
        get(r.auth.login(a2, "Sup3rSecret"));
        check(get(r.tf.verify(a2, code)).success(), "email 2fa: right code logs in");

        AuthSession f = again(r, "Maily", "198.51.100.52");
        get(r.email.recover(f));
        String reset = LinkTests.code(r.outbox.get(r.outbox.size() - 1));
        AuthResult done = get(r.email.reset(f, reset, "N3wSecret!", null));
        check(done.action() == AuthResult.Action.AUTHENTICATED, "email 2fa: the reset code by email already proves the email");

        Rig q = rig(dir.resolve("both"), BASE);
        AuthSession qs = registered(q, "Botho", "203.0.113.13");
        get(q.email.adminSet(account(q, "Botho"), "botho@example.com"));
        String secret = arg(get(q.tf.setupApp(qs)), "raw");
        get(q.tf.confirmApp(qs, now(secret, -1)));
        AuthSession qf = again(q, "Botho", "198.51.100.53");
        get(q.email.recover(qf));
        AuthResult viaMail = get(q.email.reset(qf, LinkTests.code(q.outbox.get(0)), "N3wSecret!", null));
        check(viaMail.action() == AuthResult.Action.STEP && !qf.isAuthenticated(), "email reset does not skip the authenticator app");
        check(get(q.tf.verify(qf, now(secret, 0))).success(), "and the app code finishes it");
    }

    private static void testPremium(Path dir) throws Exception {
        Rig r = rig(dir, BASE);
        UUID mojang = UUID.randomUUID();
        CoreTests.premium("Premy", mojang);
        InetAddress home = ip("203.0.113.14");
        AuthSession s = r.auth.openSession(get(r.auth.resolvePremium(null, mojang, "Premy", home)), home);
        check(s.isAuthenticated() && s.method() == LoginMethod.PREMIUM_AUTO, "premium: logs in alone");
        String secret = arg(get(r.tf.setupApp(s)), "raw");
        check(get(r.tf.confirmApp(s, now(secret, -1))).success(), "premium 2fa: can be turned on");
        InetAddress away = ip("198.51.100.60");
        AuthSession a = r.auth.openSession(get(r.auth.resolvePremium(null, mojang, "Premy", away)), away);
        check(a.state() == AuthState.NEED_SECOND_FACTOR && a.method() == null, "premium 2fa: asked from a new address (stolen Microsoft account)");
        check(get(r.tf.verify(a, now(secret, 0))).success() && a.method() == LoginMethod.PREMIUM_AUTO, "premium 2fa: keeps its login method");
        check(get(r.tf.disable(a, null, "whatever")).key().equals("2fa-wrong-proof-app"), "premium 2fa: no password, so a code is needed to turn it off");
        Rig off = rig(dir.resolve("no"), BASE + "two-factor:\n  ask-premium-and-bedrock: false\n");
        AuthSession o = off.auth.openSession(get(off.auth.resolvePremium(null, mojang, "Premy", home)), home);
        String os = arg(get(off.tf.setupApp(o)), "raw");
        get(off.tf.confirmApp(o, now(os, 0)));
        check(get(off.auth.resolvePremium(null, mojang, "Premy", away)).state() == AuthState.AUTHENTICATED, "premium 2fa: can be limited to password accounts");
    }

    private static PreLoginDecision decide(Rig r, String name, UUID hint, String ip, AuthService.OnlineState online, String host) throws Exception {
        return get(r.auth.decide(name, hint, ip(ip), online, host));
    }

    private static void testJoinRules(Path dir) throws Exception {
        String prefix = BASE + "names:\n  offline-prefix:\n    enabled: true\npremium:\n  premium-only-domains: [vip.example.com]\n  offline-domains: [play.example.com]\n";
        Rig r = rig(dir, prefix);
        UUID mojang = UUID.randomUUID();
        CoreTests.premium("RealAli", mojang);
        var none = AuthService.OnlineState.NONE;
        var on = PreLoginDecision.Action.FORCE_ONLINE;
        var off = PreLoginDecision.Action.FORCE_OFFLINE;
        var deny = PreLoginDecision.Action.DENY;
        check(decide(r, "RealAli", mojang, "203.0.113.20", none, null).action() == on, "join: premium client goes to Mojang");
        check(decide(r, "RealAli", UUID.randomUUID(), "203.0.113.21", none, null).action() == off, "join: offline client with a premium name stays offline");
        check(decide(r, "RealAli", ZERO, "203.0.113.22", none, null).action() == on, "join: clients before 1.19.1 behind ViaVersion (zero UUID) are asked at Mojang");
        check(decide(r, "RealAli", null, "203.0.113.23", none, null).action() == on, "join: no UUID at all is asked at Mojang");
        check(decide(r, "RealAli", mojang, "203.0.113.24", none, "Play.Example.com.").action() == off, "join: offline domain");
        check(decide(r, "RealAli", null, "203.0.113.25", none, "vip.example.com\0FML3\0").action() == on, "join: premium domain (Forge marker ignored)");
        check(decide(r, "RealAli", UUID.randomUUID(), "203.0.113.26", none, "vip.example.com").action() == on, "join: premium domain ignores the client's claim");
        PreLoginDecision no = decide(r, "Nobody123", null, "203.0.113.27", none, "vip.example.com///1.2.3.4///x");
        check(no.action() == deny && no.messageKey().equals("kick-premium-host"), "join: premium domain refuses other names");
        CoreTests.mojangDown = true;
        CoreTests.premium("DownTest", UUID.randomUUID());
        check(decide(r, "DownTest", null, "203.0.113.28", none, "vip.example.com").messageKey().equals("kick-api-down"), "join: premium domain never lets anyone in unverified");
        CoreTests.mojangDown = false;

        InetAddress home = ip("203.0.113.29");
        get(r.auth.resolvePremium(null, mojang, "RealAli", home));
        check(decide(r, "RealAli", mojang, "203.0.113.30", AuthService.OnlineState.AUTHENTICATED, null).action() == on, "reconnect: the premium owner can come back after a crash (Mojang decides)");
        check(decide(r, "RealAli", UUID.randomUUID(), "203.0.113.31", AuthService.OnlineState.AUTHENTICATED, null).action() == off, "reconnect: others get their own offline name");
        check(decide(r, "RealAli", ZERO, "203.0.113.32", none, null).action() == on && decide(r, "RealAli", ZERO, "203.0.113.32", none, null).action() == off,
                "join: an old offline client can use its own name on the second try");
        Rig strict = rig(dir.resolve("strict"), BASE + "names:\n  offline-prefix:\n    enabled: true\npremium:\n  allow-reconnect: false\n");
        get(strict.auth.resolvePremium(null, mojang, "RealAli", home));
        check(decide(strict, "RealAli", mojang, "203.0.113.33", AuthService.OnlineState.AUTHENTICATED, null).messageKey().equals("kick-already-online"), "reconnect: can be turned off");

        Rig plain = rig(dir.resolve("plain"), BASE + "premium:\n  offline-domains: [play.example.com]\n  premium-only-domains: [vip.example.com]\n");
        get(plain.auth.resolvePremium(null, mojang, "RealAli", home));
        check(decide(plain, "RealAli", null, "203.0.113.34", none, "play.example.com").action() == on, "without prefix: a premium account is protected on the offline domain too");
        check(decide(plain, "RealAli", mojang, "203.0.113.35", AuthService.OnlineState.AUTHENTICATED, null).action() == on, "without prefix: reconnect");
        registered(plain, "Crackee", "203.0.113.36");
        check(decide(plain, "Crackee", null, "203.0.113.36", AuthService.OnlineState.AUTHENTICATED, null).messageKey().equals("kick-already-online"), "without prefix: offline players are not replaced");
        check(decide(plain, "Crackee", null, "203.0.113.37", none, "vip.example.com").messageKey().equals("kick-premium-host"), "without prefix: premium domain refuses password accounts");
        check(AuthService.cleanHost("A.b.C.\0FML").equals("a.b.c") && AuthService.cleanHost(null).isEmpty(), "host names are cleaned");
    }

    private static void testLockout(Path dir) throws Exception {
        Rig r = rig(dir, BASE + "login:\n  max-attempts: 2\n  lockout-after-kicks: 2\n");
        String owner = "203.0.113.40";
        registered(r, "Victim", owner);
        for (int i = 0; i < 2; i++) {
            AuthSession bad = again(r, "Victim", "198.51.100.7" + i);
            get(r.auth.login(bad, "wrong-one"));
            get(r.auth.login(bad, "wrong-two"));
        }
        check(get(r.auth.resolveCracked(null, "Victim", ip("198.51.100.80"))).denied(), "lockout: strangers are locked out");
        AuthSession own = again(r, "Victim", owner);
        check(own != null && get(r.auth.login(own, "Sup3rSecret")).success(), "lockout: the owner can still log in from the usual address");
        Rig q = rig(dir.resolve("own"), BASE + "login:\n  max-attempts: 2\n  lockout-after-kicks: 1\n");
        registered(q, "Victim", owner);
        AuthSession bad = again(q, "Victim", owner);
        get(q.auth.login(bad, "wrong-one"));
        get(q.auth.login(bad, "wrong-two"));
        check(get(q.auth.resolveCracked(null, "Victim", ip(owner))).denied(), "lockout: wrong passwords from the usual address lock it as well");
        q.auth.adminUnlock(account(q, "Victim"));
        check(!get(q.auth.resolveCracked(null, "Victim", ip(owner))).denied(), "lockout: admin unlock");
    }

    private static void testPasswords(Path dir) throws Exception {
        Rig r = rig(dir, BASE.replace("register:\n", "register:\n  require-letter: true\n  require-digit: true\n  require-uppercase: true\n  require-symbol: true\n  check-leaked-passwords: true\n"));
        check("password-needs-letter".equals(r.auth.checkPassword("1234567!", "X")), "password rules: letter");
        check("password-needs-digit".equals(r.auth.checkPassword("Abcdefg!", "X")), "password rules: digit");
        check("password-needs-uppercase".equals(r.auth.checkPassword("abcdefg1!", "X")), "password rules: capital letter");
        check("password-needs-symbol".equals(r.auth.checkPassword("Abcdefg1", "X")), "password rules: symbol");
        check(r.auth.checkPassword("Abcdefg1!", "X") == null, "password rules: a good one passes");
        List<String> asked = new ArrayList<>();
        r.auth.leakCheck(p -> {
            asked.add(p);
            return p.startsWith("Boom") ? CompletableFuture.failedFuture(new IOException("down")) : CompletableFuture.completedFuture(p.startsWith("Leak"));
        });
        AuthSession s = join(r, "Leaky", "203.0.113.50");
        check(get(r.auth.register(s, "Leaked1!", null)).key().equals("password-leaked") && !s.isAuthenticated(), "leaked password refused");
        check(get(r.auth.register(s, "Boom123!", null)).success(), "leak service down: registration still works");
        check(get(r.auth.changePassword(s, "Boom123!", "Leaked2!")).key().equals("password-leaked"), "leaked password refused on change");
        Rig n = rig(dir.resolve("names"), BASE + "names:\n  offline-prefix:\n    enabled: true\n");
        check("password-is-name".equals(n.auth.checkPassword("SteveName", "+SteveName")), "password rules: the name without its prefix is refused");
        Rig off = rig(dir.resolve("off"), BASE);
        off.auth.leakCheck(p -> {
            throw new IllegalStateException("must not be asked");
        });
        check(get(off.auth.register(join(off, "Leaky", "203.0.113.51"), "Leaked1!", null)).success(), "leak check is off by default");
    }

    private static void testAlts(Path dir) throws Exception {
        Rig r = rig(dir, BASE);
        registered(r, "First", "203.0.113.60");
        registered(r, "Second", "203.0.113.60");
        registered(r, "Other", "203.0.113.61");
        check(get(r.auth.alts("First")).size() == 2, "alts by name");
        check(get(r.auth.alts("203.0.113.61")).size() == 1, "alts by address");
        check(get(r.auth.alts("203.0.113.99")).isEmpty() && get(r.auth.alts("Unknownn")) == null, "alts: nothing found");
        AuthSession back = again(r, "First", "203.0.113.62");
        get(r.auth.login(back, "Sup3rSecret"));
        check(back.previousLoginAt() > 0 && "203.0.113.60".equals(back.previousIp()), "previous login is known for the notice");
    }

    private static void testNbt() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", "Gr\u00fc\u00dfe \u2714 \u0633\u0644\u0627\u0645");
        m.put("flag", true);
        m.put("n", 7);
        m.put("list", List.of(Map.of("a", "b"), Map.of("c", 1L)));
        m.put("empty", List.of());
        m.put("f", 1.5f);
        byte[] b = Nbt.write(m);
        Map<String, Object> back = Nbt.read(new DataInputStream(new ByteArrayInputStream(b)));
        check(back.get("text").equals("Gr\u00fc\u00dfe \u2714 \u0633\u0644\u0627\u0645") && back.get("flag").equals((byte) 1) && back.get("n").equals(7) && back.get("f").equals(1.5f), "tags: values survive");
        check(((List<?>) back.get("list")).size() == 2 && ((List<?>) back.get("empty")).isEmpty(), "tags: lists survive");
        check(Nbt.read(new DataInputStream(new ByteArrayInputStream(new byte[]{0}))).isEmpty(), "tags: empty value");
        int refused = 0;
        byte[][] bad = {{8, 0, 1, 65}, {10, 9, 0, 1, 97, 10, 127, 127, 127, 127}, {10, 8, 0, 1, 97, 0, 9, 65}, {10, 11, 0, 1, 97, 127, 0, 0, 0}, {10, 99, 0, 0}, {10}};
        for (byte[] x : bad) {
            try {
                Nbt.read(new DataInputStream(new ByteArrayInputStream(x)));
            } catch (IOException e) {
                refused++;
            }
        }
        check(refused == bad.length, "tags: broken data is refused (" + refused + "/" + bad.length + ")");
        byte[] deep = new byte[1 + 3 * 200];
        deep[0] = 10;
        for (int i = 0; i < 200; i++) deep[1 + i * 3] = 10;
        boolean stopped = false;
        try {
            Nbt.read(new DataInputStream(new ByteArrayInputStream(deep)));
        } catch (IOException e) {
            stopped = true;
        }
        check(stopped, "tags: endless nesting is refused");
    }

    private static void testNLogin(Path dir, Path sqliteJar) throws Exception {
        Files.createDirectories(dir.resolve("libs"));
        Files.copy(sqliteJar, dir.resolve("libs").resolve("sqlite-jdbc-3.50.3.0.jar"));
        Driver d = JdbcDriverLoader.load(JdbcDriverLoader.SQLITE, dir.resolve("libs"), false, ClassLoader.getPlatformClassLoader(), CoreTests.LOG);
        Path db = dir.resolve("nlogin.db");
        UUID own = UUID.randomUUID(), mojang = UUID.randomUUID();
        try (Connection c = d.connect("jdbc:sqlite:" + db.toAbsolutePath(), new Properties()); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE nlogin (ai INTEGER PRIMARY KEY, last_name TEXT, unique_id TEXT, mojang_id TEXT, bedrock_id TEXT, password TEXT, premium INTEGER,"
                    + " last_ip TEXT, last_seen TEXT, creation_date TEXT, email TEXT, discord TEXT, settings TEXT)");
            String hash = new com.unknownofc.veylock.core.crypto.PasswordHasher(8).hash("OldPassw0rd");
            st.executeUpdate("INSERT INTO nlogin VALUES (1,'OldOff','" + own.toString().replace("-", "") + "',NULL,NULL,'" + hash + "',0,'203.0.113.70','1766000000000','1765000000','old@example.com','123456789012345678',NULL)");
            st.executeUpdate("INSERT INTO nlogin VALUES (2,'OldPrem','" + UUID.randomUUID() + "','" + mojang + "',NULL,NULL,1,'203.0.113.71','2025-12-01 10:00:00','2025-01-01 10:00:00',NULL,'',NULL)");
            st.executeUpdate("INSERT INTO nlogin VALUES (3,'.BedPlayer',NULL,NULL,'12345',NULL,0,NULL,NULL,NULL,NULL,NULL,NULL)");
            st.executeUpdate("INSERT INTO nlogin VALUES (4,'bad name!',NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL)");
        }
        Rig r = rig(dir.resolve("server"), BASE + "names:\n  offline-prefix:\n    enabled: true\n");
        Settings s = r.auth.settings();
        Importer.Source src = new Importer.Source(true, db, null, 0, null, null, null, null);
        Importer.Report rep = Importer.importNLogin(r.auth, s, dir, src, ClassLoader.getPlatformClassLoader(), CoreTests.LOG).get(20, java.util.concurrent.TimeUnit.SECONDS);
        check(rep.imported() == 2 && rep.invalid() == 1, "nLogin: " + rep.summary());
        Account off = account(r, "+OldOff");
        check(off != null && off.type == AccountType.CRACKED && off.serverUuid.equals(own) && "old@example.com".equals(off.email) && "123456789012345678".equals(off.discordId)
                && off.lastLoginAt == 1766000000000L && off.registeredAt == 1765000000000L, "nLogin: offline account with its UUID, email, Discord and dates");
        Account prem = account(r, "OldPrem");
        check(prem != null && prem.type == AccountType.PREMIUM && mojang.equals(prem.premiumUuid), "nLogin: premium account");
        AuthSession in = join(r, "OldOff", "198.51.100.70");
        check(in.uuid.equals(own) && get(r.auth.login(in, "OldPassw0rd")).success(), "nLogin: the old password works and items stay (same UUID)");
        Importer.Report twice = Importer.importNLogin(r.auth, s, dir, src, ClassLoader.getPlatformClassLoader(), CoreTests.LOG).get(20, java.util.concurrent.TimeUnit.SECONDS);
        check(twice.imported() == 0 && twice.skippedExisting() == 2, "nLogin: running it twice changes nothing");
    }

}
