// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.crypto;

import java.nio.charset.StandardCharsets;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public final class TotpVectors {
    private TotpVectors() {
    }

    public static void run() {
        byte[] key = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        long[] times = {59L, 1111111109L, 1111111111L, 1234567890L, 2000000000L, 20000000000L};
        String[] codes = {"94287082", "07081804", "14050471", "89005924", "69279037", "65353130"};
        for (int i = 0; i < times.length; i++) check(Totp.code(key, times[i] / 30, 8).equals(codes[i]), "RFC 6238 vector at " + times[i]);
        String[][] b32 = {{"", ""}, {"f", "MY"}, {"fo", "MZXQ"}, {"foo", "MZXW6"}, {"foob", "MZXW6YQ"}, {"fooba", "MZXW6YTB"}, {"foobar", "MZXW6YTBOI"}};
        boolean ok = true;
        for (String[] p : b32) {
            ok &= Totp.base32(p[0].getBytes(StandardCharsets.US_ASCII)).equals(p[1]);
            ok &= new String(Totp.fromBase32(p[1].toLowerCase() + "=="), StandardCharsets.US_ASCII).equals(p[0]);
        }
        check(ok, "RFC 4648 base32 vectors, both ways");
        long now = 1_700_000_000_000L, step = Totp.step(now);
        check(Totp.match(key, Totp.code(key, step), now, 0) == step, "current code");
        check(Totp.match(key, Totp.code(key, step - 1), now, 0) == step - 1 && Totp.match(key, Totp.code(key, step + 1), now, 0) == step + 1, "one step of clock difference is fine");
        check(Totp.match(key, Totp.code(key, step - 2), now, 0) < 0 && Totp.match(key, Totp.code(key, step + 2), now, 0) < 0, "older or later codes are refused");
        check(Totp.match(key, Totp.code(key, step), now, step) < 0, "a used code is refused");
        String c = Totp.code(key, step);
        check(Totp.match(key, c.substring(0, 3) + " " + c.substring(3), now, 0) == step, "spaces are fine");
        check(Totp.match(key, null, now, 0) < 0 && Totp.match(key, "", now, 0) < 0 && Totp.match(key, "12345", now, 0) < 0 && Totp.match(key, "abcdef", now, 0) < 0, "junk is refused");
        String s = Totp.newSecret();
        check(s.length() == 32 && Totp.fromBase32(s).length == 20 && !s.equals(Totp.newSecret()), "new secrets have 160 random bits");
        check(Totp.uri("My: Server", "+Ali", "ABC").equals("otpauth://totp/My%3A%20Server:%2BAli?secret=ABC&issuer=My%3A%20Server"), "setup link is encoded");
    }
}
