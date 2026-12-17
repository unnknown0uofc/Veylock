// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.mail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public final class SmtpMailer {
    public enum Security { SSL, STARTTLS, NONE }

    public record Config(String host, int port, Security security, String username, String password,
                         String fromAddress, String fromName, int timeoutMillis) {
    }

    public static final class SmtpException extends IOException {
        public SmtpException(String message) {
            super(message);
        }
    }

    private final Config config;
    private final SSLSocketFactory sslFactory;
    private final SecureRandom random = new SecureRandom();

    public SmtpMailer(Config config) {
        this(config, (SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    public SmtpMailer(Config config, SSLSocketFactory sslFactory) {
        this.config = config;
        this.sslFactory = sslFactory;
    }

    private static final class Conn implements AutoCloseable {
        Socket socket;
        BufferedReader in;
        OutputStream out;

        void attach(Socket s) throws IOException {
            socket = s;
            in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            out = s.getOutputStream();
        }

        @Override
        public void close() {
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    public void send(String to, String subject, String body) throws IOException {
        if (!isSafeAddress(to)) throw new SmtpException("invalid recipient");
        if (!isSafeAddress(config.fromAddress())) throw new SmtpException("invalid from-address");
        try (Conn c = new Conn()) {
            Socket raw;
            if (config.security() == Security.SSL) {
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket();
                ssl.connect(new InetSocketAddress(config.host(), config.port()), config.timeoutMillis());
                ssl.setSoTimeout(config.timeoutMillis());
                verifyHost(ssl);
                ssl.startHandshake();
                raw = ssl;
            } else {
                raw = new Socket();
                raw.connect(new InetSocketAddress(config.host(), config.port()), config.timeoutMillis());
                raw.setSoTimeout(config.timeoutMillis());
            }
            c.attach(raw);
            expect(c, 220);
            List<String> caps = ehlo(c);
            if (config.security() == Security.STARTTLS) {
                if (!has(caps, "STARTTLS")) throw new SmtpException("server does not offer STARTTLS");
                command(c, "STARTTLS", 220);
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket(c.socket, config.host(), config.port(), true);
                ssl.setSoTimeout(config.timeoutMillis());
                verifyHost(ssl);
                ssl.startHandshake();
                c.attach(ssl);
                caps = ehlo(c);
            }
            if (config.username() != null && !config.username().isEmpty()) auth(c, caps);
            command(c, "MAIL FROM:<" + config.fromAddress() + ">", 250);
            command(c, "RCPT TO:<" + to + ">", 250, 251);
            command(c, "DATA", 354);
            write(c, message(to, subject, body));
            write(c, ".\r\n");
            expect(c, 250);
            try {
                command(c, "QUIT", 221);
            } catch (IOException ignored) {
            }
        }
    }

    private void verifyHost(SSLSocket ssl) {
        SSLParameters params = ssl.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(params);
    }

    private List<String> ehlo(Conn c) throws IOException {
        write(c, "EHLO veylock\r\n");
        return expect(c, 250);
    }

    private static boolean has(List<String> caps, String word) {
        for (String line : caps) {
            String u = line.toUpperCase(Locale.ROOT);
            if (u.equals(word) || u.startsWith(word + " ")) return true;
        }
        return false;
    }

    private static boolean authHas(List<String> caps, String mech) {
        for (String line : caps) {
            String u = line.toUpperCase(Locale.ROOT).replace('=', ' ');
            if (u.startsWith("AUTH ")) {
                for (String m : u.substring(5).trim().split("\\s+")) if (m.equals(mech)) return true;
            }
        }
        return false;
    }

    private void auth(Conn c, List<String> caps) throws IOException {
        Base64.Encoder b64 = Base64.getEncoder();
        if (authHas(caps, "PLAIN")) {
            String token = "\0" + config.username() + "\0" + config.password();
            command(c, "AUTH PLAIN " + b64.encodeToString(token.getBytes(StandardCharsets.UTF_8)), 235);
        } else if (authHas(caps, "LOGIN")) {
            command(c, "AUTH LOGIN", 334);
            command(c, b64.encodeToString(config.username().getBytes(StandardCharsets.UTF_8)), 334);
            command(c, b64.encodeToString(config.password().getBytes(StandardCharsets.UTF_8)), 235);
        } else {
            throw new SmtpException("server offers no supported login method (PLAIN/LOGIN)");
        }
    }

    private String message(String to, String subject, String body) {
        String domain = config.fromAddress().substring(config.fromAddress().indexOf('@') + 1);
        StringBuilder m = new StringBuilder();
        String fromName = config.fromName() == null ? "" : config.fromName().replaceAll("[\\r\\n\"]", "");
        m.append("From: ").append(fromName.isEmpty() ? "" : encodeWord(fromName) + " ").append('<').append(config.fromAddress()).append(">\r\n");
        m.append("To: <").append(to).append(">\r\n");
        m.append("Subject: ").append(encodeWord(subject.replaceAll("[\\r\\n]", " "))).append("\r\n");
        m.append("Date: ").append(DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now())).append("\r\n");
        byte[] id = new byte[12];
        random.nextBytes(id);
        m.append("Message-ID: <").append(HexFormat.of().formatHex(id)).append('@').append(domain).append(">\r\n");
        m.append("MIME-Version: 1.0\r\n");
        m.append("Content-Type: text/plain; charset=UTF-8\r\n");
        m.append("Content-Transfer-Encoding: base64\r\n\r\n");
        String encoded = Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(body.replace("\r\n", "\n").replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));
        m.append(encoded).append("\r\n");
        return m.toString();
    }

    private static String encodeWord(String text) {
        boolean ascii = text.chars().allMatch(ch -> ch >= 32 && ch < 127);
        if (ascii) return text;
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    public static boolean isSafeAddress(String address) {
        if (address == null || address.length() > 254) return false;
        return address.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");
    }

    private void command(Conn c, String line, int... ok) throws IOException {
        write(c, line + "\r\n");
        expect(c, ok);
    }

    private static void write(Conn c, String text) throws IOException {
        c.out.write(text.getBytes(StandardCharsets.UTF_8));
        c.out.flush();
    }

    private static List<String> expect(Conn c, int... ok) throws IOException {
        List<String> lines = new ArrayList<>();
        String line;
        int code;
        do {
            line = c.in.readLine();
            if (line == null) throw new SmtpException("connection closed by the mail server");
            if (line.length() < 3) throw new SmtpException("bad reply from the mail server");
            try {
                code = Integer.parseInt(line.substring(0, 3));
            } catch (NumberFormatException e) {
                throw new SmtpException("bad reply from the mail server");
            }
            lines.add(line.length() > 4 ? line.substring(4) : "");
        } while (line.length() > 3 && line.charAt(3) == '-');
        for (int o : ok) if (o == code) return lines;
        throw new SmtpException("mail server answered " + line);
    }
}
