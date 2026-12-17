// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

public final class BCrypt {
    private static final int BCRYPT_SALT_LEN = 16;
    private static final int BLOWFISH_NUM_ROUNDS = 16;
    private static final int[] BF_CRYPT_CIPHERTEXT = {
            0x4f727068, 0x65616e42, 0x65686f6c, 0x64657253, 0x63727944, 0x6f756274
    };
    private static final char[] BASE64_CODE =
            "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
    private static final byte[] INDEX_64 = new byte[128];

    static {
        java.util.Arrays.fill(INDEX_64, (byte) -1);
        for (int i = 0; i < BASE64_CODE.length; i++) {
            INDEX_64[BASE64_CODE[i]] = (byte) i;
        }
    }

    private final int[] p = new int[18];
    private final int[] s = new int[1024];

    private BCrypt() {
    }

    public static String gensalt(int logRounds, SecureRandom random) {
        if (logRounds < 4 || logRounds > 31) throw new IllegalArgumentException("Bad number of rounds");
        byte[] rnd = new byte[BCRYPT_SALT_LEN];
        random.nextBytes(rnd);
        StringBuilder sb = new StringBuilder(29);
        sb.append("$2a$");
        if (logRounds < 10) sb.append('0');
        sb.append(logRounds).append('$');
        encodeBase64(rnd, rnd.length, sb);
        return sb.toString();
    }

    public static String hashpw(String password, String salt) {
        byte[] passwordBytes = password.getBytes(StandardCharsets.UTF_8);
        return hashpw(passwordBytes, salt);
    }

    public static boolean checkpw(String plaintext, String hashed) {
        if (hashed == null || !isBCrypt(hashed)) return false;
        String computed;
        try {
            computed = hashpw(plaintext, hashed);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(computed.getBytes(StandardCharsets.UTF_8), hashed.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isBCrypt(String hash) {
        return hash != null && hash.length() == 60 && hash.charAt(0) == '$' && hash.charAt(1) == '2'
                && (hash.charAt(2) == 'a' || hash.charAt(2) == 'b' || hash.charAt(2) == 'y') && hash.charAt(3) == '$';
    }

    public static int costOf(String hash) {
        if (!isBCrypt(hash)) return -1;
        try {
            return Integer.parseInt(hash.substring(4, 6));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String hashpw(byte[] passwordBytes, String salt) {
        if (salt.length() < 28 || salt.charAt(0) != '$' || salt.charAt(1) != '2') {
            throw new IllegalArgumentException("Invalid salt version");
        }
        char minor = salt.charAt(2);
        int off;
        if (minor == '$') {
            minor = 0;
            off = 3;
        } else {
            if ((minor != 'a' && minor != 'b' && minor != 'y') || salt.charAt(3) != '$') {
                throw new IllegalArgumentException("Invalid salt revision");
            }
            off = 4;
        }
        if (salt.charAt(off + 2) > '$') throw new IllegalArgumentException("Missing salt rounds");
        int rounds = Integer.parseInt(salt.substring(off, off + 2));
        if (rounds < 4 || rounds > 31) throw new IllegalArgumentException("Bad number of rounds");
        String realSalt = salt.substring(off + 3, off + 25);

        int keyLen = Math.min(passwordBytes.length + (minor >= 'a' ? 1 : 0), 72);
        byte[] key = new byte[keyLen];
        System.arraycopy(passwordBytes, 0, key, 0, Math.min(passwordBytes.length, keyLen));

        byte[] saltBytes = decodeBase64(realSalt, BCRYPT_SALT_LEN);
        BCrypt b = new BCrypt();
        byte[] hashed = b.cryptRaw(key, saltBytes, rounds);

        StringBuilder rs = new StringBuilder(60);
        rs.append("$2");
        if (minor >= 'a') rs.append(minor);
        rs.append('$');
        if (rounds < 10) rs.append('0');
        rs.append(rounds).append('$');
        encodeBase64(saltBytes, saltBytes.length, rs);
        encodeBase64(hashed, BF_CRYPT_CIPHERTEXT.length * 4 - 1, rs);
        return rs.toString();
    }

    private byte[] cryptRaw(byte[] password, byte[] salt, int logRounds) {
        int[] cdata = BF_CRYPT_CIPHERTEXT.clone();
        int clen = cdata.length;
        long rounds = 1L << logRounds;

        System.arraycopy(BlowfishTables.P, 0, p, 0, p.length);
        System.arraycopy(BlowfishTables.S, 0, s, 0, s.length);
        ekskey(salt, password);
        for (long i = 0; i < rounds; i++) {
            key(password);
            key(salt);
        }
        for (int i = 0; i < 64; i++) {
            for (int j = 0; j < (clen >> 1); j++) {
                encipher(cdata, j << 1);
            }
        }
        byte[] ret = new byte[clen * 4];
        for (int i = 0, j = 0; i < clen; i++) {
            ret[j++] = (byte) ((cdata[i] >> 24) & 0xff);
            ret[j++] = (byte) ((cdata[i] >> 16) & 0xff);
            ret[j++] = (byte) ((cdata[i] >> 8) & 0xff);
            ret[j++] = (byte) (cdata[i] & 0xff);
        }
        return ret;
    }

    private void encipher(int[] lr, int off) {
        int i, n, l = lr[off], r = lr[off + 1];
        l ^= p[0];
        for (i = 0; i <= BLOWFISH_NUM_ROUNDS - 2; ) {
            n = s[(l >> 24) & 0xff];
            n += s[0x100 | ((l >> 16) & 0xff)];
            n ^= s[0x200 | ((l >> 8) & 0xff)];
            n += s[0x300 | (l & 0xff)];
            r ^= n ^ p[++i];

            n = s[(r >> 24) & 0xff];
            n += s[0x100 | ((r >> 16) & 0xff)];
            n ^= s[0x200 | ((r >> 8) & 0xff)];
            n += s[0x300 | (r & 0xff)];
            l ^= n ^ p[++i];
        }
        lr[off] = r ^ p[BLOWFISH_NUM_ROUNDS + 1];
        lr[off + 1] = l;
    }

    private static int streamToWord(byte[] data, int[] offp) {
        int word = 0;
        int off = offp[0];
        for (int i = 0; i < 4; i++) {
            word = (word << 8) | (data[off] & 0xff);
            off = (off + 1) % data.length;
        }
        offp[0] = off;
        return word;
    }

    private void key(byte[] key) {
        int[] koffp = {0};
        int[] lr = {0, 0};
        for (int i = 0; i < p.length; i++) p[i] ^= streamToWord(key, koffp);
        for (int i = 0; i < p.length; i += 2) {
            encipher(lr, 0);
            p[i] = lr[0];
            p[i + 1] = lr[1];
        }
        for (int i = 0; i < s.length; i += 2) {
            encipher(lr, 0);
            s[i] = lr[0];
            s[i + 1] = lr[1];
        }
    }

    private void ekskey(byte[] data, byte[] key) {
        int[] koffp = {0};
        int[] doffp = {0};
        int[] lr = {0, 0};
        for (int i = 0; i < p.length; i++) p[i] ^= streamToWord(key, koffp);
        for (int i = 0; i < p.length; i += 2) {
            lr[0] ^= streamToWord(data, doffp);
            lr[1] ^= streamToWord(data, doffp);
            encipher(lr, 0);
            p[i] = lr[0];
            p[i + 1] = lr[1];
        }
        for (int i = 0; i < s.length; i += 2) {
            lr[0] ^= streamToWord(data, doffp);
            lr[1] ^= streamToWord(data, doffp);
            encipher(lr, 0);
            s[i] = lr[0];
            s[i + 1] = lr[1];
        }
    }

    private static void encodeBase64(byte[] d, int len, StringBuilder rs) {
        int off = 0;
        int c1, c2;
        while (off < len) {
            c1 = d[off++] & 0xff;
            rs.append(BASE64_CODE[(c1 >> 2) & 0x3f]);
            c1 = (c1 & 0x03) << 4;
            if (off >= len) {
                rs.append(BASE64_CODE[c1 & 0x3f]);
                break;
            }
            c2 = d[off++] & 0xff;
            c1 |= (c2 >> 4) & 0x0f;
            rs.append(BASE64_CODE[c1 & 0x3f]);
            c1 = (c2 & 0x0f) << 2;
            if (off >= len) {
                rs.append(BASE64_CODE[c1 & 0x3f]);
                break;
            }
            c2 = d[off++] & 0xff;
            c1 |= (c2 >> 6) & 0x03;
            rs.append(BASE64_CODE[c1 & 0x3f]);
            rs.append(BASE64_CODE[c2 & 0x3f]);
        }
    }

    private static int char64(char x) {
        if (x >= 128) return -1;
        return INDEX_64[x];
    }

    private static byte[] decodeBase64(String s, int maxolen) {
        byte[] out = new byte[maxolen];
        int off = 0, slen = s.length(), olen = 0;
        int c1, c2, c3, c4, o;
        while (off < slen - 1 && olen < maxolen) {
            c1 = char64(s.charAt(off++));
            c2 = char64(s.charAt(off++));
            if (c1 == -1 || c2 == -1) break;
            o = (c1 << 2) | ((c2 & 0x30) >> 4);
            out[olen] = (byte) o;
            if (++olen >= maxolen || off >= slen) break;
            c3 = char64(s.charAt(off++));
            if (c3 == -1) break;
            o = ((c2 & 0x0f) << 4) | ((c3 & 0x3c) >> 2);
            out[olen] = (byte) o;
            if (++olen >= maxolen || off >= slen) break;
            c4 = char64(s.charAt(off++));
            o = ((c3 & 0x03) << 6) | c4;
            out[olen] = (byte) o;
            ++olen;
        }
        if (olen != maxolen) throw new IllegalArgumentException("Invalid salt encoding");
        return out;
    }
}
