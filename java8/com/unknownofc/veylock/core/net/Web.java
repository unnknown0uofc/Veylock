// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

public final class Web {
    private static final int MAX_BODY = 4 * 1024 * 1024;

    public record Reply(int status, String body) {
    }

    private final int connectMs;
    private final Executor executor;

    public Web(int connectSeconds, Executor executor) {
        this.connectMs = connectSeconds * 1000;
        this.executor = executor != null ? executor : task -> {
            Thread t = new Thread(task, "Veylock-Web");
            t.setDaemon(true);
            t.start();
        };
    }

    private HttpURLConnection connect(String method, String url, int seconds, String... headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(seconds * 1000);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        for (int i = 0; i + 1 < headers.length; i += 2) if (headers[i + 1] != null) c.setRequestProperty(headers[i], headers[i + 1]);
        return c;
    }

    public CompletableFuture<Reply> send(String method, String url, int seconds, String body, String... headers) {
        CompletableFuture<Reply> out = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    out.complete(exchange(method, url, seconds, body, headers));
                } catch (IOException | RuntimeException e) {
                    out.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            out.completeExceptionally(e);
        }
        return out;
    }

    private Reply exchange(String method, String url, int seconds, String body, String... headers) throws IOException {
        HttpURLConnection c = connect(method, url, seconds, headers);
        if (body != null) {
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream to = c.getOutputStream()) {
                to.write(data);
            }
        }
        int status = c.getResponseCode();
        InputStream from = status >= 400 ? c.getErrorStream() : c.getInputStream();
        if (from == null) return new Reply(status, "");
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (InputStream in = from) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                text.write(buf, 0, n);
                if (text.size() > MAX_BODY) throw new IOException("The answer is too long");
            }
        }
        return new Reply(status, new String(text.toByteArray(), StandardCharsets.UTF_8));
    }

    public InputStream open(String url, int seconds) throws IOException, InterruptedException {
        HttpURLConnection c = connect("GET", url, seconds);
        int status = c.getResponseCode();
        if (status == 200) return c.getInputStream();
        c.disconnect();
        throw new IOException("HTTP " + status);
    }
}
