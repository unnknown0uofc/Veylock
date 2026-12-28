// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.crypto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class SecretBox {
    private static final String PREFIX = "v1:";
    private static final int NONCE = 12;

    private final byte[] encryptionKey;
    private final byte[] macKey;
    private final SecureRandom random = new SecureRandom();

    public SecretBox(byte[] master) {
        if (master.length < 32) throw new IllegalArgumentException("key too short");
        this.encryptionKey = Arrays.copyOf(hmac(master, "veylock encryption".getBytes(StandardCharsets.UTF_8)), 16);
        this.macKey = hmac(master, "veylock codes".getBytes(StandardCharsets.UTF_8));
    }

    public static SecretBox load(Path file) throws IOException {
        if (Files.exists(file)) {
            String hex = Files.readString(file, StandardCharsets.UTF_8).trim();
            try {
                byte[] key = HexFormat.of().parseHex(hex);
                if (key.length >= 32) return new SecretBox(key);
            } catch (IllegalArgumentException ignored) {
            }
            throw new IOException(file.getFileName() + " is damaged: restore it from a backup (it protects the two-factor secrets), or delete it to start with a new one");
        }
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.writeString(file, HexFormat.of().formatHex(key) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        ownerOnly(file);
        return new SecretBox(key);
    }

    public static void ownerOnly(Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
        }
    }

    public String seal(String plain) {
        byte[] nonce = new byte[NONCE];
        random.nextBytes(nonce);
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, nonce));
            byte[] body = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = Arrays.copyOf(nonce, nonce.length + body.length);
            System.arraycopy(body, 0, out, nonce.length, body.length);
            return PREFIX + Base64.getEncoder().withoutPadding().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM unavailable", e);
        }
    }

    public String open(String sealed) {
        if (sealed == null || !sealed.startsWith(PREFIX)) return null;
        try {
            byte[] in = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
            if (in.length <= NONCE) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, in, 0, NONCE));
            return new String(c.doFinal(in, NONCE, in.length - NONCE), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;
        }
    }

    public String fingerprint(String text) {
        return HexFormat.of().formatHex(hmac(macKey, text.getBytes(StandardCharsets.UTF_8)), 0, 16);
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
