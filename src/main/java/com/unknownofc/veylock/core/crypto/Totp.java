// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.crypto;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Totp {
    public static final int DIGITS = 6;
    public static final long STEP_MILLIS = 30_000L;
    private static final int WINDOW = 1;
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private Totp() {
    }

    public static String newSecret() {
        byte[] b = new byte[20];
        new SecureRandom().nextBytes(b);
        return base32(b);
    }

    public static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = buffer << 8 | b & 0xff;
            bits += 8;
            while (bits >= 5) {
                sb.append(ALPHABET.charAt(buffer >> bits - 5 & 31));
                bits -= 5;
            }
        }
        if (bits > 0) sb.append(ALPHABET.charAt(buffer << 5 - bits & 31));
        return sb.toString();
    }

    public static byte[] fromBase32(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toUpperCase(text.charAt(i));
            if (c == ' ' || c == '-' || c == '=') continue;
            int v = ALPHABET.indexOf(c);
            if (v < 0) throw new IllegalArgumentException("not base32");
            buffer = buffer << 5 | v;
            bits += 5;
            if (bits >= 8) {
                out.write(buffer >> bits - 8 & 0xff);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    public static String code(byte[] key, long step) {
        return code(key, step, DIGITS);
    }

    static String code(byte[] key, long step, int digits) {
        byte[] h;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            h = mac.doFinal(ByteBuffer.allocate(8).putLong(0, step).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA1 unavailable", e);
        }
        int o = h[h.length - 1] & 15;
        int bin = (h[o] & 0x7f) << 24 | (h[o + 1] & 0xff) << 16 | (h[o + 2] & 0xff) << 8 | h[o + 3] & 0xff;
        int mod = 1;
        for (int i = 0; i < digits; i++) mod *= 10;
        return String.format(Locale.ROOT, "%0" + digits + "d", bin % mod);
    }

    public static long step(long nowMillis) {
        return Math.floorDiv(nowMillis, STEP_MILLIS);
    }

    public static long match(byte[] key, String typed, long nowMillis, long lastUsedStep) {
        if (typed == null) return -1;
        String clean = typed.replace(" ", "").replace("-", "");
        if (clean.length() != DIGITS) return -1;
        byte[] given = clean.getBytes(StandardCharsets.UTF_8);
        long current = step(nowMillis);
        long found = -1;
        for (long s = current - WINDOW; s <= current + WINDOW; s++) {
            boolean same = MessageDigest.isEqual(code(key, s).getBytes(StandardCharsets.UTF_8), given);
            if (same && s > lastUsedStep && found < 0) found = s;
        }
        return found;
    }

    public static String uri(String issuer, String account, String secret) {
        String i = encode(issuer);
        return "otpauth://totp/" + i + ":" + encode(account) + "?secret=" + secret + "&issuer=" + i;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
