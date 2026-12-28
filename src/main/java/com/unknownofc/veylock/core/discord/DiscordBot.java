// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.discord;

import com.unknownofc.veylock.core.util.Json;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DiscordBot {
    public interface Handler {
        CompletableFuture<String> link(String code, String userId, String userName);

        CompletableFuture<String> unlink(String userId, String userName);

        default CompletableFuture<String> button(String token, String userId, boolean approve) {
            return CompletableFuture.completedFuture("?");
        }
    }

    public interface Socket {
        void send(String text);

        void close(int code, String reason);
    }

    public interface SocketListener {
        void onOpen(Socket socket);

        void onText(String text);

        void onClosed(int code, String reason);

        void onError(Throwable error);
    }

    public record HttpReply(int status, String body) {
    }

    public interface Transport {
        void connect(String url, SocketListener listener);

        CompletableFuture<HttpReply> request(String method, String path, String jsonBody, String authorization);
    }

    public record Command(String name, String description, String optionName, String optionDescription) {
    }

    public static final String GATEWAY = "wss://gateway.discord.gg/?v=10&encoding=json";
    public static final String API = "https://discord.com/api/v10";
    static final String AGENT = "DiscordBot (https://unknownofc.com/, " + com.unknownofc.veylock.core.VeylockCore.VERSION + ")";
    static final int[] FATAL_CLOSE_CODES = {4004, 4010, 4011, 4012, 4013, 4014};

    private final String token;
    private final String guildId;
    private final List<Command> commands;
    private final Handler handler;
    private final Transport transport;
    private final Logger log;
    private final ScheduledExecutorService exec;
    private volatile boolean running;
    private volatile boolean connected;
    private volatile String botName;

    private Socket socket;
    private int generation;
    private Integer seq;
    private String sessionId;
    private String resumeUrl;
    private String applicationId;
    private boolean resumable;
    private boolean ackReceived = true;
    private ScheduledFuture<?> heartbeat;
    private int failures;
    private boolean commandsRegistered;

    public DiscordBot(String token, String guildId, List<Command> commands, Handler handler, Transport transport, Logger log) {
        this(token, guildId, commands, handler, transport, log, Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Veylock-Discord");
            t.setDaemon(true);
            return t;
        }));
    }

    DiscordBot(String token, String guildId, List<Command> commands, Handler handler, Transport transport, Logger log,
               ScheduledExecutorService exec) {
        this.token = token;
        this.guildId = guildId == null ? "" : guildId;
        this.commands = List.copyOf(commands);
        this.handler = handler;
        this.transport = transport;
        this.log = log;
        this.exec = exec;
    }

    public boolean connected() {
        return connected;
    }

    public String botName() {
        return botName;
    }

    public void start() {
        running = true;
        exec.execute(() -> connect(false));
    }

    public void stop() {
        running = false;
        connected = false;
        try {
            exec.execute(() -> {
                cancelHeartbeat();
                if (socket != null) socket.close(1000, "shutdown");
                socket = null;
            });
        } catch (RuntimeException ignored) {
        }
        exec.shutdown();
    }

    private void connect(boolean resume) {
        if (!running) return;
        int gen = ++generation;
        String url = resume && resumeUrl != null ? resumeUrl + (resumeUrl.contains("?") ? "&" : "/?") + "v=10&encoding=json" : GATEWAY;
        try {
            transport.connect(url, new SocketListener() {
                @Override
                public void onOpen(Socket s) {
                    run(() -> {
                        if (gen == generation) socket = s;
                        else s.close(1000, "stale");
                    });
                }

                @Override
                public void onText(String text) {
                    run(() -> {
                        if (gen == generation) handle(text);
                    });
                }

                @Override
                public void onClosed(int code, String reason) {
                    run(() -> {
                        if (gen == generation) closed(code, reason);
                    });
                }

                @Override
                public void onError(Throwable error) {
                    run(() -> {
                        if (gen == generation) closed(-1, String.valueOf(error.getMessage()));
                    });
                }
            });
        } catch (RuntimeException e) {
            closed(-1, String.valueOf(e.getMessage()));
        }
    }

    private void run(Runnable r) {
        try {
            exec.execute(r);
        } catch (RuntimeException ignored) {
        }
    }

    void handle(String text) {
        Map<String, Object> m;
        try {
            m = Json.parseObject(text);
        } catch (RuntimeException e) {
            return;
        }
        if (m.get("s") instanceof Number n) seq = n.intValue();
        int op = m.get("op") instanceof Number n ? n.intValue() : -1;
        Object d = m.get("d");
        switch (op) {
            case 10 -> {
                long interval = d instanceof Map<?, ?> dm && dm.get("heartbeat_interval") instanceof Number n ? n.longValue() : 41_250L;
                startHeartbeat(interval);
                if (resumable && sessionId != null) sendResume();
                else sendIdentify();
            }
            case 11 -> ackReceived = true;
            case 1 -> sendHeartbeat();
            case 7 -> reconnect(true);
            case 9 -> {
                boolean canResume = Boolean.TRUE.equals(d);
                if (!canResume) {
                    sessionId = null;
                    seq = null;
                }
                resumable = canResume;
                cancelHeartbeat();
                Socket s = socket;
                socket = null;
                generation++;
                if (s != null) s.close(4000, "invalid session");
                exec.schedule(() -> connect(canResume), 1000 + ThreadLocalRandom.current().nextInt(4000), TimeUnit.MILLISECONDS);
            }
            case 0 -> dispatch(String.valueOf(m.get("t")), d);
            default -> {
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void dispatch(String type, Object d) {
        if (!(d instanceof Map<?, ?> raw)) return;
        Map<String, Object> data = (Map<String, Object>) raw;
        switch (type) {
            case "READY" -> {
                sessionId = Json.str(data, "session_id");
                resumeUrl = Json.str(data, "resume_gateway_url");
                if (data.get("application") instanceof Map<?, ?> app && app.get("id") != null) applicationId = String.valueOf(app.get("id"));
                if (data.get("user") instanceof Map<?, ?> u && u.get("username") != null) botName = String.valueOf(u.get("username"));
                resumable = true;
                failures = 0;
                connected = true;
                log.info("Discord bot connected" + (botName != null ? " as " + botName : ""));
                if (!commandsRegistered) registerCommands();
            }
            case "RESUMED" -> {
                failures = 0;
                connected = true;
            }
            case "INTERACTION_CREATE" -> interaction(data);
            default -> {
            }
        }
    }

    private void registerCommands() {
        String app = applicationId;
        if (app == null) return;
        StringBuilder body = new StringBuilder("[");
        for (int i = 0; i < commands.size(); i++) {
            Command c = commands.get(i);
            Map<String, Object> cmd = new LinkedHashMap<>();
            cmd.put("name", c.name());
            cmd.put("description", c.description());
            cmd.put("type", 1);
            if (c.optionName() != null) {
                Map<String, Object> opt = new LinkedHashMap<>();
                opt.put("type", 3);
                opt.put("name", c.optionName());
                opt.put("description", c.optionDescription());
                opt.put("required", true);
                opt.put("min_length", 4);
                opt.put("max_length", 12);
                cmd.put("options", List.of(opt));
            }
            if (i > 0) body.append(',');
            body.append(Json.write(cmd));
        }
        body.append(']');
        String path = guildId.isEmpty() ? "/applications/" + app + "/commands" : "/applications/" + app + "/guilds/" + guildId + "/commands";
        rest("PUT", path, body.toString(), true).whenComplete((r, err) -> {
            if (err != null || r.status() / 100 != 2) {
                log.warning("Could not register the Discord slash commands (" + (err != null ? err.getMessage() : "HTTP " + r.status() + " " + abbreviate(r.body()))
                        + "). Invite the bot with the 'applications.commands' scope" + (guildId.isEmpty() ? "." : " to the server " + guildId + "."));
            } else {
                run(() -> commandsRegistered = true);
                log.info("Discord commands /" + commands.get(0).name() + (commands.size() > 1 ? " and /" + commands.get(1).name() : "")
                        + " registered" + (guildId.isEmpty() ? " (global)" : " on server " + guildId));
            }
        });
    }

    private static Map<String, Object> button(int style, String label, String id) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("type", 2);
        b.put("style", style);
        b.put("label", label);
        b.put("custom_id", id);
        return b;
    }

    public CompletableFuture<Boolean> askApproval(String userId, String text, String token, String approve, String deny) {
        if (!connected || !userId.matches("\\d{5,25}")) return CompletableFuture.completedFuture(false);
        return rest("POST", "/users/@me/channels", "{\"recipient_id\":\"" + userId + "\"}", true).thenCompose(r -> {
            String channel = r.status() / 100 == 2 ? Json.str(Json.parseObject(r.body()), "id") : null;
            if (channel == null || !channel.matches("\\d{5,25}")) return CompletableFuture.completedFuture(false);
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("content", text);
            msg.put("allowed_mentions", Map.of("parse", List.of()));
            msg.put("components", List.of(Map.of("type", 1, "components",
                    List.of(button(3, approve, "veylock:a:" + token), button(4, deny, "veylock:d:" + token)))));
            return rest("POST", "/channels/" + channel + "/messages", Json.write(msg), true).thenApply(m -> m.status() / 100 == 2);
        });
    }

    private static Map<String, Object> userOf(Map<String, Object> d) {
        if (d.get("member") instanceof Map<?, ?> member && member.get("user") instanceof Map<?, ?> u) return Json.object(u);
        return d.get("user") instanceof Map<?, ?> u ? Json.object(u) : null;
    }

    private void pressed(Map<String, Object> d) {
        String id = Json.str(d, "id");
        String itoken = Json.str(d, "token");
        String app = d.get("application_id") != null ? String.valueOf(d.get("application_id")) : applicationId;
        Map<String, Object> user = userOf(d);
        String custom = d.get("data") instanceof Map<?, ?> data ? String.valueOf(data.get("custom_id")) : "";
        if (id == null || itoken == null || app == null || user == null || !custom.matches("veylock:[ad]:[0-9a-f]{32}")) return;
        boolean approve = custom.charAt(8) == 'a';
        rest("POST", "/interactions/" + id + "/" + itoken + "/callback", "{\"type\":6}", false)
                .thenCompose(r -> {
                    if (r.status() / 100 != 2) throw new IllegalStateException("HTTP " + r.status());
                    return handler.button(custom.substring(10), String.valueOf(user.get("id")), approve);
                })
                .thenCompose(text -> {
                    Map<String, Object> msg = new LinkedHashMap<>();
                    msg.put("content", text);
                    msg.put("components", List.of());
                    msg.put("allowed_mentions", Map.of("parse", List.of()));
                    return rest("PATCH", "/webhooks/" + app + "/" + itoken + "/messages/@original", Json.write(msg), false);
                })
                .whenComplete((r, err) -> {
                    if (err != null) log.log(Level.FINE, "Discord button failed", err);
                });
    }

    @SuppressWarnings("unchecked")
    private void interaction(Map<String, Object> d) {
        if (d.get("type") instanceof Number b && b.intValue() == 3) {
            pressed(d);
            return;
        }
        if (!(d.get("type") instanceof Number t) || t.intValue() != 2) return;
        String id = Json.str(d, "id");
        String itoken = Json.str(d, "token");
        String app = d.get("application_id") != null ? String.valueOf(d.get("application_id")) : applicationId;
        if (id == null || itoken == null || app == null) return;
        Map<String, Object> data = d.get("data") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        String name = Json.str(data, "name");
        Map<String, Object> user = userOf(d);
        if (user == null) return;
        String userId = String.valueOf(user.get("id"));
        String userName = user.get("global_name") != null ? String.valueOf(user.get("global_name")) : String.valueOf(user.get("username"));
        String code = null;
        if (data.get("options") instanceof List<?> opts) {
            for (Object o : opts) {
                if (o instanceof Map<?, ?> om && om.get("value") != null) code = String.valueOf(om.get("value"));
            }
        }
        final String fCode = code;
        rest("POST", "/interactions/" + id + "/" + itoken + "/callback", "{\"type\":5,\"data\":{\"flags\":64}}", false)
                .thenCompose(r -> {
                    if (r.status() / 100 != 2) throw new IllegalStateException("HTTP " + r.status());
                    if (commands.size() > 0 && commands.get(0).name().equals(name)) return handler.link(fCode, userId, userName);
                    if (commands.size() > 1 && commands.get(1).name().equals(name)) return handler.unlink(userId, userName);
                    return CompletableFuture.completedFuture("?");
                })
                .thenCompose(text -> {
                    Map<String, Object> msg = new LinkedHashMap<>();
                    msg.put("content", text);
                    msg.put("allowed_mentions", Map.of("parse", List.of()));
                    return rest("PATCH", "/webhooks/" + app + "/" + itoken + "/messages/@original", Json.write(msg), false);
                })
                .whenComplete((r, err) -> {
                    if (err != null) log.log(Level.FINE, "Discord interaction failed", err);
                });
    }

    private CompletableFuture<HttpReply> rest(String method, String path, String body, boolean auth) {
        return transport.request(method, path, body, auth ? "Bot " + token : null).thenCompose(r -> {
            if (r.status() != 429) return CompletableFuture.completedFuture(r);
            double wait = 1.0;
            try {
                Object ra = Json.parseObject(r.body()).get("retry_after");
                if (ra instanceof Number n) wait = n.doubleValue();
            } catch (RuntimeException ignored) {
            }
            long ms = (long) Math.min(30_000, Math.max(100, wait * 1000));
            CompletableFuture<HttpReply> later = new CompletableFuture<>();
            exec.schedule(() -> transport.request(method, path, body, auth ? "Bot " + token : null).whenComplete((r2, e2) -> {
                if (e2 != null) later.completeExceptionally(e2);
                else later.complete(r2);
            }), ms, TimeUnit.MILLISECONDS);
            return later;
        });
    }

    private void sendIdentify() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("os", "linux");
        props.put("browser", "veylock");
        props.put("device", "veylock");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("token", token);
        d.put("intents", 0);
        d.put("properties", props);
        send(2, d);
    }

    private void sendResume() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("token", token);
        d.put("session_id", sessionId);
        d.put("seq", seq);
        send(6, d);
    }

    private void sendHeartbeat() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("op", 1);
        m.put("d", seq);
        Socket s = socket;
        if (s != null) s.send(Json.write(m));
    }

    private void send(int op, Object d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("op", op);
        m.put("d", d);
        Socket s = socket;
        if (s != null) s.send(Json.write(m));
    }

    private void startHeartbeat(long interval) {
        cancelHeartbeat();
        ackReceived = true;
        long first = (long) (interval * ThreadLocalRandom.current().nextDouble());
        heartbeat = exec.scheduleAtFixedRate(this::heartbeatTick, first, interval, TimeUnit.MILLISECONDS);
    }

    void heartbeatTick() {
        if (socket == null) return;
        if (!ackReceived) {
            reconnect(true);
            return;
        }
        ackReceived = false;
        sendHeartbeat();
    }

    private void cancelHeartbeat() {
        if (heartbeat != null) heartbeat.cancel(false);
        heartbeat = null;
    }

    private void reconnect(boolean resume) {
        cancelHeartbeat();
        connected = false;
        Socket s = socket;
        socket = null;
        generation++;
        if (s != null) s.close(4000, "reconnect");
        if (!resume) {
            sessionId = null;
            seq = null;
            resumable = false;
        }
        exec.schedule(() -> connect(resume && resumable), 500, TimeUnit.MILLISECONDS);
    }

    private void closed(int code, String reason) {
        cancelHeartbeat();
        socket = null;
        connected = false;
        if (!running) return;
        for (int fatal : FATAL_CLOSE_CODES) {
            if (fatal == code) {
                running = false;
                log.severe("Discord refused the bot (close code " + code + (code == 4004 ? ": the bot token is wrong" : "")
                        + "). Discord linking is off until the configuration is fixed and the server reloaded.");
                return;
            }
        }
        if (code == 4007 || code == 4009) {
            sessionId = null;
            seq = null;
            resumable = false;
        }
        failures++;
        long delay = Math.min(60_000L, 1000L << Math.min(6, failures - 1)) + ThreadLocalRandom.current().nextInt(1000);
        if (failures == 1 || failures % 10 == 0) {
            log.warning("Discord connection lost (" + code + (reason == null || reason.isEmpty() ? "" : " " + abbreviate(reason))
                    + "), reconnecting in " + delay / 1000 + "s");
        }
        exec.schedule(() -> connect(resumable), delay, TimeUnit.MILLISECONDS);
    }

    private static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }
}
