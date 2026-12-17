// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.crypto;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

public final class PasswordHasher {
    public enum Format {
        BCRYPT, AUTHME_SHA256, PBKDF2_AUTHME, PBKDF2_DJANGO, MD5_HEX, SHA1_HEX, SHA256_HEX, SHA512_HEX, UNKNOWN
    }

    private final int bcryptCost;
    private final SecureRandom random = new SecureRandom();

    public PasswordHasher(int bcryptCost) {
        this.bcryptCost = Math.max(4, Math.min(16, bcryptCost));
    }

    public int bcryptCost() {
        return bcryptCost;
    }

    public String hash(String password) {
        return BCrypt.hashpw(password, BCrypt.gensalt(bcryptCost, random));
    }

    public boolean verify(String password, String stored) {
        if (password == null || stored == null || stored.isEmpty()) return false;
        try {
            return switch (detect(stored)) {
                case BCRYPT -> BCrypt.checkpw(password, stored);
                case AUTHME_SHA256 -> verifyAuthMeSha256(password, stored);
                case PBKDF2_AUTHME -> verifyPbkdf2(password, stored, false);
                case PBKDF2_DJANGO -> verifyPbkdf2(password, stored, true);
                case MD5_HEX -> eqIgnoreCase(hex("MD5", password), stored);
                case SHA1_HEX -> eqIgnoreCase(hex("SHA-1", password), stored);
                case SHA256_HEX -> eqIgnoreCase(hex("SHA-256", password), stored);
                case SHA512_HEX -> eqIgnoreCase(hex("SHA-512", password), stored);
                case UNKNOWN -> false;
            };
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean needsRehash(String stored) {
        if (detect(stored) != Format.BCRYPT) return true;
        return BCrypt.costOf(stored) < bcryptCost;
    }

    public static Format detect(String stored) {
        if (stored == null) return Format.UNKNOWN;
        if (BCrypt.isBCrypt(stored)) return Format.BCRYPT;
        if (stored.startsWith("$SHA$")) {
            String[] p = stored.split("\\$");
            return p.length == 4 ? Format.AUTHME_SHA256 : Format.UNKNOWN;
        }
        if (stored.startsWith("pbkdf2_sha256$")) {
            String[] p = stored.split("\\$");
            if (p.length != 4) return Format.UNKNOWN;
            return isHex(p[3]) && p[3].length() >= 64 ? Format.PBKDF2_AUTHME : Format.PBKDF2_DJANGO;
        }
        if (isHex(stored)) {
            return switch (stored.length()) {
                case 32 -> Format.MD5_HEX;
                case 40 -> Format.SHA1_HEX;
                case 64 -> Format.SHA256_HEX;
                case 128 -> Format.SHA512_HEX;
                default -> Format.UNKNOWN;
            };
        }
        return Format.UNKNOWN;
    }

    private static boolean verifyAuthMeSha256(String password, String stored) {
        String[] p = stored.split("\\$");
        if (p.length != 4) return false;
        String salt = p[2];
        String computed = "$SHA$" + salt + "$" + hex("SHA-256", hex("SHA-256", password) + salt);
        return MessageDigest.isEqual(computed.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean verifyPbkdf2(String password, String stored, boolean django) {
        String[] p = stored.split("\\$");
        if (p.length != 4) return false;
        int iterations;
        try {
            iterations = Integer.parseInt(p[1]);
        } catch (NumberFormatException e) {
            return false;
        }
        if (iterations <= 0 || iterations > 5_000_000) return false;
        byte[] salt = p[2].getBytes(django ? StandardCharsets.US_ASCII : StandardCharsets.UTF_8);
        byte[] expected = django ? Base64.getDecoder().decode(p[3]) : HexFormat.of().parseHex(p[3].toLowerCase(Locale.ROOT));
        byte[] computed = pbkdf2(password, salt, iterations, expected.length);
        return MessageDigest.isEqual(computed, expected);
    }

    private static byte[] pbkdf2(String password, byte[] salt, int iterations, int keyLenBytes) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, keyLenBytes * 8);
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        }
    }

    static String hex(String algorithm, String message) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(md.digest(message.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean eqIgnoreCase(String computedLowerHex, String stored) {
        return MessageDigest.isEqual(computedLowerHex.getBytes(StandardCharsets.US_ASCII),
                stored.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    private static boolean isHex(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }
}
