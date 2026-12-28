// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.discord;

import com.unknownofc.veylock.core.net.Web;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public final class DiscordTransport {
    private static final int CONNECT_MS = 15_000;
    private static final int SILENT_MS = 150_000;
    private static final int GOODBYE_MS = 5_000;
    private static final int MAX_HEADER = 16_384;
    private static final int MAX_MESSAGE = 16 * 1024 * 1024;
    private static final String ACCEPT = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final SecureRandom RANDOM = new SecureRandom();

    private DiscordTransport() {
    }

    public static DiscordBot.Transport create() {
        Web web = new Web(10, null);
        return new DiscordBot.Transport() {
            @Override
            public void connect(String url, DiscordBot.SocketListener listener) {
                Thread t = new Thread(() -> new Link(URI.create(url), listener).run(), "Veylock-Discord-Socket");
                t.setDaemon(true);
                t.start();
            }

            @Override
            public CompletableFuture<DiscordBot.HttpReply> request(String method, String path, String jsonBody, String authorization) {
                return web.send(method, DiscordBot.API + path, 15, jsonBody, "User-Agent", DiscordBot.AGENT, "Content-Type", "application/json", "Authorization", authorization)
                        .thenApply(r -> new DiscordBot.HttpReply(r.status(), r.body()));
            }
        };
    }

    private static final class Link implements DiscordBot.Socket {
        private final URI uri;
        private final DiscordBot.SocketListener listener;
        private java.net.Socket socket;
        private DataInputStream in;
        private OutputStream out;
        private boolean closing;

        Link(URI uri, DiscordBot.SocketListener listener) {
            this.uri = uri;
            this.listener = listener;
        }

        void run() {
            try {
                open();
                listener.onOpen(this);
                read();
            } catch (EOFException e) {
                listener.onClosed(1006, "");
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                listener.onError(e);
            } finally {
                quit();
            }
        }

        private void open() throws IOException, GeneralSecurityException {
            boolean secure = !"ws".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : secure ? 443 : 80;
            java.net.Socket plain = new java.net.Socket();
            socket = plain;
            plain.setTcpNoDelay(true);
            plain.setSoTimeout(CONNECT_MS);
            plain.connect(new InetSocketAddress(host, port), CONNECT_MS);
            if (secure) {
                SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
                SSLParameters p = tls.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(p);
                tls.startHandshake();
                socket = tls;
            }
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 16_384));
            out = socket.getOutputStream();
            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            String key = Base64.getEncoder().encodeToString(nonce);
            String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath()) + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            String hello = "GET " + path + " HTTP/1.1\r\nHost: " + host + (uri.getPort() > 0 ? ":" + port : "") + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + key
                    + "\r\nSec-WebSocket-Version: 13\r\nUser-Agent: " + DiscordBot.AGENT + "\r\n\r\n";
            out.write(hello.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String[] lines = header().split("\r\n");
            if (!lines[0].matches("HTTP/1\\.[01] 101( .*)?")) throw new IOException("The gateway answered " + lines[0]);
            String expected = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + ACCEPT).getBytes(StandardCharsets.US_ASCII)));
            String accept = null;
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim().toLowerCase(Locale.ROOT).equals("sec-websocket-accept")) accept = line.substring(colon + 1).trim();
            }
            if (!expected.equals(accept)) throw new IOException("The gateway did not accept the WebSocket");
            socket.setSoTimeout(SILENT_MS);
        }

        private String header() throws IOException {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            int matched = 0;
            while (matched < 4) {
                int b = in.readUnsignedByte();
                text.write(b);
                matched = b == (matched % 2 == 0 ? '\r' : '\n') ? matched + 1 : b == '\r' ? 1 : 0;
                if (text.size() > MAX_HEADER) throw new IOException("The gateway's answer is too long");
            }
            return new String(text.toByteArray(), StandardCharsets.ISO_8859_1);
        }

        private void read() throws IOException {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            boolean text = false;
            while (true) {
                int first = in.readUnsignedByte();
                int second = in.readUnsignedByte();
                int opcode = first & 15;
                boolean last = (first & 128) != 0;
                long length = second & 127;
                if (length == 126) length = in.readUnsignedShort();
                else if (length == 127) length = in.readLong();
                if ((second & 128) != 0 || length < 0 || length + message.size() > MAX_MESSAGE || opcode >= 8 && (length > 125 || !last)) {
                    throw new IOException("The gateway sent a broken frame");
                }
                byte[] data = new byte[(int) length];
                in.readFully(data);
                switch (opcode) {
                    case 0:
                    case 1:
                    case 2:
                        if (opcode != 0) {
                            message.reset();
                            text = opcode == 1;
                        }
                        message.write(data, 0, data.length);
                        if (!last) break;
                        if (text) listener.onText(new String(message.toByteArray(), StandardCharsets.UTF_8));
                        message.reset();
                        break;
                    case 8:
                        int code = data.length >= 2 ? (data[0] & 255) << 8 | data[1] & 255 : 1005;
                        String reason = data.length > 2 ? new String(data, 2, data.length - 2, StandardCharsets.UTF_8) : "";
                        goodbye(data.length >= 2 ? code : 1000, "");
                        listener.onClosed(code, reason);
                        return;
                    case 9:
                        frame(10, data);
                        break;
                    default:
                        break;
                }
            }
        }

        private synchronized void frame(int opcode, byte[] data) throws IOException {
            if (closing) return;
            ByteArrayOutputStream f = new ByteArrayOutputStream(data.length + 14);
            f.write(128 | opcode);
            if (data.length < 126) {
                f.write(128 | data.length);
            } else if (data.length < 65_536) {
                f.write(128 | 126);
                f.write(data.length >>> 8);
                f.write(data.length);
            } else {
                f.write(128 | 127);
                for (int shift = 56; shift >= 0; shift -= 8) f.write((int) ((long) data.length >>> shift));
            }
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            f.write(mask, 0, 4);
            for (int i = 0; i < data.length; i++) f.write(data[i] ^ mask[i & 3]);
            out.write(f.toByteArray());
            out.flush();
        }

        private void goodbye(int code, String reason) throws IOException {
            byte[] text = reason.getBytes(StandardCharsets.UTF_8);
            byte[] data = new byte[Math.min(125, 2 + text.length)];
            data[0] = (byte) (code >>> 8);
            data[1] = (byte) code;
            System.arraycopy(text, 0, data, 2, data.length - 2);
            frame(8, data);
            synchronized (this) {
                closing = true;
            }
            socket.setSoTimeout(GOODBYE_MS);
        }

        @Override
        public void send(String text) {
            try {
                frame(1, text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                quit();
            }
        }

        @Override
        public void close(int code, String reason) {
            try {
                goodbye(code, reason == null ? "" : reason);
            } catch (IOException e) {
                quit();
            }
        }

        private void quit() {
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
