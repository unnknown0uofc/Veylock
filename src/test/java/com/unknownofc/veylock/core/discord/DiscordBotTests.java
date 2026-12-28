// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.discord;

import com.unknownofc.veylock.core.auth.TestSupport;
import com.unknownofc.veylock.core.util.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static com.unknownofc.veylock.core.auth.TestSupport.check;

public class DiscordBotTests {
    static final class FakeSocket implements DiscordBot.Socket {
        final List<String> sent = new CopyOnWriteArrayList<>();
        volatile int closedWith = -1;

        @Override
        public void send(String text) {
            sent.add(text);
        }

        @Override
        public void close(int code, String reason) {
            closedWith = code;
        }
    }

    record Call(String method, String path, String body, String auth) {
    }

    static final class FakeTransport implements DiscordBot.Transport {
        final List<String> urls = new CopyOnWriteArrayList<>();
        final List<DiscordBot.SocketListener> listeners = new CopyOnWriteArrayList<>();
        final List<FakeSocket> sockets = new CopyOnWriteArrayList<>();
        final List<Call> calls = new CopyOnWriteArrayList<>();
        volatile boolean dms = true;
        volatile int messages = 200;

        @Override
        public void connect(String url, DiscordBot.SocketListener listener) {
            urls.add(url);
            listeners.add(listener);
            FakeSocket s = new FakeSocket();
            sockets.add(s);
            listener.onOpen(s);
        }

        @Override
        public CompletableFuture<DiscordBot.HttpReply> request(String method, String path, String jsonBody, String authorization) {
            calls.add(new Call(method, path, jsonBody, authorization));
            if (path.equals("/users/@me/channels")) return CompletableFuture.completedFuture(new DiscordBot.HttpReply(dms ? 200 : 403, dms ? "{\"id\":\"777777777\"}" : "{}"));
            if (path.equals("/channels/777777777/messages")) return CompletableFuture.completedFuture(new DiscordBot.HttpReply(messages, "{}"));
            return CompletableFuture.completedFuture(new DiscordBot.HttpReply(method.equals("POST") ? 204 : 200, "{}"));
        }

        DiscordBot.SocketListener last() {
            return listeners.get(listeners.size() - 1);
        }

        FakeSocket socket() {
            return sockets.get(sockets.size() - 1);
        }
    }

    static void settle(ScheduledExecutorService exec) throws Exception {
        for (int i = 0; i < 3; i++) exec.submit(() -> { }).get(5, TimeUnit.SECONDS);
        Thread.sleep(30);
    }

    static Map<String, Object> json(String s) {
        return Json.parseObject(s);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("== discord gateway bot");
        ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor();
        FakeTransport t = new FakeTransport();
        List<String> handled = new ArrayList<>();
        DiscordBot.Handler handler = new DiscordBot.Handler() {
            @Override
            public CompletableFuture<String> link(String code, String userId, String userName) {
                handled.add("link " + code + " " + userId + " " + userName);
                return CompletableFuture.completedFuture(code.equals("123456") ? "linked to **Steve**" : "invalid");
            }

            @Override
            public CompletableFuture<String> unlink(String userId, String userName) {
                handled.add("unlink " + userId);
                return CompletableFuture.completedFuture("unlinked");
            }

            @Override
            public CompletableFuture<String> button(String token, String userId, boolean approve) {
                handled.add("button " + token + " " + userId + " " + approve);
                return CompletableFuture.completedFuture(approve ? "approved" : "refused");
            }
        };
        List<DiscordBot.Command> commands = List.of(new DiscordBot.Command("link", "Link", "code", "The code"),
                new DiscordBot.Command("unlink", "Unlink", null, null));
        DiscordBot bot = new DiscordBot("TOKEN.abc.def", "222", commands, handler, t, TestSupport.log(), exec);
        bot.start();
        settle(exec);
        check(t.urls.size() == 1 && t.urls.get(0).equals(DiscordBot.GATEWAY), "bot: connects to the v10 gateway");

        t.last().onText("{\"op\":10,\"d\":{\"heartbeat_interval\":3600000}}");
        settle(exec);
        Map<String, Object> identify = json(t.socket().sent.get(0));
        @SuppressWarnings("unchecked")
        Map<String, Object> d = (Map<String, Object>) identify.get("d");
        check(((Number) identify.get("op")).intValue() == 2 && "TOKEN.abc.def".equals(d.get("token")) && ((Number) d.get("intents")).intValue() == 0,
                "bot: IDENTIFY with token and no privileged intents");

        t.last().onText("{\"op\":0,\"t\":\"READY\",\"s\":1,\"d\":{\"session_id\":\"sess1\",\"resume_gateway_url\":\"wss://resume.example\","
                + "\"application\":{\"id\":\"111\"},\"user\":{\"username\":\"VeyBot\"}}}");
        settle(exec);
        Call reg = t.calls.stream().filter(c -> c.method().equals("PUT")).findFirst().orElse(null);
        check(reg != null && reg.path().equals("/applications/111/guilds/222/commands") && "Bot TOKEN.abc.def".equals(reg.auth())
                && reg.body().contains("\"name\":\"link\"") && reg.body().contains("\"name\":\"unlink\"") && bot.connected(),
                "bot: READY -> slash commands registered on the guild");

        t.last().onText("{\"op\":0,\"t\":\"INTERACTION_CREATE\",\"s\":2,\"d\":{\"id\":\"999\",\"token\":\"itok\",\"type\":2,\"application_id\":\"111\","
                + "\"data\":{\"name\":\"link\",\"options\":[{\"name\":\"code\",\"type\":3,\"value\":\"123456\"}]},"
                + "\"member\":{\"user\":{\"id\":\"123456789012345678\",\"username\":\"alice\",\"global_name\":\"Alice\"}}}}");
        settle(exec);
        Call defer = t.calls.stream().filter(c -> c.method().equals("POST")).findFirst().orElse(null);
        Call edit = t.calls.stream().filter(c -> c.method().equals("PATCH")).findFirst().orElse(null);
        check(defer != null && defer.path().equals("/interactions/999/itok/callback") && defer.auth() == null
                && defer.body().contains("\"type\":5") && defer.body().contains("\"flags\":64"), "bot: interaction answered privately (ephemeral)");
        check(handled.contains("link 123456 123456789012345678 Alice"), "bot: /link passes code and Discord user");
        check(edit != null && edit.path().equals("/webhooks/111/itok/messages/@original") && edit.body().contains("linked to **Steve**")
                && edit.body().contains("\"parse\":[]"), "bot: reply sent without pinging anyone");

        t.last().onText("{\"op\":0,\"t\":\"INTERACTION_CREATE\",\"s\":3,\"d\":{\"id\":\"1000\",\"token\":\"itok2\",\"type\":2,"
                + "\"data\":{\"name\":\"unlink\"},\"user\":{\"id\":\"123456789012345678\",\"username\":\"alice\"}}}");
        settle(exec);
        check(handled.contains("unlink 123456789012345678"), "bot: /unlink works (also in DMs)");

        String tk = "0123456789abcdef0123456789abcdef";
        t.calls.clear();
        check(bot.askApproval("123456789012345678", "Is it you? @everyone", tk, "Yes", "No").get(5, TimeUnit.SECONDS), "bot: question sent");
        check(t.calls.size() == 2 && t.calls.get(0).body().equals("{\"recipient_id\":\"123456789012345678\"}") && t.calls.get(1).body().contains("\"parse\":[]")
                && t.calls.get(1).body().contains("\"custom_id\":\"veylock:a:" + tk + "\"") && t.calls.get(1).body().contains("\"custom_id\":\"veylock:d:" + tk + "\"")
                && "Bot TOKEN.abc.def".equals(t.calls.get(1).auth()), "bot: private message with two buttons, no pings");
        t.dms = false;
        check(!bot.askApproval("123456789012345678", "x", tk, "Yes", "No").get(5, TimeUnit.SECONDS), "bot: closed DMs are reported");
        t.dms = true;
        t.messages = 403;
        check(!bot.askApproval("123456789012345678", "x", tk, "Yes", "No").get(5, TimeUnit.SECONDS), "bot: refused message is reported");
        t.messages = 200;
        check(!bot.askApproval("12/../9", "x", tk, "Yes", "No").get(5, TimeUnit.SECONDS), "bot: strange user ids are refused");

        String press = "{\"op\":0,\"t\":\"INTERACTION_CREATE\",\"s\":3,\"d\":{\"id\":\"1001\",\"token\":\"itok3\",\"type\":3,\"application_id\":\"111\","
                + "\"data\":{\"component_type\":2,\"custom_id\":\"%s\"},\"user\":{\"id\":\"123456789012345678\",\"username\":\"alice\"}}}";
        t.calls.clear();
        t.last().onText(String.format(press, "veylock:a:" + tk));
        settle(exec);
        check(handled.contains("button " + tk + " 123456789012345678 true"), "bot: approve button");
        check(t.calls.size() == 2 && t.calls.get(0).path().equals("/interactions/1001/itok3/callback") && t.calls.get(0).body().equals("{\"type\":6}")
                && t.calls.get(1).path().equals("/webhooks/111/itok3/messages/@original") && t.calls.get(1).body().contains("\"components\":[]")
                && t.calls.get(1).body().contains("approved"), "bot: the buttons disappear after the answer");
        t.last().onText(String.format(press, "veylock:d:" + tk));
        settle(exec);
        check(handled.contains("button " + tk + " 123456789012345678 false"), "bot: refuse button");
        int handledBefore = handled.size();
        for (String id : List.of("veylock:a:xyz", "veylock:b:" + tk, "other:a:" + tk, "", "veylock:a:" + tk + "0")) t.last().onText(String.format(press, id));
        settle(exec);
        check(handled.size() == handledBefore, "bot: unknown buttons are ignored");

        int sentBefore = t.socket().sent.size();
        exec.submit(bot::heartbeatTick).get();
        check(t.socket().sent.size() == sentBefore + 1 && json(t.socket().sent.get(sentBefore)).get("op").equals(1L)
                || t.socket().sent.size() == sentBefore + 1 && ((Number) json(t.socket().sent.get(sentBefore)).get("op")).intValue() == 1,
                "bot: heartbeat with the last sequence");
        t.last().onText("{\"op\":11}");
        settle(exec);
        exec.submit(bot::heartbeatTick).get();
        int connects = t.urls.size();
        exec.submit(bot::heartbeatTick).get();
        Thread.sleep(800);
        settle(exec);
        check(t.urls.size() == connects + 1 && t.urls.get(t.urls.size() - 1).startsWith("wss://resume.example"),
                "bot: missing heartbeat ACK -> reconnect to the resume url");
        t.last().onText("{\"op\":10,\"d\":{\"heartbeat_interval\":3600000}}");
        settle(exec);
        Map<String, Object> resume = json(t.socket().sent.get(0));
        @SuppressWarnings("unchecked")
        Map<String, Object> rd = (Map<String, Object>) resume.get("d");
        check(((Number) resume.get("op")).intValue() == 6 && "sess1".equals(rd.get("session_id")) && ((Number) rd.get("seq")).intValue() == 3,
                "bot: RESUME with session and sequence");

        connects = t.urls.size();
        t.last().onText("{\"op\":7,\"d\":null}");
        Thread.sleep(800);
        settle(exec);
        check(t.urls.size() == connects + 1, "bot: RECONNECT request handled");

        connects = t.urls.size();
        t.last().onClosed(4004, "Authentication failed.");
        Thread.sleep(1500);
        settle(exec);
        check(t.urls.size() == connects && !bot.connected(), "bot: wrong token -> stops instead of hammering Discord");

        bot.stop();
        System.out.println("\nRESULT: passed=" + TestSupport.passed() + " failed=" + TestSupport.failed());
        System.exit(TestSupport.failed() == 0 ? 0 : 1);
    }
}
