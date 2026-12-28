// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.discord;

import com.unknownofc.veylock.core.net.Web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

public final class DiscordTransport {
    private DiscordTransport() {
    }

    public static DiscordBot.Transport create() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        Web web = new Web(10, null);
        return new DiscordBot.Transport() {
            @Override
            public void connect(String url, DiscordBot.SocketListener l) {
                client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(URI.create(url), new WebSocket.Listener() {
                    private final StringBuilder buffer = new StringBuilder();

                    @Override
                    public void onOpen(WebSocket ws) {
                        l.onOpen(new DiscordBot.Socket() {
                            private CompletableFuture<WebSocket> last = CompletableFuture.completedFuture(ws);

                            @Override
                            public synchronized void send(String text) {
                                last = last.thenCompose(w -> w.sendText(text, true)).exceptionally(e -> ws);
                            }

                            @Override
                            public synchronized void close(int code, String reason) {
                                last = last.thenCompose(w -> w.sendClose(code, reason)).exceptionally(e -> {
                                    ws.abort();
                                    return ws;
                                });
                            }
                        });
                        ws.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        buffer.append(data);
                        if (last) {
                            String text = buffer.toString();
                            buffer.setLength(0);
                            l.onText(text);
                        }
                        ws.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                        ws.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                        l.onClosed(statusCode, reason);
                        return null;
                    }

                    @Override
                    public void onError(WebSocket ws, Throwable error) {
                        l.onError(error);
                    }
                }).exceptionally(e -> {
                    l.onError(e);
                    return null;
                });
            }

            @Override
            public CompletableFuture<DiscordBot.HttpReply> request(String method, String path, String jsonBody, String authorization) {
                return web.send(method, DiscordBot.API + path, 15, jsonBody, "User-Agent", DiscordBot.AGENT, "Content-Type", "application/json", "Authorization", authorization)
                        .thenApply(r -> new DiscordBot.HttpReply(r.status(), r.body()));
            }
        };
    }
}
