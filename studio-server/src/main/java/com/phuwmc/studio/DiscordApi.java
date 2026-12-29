package com.phuwmc.studio;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * The line to Discord, for one bot: its web requests, and the open connection on which Discord says what happens.
 * The token comes from the host's settings. It is never printed, stored or given to the pages.
 */
final class DiscordApi {

    /** Discord said no. {@code status} 0: it could not be reached. */
    static final class Failed extends IOException {
        final int status;

        Failed(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private static final Gson GSON = new Gson();
    private static final int GUILDS = 1, GUILD_MEMBERS = 1 << 1, GUILD_MESSAGES = 1 << 9, MESSAGE_CONTENT = 1 << 15;
    private static final String CLOSED = "\0closed:";

    private final String base;
    private final String token;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(15)).build();
    private final BiConsumer<String, JsonObject> events;

    private volatile String problem = "";
    private volatile boolean connected, content = true, members = true, again;
    private volatile String botId = "", botName = "", appId = "";

    DiscordApi(String base, String token, BiConsumer<String, JsonObject> events) {
        this.base = base == null || base.isBlank() ? "https://discord.com/api/v10" : base.replaceAll("/+$", "");
        this.token = token == null ? "" : token.strip();
        this.events = events;
    }

    boolean hasToken() {
        return !token.isEmpty();
    }

    boolean connected() {
        return connected;
    }

    /** False when the bot may not read what people write (Message Content Intent is off on Discord's side). */
    boolean reads() {
        return content;
    }

    /** False when the bot is not told who is in the server and who joins (Server Members Intent is off on Discord's side). */
    boolean members() {
        return members;
    }

    String problem() {
        return problem;
    }

    String botId() {
        return botId;
    }

    String botName() {
        return botName;
    }

    String appId() {
        return appId;
    }

    // ---- Requests -----------------------------------------------------------------------------

    JsonElement call(String method, String path, Object body) throws Failed {
        return call(method, path, body, null, null);
    }

    /** With a file: the message as one part, the file as the other. */
    JsonElement call(String method, String path, Object body, String fileName, byte[] file) throws Failed {
        String edge = "nano" + Long.toHexString(System.nanoTime()) + "edge";
        for (int turn = 0; ; turn++) {
            HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "DiscordBot (https://github.com/phuwmc/PHUWMC, 1.0)")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : file == null ? HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8)
                            : HttpRequest.BodyPublishers.ofByteArrays(java.util.List.of(("--" + edge + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n" + GSON.toJson(body)
                            + "\r\n--" + edge + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + fileName + "\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8), file,
                            ("\r\n--" + edge + "--\r\n").getBytes(StandardCharsets.UTF_8))));
            if (body != null) {
                r.header("Content-Type", file == null ? "application/json" : "multipart/form-data; boundary=" + edge);
            }
            // A webhook's own address, and the answer to a command, need no token.
            if (!path.startsWith("/webhooks/") && !path.startsWith("/interactions/")) {
                r.header("Authorization", "Bot " + token);
            }
            HttpResponse<String> a;
            try {
                a = http.send(r.build(), HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                throw new Failed(0, "Discord could not be reached.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Failed(0, "Stopped.");
            }
            JsonElement out;
            try {
                out = a.body() == null || a.body().isBlank() ? JsonNull.INSTANCE : JsonParser.parseString(a.body());
            } catch (RuntimeException e) {
                out = JsonNull.INSTANCE;
            }
            if (a.statusCode() == 429 && turn < 3) {
                double wait = out.isJsonObject() && out.getAsJsonObject().has("retry_after") ? out.getAsJsonObject().get("retry_after").getAsDouble() : 2;
                if (wait <= 20) {
                    pause((long) (wait * 1000) + 100);
                    continue;
                }
            }
            if (a.statusCode() >= 300) {
                String why = out.isJsonObject() && out.getAsJsonObject().has("message") ? out.getAsJsonObject().get("message").getAsString() : "";
                throw new Failed(a.statusCode(), "Discord answered " + a.statusCode() + (why.isEmpty() ? "" : ": " + why));
            }
            return out;
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- The open connection ------------------------------------------------------------------

    void start() {
        if (hasToken()) {
            Thread.ofVirtual().name("discord").start(this::run);
        }
    }

    /** Connects afresh, for instance after a switch on Discord's side was changed. */
    void reconnect() {
        again = true;
    }

    private void run() {
        long wait = 2000;
        while (!Thread.currentThread().isInterrupted()) {
            again = false;
            int code = 0;
            long began = System.currentTimeMillis();
            try {
                allowed();
                String url = call("GET", "/gateway/bot", null).getAsJsonObject().get("url").getAsString();
                code = listen(url.replaceAll("/+$", "") + "/?v=10&encoding=json");
            } catch (Failed e) {
                code = e.status == 401 ? 4004 : 0;
                problem = e.getMessage();
            } catch (RuntimeException e) {
                problem = "Discord could not be reached.";
            }
            connected = false;
            if (code == 4014 && members) {
                members = false;
                continue;
            }
            if (code == 4014 && content) {
                // Not allowed to read messages: everything but Discord-to-game chat works without.
                content = false;
                continue;
            }
            if (code == 4004 || code == 4014) {
                problem = "Discord does not accept the bot token. Reset it on Discord's developer site and put the new one in DISCORD_BOT_TOKEN on your host.";
                while (!again) {
                    pause(1000);
                }
                continue;
            }
            wait = System.currentTimeMillis() - began > 60_000 ? 2000 : Math.min(120_000, wait * 2);
            for (long until = System.currentTimeMillis() + wait; System.currentTimeMillis() < until && !again; ) {
                pause(250);
            }
        }
    }

    /** Which of the two switches on Discord's side are on. Asking for more than is allowed ends the connection. */
    private void allowed() throws Failed {
        JsonElement app = call("GET", "/applications/@me", null);
        long flags = app.isJsonObject() && app.getAsJsonObject().has("flags") ? app.getAsJsonObject().get("flags").getAsLong() : 0;
        members = (flags & (1L << 14 | 1L << 15)) != 0;
        content = (flags & (1L << 18 | 1L << 19)) != 0;
    }

    /** One connection, until it ends. Returns Discord's closing code, 0 when it just ended. */
    private int listen(String url) {
        LinkedBlockingQueue<String> in = new LinkedBlockingQueue<>();
        WebSocket ws = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(URI.create(url), new WebSocket.Listener() {
            private final StringBuilder part = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                part.append(data);
                if (last) {
                    in.add(part.toString());
                    part.setLength(0);
                }
                w.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                in.add(CLOSED + code);
                return null;
            }

            @Override
            public void onError(WebSocket w, Throwable error) {
                in.add(CLOSED + "0");
            }
        }).join();
        long beat = System.currentTimeMillis() + 30_000, every = 0;
        boolean heard = true;
        JsonElement seq = JsonNull.INSTANCE;
        try {
            while (!again) {
                String m = in.poll(Math.clamp(beat - System.currentTimeMillis(), 1, 1000), TimeUnit.MILLISECONDS);
                if (System.currentTimeMillis() >= beat) {
                    if (every == 0 || !heard) {
                        return 0;
                    }
                    heard = false;
                    beat = System.currentTimeMillis() + every;
                    send(ws, 1, seq);
                }
                if (m == null) {
                    continue;
                }
                if (m.startsWith(CLOSED)) {
                    return Integer.parseInt(m.substring(CLOSED.length()));
                }
                JsonObject o = JsonParser.parseString(m).getAsJsonObject();
                switch (o.get("op").getAsInt()) {
                    case 10 -> {
                        every = o.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                        beat = System.currentTimeMillis() + (long) (every * Math.random());
                        send(ws, 2, Map.of("token", token, "intents", GUILDS | GUILD_MESSAGES | (content ? MESSAGE_CONTENT : 0) | (members ? GUILD_MEMBERS : 0),
                                "properties", Map.of("os", "linux", "browser", "nano-games", "device", "nano-games")));
                    }
                    case 11 -> heard = true;
                    case 1 -> beat = System.currentTimeMillis();
                    case 7 -> {
                        return 0;
                    }
                    case 9 -> {
                        pause(3000);
                        return 0;
                    }
                    case 0 -> {
                        seq = o.get("s");
                        String kind = o.get("t").getAsString();
                        JsonObject d = o.get("d").isJsonObject() ? o.getAsJsonObject("d") : new JsonObject();
                        if (kind.equals("READY")) {
                            botId = d.getAsJsonObject("user").get("id").getAsString();
                            botName = d.getAsJsonObject("user").get("username").getAsString();
                            appId = d.getAsJsonObject("application").get("id").getAsString();
                            problem = "";
                            connected = true;
                            System.out.println("[Discord] Connected as " + botName + ".");
                        }
                        events.accept(kind, d);
                    }
                    default -> {
                    }
                }
            }
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        } finally {
            ws.abort();
        }
    }

    private static void send(WebSocket ws, int op, Object d) {
        JsonObject o = new JsonObject();
        o.addProperty("op", op);
        o.add("d", d instanceof JsonElement e ? e : GSON.toJsonTree(d));
        ws.sendText(o.toString(), true).join();
    }
}
