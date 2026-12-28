// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.net;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public final class NetTests {
    private NetTests() {
    }

    public static void run() throws Exception {
        List<String> asked = new ArrayList<>();
        LeakedPasswords l = new LeakedPasswords(prefix -> {
            asked.add(prefix);
            return CompletableFuture.completedFuture("1D2DA4053E34E76F6576ED1DA63134B5E2A:2\r\n1E4C9B93F3F0682250B6CF8331B7EE68FD8:52256179\r\n"
                    + "00000000000000000000000000000000000:0\r\n");
        });
        check(l.apply("password").get(), "leaks: a known password is found");
        check(asked.equals(List.of("5BAA6")), "leaks: only 5 characters of the hash are sent");
        check(!l.apply("Tr0ub4dor&3xyz").get(), "leaks: an unknown password passes");
        LeakedPasswords padded = new LeakedPasswords((java.util.function.Function<String, CompletableFuture<String>>) prefix -> CompletableFuture.completedFuture(LeakedPasswords.sha1("password").substring(5) + ":0\r\n"));
        check(!padded.apply("password").get(), "leaks: padding lines are ignored");

        AtomicInteger calls = new AtomicInteger();
        String[] body = {"{\"tag_name\":\"v1.2.0\",\"prerelease\":false}"};
        UpdateChecker u = new UpdateChecker("1.1.0", Runnable::run, () -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(body[0]);
        });
        check("1.2.0".equals(u.tick(1000).get()) && "1.2.0".equals(u.newer()), "updates: a newer version is found");
        check(u.tick(2000) == null && calls.get() == 1, "updates: asked twice a day only");
        check(u.tick(1000 + 13 * 3_600_000L).get() == null && calls.get() == 2, "updates: the same version is announced once");
        for (String b : new String[]{"{\"tag_name\":\"v1.1.0\"}", "{\"tag_name\":\"v1.0.9\"}", "{\"tag_name\":\"v2.0.0\",\"prerelease\":true}", "{\"tag_name\":\"<red>9.9\"}", "{}", "oops", null}) {
            UpdateChecker q = new UpdateChecker("1.1.0", Runnable::run, () -> CompletableFuture.completedFuture(b));
            check(q.tick(1).get() == null && q.newer() == null, "updates: nothing announced for " + b);
        }
        UpdateChecker down = new UpdateChecker("1.1.0", Runnable::run, () -> CompletableFuture.failedFuture(new java.io.IOException("down")));
        check(down.tick(1).get() == null, "updates: no connection, no problem");
        check(UpdateChecker.compare("1.10.0", "1.9.9") > 0 && UpdateChecker.compare("1.1", "1.1.0") == 0 && UpdateChecker.compare("1.1.0", "1.1.1") < 0, "updates: versions are compared as numbers");
        web();
    }

    private static void web() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        List<String> seen = new ArrayList<>();
        server.createContext("/", x -> {
            String path = x.getRequestURI().getPath();
            String sent = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen.add(x.getRequestMethod() + " " + path + " " + x.getRequestHeaders().getFirst("X-Test") + " " + sent);
            int status = path.equals("/missing") ? 404 : path.equals("/empty") ? 204 : path.equals("/moved") ? 302 : path.equals("/broken") ? 500 : 200;
            byte[] answer = (path.equals("/echo") ? sent : "status " + status).getBytes(StandardCharsets.UTF_8);
            if (status == 302) x.getResponseHeaders().add("Location", "/ok");
            x.sendResponseHeaders(status, status == 204 ? -1 : answer.length);
            if (status != 204) x.getResponseBody().write(answer);
            x.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        Web web = new Web(3, null);
        check(web.send("GET", url + "/ok", 5, null, "X-Test", "a", "X-None", null).get().equals(new Web.Reply(200, "status 200")) && seen.contains("GET /ok a "), "web: a page and a header");
        check(web.send("GET", url + "/missing", 5, null).get().equals(new Web.Reply(404, "status 404")), "web: errors keep their text");
        check(web.send("GET", url + "/broken", 5, null).get().status() == 500, "web: a broken server");
        check(web.send("DELETE", url + "/empty", 5, null).get().equals(new Web.Reply(204, "")), "web: no content");
        check(web.send("GET", url + "/moved", 5, null).get().equals(new Web.Reply(200, "status 200")), "web: follows a redirect");
        String text = "{\"a\":\"\u0633\u0644\u0627\u0645\"}";
        check(web.send("PUT", url + "/echo", 5, text).get().body().equals(text) && web.send("POST", url + "/echo", 5, text).get().body().equals(text), "web: sends and reads UTF-8");
        try (InputStream in = web.open(url + "/ok", 5)) {
            check(new String(in.readAllBytes(), StandardCharsets.UTF_8).equals("status 200"), "web: a download");
        }
        boolean failed = false;
        try {
            web.open(url + "/missing", 5).close();
        } catch (IOException e) {
            failed = true;
        }
        check(failed, "web: a missing download is an error");
        server.stop(0);
        try {
            web.send("GET", url + "/ok", 5, null).get();
            failed = false;
        } catch (ExecutionException e) {
            failed = e.getCause() instanceof IOException;
        }
        check(failed, "web: no connection is an error");
    }
}
