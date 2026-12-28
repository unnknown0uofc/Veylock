// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.auth;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.common.BridgeProtocol;
import com.unknownofc.veylock.core.crypto.Hmac;
import com.unknownofc.veylock.core.storage.Account;
import com.unknownofc.veylock.core.storage.AccountStore;
import com.unknownofc.veylock.core.storage.DuplicateKeyException;
import com.unknownofc.veylock.core.storage.JdbcDriverLoader;
import com.unknownofc.veylock.core.storage.SqlAccountStore;
import com.unknownofc.veylock.core.util.UuidUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Driver;
import java.util.Properties;
import java.util.UUID;

import static com.unknownofc.veylock.core.auth.CoreTests.check;

public class MoreTests {
    static Driver sqlite;

    static AccountStore sqliteStore(Path dir) {
        try {
            Files.createDirectories(dir);
            return new SqlAccountStore(SqlAccountStore.Dialect.SQLITE, sqlite, "jdbc:sqlite:" + dir.resolve("accounts.db").toAbsolutePath(),
                    new Properties(), "veylock_", 1, "SQLITE test", CoreTests.LOG);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("veylock-more");

        Path libs = tmp.resolve("libs");
        Files.createDirectories(libs);
        Files.copy(Path.of(args[0]), libs.resolve("sqlite-jdbc-3.50.3.0.jar"));
        sqlite = JdbcDriverLoader.load(JdbcDriverLoader.SQLITE, libs, false, ClassLoader.getPlatformClassLoader(), CoreTests.LOG);
        check(sqlite != null, "sqlite driver loaded from libs folder");

        System.out.println("== sql store");
        AccountStore st = sqliteStore(tmp.resolve("sql1"));
        st.init();
        Account a = new Account();
        a.name = "Ali";
        a.nameLower = "ali";
        a.type = AccountType.CRACKED;
        a.serverUuid = UuidUtil.offline("Ali");
        a.registerIp = "1.2.3.4";
        a.passwordHash = "$2a$10$abcdefghijklmnopqrstuuOd7Q8Xg0p0Cqi5uXo7o3zv1v3m1wq6G";
        a = st.insert(a);
        check(a.id > 0, "sql insert id");
        Account b = a.copy();
        b.nameLower = "ALI".toLowerCase();
        b.serverUuid = UUID.randomUUID();
        try {
            st.insert(b);
            check(false, "sql dup name must throw");
        } catch (DuplicateKeyException e) {
            check(e.field().equals("name"), "sql dup name field (" + e.field() + ")");
        }
        b.nameLower = "other";
        b.serverUuid = a.serverUuid;
        try {
            st.insert(b);
            check(false, "sql dup uuid must throw");
        } catch (DuplicateKeyException e) {
            check(e.field().equals("server_uuid"), "sql dup uuid field (" + e.field() + ")");
        }
        Account c = st.findByName("ali");
        check(c != null && c.passwordHash.equals(a.passwordHash) && c.serverUuid.equals(a.serverUuid), "sql find by name");
        c.premiumUuid = UUID.randomUUID();
        c.type = AccountType.PREMIUM;
        c.nameLower = null;
        st.update(c);
        Account d = st.findByPremiumUuid(c.premiumUuid);
        check(d != null && d.nameLower == null && d.type == AccountType.PREMIUM, "sql update + null name");
        check(st.findByName("ali") == null, "sql released name not found");

        Account e1 = new Account();
        e1.name = "X";
        e1.type = AccountType.CRACKED;
        e1.serverUuid = UUID.randomUUID();
        st.insert(e1);
        check(st.count() == 2, "sql count");
        check(st.countByRegisterIp("1.2.3.4") == 1, "sql count by ip");
        check(st.delete(d.id) && st.findById(d.id) == null, "sql delete");
        st.close();

        System.out.println("== auth flows on SQLite");
        CoreTests.storeFactory = MoreTests::sqliteStore;
        int before = CoreTests.failed;
        CoreTests.testAuthFlows(tmp.resolve("authsql"));
        CoreTests.testLookalikes(tmp.resolve("looksql"));
        CoreTests.testOfflinePrefix(tmp.resolve("prefixsql"));
        LinkTests.testEmail(tmp.resolve("emailsql"));
        LinkTests.testDiscordLinks(tmp.resolve("discordsql"));
        check(CoreTests.failed == before, "all auth flows and look-alike checks pass on SQLite");

        System.out.println("== bridge protocol");
        BridgeProtocol proxy = new BridgeProtocol(new Hmac("0123456789abcdef0123456789abcdef"));
        BridgeProtocol backend = new BridgeProtocol(new Hmac("0123456789abcdef0123456789abcdef"));
        BridgeProtocol wrong = new BridgeProtocol(new Hmac("ffffffffffffffffffffffffffffffff"));
        UUID u = UUID.randomUUID();
        byte[] msg = proxy.encodeState(new BridgeProtocol.State(u, true, AccountType.PREMIUM, LoginMethod.PREMIUM_AUTO, "Notch", true, "login"));
        BridgeProtocol.State s = backend.decodeState(msg);
        check(s != null && s.uuid().equals(u) && s.authenticated() && s.type() == AccountType.PREMIUM && s.name().equals("Notch"), "state roundtrip");
        check(backend.decodeState(msg) == null, "replayed message rejected");
        byte[] msg2 = proxy.encodeState(new BridgeProtocol.State(u, false, null, null, "Notch", false, "register"));
        check(wrong.decodeState(msg2) == null, "wrong secret rejected");
        byte[] tampered = msg2.clone();
        tampered[34] ^= 1;
        check(backend.decodeState(tampered) == null, "tampered message rejected");
        check(backend.decodeState(new byte[]{1, 1, 2, 3}) == null, "garbage rejected");
        UUID r = BridgeProtocol.decodeRequest(BridgeProtocol.encodeRequest(u));
        check(u.equals(r), "request roundtrip");
        check(BridgeProtocol.decodeRequest(msg) == null, "state is not a request");

        System.out.println("== console filter");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Steve issued server command: /login secret"), "login hidden");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Steve issued server command: /L secret"), "alias hidden (case)");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Admin issued server command: /veylock setpassword Bob pw"), "admin setpassword hidden");
        check(!com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Steve issued server command: /spawn"), "normal command visible");
        check(!com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Steve joined the game"), "normal line visible");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Steve issued server command: /2fa off app Secret1"), "two-factor codes hidden");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("[connected player] +Steve (/1.2.3.4:5) -> executed command /veylock:login secret"), "Velocity: login hidden");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("Admin issued server command: /vlock import authme mysql host 3306 db user pw"), "database password hidden");
        check(com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("+Waiting issued server command: /giris secret"), "waiting players: every command hidden (own aliases)");
        check(!com.unknownofc.veylock.common.LogFilterTestAccess.sensitive("[connected player] +Steve (/1.2.3.4:5) -> executed command /server lobby"), "Velocity: normal command visible");

        System.out.println("\nRESULT: passed=" + CoreTests.passed + " failed=" + CoreTests.failed);
        System.exit(CoreTests.failed == 0 ? 0 : 1);
    }
}
