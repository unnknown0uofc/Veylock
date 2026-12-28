// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.net;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

public final class LeakedPasswords implements Function<String, CompletableFuture<Boolean>> {
    private static final String RANGE = "https://api.pwnedpasswords.com/range/";

    private final Function<String, CompletableFuture<String>> ranges;

    public LeakedPasswords(Executor executor) {
        Web web = new Web(3, executor);
        this.ranges = prefix -> web.send("GET", RANGE + prefix, 4, null, "User-Agent", "Veylock", "Add-Padding", "true").thenApply(r -> r.status() == 200 ? r.body() : "");
    }

    LeakedPasswords(Function<String, CompletableFuture<String>> ranges) {
        this.ranges = ranges;
    }

    static String sha1(String password) {
        try {
            return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-1").digest(password.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public CompletableFuture<Boolean> apply(String password) {
        String hash = sha1(password);
        String rest = hash.substring(5);
        return ranges.apply(hash.substring(0, 5)).thenApply(body -> {
            for (String line : body.split("\n")) {
                int colon = line.indexOf(':');
                if (colon != rest.length() || !line.substring(0, colon).toUpperCase(Locale.ROOT).equals(rest)) continue;
                return !line.substring(colon + 1).trim().equals("0");
            }
            return false;
        });
    }
}
