// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.auth.FeatureTests.Rig;
import com.unknownofc.veylock.core.auth.TwoFactorService.Method;
import com.unknownofc.veylock.core.storage.Account;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.unknownofc.veylock.core.auth.CoreTests.check;
import static com.unknownofc.veylock.core.auth.CoreTests.get;
import static com.unknownofc.veylock.core.auth.FeatureTests.again;
import static com.unknownofc.veylock.core.auth.FeatureTests.arg;
import static com.unknownofc.veylock.core.auth.FeatureTests.ip;
import static com.unknownofc.veylock.core.auth.FeatureTests.join;
import static com.unknownofc.veylock.core.auth.FeatureTests.now;
import static com.unknownofc.veylock.core.auth.FeatureTests.registered;
import static com.unknownofc.veylock.core.auth.FeatureTests.rig;

public class SecurityTests {
    private static final String FAST = "security:\n  bcrypt-cost: 4\n";
    private static final String OPEN = "  max-joins-per-ip-per-minute: 0\nregister:\n  confirm-password: false\n  max-accounts-per-ip: 0\n";
    private static final String SESSION = "cracked:\n  session-minutes: 30\n";

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-security");
        System.out.println("== guessing passwords");
        testGuessing(tmp.resolve("guess"));
        System.out.println("== limits per address");
        testLimits(tmp.resolve("limits"));
        System.out.println("== IPv6");
        testIpv6(tmp.resolve("v6"));
        System.out.println("== automatic logins");
        testAutomatic(tmp.resolve("auto"));
        System.out.println("== a stolen password is not enough to change two-factor login");
        testTwoFactorChanges(tmp.resolve("tf"));
        System.out.println("== old clients that do not send their UUID");
        testOldClients(tmp.resolve("old"));
        System.out.println("== two answers at the same time");
        testRace(tmp.resolve("race"));
        System.out.println("\nRESULT: passed=" + CoreTests.passed + " failed=" + CoreTests.failed);
        System.exit(CoreTests.failed == 0 ? 0 : 1);
    }

    private static boolean online(Rig r, String name, String address) throws Exception {
        return get(r.auth().decide(name, null, ip(address), AuthService.OnlineState.NONE)).action() == PreLoginDecision.Action.FORCE_ONLINE;
    }

    private static AuthSession offline(Rig r, String name, String address) throws Exception {
        PreLoginDecision d = get(r.auth().decide(name, null, ip(address), AuthService.OnlineState.NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, name + " from " + address + " is an offline player at once");
        return r.auth().openSession(get(r.auth().resolveCracked(d.context(), name, ip(address))), ip(address));
    }

    private static void testOldClients(Path dir) throws Exception {
        Rig r = rig(dir, FAST + OPEN + "names:\n  offline-prefix:\n    enabled: true\n    prefix: \"+\"\n");
        UUID real = UUID.fromString("11111111-2222-4333-8444-555555555555");
        TestSupport.premium("Alina", real);
        String home = "203.0.113.90";
        String owner = "203.0.113.91";
        PreLoginDecision first = get(r.auth().decide("Alina", null, ip(home), AuthService.OnlineState.NONE));
        check(first.action() == PreLoginDecision.Action.FORCE_ONLINE && first.context().canRejoinOffline(), "a premium name is checked by Mojang first");
        AuthSession s = offline(r, "Alina", home);
        check(s.name.equals("+Alina") && get(r.auth().register(s, "Sup3rSecret", null)).success(), "the second try is offline and can register");
        r.auth().closeSession(s);
        s = offline(r, "Alina", home);
        check(s.name.equals("+Alina") && s.state() == AuthState.NEED_LOGIN, "from then on one try is enough at home, with the password");
        r.auth().closeSession(s);
        check(online(r, "alina", home), "left without a login: the owner of the premium name gets the next try");
        get(r.auth().decide("Alina", null, ip(home), AuthService.OnlineState.NONE));
        s = offline(r, "Alina", home);
        check(get(r.auth().login(s, "Sup3rSecret")).success(), "logged in");
        r.auth().closeSession(s);
        s = offline(r, "Alina", home);
        get(r.auth().login(s, "Sup3rSecret"));
        r.auth().closeSession(s);
        check(online(r, "Alina", "198.51.100.90"), "a stranger is still checked by Mojang");

        PreLoginDecision d = get(r.auth().decide("Alina", null, ip(owner), AuthService.OnlineState.NONE));
        AuthSession p = r.auth().openSession(get(r.auth().resolvePremium(d.context(), real, "Alina", ip(owner))), ip(owner));
        check(p.isAuthenticated() && p.name.equals("Alina"), "the owner joins from another address");
        r.auth().closeSession(p);
        s = offline(r, "Alina", home);
        r.auth().closeSession(s);
        d = get(r.auth().decide("Alina", null, ip(home), AuthService.OnlineState.NONE));
        p = r.auth().openSession(get(r.auth().resolvePremium(d.context(), real, "Alina", ip(home))), ip(home));
        check(p.isAuthenticated(), "the owner visits the same home: the second try is premium");
        r.auth().closeSession(p);
        check(online(r, "Alina", home), "the last one who played there goes first");
    }

    private static boolean denied(Rig r, String name, String address) throws Exception {
        return get(r.auth().resolveCracked(null, name, ip(address))).denied();
    }

    private static void testGuessing(Path dir) throws Exception {
        Rig r = rig(dir, FAST + OPEN);
        registered(r, "Target", "203.0.113.5");
        for (int i = 0; i < 3; i++) {
            AuthSession s = again(r, "Target", "198.51.100." + (10 + i));
            for (int k = 0; k < 4; k++) check(get(r.auth().login(s, "guess" + i + k)).key().equals("wrong-password"), "guess " + i + k);
            r.auth().closeSession(s);
        }
        check(!denied(r, "Target", "198.51.100.50"), "12 wrong guesses without a kick: not locked yet");
        AuthSession s = again(r, "Target", "198.51.100.20");
        for (int k = 0; k < 3; k++) get(r.auth().login(s, "last" + k));
        check(get(r.auth().login(s, "Sup3rSecret")).key().equals("kick-locked"), "leaving before the kick does not help: 15 wrong guesses lock the account");
        check(denied(r, "Target", "198.51.100.50"), "locked for every stranger");
        check(!denied(r, "Target", "203.0.113.5"), "not for the owner at home");

        Rig p = rig(dir.resolve("change"), FAST + OPEN + SESSION);
        AuthSession own = registered(p, "Owner", "203.0.113.6");
        AuthResult last = null;
        for (int k = 0; k < 5; k++) last = get(p.auth().changePassword(own, "guess" + k, "N3wSecret!"));
        check(last.action() == AuthResult.Action.KICK, "guessing the old password in /changepassword ends after 5 tries");
        check(!p.auth().guard.hasSession(own.accountId(), own.ip), "and the automatic login of that address ends");
        p.auth().adminUnlock(get(p.auth().findAccount("Owner")));
        AuthSession del = again(p, "Owner", "203.0.113.7");
        get(p.auth().login(del, "Sup3rSecret"));
        for (int k = 0; k < 5; k++) last = get(p.auth().unregister(del, "guess" + k));
        check(last.action() == AuthResult.Action.KICK && get(p.auth().findAccount("Owner")) != null, "the same for /unregister");

        check("password-too-long".equals(p.auth().checkPassword("\u0633".repeat(37), "x")), "passwords beyond what bcrypt reads are refused");
        check(p.auth().checkPassword("\u0633".repeat(36), "x") == null, "36 Arabic letters are fine");
    }

    private static void testLimits(Path dir) throws Exception {
        Rig r = rig(dir, FAST + "  max-joins-per-ip-per-minute: 5\nregister:\n  confirm-password: false\n");
        for (String n : List.of("One", "Two", "Three")) registered(r, n, "203.0.113.2" + n.length());
        String bad = "198.51.100.77";
        for (String n : List.of("One", "Two", "Three")) join(r, n, bad);
        int allowed = 0;
        for (int i = 0; i < 20; i++) if (r.auth().allowJoin(ip(bad))) allowed++;
        check(allowed == 5, "typing three known names does not switch the join limit off (" + allowed + ")");

        String farm = "198.51.100.88";
        int made = 0;
        String refused = null;
        for (int i = 0; i < 6; i++) {
            ProfileResolution pr = get(r.auth().resolveCracked(null, "Farmer" + i, ip(farm)));
            if (pr.denied()) {
                refused = pr.denyKey();
                continue;
            }
            if (get(r.auth().register(r.auth().openSession(pr, ip(farm)), "Sup3rSecret", null)).success()) made++;
        }
        check(made == 3 && "kick-too-many-accounts".equals(refused), "one address can register 3 accounts, not more (" + made + ")");
        AuthSession waiting = r.auth().newSession(new ProfileResolution(false, null, null, UUID.randomUUID(), "Farmer9", AuthState.NEED_REGISTER, null, null, null, false, List.of(), false), ip(farm));
        check(get(r.auth().register(waiting, "Sup3rSecret", null)).key().equals("too-many-accounts"), "checked again when the password is sent");
        made = 0;
        for (int i = 0; i < 6; i++) if (!get(r.auth().resolveCracked(null, "Local" + i, ip("127.0.0.1"))).denied()
                && get(r.auth().register(join(r, "Local" + i, "127.0.0.1"), "Sup3rSecret", null)).success()) made++;
        check(made == 6, "tunnels on the same machine are not limited");
        check(get(r.auth().adminRegister("Friend", "Fr1endSecret")).key().equals("admin-registered") && get(r.auth().adminRegister("friend", "x")).key().equals("admin-name-taken")
                && get(r.auth().adminRegister("no way", "x")).key().equals("admin-invalid-name"), "an admin can create an account for somebody over the limit");
        AuthSession friend = join(r, "Friend", farm);
        check(friend.state() == AuthState.NEED_LOGIN && get(r.auth().login(friend, "Fr1endSecret")).success(), "and the player logs in with it");

        Rig c = rig(dir.resolve("crowd"), FAST + "register:\n  confirm-password: false\nlogin:\n  max-attempts: 2\n  lockout-after-kicks: 1\n");
        String cafe = "198.51.100.99";
        for (int i = 0; i < 10; i++) registered(c, "Guest" + i, "203.0.113.1" + i);
        for (int i = 0; i < 10; i++) get(c.auth().login(again(c, "Guest" + i, cafe), "Sup3rSecret"));
        check(c.auth().guard.crowd(ip(cafe)) == 10, "players at one address are counted");
        check(!get(c.auth().resolveCracked(null, "NewGuest", ip(cafe))).denied(), "an address with 10 active players is a shared one: no account limit");
        registered(c, "FarAway", "203.0.113.50");
        for (int i = 0; i < 45; i++) c.auth().guard.recordFailure(100_000 + i, ip(cafe));
        check(denied(c, "FarAway", cafe), "too many wrong passwords from a shared address: strangers are stopped");
        check(!denied(c, "Guest3", cafe), "players who belong there are not");
        check(!denied(c, "FarAway", "203.0.113.50"), "nor the same player from home");
    }

    private static void testIpv6(Path dir) throws Exception {
        Rig r = rig(dir, FAST + "  max-joins-per-ip-per-minute: 4\nregister:\n  confirm-password: false\n  max-accounts-per-ip: 2\nlogin:\n  max-attempts: 2\n  lockout-after-kicks: 1\n");
        int allowed = 0;
        for (int i = 1; i <= 12; i++) if (r.auth().allowJoin(ip("2001:db8:1:2::" + i))) allowed++;
        check(allowed == 4, "a home network counts as one address (" + allowed + ")");
        check(r.auth().allowJoin(ip("2001:db8:1:3::1")), "another network does not");
        registered(r, "Six1", "2001:db8:5:5::1");
        registered(r, "Six2", "2001:db8:5:5:1:2:3:4");
        check(get(r.auth().resolveCracked(null, "Six3", ip("2001:db8:5:5:ffff::9"))).denied(), "the account limit counts the whole network");
        check(!get(r.auth().resolveCracked(null, "Six3", ip("2001:db8:5:6::9"))).denied(), "and only that network");
        for (int i = 1; i <= 4; i++) r.auth().guard.recordFailure(1000 + i, ip("2001:db8:7:7::" + i));
        check(denied(r, "Six1", "2001:db8:7:7::99"), "wrong passwords are counted per network");
        check(Account.network("203.0.113.5").equals("203.0.113.5") && Account.network("2001:db8:1:2:0:0:0:1").equals("2001:db8:1:2:"), "network names");
        check(SecurityGuard.local(ip("fd00::1")) && SecurityGuard.local(ip("::1")) && !SecurityGuard.local(ip("2001:db8::1")), "local IPv6 networks");
    }

    private static void testAutomatic(Path dir) throws Exception {
        Rig none = rig(dir.resolve("off"), FAST + OPEN);
        registered(none, "Plain", "203.0.113.8");
        check(join(none, "Plain", "203.0.113.8").state() == AuthState.NEED_LOGIN, "no automatic login unless an admin turns it on");

        Rig r = rig(dir, FAST + OPEN + SESSION);
        String home = "203.0.113.9";
        AuthSession first = registered(r, "Autoo", home);
        check(!first.automatic(), "a typed password is not automatic");
        r.auth().closeSession(first);
        AuthSession s = join(r, "Autoo", home);
        check(s.isAuthenticated() && s.automatic() && s.method() == LoginMethod.SESSION, "automatic login");
        check(get(r.email().add(s, "thief@example.com")).key().equals("confirm-first"), "automatic login: no email without the password");
        check(get(r.links().createCode(s)).key().equals("confirm-first"), "automatic login: no Discord link without the password");
        check(get(r.tf().setupApp(s)).key().equals("confirm-first") && get(r.tf().prepareApp(s)) == null, "automatic login: no two-factor setup without the password");
        check(get(r.tf().enableEmail(s, null)).key().equals("confirm-first") && get(r.tf().enableDiscord(s, null)).key().equals("confirm-first"), "automatic login: no other method either");
        check(get(r.auth().requestPremium(s, true)).key().equals("confirm-first") || get(r.auth().requestPremium(s, true)).key().equals("premium-needs-proxy"), "automatic login: no premium switch without the password");
        check(get(r.auth().login(s, "wrong")).key().equals("wrong-password-simple") && s.automatic(), "automatic login: a wrong password does not confirm");
        check(get(r.auth().login(s, "Sup3rSecret")).key().equals("password-confirmed") && !s.automatic() && s.method() == LoginMethod.PASSWORD, "automatic login: /login confirms");
        check(get(r.auth().login(s, "Sup3rSecret")).key().equals("already-logged-in"), "only once");
        check(get(r.tf().setupApp(s)).success(), "then changes are possible");
        r.auth().closeSession(s);
        AuthSession thief = join(r, "Autoo", home);
        AuthResult last = null;
        for (int i = 0; i < 5; i++) last = get(r.auth().login(thief, "guess" + i));
        check(last.action() == AuthResult.Action.KICK && !r.auth().guard.hasSession(thief.accountId(), thief.ip), "automatic login: guessing ends it");
    }

    private static void testTwoFactorChanges(Path dir) throws Exception {
        Rig r = rig(dir, FAST + OPEN);
        String home = "203.0.113.30";
        AuthSession s = registered(r, "Guarded", home);
        String secret = arg(get(r.tf().setupApp(s)), "raw");
        String[] codes = arg(get(r.tf().confirmApp(s, now(secret, -1))), "codes").trim().split("\\s+");
        AuthSession brother = again(r, "Guarded", home);
        check(get(r.auth().login(brother, "Sup3rSecret")).action() == AuthResult.Action.AUTHENTICATED && !brother.secondStepDone(), "trusted address: password only");
        get(r.links().redeem(arg(get(r.links().createCode(brother)), "code"), "123456789012345678", "thief"));
        check(get(r.tf().enableDiscord(brother, null)).key().equals("2fa-proof-needed"), "adding another method needs a code");
        check(get(r.tf().enableDiscord(brother, "Sup3rSecret")).key().equals("2fa-wrong-proof-app"), "the password is not a code");
        check(get(r.tf().disable(brother, null, "Sup3rSecret")).key().equals("2fa-wrong-proof-app") && r.tf().on(get(r.auth().findAccount("Guarded"))), "the password cannot turn the app off");
        check(get(r.tf().newRecoveryCodes(brother, "Sup3rSecret")).key().equals("2fa-wrong-proof-app"), "nor give new recovery codes");
        check(get(r.tf().enableDiscord(brother, now(secret, 0))).key().equals("2fa-discord-on") && brother.secondStepDone(), "a code from the app can");
        check(get(r.tf().disable(brother, Method.APP, codes[0])).key().equals("2fa-method-off"), "a recovery code can remove the app");
        check(get(r.tf().disable(brother, null, "Sup3rSecret")).key().equals("2fa-off"), "without the app the password is accepted");
        AuthResult last = null;
        AuthSession t = registered(r, "Guesser", "203.0.113.31");
        String s2 = arg(get(r.tf().setupApp(t)), "raw");
        get(r.tf().confirmApp(t, now(s2, 0)));
        for (int i = 0; i < 5; i++) last = get(r.tf().disable(t, null, "00000" + i));
        check(last.key().equals("kick-wrong-code"), "guessing codes there ends after 5 tries");
    }

    private static void testRace(Path dir) throws Exception {
        Rig r = rig(dir, FAST + OPEN);
        AuthSession s = registered(r, "Racer", "203.0.113.40");
        get(r.links().redeem(arg(get(r.links().createCode(s)), "code"), "123456789012345678", "x"));
        String[] codes = arg(get(r.tf().enableDiscord(s, null)), "codes").trim().split("\\s+");
        AuthSession a = again(r, "Racer", "198.51.100.60");
        get(r.auth().login(a, "Sup3rSecret"));
        get(r.tf().begin(a));
        CompletableFuture<AuthResult> typed = r.tf().verify(a, codes[0]);
        CompletableFuture<DiscordLinkService.Reply> pressed = r.tf().decide(r.approver().last(), "123456789012345678", true);
        AuthResult one = get(typed);
        get(pressed);
        long done = r.finished().stream().filter(x -> x.action() == AuthResult.Action.AUTHENTICATED).count() + (one.action() == AuthResult.Action.AUTHENTICATED ? 1 : 0);
        check(a.isAuthenticated() && done == 1, "the login finishes exactly once (" + done + ")");
    }
}
