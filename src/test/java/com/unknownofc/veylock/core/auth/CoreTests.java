// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.AuthState;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.config.ConfigNode;
import com.unknownofc.veylock.core.config.Messages;
import com.unknownofc.veylock.core.config.Settings;
import com.unknownofc.veylock.core.crypto.PasswordHasher;
import com.unknownofc.veylock.core.mojang.MojangClient;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.DuplicateKeyException;
import com.unknownofc.veylock.core.storage.FileAccountStore;
import com.unknownofc.veylock.core.util.Json;
import com.unknownofc.veylock.core.util.NameSkeleton;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.io.InputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.logging.Logger;

public class CoreTests {
    static int passed = 0, failed = 0;
    static final Logger LOG = Logger.getLogger("test");

    static void check(boolean cond, String name) {
        if (cond) passed++;
        else {
            failed++;
            System.out.println("  FAIL: " + name);
        }
    }

    static <T> T get(CompletableFuture<T> f) throws Exception {
        return f.get(20, java.util.concurrent.TimeUnit.SECONDS);
    }

    static final Map<String, UUID> MOJANG = new HashMap<>();
    static final Map<String, String> MOJANG_NAMES = new HashMap<>();
    static volatile boolean mojangDown = false;

    static MojangClient.Transport fakeTransport() {
        return (url, body) -> {
            if (mojangDown) return CompletableFuture.completedFuture(new int[]{503});
            String name = java.net.URLDecoder.decode(url.substring(url.lastIndexOf('/') + 1), StandardCharsets.UTF_8).toLowerCase();
            UUID u = MOJANG.get(name);
            if (u == null) {
                body.append("{\"path\":\"x\",\"errorMessage\":\"Couldn't find any profile with name " + name + "\"}");
                return CompletableFuture.completedFuture(new int[]{404});
            }
            body.append("{\"id\":\"" + UuidUtil.undashed(u) + "\",\"name\":\"" + MOJANG_NAMES.get(name) + "\"}");
            return CompletableFuture.completedFuture(new int[]{200});
        };
    }

    static void premium(String name, UUID uuid) {
        MOJANG.put(name.toLowerCase(), uuid);
        MOJANG_NAMES.put(name.toLowerCase(), name);
    }

    static Settings settings(Path dir, String extraYaml) throws Exception {
        if (!extraYaml.contains("offline-prefix")) {
            String legacy = "  offline-prefix:\n    enabled: false\n";
            extraYaml = extraYaml.contains("names:\n") ? extraYaml.replace("names:\n", "names:\n" + legacy) : extraYaml + "names:\n" + legacy;
        }
        Path cfg = dir.resolve("config.yml");
        Files.writeString(cfg, extraYaml);
        InputStream def = Files.newInputStream(Path.of("src/main/resources/config.yml"));
        return new Settings(ConfigNode.load(cfg, def), LOG);
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-test");
        System.out.println("== hashes");
        testHashes();
        System.out.println("== json");
        testJson();
        System.out.println("== file store");
        testFileStore(tmp.resolve("store1"));
        System.out.println("== auth flows");
        testAuthFlows(tmp.resolve("auth"));
        System.out.println("== offline name prefix");
        testOfflinePrefix(tmp.resolve("prefix"));
        System.out.println("== look-alike names");
        testLookalikes(tmp.resolve("look"));
        System.out.println("== messages");
        testMessages(tmp.resolve("msg"));
        System.out.println("\nRESULT: passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    static void testOfflinePrefix(Path dir) throws Exception {
        InetAddress ip = InetAddress.getByName("203.0.113.80");
        InetAddress ip2 = InetAddress.getByName("198.51.100.80");
        String yaml = "security:\n  bcrypt-cost: 8\n  max-joins-per-ip-per-minute: 0\nregister:\n  max-accounts-per-ip: 0\n"
                + "names:\n  offline-prefix:\n    enabled: true\n    prefix: \"+\"\n";
        AuthService auth = service(dir.resolve("p"), yaml);
        AuthService.OnlineState NONE = AuthService.OnlineState.NONE;
        UUID aliPremium = UUID.fromString("0f0e0d0c-0b0a-4908-8706-050403020100");
        premium("PAli", aliPremium);

        PreLoginDecision d = get(auth.decide("PAli", UuidUtil.offline("PAli"), ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, "prefix: cracked client with a premium name joins offline (no kick)");
        ProfileResolution r = get(auth.resolveCracked(d.context(), "PAli", ip));
        check(r.state() == AuthState.NEED_REGISTER && "+PAli".equals(r.name()) && r.uuid().equals(UuidUtil.offline("+PAli")),
                "prefix: offline player is +PAli with its own uuid");
        check(r.notices().contains("notice-offline-name"), "prefix: told about the offline name");
        AuthSession cs = auth.openSession(r, ip);
        check(get(auth.register(cs, "Sup3rSecret", "Sup3rSecret")).success(), "prefix: +PAli registered");

        d = get(auth.decide("PAli", aliPremium, ip2, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "prefix: the real owner is verified by Mojang");
        ProfileResolution pr = get(auth.resolvePremium(d.context(), aliPremium, "PAli", ip2));
        check(!pr.denied() && "PAli".equals(pr.name()) && pr.type() == AccountType.PREMIUM && !pr.uuid().equals(r.uuid()),
                "prefix: premium PAli and offline +PAli are two separate accounts");
        AuthSession ps = auth.openSession(pr, ip2);

        d = get(auth.decide("PAli", UuidUtil.offline("PAli"), ip, auth.onlineState("PAli")));
        check(d.action() == PreLoginDecision.Action.DENY && "kick-already-online".equals(d.messageKey()),
                "prefix: +PAli already online -> second offline join refused");
        auth.closeSession(cs);
        d = get(auth.decide("PAli", UuidUtil.offline("PAli"), ip, auth.onlineState("PAli")));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, "prefix: offline join allowed while premium PAli is online");
        ProfileResolution again = get(auth.resolveCracked(d.context(), "PAli", ip));
        check("+PAli".equals(again.name()) && again.accountId() != null && again.type() == AccountType.CRACKED,
                "prefix: offline player gets their own account back, never the premium one");
        auth.closeSession(ps);

        d = get(auth.decide("PAli", aliPremium, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "prefix: spoofed uuid hint must still pass Mojang");

        String sixteen = "Abcdefghijklmnop";
        d = get(auth.decide(sixteen, UuidUtil.offline(sixteen), ip, NONE));
        check(d.action() == PreLoginDecision.Action.DENY && "kick-name-too-long".equals(d.messageKey()), "prefix: 16-char offline name refused");
        check(get(auth.resolveCracked(null, "Abcdefghijklmno", ip)).name().equals("+Abcdefghijklmno"), "prefix: 15-char offline name fits");

        Account legacy = new Account();
        legacy.name = "OldTimer";
        legacy.nameLower = "oldtimer";
        legacy.type = AccountType.CRACKED;
        legacy.serverUuid = UuidUtil.offline("OldTimer");
        legacy.passwordHash = new PasswordHasher(8).hash("Sup3rSecret");
        legacy.registerIp = "1.2.3.4";
        auth.withStore(st -> st.insert(legacy)).get(5, java.util.concurrent.TimeUnit.SECONDS);
        d = get(auth.decide("OldTimer", UuidUtil.offline("OldTimer"), ip, NONE));
        r = get(auth.resolveCracked(d.context(), "OldTimer", ip));
        check("+OldTimer".equals(r.name()) && r.uuid().equals(UuidUtil.offline("OldTimer")) && r.notices().contains("notice-name-moved"),
                "prefix: old offline account moved to +OldTimer, uuid and data kept");
        AuthSession os = auth.openSession(r, ip);
        check(get(auth.login(os, "Sup3rSecret")).success(), "prefix: old password still works");
        auth.closeSession(os);

        Account legacy2 = new Account();
        legacy2.name = "Steve2";
        legacy2.nameLower = "steve2";
        legacy2.type = AccountType.CRACKED;
        legacy2.serverUuid = UuidUtil.offline("Steve2");
        legacy2.passwordHash = new PasswordHasher(8).hash("Sup3rSecret");
        auth.withStore(st -> st.insert(legacy2)).get(5, java.util.concurrent.TimeUnit.SECONDS);
        UUID steve2 = UUID.fromString("1a2b3c4d-1111-4222-8333-444455556666");
        premium("Steve2", steve2);
        d = get(auth.decide("Steve2", steve2, ip2, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "prefix: premium owner of an old offline name is verified");
        pr = get(auth.resolvePremium(d.context(), steve2, "Steve2", ip2));
        Account moved = auth.findAccount("+Steve2").get(5, java.util.concurrent.TimeUnit.SECONDS);
        check(!pr.denied() && "Steve2".equals(pr.name()) && moved != null && moved.serverUuid.equals(UuidUtil.offline("Steve2")),
                "prefix: owner gets Steve2, the old offline account becomes +Steve2 (nothing lost)");
        check(pr.notices().contains("notice-offline-twin"), "merge: the new premium account is told about its offline twin");
        long setAsideId = pr.accountId();
        PreLoginDecision od = get(auth.decide("Steve2", UuidUtil.offline("Steve2"), ip, NONE));
        check(od.action() == PreLoginDecision.Action.FORCE_OFFLINE, "merge: an offline launcher reaches the old account");
        ProfileResolution or2 = get(auth.resolveCracked(od.context(), "Steve2", ip));
        AuthSession ms = auth.openSession(or2, ip);
        check("+Steve2".equals(or2.name()) && get(auth.login(ms, "Sup3rSecret")).success(), "merge: logged in to +Steve2");
        check("premium-confirm-merge".equals(get(auth.requestPremium(ms, false)).key()),
                "merge: /premium warns that the existing premium account will be set aside");
        check(get(auth.requestPremium(ms, true)).action() == AuthResult.Action.KICK, "merge: /premium confirm");
        auth.closeSession(ms);
        d = get(auth.decide("Steve2", steve2, ip, NONE));
        pr = get(auth.resolvePremium(d.context(), steve2, "Steve2", ip));
        check(!pr.denied() && "Steve2".equals(pr.name()) && pr.type() == AccountType.PREMIUM && pr.uuid().equals(UuidUtil.offline("Steve2")),
                "merge: Steve2 is premium with the old offline uuid (items kept)");
        Account aside = auth.findAccount("#" + setAsideId).get(5, java.util.concurrent.TimeUnit.SECONDS);
        check(aside != null && aside.nameLower == null && aside.premiumUuid == null && aside.passwordHash == null,
                "merge: the previous premium account is set aside, not deleted");
        d = get(auth.decide("Steve2", steve2, ip2, NONE));
        pr = get(auth.resolvePremium(d.context(), steve2, "Steve2", ip2));
        check(pr.uuid().equals(UuidUtil.offline("Steve2")), "merge: later premium joins use the merged account");
        PreLoginDecision fake = get(auth.decide("Steve2", UuidUtil.offline("Steve2"), ip, NONE));
        ProfileResolution fr = get(auth.resolveCracked(fake.context(), "Steve2", ip));
        check(fr.state() == AuthState.NEED_REGISTER && "+Steve2".equals(fr.name()) && !fr.uuid().equals(UuidUtil.offline("Steve2")),
                "merge: +Steve2 is free again and gets a new uuid");

        UUID zed = UUID.fromString("2b3c4d5e-1111-4222-8333-444455556666");
        premium("ZedP", zed);
        r = get(auth.resolveCracked(null, "ZedP", ip));
        AuthSession zs = auth.openSession(r, ip);
        get(auth.register(zs, "Sup3rSecret", "Sup3rSecret"));
        AuthResult pre = get(auth.requestPremium(zs, true));
        check(pre.success() && pre.action() == AuthResult.Action.KICK, "prefix: /premium confirm from +ZedP");
        auth.closeSession(zs);
        d = get(auth.decide("ZedP", zed, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "prefix: conversion join goes to Mojang");
        pr = get(auth.resolvePremium(d.context(), zed, "ZedP", ip));
        check(!pr.denied() && "ZedP".equals(pr.name()) && pr.uuid().equals(r.uuid()), "prefix: +ZedP became premium ZedP with the same uuid");
        AuthSession zp = auth.openSession(pr, ip);
        AuthResult tc = get(auth.toCracked(zp, "N3wSecret!", "N3wSecret!"));
        Account back = auth.findAccount("+ZedP").get(5, java.util.concurrent.TimeUnit.SECONDS);
        check(tc.success() && back != null && back.type == AccountType.CRACKED && back.serverUuid.equals(r.uuid()),
                "prefix: /cracked turns ZedP back into +ZedP (same uuid)");
        auth.closeSession(zp);

        r = get(auth.resolveCracked(null, "Lookie", ip));
        AuthSession ls = auth.openSession(r, ip);
        get(auth.register(ls, "Sup3rSecret", "Sup3rSecret"));
        auth.closeSession(ls);
        ProfileResolution la = get(auth.resolveCracked(null, "LookIe", ip));
        check(!la.denied() && la.accountId() != null, "prefix: same name other case is the same offline account");
        ProfileResolution lb = get(auth.resolveCracked(null, "L0okie", ip));
        check(lb.denied() && "kick-lookalike-name".equals(lb.denyKey()), "prefix: look-alike offline names refused");

        AuthService dot = service(dir.resolve("dot"), "names:\n  offline-prefix:\n    enabled: true\n    prefix: \"x\"\n");
        check(dot.offlineName("Bob").equals("+Bob"), "prefix: invalid prefix falls back to +");
        AuthService dash = service(dir.resolve("dash"), "names:\n  offline-prefix:\n    enabled: true\n    prefix: \"-\"\n");
        check(dash.offlineName("Bob").equals("-Bob"), "prefix: custom prefix");
    }

    static void testLookalikes(Path dir) throws Exception {
        check(NameSkeleton.of("AIi").equals(NameSkeleton.of("Ali")), "capital I looks like l");
        check(NameSkeleton.of("A1i").equals(NameSkeleton.of("Ali")), "digit 1 looks like l");
        check(NameSkeleton.of("B0b").equals(NameSkeleton.of("Bob")), "zero looks like o");
        check(!NameSkeleton.of("Kai").equals(NameSkeleton.of("Kal")), "lower-case i is not confused with l");
        check(!NameSkeleton.of("AIL").equals(NameSkeleton.of("All")), "capital L is not confused with l");
        java.util.List<String> c = NameSkeleton.lowerCandidates("Ali", 729);
        check(c != null && c.containsAll(java.util.List.of("ali", "aii", "a1i")) && c.size() == 3, "candidates for Ali");
        check(NameSkeleton.lowerCandidates("lllllll", 729) == null, "absurd names are capped");
        check(NameSkeleton.lowerCandidates("Steve", 729).equals(java.util.List.of("steve")), "plain names: a single candidate");

        InetAddress ip = InetAddress.getByName("203.0.113.70");
        AuthService auth = service(dir.resolve("on"), "security:\n  bcrypt-cost: 8\nregister:\n  max-accounts-per-ip: 0\n");
        ProfileResolution r = get(auth.resolveCracked(null, "Ali", ip));
        AuthSession s = auth.openSession(r, ip);
        check(get(auth.register(s, "Sup3rSecret", "Sup3rSecret")).success(), "Ali registered");
        auth.closeSession(s);
        for (String fake : new String[]{"AIi", "A1i"}) {
            ProfileResolution f = get(auth.resolveCracked(null, fake, ip));
            check(f.denied() && "kick-lookalike-name".equals(f.denyKey()) && "Ali".equals(String.valueOf(f.denyArgs()[1])),
                    fake + " refused: looks like Ali");
        }
        ProfileResolution same = get(auth.resolveCracked(null, "aLi", ip));
        check(!same.denied() && same.accountId() != null && "Ali".equals(same.name()), "same name in another case is the same account");
        check(!get(auth.resolveCracked(null, "AI1", ip)).denied(), "AI1 looks like 'All', not 'Ali': allowed");
        check(!get(auth.resolveCracked(null, "Alii", ip)).denied(), "a different name is allowed");

        ProfileResolution early = get(auth.resolveCracked(null, "B0b", ip));
        check(early.state() == AuthState.NEED_REGISTER, "B0b free at join");
        AuthSession bob = auth.openSession(get(auth.resolveCracked(null, "Bob", ip)), ip);
        check(get(auth.register(bob, "Sup3rSecret", "Sup3rSecret")).success(), "Bob registered first");
        AuthSession b0b = auth.openSession(early, ip);
        AuthResult late = get(auth.register(b0b, "Sup3rSecret", "Sup3rSecret"));
        check(!late.success() && "kick-lookalike-name".equals(late.key()), "B0b refused at /register");

        UUID realAil = UUID.fromString("77777777-8888-4999-aaaa-bbbbbbbbbbbb");
        ProfileResolution p = get(auth.resolvePremium(null, realAil, "AIi", ip));
        check(!p.denied() && p.type() == AccountType.PREMIUM, "premium AIi (proven by Mojang) is allowed");

        AuthService off = service(dir.resolve("off"), "names:\n  block-lookalikes: false\nregister:\n  max-accounts-per-ip: 0\nsecurity:\n  bcrypt-cost: 8\n");
        AuthSession a2 = off.openSession(get(off.resolveCracked(null, "Ali", ip)), ip);
        get(off.register(a2, "Sup3rSecret", "Sup3rSecret"));
        check(!get(off.resolveCracked(null, "AIi", ip)).denied(), "block-lookalikes: false allows AIi");
    }

    static void testHashes() {
        PasswordHasher h = new PasswordHasher(4);
        String pw = "Secret#123";
        check(h.verify(pw, "$SHA$a1b2c3d4e5f60718$51caf78754b30e8fef97e87bab30a819f4ec0603982e752d1eff77436a01bbee"), "authme sha256");
        check(!h.verify("wrong", "$SHA$a1b2c3d4e5f60718$51caf78754b30e8fef97e87bab30a819f4ec0603982e752d1eff77436a01bbee"), "authme sha256 wrong");
        check(h.verify(pw, "pbkdf2_sha256$10000$a1b2c3d4e5f60718$DD502B42AB06B6C1846FD58298030FD12AD91D4635727A66240C154ACCC50AA54E1B7356895632572F18458529B513783C9E92D5E191D182914C7CE8AF6E473F"), "authme pbkdf2");
        check(h.verify(pw, "pbkdf2_sha256$24000$abcdef123456$McI94swq1kWXh/fXyupIp9Zb2FQuTE/VTr+hWhUuX3s="), "django pbkdf2");
        check(h.verify(pw, "11e57ab83172a6a2b37c6e8b893a64411b0da9097b5d4e2a31e3c7db4b93efe8175bd69bb9a1652087b17da7806943f4840cfff8abdf8f9ebdb0196c1f28ecd2"), "sha512 legacy");
        String b = h.hash(pw);
        check(h.verify(pw, b) && !h.verify(pw + "!", b), "bcrypt roundtrip");
        check(h.needsRehash("$SHA$a1b2c3d4e5f60718$51caf78754b30e8fef97e87bab30a819f4ec0603982e752d1eff77436a01bbee"), "legacy needs rehash");
        check(!h.needsRehash(b), "fresh bcrypt no rehash");
        check(new PasswordHasher(10).needsRehash(b), "low cost needs rehash");
        check(!h.verify(pw, "garbage"), "unknown format rejected");
        check(!h.verify(pw, ""), "empty rejected");
    }

    static void testJson() {
        Map<String, Object> m = Json.parseObject("{\"a\":1,\"b\":\"x\\\"y\\u0041\",\"c\":[true,null,2.5],\"d\":{}}");
        check(((Number) m.get("a")).longValue() == 1, "json int");
        check("x\"yA".equals(m.get("b")), "json escapes");
        check(Json.write(m).equals("{\"a\":1,\"b\":\"x\\\"yA\",\"c\":[true,null,2.5],\"d\":{}}"), "json write roundtrip");
        try {
            Json.parse("{\"a\":}");
            check(false, "json invalid should throw");
        } catch (IllegalArgumentException e) {
            check(true, "json invalid throws");
        }
    }

    static Account acc(String name, AccountType t, UUID su) {
        Account a = new Account();
        a.name = name;
        a.nameLower = name.toLowerCase();
        a.type = t;
        a.serverUuid = su;
        a.registerIp = "1.2.3.4";
        return a;
    }

    static void testFileStore(Path dir) throws Exception {
        FileAccountStore st = new FileAccountStore(dir, LOG);
        st.init();
        Account a = st.insert(acc("Ali", AccountType.CRACKED, UuidUtil.offline("Ali")));
        check(a.id == 1, "first id");
        Account b = st.insert(acc("Bob", AccountType.PREMIUM, UUID.randomUUID()));
        b.premiumUuid = UUID.randomUUID();
        st.update(b);
        try {
            st.insert(acc("ALI", AccountType.CRACKED, UUID.randomUUID()));
            check(false, "dup name must throw");
        } catch (DuplicateKeyException e) {
            check(e.field().equals("name"), "dup name field");
        }
        try {
            st.insert(acc("Carl", AccountType.CRACKED, a.serverUuid));
            check(false, "dup uuid must throw");
        } catch (DuplicateKeyException e) {
            check(e.field().equals("server_uuid"), "dup uuid field");
        }
        check(st.findByName("ali").serverUuid.equals(UuidUtil.offline("Ali")), "find by name");
        check(st.findByPremiumUuid(b.premiumUuid).id == b.id, "find by premium");
        check(st.countByRegisterIp("1.2.3.4") == 2, "count by ip");
        Account copy = st.findById(1);
        copy.name = "mutated";
        check(st.findById(1).name.equals("Ali"), "returns copies");
        Account c = st.insert(acc("Carl", AccountType.CRACKED, UUID.randomUUID()));
        st.delete(c.id);

        FileAccountStore st2 = new FileAccountStore(dir, LOG);
        st2.init();
        check(st2.count() == 2, "journal replay after crash (" + st2.count() + ")");
        check(st2.findByPremiumUuid(b.premiumUuid) != null, "update replayed");
        check(st2.findByName("carl") == null, "delete replayed");
        Account d = st2.insert(acc("Dan", AccountType.CRACKED, UUID.randomUUID()));
        check(d.id == 4, "id continues after deleted id (" + d.id + ")");

        Files.writeString(dir.resolve("accounts.journal"), "{\"op\":\"u\",\"a\":{\"id\":9", java.nio.file.StandardOpenOption.APPEND);
        FileAccountStore st3 = new FileAccountStore(dir, LOG);
        st3.init();
        check(st3.count() == 3, "broken last line ignored");
        st3.close();
        check(Files.size(dir.resolve("accounts.journal")) == 0, "journal truncated after compaction");
    }

    static java.util.function.Function<Path, AccountStore> storeFactory = d -> new FileAccountStore(d.resolve("data"), LOG);

    static AuthService service(Path dir, String yaml) throws Exception {
        Files.createDirectories(dir);
        Settings s = settings(dir, yaml);
        AccountStore store = storeFactory.apply(dir);
        store.init();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        MojangClient mc = new MojangClient(fakeTransport(), ex, LOG, 60, 30);
        return new AuthService(s, store, Executors.newSingleThreadExecutor(), Executors.newFixedThreadPool(2), mc, LOG);
    }

    static void testAuthFlows(Path dir) throws Exception {
        InetAddress ip = InetAddress.getByName("203.0.113.7");
        InetAddress ip2 = InetAddress.getByName("198.51.100.9");
        InetAddress lan = InetAddress.getByName("192.168.1.20");
        AuthService auth = service(dir, "security:\n  bcrypt-cost: 8\nregister:\n  max-accounts-per-ip: 10\n");
        AuthService.OnlineState NONE = AuthService.OnlineState.NONE;

        PreLoginDecision d = get(auth.decide("Ahmed_1", null, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, "cracked -> offline");
        ProfileResolution r = get(auth.resolveCracked(d.context(), "Ahmed_1", ip));
        check(r.state() == AuthState.NEED_REGISTER && r.uuid().equals(UuidUtil.offline("Ahmed_1")), "cracked needs register with offline uuid");
        AuthSession s = auth.openSession(r, ip);
        check(!get(auth.register(s, "abc", "abc")).success(), "short password rejected");
        check(get(auth.register(s, "password123", "password12")).key().equals("password-mismatch"), "mismatch rejected");
        check(get(auth.register(s, "123456", "123456")).key().equals("password-too-weak"), "weak password rejected");
        AuthResult reg = get(auth.register(s, "Sup3rSecret", "Sup3rSecret"));
        check(reg.success() && reg.action() == AuthResult.Action.AUTHENTICATED && s.isAuthenticated(), "register ok");
        auth.closeSession(s.uuid);

        r = get(auth.resolveCracked(null, "ahmed_1", ip));
        check(r.state() == AuthState.AUTHENTICATED && r.method() == LoginMethod.SESSION && r.name().equals("Ahmed_1")
                && r.uuid().equals(UuidUtil.offline("Ahmed_1")), "session login + canonical name/uuid for other case");

        r = get(auth.resolveCracked(null, "Ahmed_1", ip2));
        check(r.state() == AuthState.NEED_LOGIN, "other ip needs login");
        s = auth.openSession(r, ip2);
        check(get(auth.login(s, "wrong")).key().equals("wrong-password"), "wrong password");
        AuthResult lr = get(auth.login(s, "Sup3rSecret"));
        check(lr.success() && s.isAuthenticated() && s.method() == LoginMethod.PASSWORD, "login ok");
        auth.closeSession(s.uuid);

        r = get(auth.resolveCracked(null, "Ahmed_1", lan));
        s = auth.openSession(r, lan);
        get(auth.login(s, "Sup3rSecret"));
        auth.closeSession(s.uuid);
        r = get(auth.resolveCracked(null, "Ahmed_1", lan));
        check(r.state() == AuthState.NEED_LOGIN, "no session on LAN/shared address");

        UUID notchId = UUID.randomUUID();
        premium("Notch", notchId);
        d = get(auth.decide("notch", notchId, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "premium -> online");
        r = get(auth.resolvePremium(d.context(), notchId, "Notch", ip));
        check(r.state() == AuthState.AUTHENTICATED && r.type() == AccountType.PREMIUM && r.name().equals("Notch")
                && r.uuid().equals(UuidUtil.offline("Notch")), "premium auto-login, OFFLINE uuid mode keeps offline uuid");
        Account notch = get(auth.findAccount("notch"));
        check(notch.premiumUuid.equals(notchId), "premium uuid stored");

        d = get(auth.decide("Notch", UUID.randomUUID(), ip2, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "known premium account always verified");

        UUID dreamId = UUID.randomUUID();
        premium("Dream", dreamId);
        d = get(auth.decide("Dream", UuidUtil.offline("Dream"), ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE && d.context().notices().contains("notice-premium-name"), "uuid hint: cracked client on premium name");

        UUID jebId = UUID.randomUUID();
        premium("jeb_", jebId);
        d = get(auth.decide("jeb_", null, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "unknown premium no hint -> online");
        d = get(auth.decide("jeb_", null, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE && d.context().notices().contains("notice-premium-name"), "second attempt -> cracked");

        AuthService strict = service(dir.resolve("strict"), "premium:\n  allow-cracked-on-premium-names: false\n");
        d = get(strict.decide("Dream", UuidUtil.offline("Dream"), ip, NONE));
        check(d.action() == PreLoginDecision.Action.DENY && d.messageKey().equals("kick-premium-name"), "strict mode denies cracked on premium name");

        premium("NotchNew", notchId);
        MOJANG.remove("notch");
        auth.mojang().clearCache();
        d = get(auth.decide("NotchNew", notchId, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "renamed premium -> online");
        r = get(auth.resolvePremium(d.context(), notchId, "NotchNew", ip));
        check(r.accountId() == notch.id && r.uuid().equals(notch.serverUuid) && r.name().equals("NotchNew"), "rename followed, same server uuid");
        check(get(auth.findAccount("notch")) == null, "old name freed");

        Account bobOld;
        UUID bob1 = UUID.randomUUID(), bob2 = UUID.randomUUID();
        premium("Bob", bob1);
        r = get(auth.resolvePremium(get(auth.decide("Bob", bob1, ip, NONE)).context(), bob1, "Bob", ip));
        bobOld = get(auth.findAccount("bob"));
        premium("Bob", bob2);
        auth.mojang().clearCache();
        r = get(auth.resolvePremium(null, bob2, "Bob", ip2));
        Account bobNew = get(auth.findAccount("bob"));
        check(bobNew.premiumUuid.equals(bob2) && bobNew.id != bobOld.id && !bobNew.serverUuid.equals(bobOld.serverUuid), "new owner gets a separate account and uuid");
        check(get(auth.findAccount("#" + bobOld.id)).nameLower == null, "previous owner's name released");

        r = get(auth.resolveCracked(null, "Steve", ip2));
        s = auth.openSession(r, ip2);
        get(auth.register(s, "squatter99", "squatter99"));
        auth.closeSession(s.uuid);
        Account squatter = get(auth.findAccount("steve"));
        UUID steveId = UUID.randomUUID();
        premium("Steve", steveId);
        d = get(auth.decide("Steve", steveId, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, "registered cracked name -> offline even for owner");
        r = get(auth.resolveCracked(d.context(), "Steve", ip));
        s = auth.openSession(r, ip);
        AuthResult cl = get(auth.requestPremium(s, false));
        check(cl.key().equals("claim-confirm"), "claim asks confirmation");
        cl = get(auth.requestPremium(s, true));
        check(cl.action() == AuthResult.Action.KICK, "claim kicks to verify");
        auth.closeSession(s.uuid);
        d = get(auth.decide("Steve", steveId, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "claim attempt -> online");
        r = get(auth.resolvePremium(d.context(), steveId, "Steve", ip));
        check(r.type() == AccountType.PREMIUM && r.notices().contains("notice-claim-success") && !r.uuid().equals(squatter.serverUuid),
                "claim success: owner gets own uuid, squatter data untouched");
        check(get(auth.findAccount("#" + squatter.id)).nameLower == null, "squatter name released");

        r = get(auth.resolveCracked(null, "Herobrine", ip));
        s = auth.openSession(r, ip);
        get(auth.register(s, "herobrine1", "herobrine1"));
        UUID heroUuid = s.uuid;
        UUID heroMojang = UUID.randomUUID();
        premium("Herobrine", heroMojang);
        check(get(auth.requestPremium(s, false)).key().equals("premium-confirm"), "conversion asks confirmation");
        check(get(auth.requestPremium(s, true)).action() == AuthResult.Action.KICK, "conversion kicks");
        auth.closeSession(s.uuid);
        d = get(auth.decide("Herobrine", heroMojang, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_ONLINE, "conversion -> online");
        r = get(auth.resolvePremium(d.context(), heroMojang, "Herobrine", ip));
        check(r.uuid().equals(heroUuid) && r.type() == AccountType.PREMIUM && r.notices().contains("notice-premium-enabled"), "conversion keeps server uuid");

        r = get(auth.resolveCracked(null, "Alex_9", ip));
        s = auth.openSession(r, ip);
        get(auth.register(s, "alexpass1", "alexpass1"));
        premium("Alex_9", UUID.randomUUID());
        get(auth.requestPremium(s, true));
        auth.closeSession(s.uuid);
        check(get(auth.decide("Alex_9", null, ip, NONE)).action() == PreLoginDecision.Action.FORCE_ONLINE, "conversion attempt online");
        d = get(auth.decide("Alex_9", null, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE && d.context().notices().contains("notice-premium-verify-failed"), "failed conversion falls back to password");

        AuthService bf = service(dir.resolve("bf"), "login:\n  max-attempts: 3\n  lockout-after-kicks: 2\n  lockout-minutes: 5\nsecurity:\n  bcrypt-cost: 8\n");
        r = get(bf.resolveCracked(null, "Victim", ip));
        s = bf.openSession(r, ip);
        get(bf.register(s, "victimpass", "victimpass"));
        bf.closeSession(s.uuid);
        for (int round = 0; round < 2; round++) {
            r = get(bf.resolveCracked(null, "Victim", ip2));
            check(!r.denied(), "not locked yet (round " + round + ")");
            s = bf.openSession(r, ip2);
            AuthResult last = null;
            for (int i = 0; i < 3; i++) last = get(bf.login(s, "guess" + i));
            check(last.action() == AuthResult.Action.KICK, "kicked after max attempts");
            bf.closeSession(s.uuid);
        }
        r = get(bf.resolveCracked(null, "Victim", ip2));
        check(r.denied() && r.denyKey().equals("kick-locked"), "account locked after repeated kicks");
        d = get(bf.decide("Victim", null, ip2, NONE));
        check(d.action() == PreLoginDecision.Action.DENY, "locked account denied at pre-login");

        UUID fg = new UUID(0, 0x0009000012345678L);
        r = get(auth.resolveBedrock(fg, ".Gamer_X", "2535412345678", false, ip));
        check(r.state() == AuthState.AUTHENTICATED && r.type() == AccountType.BEDROCK && r.uuid().equals(fg), "bedrock auto-login keeps floodgate uuid");
        long bid = r.accountId();
        r = get(auth.resolveBedrock(fg, ".Gamer_X", "2535412345678", false, ip2));
        check(r.accountId() == bid, "bedrock account reused");
        d = get(auth.decide("Gamer_X", null, ip, NONE));
        check(d.action() != PreLoginDecision.Action.DENY || !"kick-name-bedrock".equals(d.messageKey()), "java name without prefix is not the bedrock account");

        d = get(auth.decide("Ahmed_1", null, ip, AuthService.OnlineState.UNAUTHENTICATED));
        check(d.action() == PreLoginDecision.Action.DENY && d.messageKey().equals("kick-already-online"), "cracked join never kicks someone logging in");
        d = get(auth.decide("Ahmed_1", null, ip, AuthService.OnlineState.AUTHENTICATED));
        check(d.action() == PreLoginDecision.Action.DENY, "already online denied");

        mojangDown = true;
        auth.mojang().clearCache();
        d = get(auth.decide("SomeNewGuy", null, ip, NONE));
        check(d.action() == PreLoginDecision.Action.FORCE_OFFLINE, "api down -> cracked (default policy)");
        mojangDown = false;

        UUID offSam = UuidUtil.offline("Sam");
        Account fake = acc("OtherGuy", AccountType.CRACKED, offSam);
        auth.store().insert(fake);
        r = get(auth.resolveCracked(null, "Sam", ip));
        check(!r.uuid().equals(offSam), "never reuses a server uuid owned by another account");

        check(get(auth.decide("bad name!", null, ip, NONE)).action() == PreLoginDecision.Action.DENY, "invalid name denied");
        check(get(auth.decide("ab", null, ip, NONE)).action() == PreLoginDecision.Action.DENY, "too short name denied");

        r = get(auth.resolveCracked(null, "Ahmed_1", ip2));
        s = auth.openSession(r, ip2);
        get(auth.login(s, "Sup3rSecret"));
        check(get(auth.changePassword(s, "nope", "NewPass123")).key().equals("wrong-old-password"), "change pw wrong old");
        check(get(auth.changePassword(s, "Sup3rSecret", "NewPass123")).success(), "change pw ok");
        check(auth.logout(s).action() == AuthResult.Action.KICK && !s.isAuthenticated(), "logout");
        auth.closeSession(s.uuid);
        r = get(auth.resolveCracked(null, "Ahmed_1", ip2));
        check(r.state() == AuthState.NEED_LOGIN, "logout clears session");
        s = auth.openSession(r, ip2);
        check(get(auth.login(s, "NewPass123")).success(), "login with new password");
        check(get(auth.unregister(s, "NewPass123")).action() == AuthResult.Action.KICK, "unregister kicks");
        check(get(auth.findAccount("ahmed_1")) == null, "account deleted");
        System.out.println("  auth flow checks done");
    }

    static void testMessages(Path dir) throws Exception {
        Files.createDirectories(dir);
        Settings s = settings(dir, "language: auto\n");
        Messages m = new Messages(dir, n -> {
            try {
                return Files.newInputStream(Path.of("src/main/resources/" + n));
            } catch (Exception e) {
                return null;
            }
        }, s, LOG);
        check(m.languageFor(java.util.Locale.forLanguageTag("ar-IQ"), false).equals("en"), "no translation file -> en");
        check(m.languageFor(java.util.Locale.ENGLISH, false).equals("en"), "english client -> en");
        String f = m.format("en", "wrong-password", "left", "<red>2");
        check(f.contains("\\<red>2") && !f.contains("<prefix>"), "placeholder escaped + prefix applied");
        String inj = m.format("en", "notify-lookalike", "player", "<similar>", "similar", "<click:run_command:'/op x'>");
        check(!inj.replace("\\<", "").contains("<click") && !inj.contains("\\\\<"),
                "values are inserted in one pass (a value cannot smuggle a tag through another placeholder)");
        for (String key : new String[]{"kick-invalid-name", "login-prompt", "register-prompt", "login-success", "kick-timeout",
                "email-code-sent", "discord-code", "notify-lockout", "about", "kick-name-too-long", "mail-verify-body"}) {
            check(!m.raw("en", key).equals(key), "message exists en:" + key);
        }
        Files.writeString(dir.resolve("messages_es.yml"), "login-success: '<prefix><green>Sesion iniciada'\n");
        Messages es = new Messages(dir, n -> {
            try {
                return Files.newInputStream(Path.of("src/main/resources/" + n));
            } catch (Exception e) {
                return null;
            }
        }, s, LOG);
        check(es.languageFor(java.util.Locale.forLanguageTag("es-MX"), false).equals("es"), "custom translation picked for es-MX");
        check(es.raw("es", "login-success").contains("Sesion") && !es.raw("es", "kick-timeout").equals("kick-timeout"),
                "custom translation used, missing keys fall back to English");
    }
}
