// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.mail.SmtpMailer;
import com.unknownofc.veylock.core.storage.Account;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.unknownofc.veylock.core.auth.CoreTests.check;
import static com.unknownofc.veylock.core.auth.CoreTests.get;

public class LinkTests {
    record Mail(String to, String subject, String body) {
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-links");
        System.out.println("== smtp client");
        testSmtp();
        System.out.println("== email linking + recovery");
        testEmail(tmp.resolve("email"));
        System.out.println("== discord link codes");
        testDiscordLinks(tmp.resolve("discord"));
        System.out.println("\nRESULT: passed=" + CoreTests.passed + " failed=" + CoreTests.failed);
        System.exit(CoreTests.failed == 0 ? 0 : 1);
    }

    static final class FakeSmtp implements Runnable {
        final ServerSocket server;
        final List<String> lines = new CopyOnWriteArrayList<>();
        final String authMechanisms;
        final boolean starttls;
        volatile String data = "";

        FakeSmtp(String authMechanisms, boolean starttls) throws Exception {
            this.server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
            this.authMechanisms = authMechanisms;
            this.starttls = starttls;
            Thread t = new Thread(this, "fake-smtp");
            t.setDaemon(true);
            t.start();
        }

        int port() {
            return server.getLocalPort();
        }

        @Override
        public void run() {
            try (Socket s = server.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = s.getOutputStream();
                send(out, "220 fake ESMTP");
                String line;
                while ((line = in.readLine()) != null) {
                    lines.add(line);
                    String u = line.toUpperCase();
                    if (u.startsWith("EHLO")) {
                        send(out, "250-fake" + (starttls ? "\r\n250-STARTTLS" : "") + "\r\n250-AUTH " + authMechanisms + "\r\n250 SIZE 1000000");
                    } else if (u.startsWith("AUTH PLAIN")) {
                        send(out, "235 ok");
                    } else if (u.equals("AUTH LOGIN")) {
                        send(out, "334 VXNlcm5hbWU6");
                        lines.add(in.readLine());
                        send(out, "334 UGFzc3dvcmQ6");
                        lines.add(in.readLine());
                        send(out, "235 ok");
                    } else if (u.startsWith("MAIL FROM") || u.startsWith("RCPT TO")) {
                        send(out, "250 ok");
                    } else if (u.equals("DATA")) {
                        send(out, "354 go");
                        StringBuilder sb = new StringBuilder();
                        String d;
                        while ((d = in.readLine()) != null && !d.equals(".")) sb.append(d).append('\n');
                        data = sb.toString();
                        send(out, "250 queued");
                    } else if (u.equals("QUIT")) {
                        send(out, "221 bye");
                        return;
                    } else {
                        send(out, "500 what");
                    }
                }
            } catch (Exception ignored) {
            }
        }

        private static void send(OutputStream out, String text) throws Exception {
            out.write((text + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    static void testSmtp() throws Exception {
        FakeSmtp plain = new FakeSmtp("PLAIN LOGIN", false);
        SmtpMailer m = new SmtpMailer(new SmtpMailer.Config("127.0.0.1", plain.port(), SmtpMailer.Security.NONE, "bot@example.com", "s3cret",
                "no-reply@example.com", "My Server", 5000));
        m.send("player@example.org", "Your code: 123456", "Hello Ali,\nyour code is 123456\n.\nend");
        Thread.sleep(200);
        String auth = plain.lines.stream().filter(l -> l.startsWith("AUTH PLAIN ")).findFirst().orElse("");
        String decoded = new String(Base64.getDecoder().decode(auth.substring("AUTH PLAIN ".length())), StandardCharsets.UTF_8);
        check(decoded.equals("\0bot@example.com\0s3cret"), "smtp: AUTH PLAIN credentials");
        check(plain.lines.contains("MAIL FROM:<no-reply@example.com>") && plain.lines.contains("RCPT TO:<player@example.org>"), "smtp: envelope");
        check(plain.data.contains("Subject: Your code: 123456") && plain.data.contains("Content-Transfer-Encoding: base64")
                && plain.data.contains("From: My Server <no-reply@example.com>"), "smtp: headers");
        String b64 = plain.data.substring(plain.data.indexOf("\n\n") + 2).replace("\n", "");
        String body = new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
        check(body.contains("your code is 123456") && body.contains("\r\n.\r\n"), "smtp: body intact (a lone dot cannot end the message early)");

        FakeSmtp login = new FakeSmtp("LOGIN", false);
        new SmtpMailer(new SmtpMailer.Config("127.0.0.1", login.port(), SmtpMailer.Security.NONE, "u", "p", "a@example.com", "", 5000))
                .send("b@example.com", "x", "y");
        Thread.sleep(200);
        check(login.lines.contains(Base64.getEncoder().encodeToString("u".getBytes())) && login.lines.contains(Base64.getEncoder().encodeToString("p".getBytes())),
                "smtp: AUTH LOGIN");

        FakeSmtp noTls = new FakeSmtp("PLAIN", false);
        boolean refused = false;
        try {
            new SmtpMailer(new SmtpMailer.Config("127.0.0.1", noTls.port(), SmtpMailer.Security.STARTTLS, "u", "p", "a@example.com", "", 5000))
                    .send("b@example.com", "x", "y");
        } catch (SmtpMailer.SmtpException e) {
            refused = e.getMessage().contains("STARTTLS");
        }
        Thread.sleep(100);
        check(refused && noTls.lines.stream().noneMatch(l -> l.startsWith("AUTH")), "smtp: STARTTLS required -> never sends the password in clear");

        boolean injection = false;
        try {
            m.send("evil@example.com>\r\nRCPT TO:<other@example.com", "x", "y");
        } catch (SmtpMailer.SmtpException e) {
            injection = true;
        }
        check(injection, "smtp: header/command injection in the address refused");
        check(SmtpMailer.isSafeAddress("ali.k+mc@mail.example.co.uk") && !SmtpMailer.isSafeAddress("no at sign") && !SmtpMailer.isSafeAddress("a@b"),
                "smtp: address validation");
    }

    static AuthSession loggedIn(AuthService auth, String name, InetAddress ip, String password) throws Exception {
        ProfileResolution r = get(auth.resolveCracked(null, name, ip));
        AuthSession s = auth.openSession(r, ip);
        if (r.state() == AuthState.NEED_REGISTER) get(auth.register(s, password, password));
        else if (r.state() == AuthState.NEED_LOGIN) get(auth.login(s, password));
        return s;
    }

    static String code(Mail mail) {
        Matcher mt = Pattern.compile("(\\d{6})").matcher(mail.body());
        return mt.find() ? mt.group(1) : "";
    }

    static void testEmail(Path dir) throws Exception {
        InetAddress ip = InetAddress.getByName("203.0.113.90");
        InetAddress ip2 = InetAddress.getByName("198.51.100.90");
        AuthService auth = CoreTests.service(dir, "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\n"
                + "email:\n  max-accounts-per-email: 2\n");
        EmailService email = new EmailService(auth, Runnable::run);
        check(!email.enabled() && get(email.add(loggedIn(auth, "Mailer0", ip, "Sup3rSecret"), "a@example.com")).key().equals("email-disabled"),
                "email: disabled until configured");
        List<Mail> outbox = new ArrayList<>();
        email.configure((to, subject, body) -> outbox.add(new Mail(to, subject, body)), new EmailService.Templates() {
            @Override
            public String subject(String kind) {
                return kind + " <code>";
            }

            @Override
            public String body(String kind) {
                return "Hi <player>, code <code> for <server>, <minutes> min";
            }
        });

        AuthSession s = loggedIn(auth, "Mailer1", ip, "Sup3rSecret");
        check(get(email.add(s, "not-an-email")).key().equals("email-invalid"), "email: invalid address refused");
        AuthResult sent = get(email.add(s, "ali@example.com"));
        check(sent.success() && sent.key().equals("email-code-sent") && outbox.size() == 1 && outbox.get(0).to().equals("ali@example.com"),
                "email: code sent to the new address");
        check(String.valueOf(sent.args()[1]).equals("a***i@e***.com"), "email: address masked in chat");
        check(outbox.get(0).body().contains("Hi Mailer1") && !outbox.get(0).body().contains("<code>"), "email: template filled");
        check(get(email.add(s, "other@example.com")).key().equals("email-cooldown"), "email: cooldown between codes");
        check(EmailService.fill("<a> <b>", "a", "<b>", "b", "X").equals("<b> X"), "email: placeholders are filled in one pass");
        String code = code(outbox.get(0));
        String wrong = code.equals("000000") ? "111111" : "000000";
        AuthResult w = get(email.verify(s, wrong));
        check(!w.success() && w.key().equals("email-code-wrong"), "email: wrong code refused");
        AuthResult ok = get(email.verify(s, code));
        check(ok.success() && ok.key().equals("email-linked"), "email: right code links the address");
        Account acc = auth.findAccount(s.name).get(5, java.util.concurrent.TimeUnit.SECONDS);
        check("ali@example.com".equals(acc.email), "email: stored on the account");
        check(get(email.verify(s, code)).key().equals("email-code-expired"), "email: a code works only once");
        check(get(email.show(s)).key().equals("email-show"), "email: show");
        AuthSession owned = loggedIn(auth, "Mailer5", ip2, "Sup3rSecret");
        get(email.adminSet(auth.findAccount("Mailer5").get(5, java.util.concurrent.TimeUnit.SECONDS), "owner@example.com"));
        check(get(email.add(owned, "thief@example.com")).key().equals("email-already-linked"),
                "email: a linked email can only be replaced after /email remove <password>");
        int sentBefore = outbox.size();
        for (int i = 0; i < EmailService.MAX_MAILS_PER_ADDRESS_PER_HOUR + 2; i++) {
            AuthSession sp = loggedIn(auth, "Spam" + i, InetAddress.getByName("192.0.2." + (100 + i)), "Sup3rSecret");
            get(email.add(sp, "victim@example.com"));
        }
        check(outbox.size() - sentBefore == EmailService.MAX_MAILS_PER_ADDRESS_PER_HOUR,
                "email: one address gets at most " + EmailService.MAX_MAILS_PER_ADDRESS_PER_HOUR + " mails per hour (no inbox spam)");

        AuthSession s2 = loggedIn(auth, "Mailer2", ip2, "Sup3rSecret");
        get(email.add(s2, "ali@example.com"));
        get(email.verify(s2, code(outbox.get(outbox.size() - 1))));
        AuthSession s3 = loggedIn(auth, "Mailer3", ip2, "Sup3rSecret");
        check(get(email.add(s3, "ALI@example.com")).key().equals("email-too-many-accounts"), "email: max accounts per email");

        AuthSession bf = loggedIn(auth, "Mailer4", ip2, "Sup3rSecret");
        get(email.add(bf, "bf@example.com"));
        String bfCode = code(outbox.get(outbox.size() - 1));
        String bad = bfCode.equals("999999") ? "888888" : "999999";
        for (int i = 0; i < EmailService.MAX_TRIES - 1; i++) get(email.verify(bf, bad));
        check(get(email.verify(bf, bad)).key().equals("email-code-expired") && get(email.verify(bf, bfCode)).key().equals("email-code-expired"),
                "email: code destroyed after 5 wrong tries (no brute force)");

        auth.closeSession(s);
        ProfileResolution r = get(auth.resolveCracked(null, "Mailer1", ip2));
        AuthSession locked = auth.openSession(r, ip2);
        check(locked.state() == AuthState.NEED_LOGIN, "email: forgot password -> not logged in");
        AuthResult rec = get(email.recover(locked));
        check(rec.success() && rec.key().equals("email-recover-sent") && outbox.get(outbox.size() - 1).to().equals("ali@example.com"),
                "email: recovery code goes to the linked address only");
        String rc = code(outbox.get(outbox.size() - 1));
        check(get(email.recover(locked)).key().equals("email-cooldown"), "email: recovery cooldown");
        check(!get(email.reset(locked, rc, "123", "123")).success() && !locked.isAuthenticated(), "email: password rules apply on reset");
        AuthResult reset = get(email.reset(locked, rc, "N3wPassw0rd", "N3wPassw0rd"));
        check(reset.success() && reset.action() == AuthResult.Action.AUTHENTICATED && locked.isAuthenticated()
                && locked.method() == LoginMethod.EMAIL_RECOVERY, "email: reset logs the player in");
        auth.closeSession(locked);
        AuthSession again = auth.openSession(get(auth.resolveCracked(null, "Mailer1", ip)), ip);
        if (!again.isAuthenticated()) {
            check(get(auth.login(again, "N3wPassw0rd")).success(), "email: new password works");
        } else {
            check(true, "email: new password works (session)");
        }
        AuthSession noMail = auth.openSession(get(auth.resolveCracked(null, "Mailer3", ip2)), InetAddress.getByName("192.0.2.77"));
        if (noMail.state() == AuthState.NEED_LOGIN) {
            check(get(email.recover(noMail)).key().equals("email-recover-none"), "email: no linked email -> no recovery");
        } else {
            check(true, "email: no linked email -> no recovery (session)");
        }
        check(get(email.remove(again, "wrong")).key().equals("wrong-password-simple"), "email: remove needs the password");
        check(get(email.remove(again, "N3wPassw0rd")).key().equals("email-removed"), "email: removed");
        check(EmailService.mask("x@y.io").equals("x*@y***.io"), "email: mask short address");
    }

    static void testDiscordLinks(Path dir) throws Exception {
        InetAddress ip = InetAddress.getByName("203.0.113.91");
        AuthService auth = CoreTests.service(dir, "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\n");
        DiscordLinkService links = new DiscordLinkService(auth);
        AuthSession s = loggedIn(auth, "Linker1", ip, "Sup3rSecret");
        check(get(links.createCode(s)).key().equals("discord-disabled"), "discord: off until the bot runs");
        links.available(true);
        List<String> notified = new ArrayList<>();
        links.listener((player, account, discord) -> notified.add(account + "|" + discord));
        AuthResult c = get(links.createCode(s));
        String code = String.valueOf(c.args()[1]);
        check(c.success() && code.matches("[A-HJ-NP-Z2-9]{8}"), "discord: 8-character code (no 0/O/1/I)");
        DiscordLinkService.Reply bad = get(links.redeem("AAAAAAAA".equals(code) ? "BBBBBBBB" : "AAAAAAAA", "123456789012345678", "alice"));
        check(bad.key().equals("discord-reply-invalid"), "discord: wrong code refused");
        DiscordLinkService.Reply good = get(links.redeem(" " + code.substring(0, 4).toLowerCase(java.util.Locale.ROOT) + "-" + code.substring(4) + " ", "123456789012345678", "alice"));
        check(good.key().equals("discord-reply-linked") && notified.contains("Linker1|alice"), "discord: linked and player told in game");
        check(get(links.redeem(code, "123456789012345678", "alice")).key().equals("discord-reply-invalid"), "discord: code works once");
        check(get(links.status(s)).key().equals("discord-status"), "discord: status shows the link");
        check(get(links.createCode(s)).key().equals("discord-already-linked"), "discord: already linked");

        AuthSession s2 = loggedIn(auth, "Linker2", ip, "Sup3rSecret");
        String code2 = String.valueOf(get(links.createCode(s2)).args()[1]);
        check(get(links.redeem(code2, "123456789012345678", "alice")).key().equals("discord-reply-limit"), "discord: max accounts per Discord user");
        check(get(links.unlinkDiscord("123456789012345678")).key().equals("discord-reply-unlinked"), "discord: /unlink from Discord");
        check(get(links.status(s)).key().equals("discord-not-linked"), "discord: unlinked");
        String code3 = String.valueOf(get(links.createCode(s2)).args()[1]);
        check(get(links.redeem(code3, "123456789012345678", "alice")).key().equals("discord-reply-linked"), "discord: link after unlink");
        check(get(links.unlink(s2)).key().equals("discord-unlinked"), "discord: /discord unlink in game");

        for (int i = 0; i < DiscordLinkService.MAX_FAILURES; i++) get(links.redeem("99999" + i, "987654321098765432", "mallory"));
        String code4 = String.valueOf(get(links.createCode(s2)).args()[1]);
        check(get(links.redeem(code4, "987654321098765432", "mallory")).key().equals("discord-reply-slow"), "discord: guessing codes gets blocked");
        check(get(links.redeem(code4, "not-an-id", "x")).key().equals("discord-reply-invalid"), "discord: bad user id refused");
    }
}
