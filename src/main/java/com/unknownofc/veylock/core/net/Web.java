// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.net;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class Web {
    public record Reply(int status, String body) {
    }

    private final HttpClient client;

    public Web(int connectSeconds, Executor executor) {
        HttpClient.Builder b = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectSeconds)).followRedirects(HttpClient.Redirect.NORMAL);
        if (executor != null) b.executor(executor);
        client = b.build();
    }

    private static HttpRequest request(String method, String url, int seconds, String body, String... headers) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(seconds))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        for (int i = 0; i + 1 < headers.length; i += 2) if (headers[i + 1] != null) b.header(headers[i], headers[i + 1]);
        return b.build();
    }

    public CompletableFuture<Reply> send(String method, String url, int seconds, String body, String... headers) {
        return client.sendAsync(request(method, url, seconds, body, headers), HttpResponse.BodyHandlers.ofString())
                .thenApply(r -> new Reply(r.statusCode(), r.body() == null ? "" : r.body()));
    }

    public InputStream open(String url, int seconds) throws IOException, InterruptedException {
        HttpResponse<InputStream> r = client.send(request("GET", url, seconds, null), HttpResponse.BodyHandlers.ofInputStream());
        if (r.statusCode() == 200) return r.body();
        r.body().close();
        throw new IOException("HTTP " + r.statusCode());
    }
}
