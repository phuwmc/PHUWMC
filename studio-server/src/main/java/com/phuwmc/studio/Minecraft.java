package com.phuwmc.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Minecraft's own letters, items and particles, so that previews look like the game. They are Mojang's, so none of them
 * are in this repository: the Studio fetches the game's file from Mojang once after it starts, when somebody first needs
 * it, keeps it in a temporary file and hands the pictures only to people who are signed in.
 */
final class Minecraft {

    /** The version players use. Raise it together with the servers'. */
    static final String VERSION = "26.3";
    private static final String MANIFEST = System.getenv().getOrDefault("STUDIO_MINECRAFT_MANIFEST", "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");
    private static final String OBJECTS = System.getenv().getOrDefault("STUDIO_MINECRAFT_OBJECTS", "https://resources.download.minecraft.net/");
    private static final long AGAIN_AFTER = 5 * 60_000L;
    private static final long MOST_BYTES = 200L * 1024 * 1024;

    // A new one after every start. Only signed-in people are told it, so a picture needs no look in the database.
    private static final String KEY = HexFormat.of().formatHex(key());
    private static final AtomicBoolean fetching = new AtomicBoolean();
    private static volatile ZipFile game;
    private static volatile byte[] models;
    private static volatile byte[] symbols;
    private static volatile String problem = "";
    private static volatile long tried;

    private Minecraft() {
    }

    private static byte[] key() {
        byte[] key = new byte[16];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /** Where the pictures are, or that they are still being fetched. */
    static Map<String, Object> state() {
        if (game == null && System.currentTimeMillis() - tried > AGAIN_AFTER && fetching.compareAndSet(false, true)) {
            tried = System.currentTimeMillis();
            problem = "";
            Thread.ofVirtual().start(() -> {
                try {
                    fetch();
                } catch (Exception e) {
                    problem = "Minecraft's files could not be fetched from Mojang, so previews use ordinary letters.";
                    System.out.println("[Studio] Minecraft's files could not be fetched: " + e);
                } finally {
                    fetching.set(false);
                }
            });
        }
        return Map.of("ready", game != null, "at", game == null ? "" : "/mc/" + KEY + "/", "version", VERSION, "problem", problem);
    }

    static void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath(), start = "/mc/" + KEY + "/";
        byte[] body = null;
        boolean packed = false;
        ZipFile g = game;
        if (g != null && ex.getRequestMethod().equals("GET") && path.startsWith(start)) {
            String name = path.substring(start.length());
            if (name.equals("models.json") || name.equals("symbols.txt")) {
                body = name.equals("models.json") ? models : symbols;
                packed = true;
            } else if (allowed(name)) {
                body = read(g, "assets/minecraft/" + name);
            }
        }
        var headers = ex.getResponseHeaders();
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Type", body == null || path.endsWith(".txt") ? "text/plain; charset=utf-8" : path.endsWith(".png") ? "image/png" : "application/json");
        headers.set("Cache-Control", body == null ? "no-store" : "private, max-age=604800, immutable");
        if (packed && body != null) {
            headers.set("Content-Encoding", "gzip");
        }
        byte[] out = body == null ? "Not found".getBytes(StandardCharsets.UTF_8) : body;
        ex.sendResponseHeaders(body == null ? 404 : 200, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    /** Only what previews draw: pictures of items, blocks, particles and letters, and how the letters lie in theirs. */
    static boolean allowed(String name) {
        return name.matches("textures/(item|block|particle|font|entity)/[a-z0-9_/]+\\.png|font/include/[a-z0-9_]+\\.json");
    }

    private static byte[] read(ZipFile zip, String name) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(e)) {
            return in.readAllBytes();
        }
    }

    private static void fetch() throws Exception {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()) {
            String about = null;
            for (JsonElement v : json(http, MANIFEST).getAsJsonArray("versions")) {
                if (v.getAsJsonObject().get("id").getAsString().equals(VERSION)) {
                    about = v.getAsJsonObject().get("url").getAsString();
                }
            }
            if (about == null) {
                throw new IOException("Mojang does not list version " + VERSION);
            }
            JsonObject version = json(http, about), client = version.getAsJsonObject("downloads").getAsJsonObject("client");
            Path file = Files.createTempFile("minecraft-", ".jar");
            file.toFile().deleteOnExit();
            boolean kept = false;
            try {
                save(http, client.get("url").getAsString(), client.get("sha1").getAsString(), file);
                ZipFile zip = new ZipFile(file.toFile());
                models = packed(models(zip));
                symbols = packed(symbols(http, version.getAsJsonObject("assetIndex").get("url").getAsString()));
                game = zip;
                kept = true;
                System.out.println("[Studio] Minecraft " + VERSION + "'s pictures are ready.");
            } finally {
                if (!kept) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private static JsonObject json(HttpClient http, String url) throws IOException, InterruptedException {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) {
            throw new IOException(r.statusCode() + " from " + url);
        }
        return JsonParser.parseString(r.body()).getAsJsonObject();
    }

    /** Saves a file, and only keeps it when it is the one Mojang says it is. */
    private static void save(HttpClient http, String url, String sha1, Path to) throws Exception {
        HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5)).build(), HttpResponse.BodyHandlers.ofInputStream());
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new DigestInputStream(r.body(), digest); var out = Files.newOutputStream(to)) {
            if (r.statusCode() != 200) {
                throw new IOException(r.statusCode() + " from " + url);
            }
            byte[] part = new byte[1 << 16];
            long all = 0;
            for (int n; (n = in.read(part)) > 0; ) {
                if ((all += n) > MOST_BYTES) {
                    throw new IOException("too large: " + url);
                }
                out.write(part, 0, n);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(sha1)) {
            throw new IOException("not the file Mojang describes: " + url);
        }
    }

    /** How every item is drawn, every model those use and the pictures of each particle, as one file. */
    private static String models(ZipFile zip) throws IOException {
        StringBuilder out = new StringBuilder(1 << 20).append('{');
        for (String kind : new String[]{"items", "models", "particles"}) {
            String start = "assets/minecraft/" + kind + "/";
            out.append(out.length() > 1 ? "," : "").append('"').append(kind).append("\":{");
            boolean first = true;
            for (var all = zip.entries(); all.hasMoreElements(); ) {
                String name = all.nextElement().getName();
                if (name.startsWith(start) && name.endsWith(".json")) {
                    out.append(first ? "" : ",").append('"').append(name, start.length(), name.length() - 5).append("\":")
                            .append(JsonParser.parseString(new String(read(zip, name), StandardCharsets.UTF_8)));
                    first = false;
                }
            }
            out.append('}');
        }
        return out.append('}').toString();
    }

    /** The symbols that are not in the game's own letters, such as arrows and stars: one a line, as unifont has them. */
    private static String symbols(HttpClient http, String index) throws Exception {
        String hash = json(http, index).getAsJsonObject("objects").getAsJsonObject("minecraft/font/unifont.zip").get("hash").getAsString();
        Path file = Files.createTempFile("unifont-", ".zip");
        StringBuilder out = new StringBuilder(1 << 18);
        try {
            save(http, OBJECTS + hash.substring(0, 2) + "/" + hash, hash, file);
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
                for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                    if (!e.getName().endsWith(".hex")) {
                        continue;
                    }
                    BufferedReader lines = new BufferedReader(new InputStreamReader(zip, StandardCharsets.US_ASCII));
                    for (String l; (l = lines.readLine()) != null; ) {
                        int at = l.indexOf(':');
                        if (at > 0 && symbol(Integer.parseInt(l.substring(0, at), 16))) {
                            out.append(l).append('\n');
                        }
                    }
                }
            }
        } finally {
            Files.deleteIfExists(file);
        }
        return out.toString();
    }

    static boolean symbol(int c) {
        return c >= 0xA0 && c < 0x600 || c >= 0x1D00 && c < 0x2000 || c >= 0x2000 && c < 0x2C00 || c >= 0x3000 && c < 0x3040 || c >= 0xA720 && c < 0xA800 || c >= 0xFE00 && c < 0xFFF0;
    }

    private static byte[] packed(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(out)) {
            zip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }
}
