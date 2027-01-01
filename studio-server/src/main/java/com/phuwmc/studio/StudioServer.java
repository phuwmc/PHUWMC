package com.phuwmc.studio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * The Network Studio's backend. It never connects to a Minecraft server: it reads and writes the database the
 * servers already share, and they apply what it publishes and report back (the Core's network events and
 * shared settings). Everything except /api/health, /api/state, /api/setup and /api/login needs a signed-in session.
 *
 * <p>Settings come from the environment, typed in by the owner on the host, never from a file in the repository:
 * STUDIO_DB_URL (host:port/database), STUDIO_DB_USER, STUDIO_DB_PASSWORD, PORT (default 8080),
 * STUDIO_SETUP_CODE (optional: otherwise a one-time code is printed in this program's log on first start),
 * STUDIO_ADDRESS_HEADER: the header in which the host's own proxy passes on the visitor's address (Render: CF-Connecting-IP),
 * DISCORD_BOT_TOKEN (optional: the Discord bot, see {@link Discord}),
 * STUDIO_INSECURE_COOKIES=true only for tests over plain http.</p>
 */
public final class StudioServer {

    static final String ORIGIN = "studio";
    /** A server that has not been heard from for this long is no longer part of the network. */
    static final long FORGET_MS = 30L * 24 * 60 * 60_000L;
    static final long IDLE_MS = 30 * 60_000L;
    static final long MAX_SESSION_MS = 12 * 60 * 60_000L;
    private static final Gson GSON = new Gson();

    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final boolean secureCookies;
    private final String setupCode;
    private final Upkeep upkeep;
    private final Discord discord;
    private final String addressHeader;
    private final Limiter limiter = new Limiter(5, 15 * 60_000L);

    private StudioServer(Map<String, String> env) {
        this.dbUrl = "jdbc:mariadb://" + need(env, "STUDIO_DB_URL") + "?useUnicode=true&characterEncoding=utf8";
        this.dbUser = need(env, "STUDIO_DB_USER");
        this.dbPassword = need(env, "STUDIO_DB_PASSWORD");
        this.secureCookies = !"true".equalsIgnoreCase(env.get("STUDIO_INSECURE_COOKIES"));
        this.addressHeader = env.getOrDefault("STUDIO_ADDRESS_HEADER", "").strip();
        String code = env.get("STUDIO_SETUP_CODE");
        this.setupCode = code == null || code.isBlank() ? Passwords.token(18) : code;
        this.upkeep = new Upkeep(env.get("STUDIO_RELEASES_URL"));
        // Only the tests name another address for Discord.
        this.discord = new Discord(this::open, env.get("STUDIO_DISCORD_API"), env.get("DISCORD_BOT_TOKEN"));
    }

    private static String need(Map<String, String> env, String key) {
        String v = env.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("The setting " + key + " is missing. Set it in the host's environment.");
        }
        return v;
    }

    public static void main(String[] args) throws Exception {
        StudioServer studio = new StudioServer(System.getenv());
        Class.forName("org.mariadb.jdbc.Driver");
        try (Connection c = studio.open()) {
            studio.createTables(c);
            System.out.println("[Studio] Connected to the database.");
            if (!studio.hasUsers(c)) {
                System.out.println("[Studio] No account exists yet. One-time setup code: " + studio.setupCode);
            }
        }
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer http = HttpServer.create(new InetSocketAddress(port), 64);
        http.createContext("/api/", studio::handle);
        http.createContext("/pack/", studio::pack);
        http.createContext("/map/", studio::mapPicture);
        http.createContext("/mc/", Minecraft::handle);
        http.createContext("/", StudioServer::page);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.start();
        System.out.println("[Studio] Listening on port " + port + ".");
        studio.discord.start();
        studio.keepTime();
    }

    /** Sends announcements when they are due. A database that is away for a moment is tried again, and said once. */
    private void keepTime() {
        var clock = Executors.newSingleThreadScheduledExecutor();
        boolean[] failing = {false};
        clock.scheduleWithFixedDelay(() -> {
            try (Connection c = open()) {
                Broadcasts.tick(c, System.currentTimeMillis());
                Watch.tick(c, System.currentTimeMillis());
                Outside.push(c, System.currentTimeMillis());
                Week.tick(c, System.currentTimeMillis());
                Design.tick(c, System.currentTimeMillis());
                failing[0] = false;
            } catch (SQLException | RuntimeException e) {
                if (!failing[0]) {
                    System.out.println("[Studio] The database could not be read by the clock: " + e.getMessage());
                }
                failing[0] = true;
            }
        }, 2, 5, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "woff2", "font/woff2", "svg", "image/svg+xml", "png", "image/png", "ico", "image/x-icon");

    /** The Studio's pages, packed into this jar under web/. Any address that is not a file is the app itself. */
    private static void page(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        boolean asset = path.startsWith("/assets/");
        byte[] body = null;
        if (asset && !path.contains("..")) {
            body = resource("/web" + path);
        }
        String type = asset && body != null ? TYPES.getOrDefault(path.substring(path.lastIndexOf('.') + 1), "application/octet-stream") : TYPES.get("html");
        if (body == null) {
            body = asset ? null : resource("/web/index.html");
        }
        var headers = ex.getResponseHeaders();
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:;"
                + " object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
        if (body == null || !ex.getRequestMethod().equals("GET")) {
            byte[] none = "Not found".getBytes(StandardCharsets.UTF_8);
            headers.set("Content-Type", "text/plain; charset=utf-8");
            ex.sendResponseHeaders(404, none.length);
            try (var os = ex.getResponseBody()) {
                os.write(none);
            }
            return;
        }
        headers.set("Content-Type", type);
        // Built files carry a fingerprint in their name, so they may be kept; the page itself is always fetched fresh.
        headers.set("Cache-Control", asset ? "public, max-age=31536000, immutable" : "no-store");
        ex.sendResponseHeaders(200, body.length);
        try (var os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    /** The resource pack, for players' games: the one file here that needs no sign-in. */
    private void pack(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        byte[] body = null;
        if (ex.getRequestMethod().equals("GET") && path.matches("/pack/[0-9a-f]{40}\\.zip")) {
            try (Connection c = open()) {
                body = Outside.download(c, path.substring(6, 46));
            } catch (SQLException | RuntimeException e) {
                System.out.println("[Studio] The pack could not be read: " + e.getMessage());
            }
        }
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("Content-Type", body == null ? "text/plain" : "application/zip");
        ex.getResponseHeaders().set("Cache-Control", body == null ? "no-store" : "public, max-age=31536000, immutable");
        byte[] out = body == null ? "Not found".getBytes(StandardCharsets.UTF_8) : body;
        ex.sendResponseHeaders(body == null ? 404 : 200, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    /** A map's picture, only for someone who is signed in: /map/<arena>. */
    private void mapPicture(HttpExchange ex) throws IOException {
        Object[] found = null;
        try (Connection c = open()) {
            if (ex.getRequestMethod().equals("GET") && session(ex, c, System.currentTimeMillis()) != null) {
                found = Maps.picture(c, ex.getRequestURI().getPath().substring("/map/".length()));
            }
        } catch (SQLException | RuntimeException e) {
            System.out.println("[Studio] A map's picture could not be read: " + e.getMessage());
        }
        byte[] out = found == null ? "Not found".getBytes(StandardCharsets.UTF_8) : (byte[]) found[1];
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("Content-Type", found == null ? "text/plain" : (String) found[0]);
        ex.getResponseHeaders().set("Cache-Control", found == null ? "no-store" : "private, max-age=86400");
        ex.sendResponseHeaders(found == null ? 404 : 200, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = StudioServer.class.getResourceAsStream(name)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private void createTables(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS studio_users (id BIGINT AUTO_INCREMENT PRIMARY KEY, username VARCHAR(64) NOT NULL UNIQUE,"
                    + " password VARCHAR(255) NOT NULL, created BIGINT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS studio_sessions (token_hash CHAR(64) PRIMARY KEY, username VARCHAR(64) NOT NULL,"
                    + " created BIGINT NOT NULL, seen BIGINT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS studio_audit (id BIGINT AUTO_INCREMENT PRIMARY KEY, time BIGINT NOT NULL,"
                    + " username VARCHAR(64) NOT NULL, action VARCHAR(64) NOT NULL, detail TEXT)");
            st.execute("CREATE TABLE IF NOT EXISTS studio_publishes (id BIGINT AUTO_INCREMENT PRIMARY KEY, time BIGINT NOT NULL,"
                    + " username VARCHAR(64) NOT NULL, path VARCHAR(255) NOT NULL, hash CHAR(64) NOT NULL, event_id BIGINT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS studio_applied (publish_id BIGINT NOT NULL, server VARCHAR(64) NOT NULL,"
                    + " time BIGINT NOT NULL, PRIMARY KEY (publish_id, server))");
            st.execute("CREATE TABLE IF NOT EXISTS studio_two_step (username VARCHAR(64) PRIMARY KEY, secret VARCHAR(64) NOT NULL,"
                    + " active TINYINT NOT NULL, last_step BIGINT NOT NULL)");
            Broadcasts.createTables(st);
            Watch.createTables(st);
            Outside.createTables(st);
            Discord.createTables(st);
            Club.createTables(st);
            Applications.createTables(st);
            Week.createTables(st);
            Cosmetics.createTables(st);
            Maps.createTables(st);
            Design.createTables(st);
            st.execute("CREATE TABLE IF NOT EXISTS studio_todo (id BIGINT AUTO_INCREMENT PRIMARY KEY, title VARCHAR(200) NOT NULL,"
                    + " note TEXT, status VARCHAR(16) NOT NULL, updated BIGINT NOT NULL) DEFAULT CHARSET=utf8mb4");
            st.execute("CREATE TABLE IF NOT EXISTS studio_recovery (username VARCHAR(64) NOT NULL, code_hash CHAR(64) NOT NULL,"
                    + " PRIMARY KEY (username, code_hash))");
        }
    }

    private boolean hasUsers(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM studio_users")) {
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    // ---- Requests ---------------------------------------------------------------------------

    /** An answer that is not 200: the status and a plain sentence for the page to show. */
    static final class Refused extends RuntimeException {
        final int status;

        Refused(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        int status = 200;
        Object body;
        try (Connection c = open()) {
            body = route(ex, c);
        } catch (Refused r) {
            status = r.status;
            body = Map.of("error", r.getMessage());
        } catch (SQLException e) {
            System.out.println("[Studio] Database error: " + e.getMessage());
            status = 503;
            body = Map.of("error", "The database could not be reached.");
        } catch (RuntimeException e) {
            System.out.println("[Studio] Error on " + ex.getRequestURI().getPath() + ": " + e);
            status = 500;
            body = Map.of("error", "Something went wrong on the Studio's side.");
        }
        byte[] out = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(status, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    private static final java.util.Set<String> POST_ONLY = java.util.Set.of("/api/setup", "/api/login", "/api/logout",
            "/api/two-step/start", "/api/two-step/confirm", "/api/two-step/off", "/api/todo/save", "/api/todo/delete",
            "/api/player/rank", "/api/player/coins", "/api/player/punish", "/api/player/lift",
            "/api/broadcasts/add", "/api/broadcasts/cancel", "/api/reports/handle",
            "/api/update", "/api/restart", "/api/plugin", "/api/own", "/api/backup", "/api/backup/restore",
            "/api/pack/upload", "/api/board/key", "/api/discord/do", "/api/discord/link", "/api/discord/unlink", "/api/discord/ticket/close", "/api/discord/apply/decide", "/api/nights/add", "/api/nights/cancel", "/api/week/pick", "/api/week/post", "/api/cosmetics/save", "/api/cosmetics/delete", "/api/maps/photo", "/api/maps/photo/delete", "/api/maps/note", "/api/maps/switch", "/api/sharing/start",
            "/api/chat/say", "/api/events/add", "/api/events/cancel", "/api/player/note", "/api/player/note/delete", "/api/player/gift", "/api/player/tag", "/api/player/tags/show",
            "/api/show", "/api/themes/add", "/api/themes/change", "/api/themes/use", "/api/themes/delete");

    private Object route(HttpExchange ex, Connection c) throws SQLException, IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        boolean post = method.equals("POST");
        if (!post && !method.equals("GET")) {
            throw new Refused(405, "That request is not supported.");
        }
        // A page on another site cannot set this header on a request it makes a browser send here.
        if (post && !"1".equals(ex.getRequestHeaders().getFirst("X-Studio"))) {
            throw new Refused(403, "That request did not come from the Studio.");
        }
        if (!post && POST_ONLY.contains(path)) {
            throw new Refused(405, "That request is not supported.");
        }
        long now = System.currentTimeMillis();
        switch (path) {
            case "/api/health":
                return Map.of("ok", true);
            case "/api/state":
                return Map.of("setupNeeded", !hasUsers(c), "signedIn", session(ex, c, now) != null);
            case "/api/setup":
                return setup(ex, c, now, json(ex));
            case "/api/login":
                return login(ex, c, now, json(ex));
            default:
        }
        String user = session(ex, c, now);
        if (user == null) {
            throw new Refused(401, "Sign in first.");
        }
        String query = ex.getRequestURI().getQuery();
        switch (path) {
            case "/api/logout":
                String token = cookie(ex);
                if (token != null) {
                    update(c, "DELETE FROM studio_sessions WHERE token_hash = ?", Publishing.hash(token.getBytes(StandardCharsets.UTF_8)));
                }
                setCookie(ex, "", 0);
                return Map.of("ok", true);
            case "/api/minecraft":
                return Minecraft.state();
            case "/api/servers":
                return Map.of("servers", servers(c, now));
            case "/api/files":
                List<Map<String, Object>> every = files(c).stream().filter(f -> !Design.isTheme((String) f.get("path"))).toList();
                return Map.of("files", every.stream().filter(f -> Publishing.owner((String) f.get("path")) == null).toList(),
                        "own", every.stream().filter(f -> Publishing.owner((String) f.get("path")) != null)
                                .map(f -> Map.of("server", Publishing.owner((String) f.get("path")), "path", Publishing.plain((String) f.get("path")))).toList());
            case "/api/pack":
                return post ? change(c, now, user, "resource-pack", json(ex), Outside::usePack) : Outside.pack(c);
            case "/api/pack/upload":
                String packName = param(query, "name").replaceAll("[^A-Za-z0-9 ._()-]", "");
                Map<String, Object> uploaded = Outside.upload(c, packName.length() > 120 ? packName.substring(0, 120) : packName,
                        ex.getRequestBody().readNBytes(Outside.MOST_PACK_BYTES + 1), now);
                log(c, now, user, "pack-uploaded", packName);
                return uploaded;
            case "/api/board":
                return post ? change(c, now, user, "leaderboard", json(ex), Outside::saveBoard) : Outside.board(c, now);
            case "/api/board/key":
                log(c, now, user, "leaderboard", "New key");
                return Map.of("key", Outside.newKey(c));
            case "/api/discord":
                return post ? change(c, now, user, "discord", json(ex), discord::save) : discord.page(c);
            case "/api/discord/do":
                return change(c, now, user, "discord", json(ex), discord::act);
            case "/api/discord/link":
                return change(c, now, user, "discord-linked", json(ex), discord::link);
            case "/api/discord/unlink":
                return change(c, now, user, "discord-linked", json(ex), discord::unlink);
            case "/api/discord/ticket/close":
                return change(c, now, user, "ticket-closed", json(ex), discord.club()::closeFromStudio);
            case "/api/discord/apply/decide":
                return change(c, now, user, "application", json(ex), discord::finalise);
            case "/api/nights":
                return Map.of("nights", Club.nights(c), "ready", !discord.channelsNow(c).isEmpty());
            case "/api/nights/add":
                return change(c, now, user, "night-planned", json(ex), discord.club()::addNight);
            case "/api/nights/cancel":
                return change(c, now, user, "night-cancelled", json(ex), discord.club()::cancelNight);
            case "/api/week": {
                if (post) {
                    return change(c, now, user, "game-week", json(ex), Week::save);
                }
                Map<String, Object> week = Week.page(c, now);
                week.put("channels", discord.channelsNow(c));
                return week;
            }
            case "/api/week/pick":
                return change(c, now, user, "game-week", json(ex), Week::pick);
            case "/api/week/post":
                return change(c, now, user, "game-week", json(ex), discord::postWeek);
            case "/api/cosmetics":
                return Cosmetics.page(c, now);
            case "/api/tags":
                return Cosmetics.tags(c);
            case "/api/cosmetics/save":
                return change(c, now, user, "cosmetic", json(ex), Cosmetics::save);
            case "/api/cosmetics/delete":
                return change(c, now, user, "cosmetic", json(ex), Cosmetics::delete);
            case "/api/maps":
                return Maps.page(c, now);
            case "/api/maps/photo":
                Map<String, Object> photo = Maps.photo(c, param(query, "arena"), ex.getRequestBody().readNBytes(Maps.MOST_PHOTO_BYTES + 1), now);
                log(c, now, user, "map-changed", String.valueOf(photo.get("what")));
                return photo;
            case "/api/maps/photo/delete":
                return change(c, now, user, "map-changed", json(ex), Maps::forget);
            case "/api/maps/note":
                return change(c, now, user, "map-changed", json(ex), Maps::note);
            case "/api/maps/switch":
                return change(c, now, user, "map-changed", json(ex), Maps::turn);
            case "/api/sharing":
                return Map.of("servers", Sharing.servers(c, now), "files", Sharing.files(c));
            case "/api/sharing/start":
                return change(c, now, user, "sharing", json(ex), Sharing::start);
            case "/api/own":
                return change(c, now, user, "own-version", json(ex), StudioServer::ownVersion);
            case "/api/backup":
                return change(c, now, user, "backup-asked", json(ex), Upkeep::backup);
            case "/api/backup/restore":
                JsonObject restore = json(ex);
                sure(ex, c, now, user, restore);
                return change(c, now, user, "player-restored", restore, Upkeep::restore);
            case "/api/file":
                return file(c, param(query, "path"));
            case "/api/players":
                return Map.of("players", Players.search(c, query != null && query.startsWith("q=") ? param(query, "q") : "", now));
            case "/api/player":
                return Players.profile(c, param(query, "uuid"), now);
            case "/api/player/rank":
                return change(c, now, user, "rank-changed", json(ex), Players::rank);
            case "/api/player/coins":
                return change(c, now, user, "coins-changed", json(ex), Players::coins);
            case "/api/player/punish":
                return change(c, now, user, "punished", json(ex), Players::punish);
            case "/api/player/lift":
                return change(c, now, user, "punishment-lifted", json(ex), Players::lift);
            case "/api/broadcasts":
                return Map.of("broadcasts", Broadcasts.list(c));
            case "/api/broadcasts/add":
                Object added = change(c, now, user, "announcement-added", json(ex), Broadcasts::add);
                Broadcasts.tick(c, System.currentTimeMillis());
                return added;
            case "/api/broadcasts/cancel":
                return change(c, now, user, "announcement-cancelled", json(ex), Broadcasts::cancel);
            case "/api/moderation":
                return Players.moderation(c, now);
            case "/api/reports/handle":
                return change(c, now, user, "report-handled", json(ex), Players::handleReport);
            case "/api/chat":
                Watch.tick(c, now);
                return Map.of("lines", Watch.chat(c, Long.parseLong(param(query, "after").replaceAll("\\D", "0"))));
            case "/api/chat/say":
                return change(c, now, user, "chat-said", json(ex), Watch::say);
            case "/api/events":
                return Map.of("events", Watch.events(c));
            case "/api/events/add":
                return change(c, now, user, "event-planned", json(ex), Watch::addEvent);
            case "/api/events/cancel":
                return change(c, now, user, "event-cancelled", json(ex), Watch::cancelEvent);
            case "/api/player/timeline":
                return Watch.timeline(c, param(query, "uuid"));
            case "/api/player/note":
                return change(c, now, user, "note-added", json(ex), Watch::addNote);
            case "/api/player/note/delete":
                return change(c, now, user, "note-deleted", json(ex), Watch::deleteNote);
            case "/api/player/tags":
                return Tagging.of(c, param(query, "uuid"));
            case "/api/tag":
                return Map.of("players", Tagging.holders(c, param(query, "key")));
            case "/api/player/tag":
                return change(c, now, user, "player-tag", json(ex), Tagging::set);
            case "/api/player/tags/show":
                return change(c, now, user, "player-tag", json(ex), Tagging::show);
            case "/api/player/gift":
                return change(c, now, user, "gift", json(ex), Watch::gift);
            case "/api/show":
                // (Not in the audit log: nothing is changed.)
                return Map.of("ok", true, "what", Design.show(c, json(ex), now));
            case "/api/changes":
                return Map.of("changes", Design.changes(c));
            case "/api/favourites":
                return post ? Design.favourites(c, json(ex)) : Map.of("pages", Design.favourites(c));
            case "/api/themes":
                return Design.themes(c, now);
            case "/api/themes/add":
                return change(c, now, user, "theme", json(ex), Design::add);
            case "/api/themes/change":
                return change(c, now, user, "theme", json(ex), Design::change);
            case "/api/themes/use":
                return change(c, now, user, "theme", json(ex), Design::use);
            case "/api/themes/delete":
                return change(c, now, user, "theme", json(ex), Design::delete);
            case "/api/analytics":
                return Watch.analytics(c, now, param(query, "offset"));
            case "/api/releases":
                return Map.of("releases", upkeep.releases(now).stream().map(Upkeep::row).toList());
            case "/api/update":
                JsonObject wanted = json(ex);
                sure(ex, c, now, user, wanted);
                return change(c, now, user, "update-asked", wanted, upkeep::update);
            case "/api/restart":
                return change(c, now, user, "restart-prepared", json(ex), Upkeep::prepare);
            case "/api/plugin":
                JsonObject shelf = json(ex);
                sure(ex, c, now, user, shelf);
                return change(c, now, user, "plugin-changed", shelf, Upkeep::plugin);
            case "/api/answer":
                return Reading.answer(c, param(query, "ask"));
            case "/api/economy":
                return Reading.economy(c, now);
            case "/api/games":
                return Reading.games(c, now);
            case "/api/session":
                return post ? change(c, now, user, "session-control", json(ex), Reading::control) : Reading.answer(c, param(query, "ask"));
            case "/api/history":
                return Map.of("versions", history(c, param(query, "path")));
            case "/api/history/version":
                return version(c, param(query, "path"), param(query, "id"));
            case "/api/server":
                return Map.of("files", serverFiles(c, param(query, "name")));
            case "/api/publish":
                return post ? publish(c, now, user, json(ex)) : published(c, now, param(query, "id"));
            case "/api/security":
                return Map.of("username", user, "twoStep", twoStep(c, user) != null, "recoveryLeft", recoveryLeft(c, user));
            case "/api/two-step/start":
                return startTwoStep(ex, c, now, user, json(ex));
            case "/api/two-step/confirm":
                return confirmTwoStep(ex, c, now, user, json(ex));
            case "/api/two-step/off":
                return stopTwoStep(ex, c, now, user, json(ex));
            case "/api/todo":
                return Map.of("items", todo(c));
            case "/api/todo/save":
                return saveTodo(c, now, json(ex));
            case "/api/todo/delete":
                if (update(c, "DELETE FROM studio_todo WHERE id = ?", number(json(ex), "id")) == 0) {
                    throw new Refused(404, "That item is no longer on the list.");
                }
                return Map.of("ok", true);
            case "/api/audit":
                return Map.of("entries", audit(c));
            default:
                throw new Refused(404, "There is nothing at that address.");
        }
    }

    /** One change to a player: all of it is saved, with its line in the audit log, or none of it. */
    private interface Change {
        String make(Connection c, JsonObject in, long now) throws SQLException;
    }

    private Object change(Connection c, long now, String user, String action, JsonObject in, Change change) throws SQLException {
        c.setAutoCommit(false);
        try {
            String what = change.make(c, in, now);
            log(c, now, user, action, what);
            c.commit();
            return Map.of("ok", true, "what", what);
        } catch (RuntimeException | SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }

    // ---- Accounts ---------------------------------------------------------------------------

    private Object setup(HttpExchange ex, Connection c, long now, JsonObject in) throws SQLException {
        if (hasUsers(c)) {
            throw new Refused(409, "The Studio is already set up.");
        }
        String ip = address(ex);
        checkLimit(ip, now);
        String code = text(in, "code");
        if (!java.security.MessageDigest.isEqual(code.getBytes(StandardCharsets.UTF_8), setupCode.getBytes(StandardCharsets.UTF_8))) {
            limiter.failed(ip, now);
            throw new Refused(403, "That setup code is not right. It is printed in the Studio's log.");
        }
        String username = text(in, "username").trim();
        String password = text(in, "password");
        if (!username.matches("[A-Za-z0-9_.-]{3,32}")) {
            throw new Refused(400, "The username must be 3 to 32 letters, digits, dots, dashes or underscores.");
        }
        String weak = Passwords.weak(password, username);
        if (weak != null) {
            throw new Refused(400, "Choose another password: " + weak + ".");
        }
        update(c, "INSERT INTO studio_users (username, password, created) VALUES (?, ?, ?)", username, Passwords.hash(password), now);
        log(c, now, username, "account-created", "The owner account was created.");
        return Map.of("ok", true);
    }

    private Object login(HttpExchange ex, Connection c, long now, JsonObject in) throws SQLException {
        String ip = address(ex);
        checkLimit(ip, now);
        String username = text(in, "username").trim();
        String password = text(in, "password");
        String stored = passwordOf(c, username);
        // An unknown username costs the same time as a wrong password, so the answer does not reveal which it was.
        boolean ok = Passwords.matches(password, stored == null ? DUMMY : stored) && stored != null;
        if (!ok) {
            limiter.failed(ip, now);
            log(c, now, username.length() > 64 ? username.substring(0, 64) : username, "sign-in-refused", "From " + ip);
            throw new Refused(401, "That username or password is not right.");
        }
        TwoStep second = twoStep(c, username);
        if (second != null) {
            String code = in.has("code") ? text(in, "code") : "";
            if (code.isBlank()) {
                // The right password alone does not sign in: the page now asks for the code.
                return Map.of("ok", false, "codeNeeded", true);
            }
            checkCode(ex, c, now, username, second, code);
        }
        limiter.succeeded(ip);
        String token = Passwords.token(32);
        update(c, "DELETE FROM studio_sessions WHERE seen < ? OR created < ?", now - IDLE_MS, now - MAX_SESSION_MS);
        update(c, "INSERT INTO studio_sessions (token_hash, username, created, seen) VALUES (?, ?, ?, ?)",
                Publishing.hash(token.getBytes(StandardCharsets.UTF_8)), username, now, now);
        setCookie(ex, token, MAX_SESSION_MS / 1000);
        log(c, now, username, "signed-in", "From " + ip);
        return Map.of("ok", true, "username", username);
    }

    private String passwordOf(Connection c, String username) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT password FROM studio_users WHERE username = ?")) {
            st.setString(1, username);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    // ---- Two-step login ---------------------------------------------------------------------

    private record TwoStep(String secret, long lastStep) {
    }

    /** The account's authenticator, or null while two-step login is off. */
    private TwoStep twoStep(Connection c, String username) throws SQLException {
        return twoStep(c, username, true);
    }

    private TwoStep twoStep(Connection c, String username, boolean active) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT secret, last_step FROM studio_two_step WHERE username = ? AND active = ?")) {
            st.setString(1, username);
            st.setInt(2, active ? 1 : 0);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? new TwoStep(rs.getString(1), rs.getLong(2)) : null;
            }
        }
    }

    /** What changes the programs a server runs needs a fresh code from the authenticator, not only a signed-in page. */
    private void sure(HttpExchange ex, Connection c, long now, String user, JsonObject in) throws SQLException {
        TwoStep second = twoStep(c, user);
        if (second == null) {
            throw new Refused(403, "Turn on two-step login under Security first. This needs a code from your app.");
        }
        checkCode(ex, c, now, user, second, text(in, "code"));
    }

    private int recoveryLeft(Connection c, String username) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT COUNT(*) FROM studio_recovery WHERE username = ?")) {
            st.setString(1, username);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Refuses unless this is the app's current code or an unused recovery code; either works once. Wrong codes are
     * counted for the account as well as the address: only someone with the password gets this far, so it cannot be
     * used to lock the owner out, and changing address does not give more guesses.
     */
    private void checkCode(HttpExchange ex, Connection c, long now, String username, TwoStep second, String code) throws SQLException {
        String account = "code:" + username;
        checkLimit(account, now);
        long step = Totp.match(second.secret(), code, now, second.lastStep());
        // The database decides who was first, so two requests with one code cannot both get in.
        boolean ok = step >= 0
                ? update(c, "UPDATE studio_two_step SET last_step = ? WHERE username = ? AND active = 1 AND last_step < ?", step, username, step) == 1
                : update(c, "DELETE FROM studio_recovery WHERE username = ? AND code_hash = ?", username, Totp.recoveryHash(code)) == 1;
        if (!ok) {
            limiter.failed(account, now);
            limiter.failed(address(ex), now);
            log(c, now, username, "code-refused", "From " + address(ex));
            throw new Refused(401, "That code is not right. Use the newest one from your app.");
        }
        limiter.succeeded(account);
        if (step < 0) {
            log(c, now, username, "recovery-code-used", recoveryLeft(c, username) + " left");
        }
    }

    /** Changing how the account signs in needs the password again, not just an open page. */
    private void confirmPassword(HttpExchange ex, Connection c, long now, String user, JsonObject in) throws SQLException {
        String ip = address(ex);
        checkLimit(ip, now);
        if (!Passwords.matches(text(in, "password"), passwordOf(c, user))) {
            limiter.failed(ip, now);
            throw new Refused(403, "That password is not right.");
        }
    }

    private Object startTwoStep(HttpExchange ex, Connection c, long now, String user, JsonObject in) throws SQLException {
        confirmPassword(ex, c, now, user, in);
        if (twoStep(c, user) != null) {
            throw new Refused(409, "Two-step login is already on.");
        }
        String secret = Totp.newSecret();
        update(c, "DELETE FROM studio_two_step WHERE username = ? AND active = 0", user);
        update(c, "INSERT INTO studio_two_step (username, secret, active, last_step) VALUES (?, ?, 0, -1)", user, secret);
        return Map.of("secret", secret, "link", Totp.link(secret, user));
    }

    /** Turned on only once the app has shown a right code, so a failed scan cannot lock the owner out. */
    private Object confirmTwoStep(HttpExchange ex, Connection c, long now, String user, JsonObject in) throws SQLException {
        TwoStep waiting = twoStep(c, user, false);
        if (waiting == null) {
            throw new Refused(409, "Start again: there is no authenticator waiting to be confirmed.");
        }
        checkLimit("code:" + user, now);
        long step = Totp.match(waiting.secret(), text(in, "code"), now, waiting.lastStep());
        if (step < 0) {
            limiter.failed("code:" + user, now);
            throw new Refused(400, "That code is not right. Check that your phone's clock is set automatically.");
        }
        List<String> codes = Totp.recoveryCodes();
        c.setAutoCommit(false);
        try {
            if (update(c, "UPDATE studio_two_step SET active = 1, last_step = ? WHERE username = ? AND active = 0 AND secret = ?",
                    step, user, waiting.secret()) != 1) {
                throw new Refused(409, "Start again: the authenticator was changed in another window.");
            }
            update(c, "DELETE FROM studio_recovery WHERE username = ?", user);
            for (String code : codes) {
                update(c, "INSERT INTO studio_recovery (username, code_hash) VALUES (?, ?)", user, Totp.recoveryHash(code));
            }
            // Anyone signed in elsewhere with only the password has to sign in again, with a code.
            update(c, "DELETE FROM studio_sessions WHERE username = ? AND token_hash <> ?", user,
                    Publishing.hash(cookie(ex).getBytes(StandardCharsets.UTF_8)));
            log(c, now, user, "two-step-on", null);
            c.commit();
        } catch (RuntimeException | SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
        limiter.succeeded("code:" + user);
        return Map.of("ok", true, "recoveryCodes", codes);
    }

    private Object stopTwoStep(HttpExchange ex, Connection c, long now, String user, JsonObject in) throws SQLException {
        confirmPassword(ex, c, now, user, in);
        TwoStep second = twoStep(c, user);
        if (second == null) {
            throw new Refused(409, "Two-step login is already off.");
        }
        checkCode(ex, c, now, user, second, text(in, "code"));
        update(c, "DELETE FROM studio_two_step WHERE username = ?", user);
        update(c, "DELETE FROM studio_recovery WHERE username = ?", user);
        log(c, now, user, "two-step-off", null);
        return Map.of("ok", true);
    }

    private static final String DUMMY = Passwords.hash("no account has this password");

    private void checkLimit(String ip, long now) {
        long wait = limiter.blockedFor(ip, now);
        if (wait > 0) {
            throw new Refused(429, "Too many wrong tries. Try again in " + Math.max(1, wait / 60_000L) + " minutes.");
        }
    }

    /** The signed-in username, or null. A session ends after 30 minutes idle and after 12 hours whatever happens. */
    private String session(HttpExchange ex, Connection c, long now) throws SQLException {
        String token = cookie(ex);
        if (token == null) {
            return null;
        }
        String hash = Publishing.hash(token.getBytes(StandardCharsets.UTF_8));
        try (PreparedStatement st = c.prepareStatement("SELECT username, created, seen FROM studio_sessions WHERE token_hash = ?")) {
            st.setString(1, hash);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next() || now - rs.getLong(3) > IDLE_MS || now - rs.getLong(2) > MAX_SESSION_MS) {
                    return null;
                }
                String user = rs.getString(1);
                // A page left open keeps asking for the servers' status; that is not the owner using the Studio.
                if (!"1".equals(ex.getRequestHeaders().getFirst("X-Studio-Unattended"))) {
                    update(c, "UPDATE studio_sessions SET seen = ? WHERE token_hash = ?", now, hash);
                }
                return user;
            }
        }
    }

    /**
     * Who is asking. Behind a host's own proxy every request arrives from that proxy, so the header that proxy sets
     * (STUDIO_ADDRESS_HEADER) is used; without that setting no header is believed, because anyone can send one.
     * In a list, only the last entry was added by the proxy.
     */
    private String address(HttpExchange ex) {
        String passed = addressHeader.isEmpty() ? null : ex.getRequestHeaders().getFirst(addressHeader);
        if (passed != null) {
            String last = passed.substring(passed.lastIndexOf(',') + 1).trim();
            if (last.matches("[0-9a-fA-F.:]{3,45}")) {
                return last;
            }
        }
        return ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private static String cookie(HttpExchange ex) {
        for (String header : ex.getRequestHeaders().getOrDefault("Cookie", List.of())) {
            for (String part : header.split(";")) {
                String p = part.trim();
                if (p.startsWith("studio_session=") && p.length() > 15) {
                    return p.substring(15);
                }
            }
        }
        return null;
    }

    private void setCookie(HttpExchange ex, String token, long maxAgeSeconds) {
        ex.getResponseHeaders().add("Set-Cookie", "studio_session=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + maxAgeSeconds
                + (secureCookies ? "; Secure" : ""));
    }

    // ---- Servers ----------------------------------------------------------------------------

    private List<Map<String, Object>> servers(Connection c, long now) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT server, updated, data FROM server_status ORDER BY server")) {
            while (rs.next()) {
                // A server that was stopped writes the time below zero.
                boolean stopped = rs.getLong(2) < 0;
                long ago = now - Math.abs(rs.getLong(2));
                if (ago > FORGET_MS) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("server", rs.getString(1));
                row.put("online", !stopped && ago <= Publishing.ONLINE_WITHIN_MS);
                row.put("stopped", stopped);
                row.put("lastSeenAgoMs", ago);
                String data = rs.getString(3);
                try {
                    row.put("status", data == null ? null : JsonParser.parseString(data));
                } catch (RuntimeException e) {
                    row.put("status", null);
                }
                out.add(row);
            }
        }
        return out;
    }

    // ---- Settings files ---------------------------------------------------------------------

    private List<Map<String, Object>> files(Connection c) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT path, hash, origin, updated FROM shared_files ORDER BY path")) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("path", rs.getString(1));
                row.put("hash", rs.getString(2));
                row.put("origin", rs.getString(3));
                row.put("updated", rs.getLong(4));
                out.add(row);
            }
        }
        return out;
    }

    private Object file(Connection c, String path) throws SQLException {
        if (!Publishing.validPath(path)) {
            throw new Refused(400, "That is not a settings file.");
        }
        try (PreparedStatement st = c.prepareStatement("SELECT hash, content, origin, updated FROM shared_files WHERE path = ?")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next()) {
                    throw new Refused(404, "No server has shared " + path + " yet.");
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("path", path);
                row.put("hash", rs.getString(1));
                row.put("content", new String(rs.getBytes(2), StandardCharsets.UTF_8));
                row.put("origin", rs.getString(3));
                row.put("updated", rs.getLong(4));
                return row;
            }
        }
    }

    /**
     * A new version of a settings file for every server: checked, stored with the one it replaces kept in the
     * history, and announced. The servers fetch it, apply it and report the version they then run.
     */
    private Object publish(Connection c, long now, String user, JsonObject in) throws SQLException {
        String path = text(in, "path");
        String content = text(in, "content");
        String baseHash = text(in, "baseHash");
        if (!Publishing.validPath(path)) {
            throw new Refused(400, "That is not a settings file.");
        }
        String mistake = Publishing.mistake(content);
        if (mistake != null) {
            throw new Refused(422, "Not published, the file has a mistake: " + mistake);
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String hash = Publishing.hash(bytes);
        c.setAutoCommit(false);
        try {
            String current;
            try (PreparedStatement st = c.prepareStatement("SELECT hash FROM shared_files WHERE path = ? FOR UPDATE")) {
                st.setString(1, path);
                try (ResultSet rs = st.executeQuery()) {
                    if (!rs.next()) {
                        throw new Refused(404, "No server has shared " + path + " yet, so there is nothing to change.");
                    }
                    current = rs.getString(1);
                }
            }
            if (!current.equals(baseHash)) {
                throw new Refused(409, "This file changed on the network while you were editing it. Reload it and make the change again.");
            }
            if (current.equals(hash)) {
                throw new Refused(400, "Nothing was changed.");
            }
            update(c, "INSERT INTO shared_file_history (path, hash, content, origin, updated)"
                    + " SELECT path, hash, content, origin, updated FROM shared_files WHERE path = ?", path);
            forgetOldVersions(c, path);
            try (PreparedStatement st = c.prepareStatement("UPDATE shared_files SET hash = ?, content = ?, origin = ?, updated = ? WHERE path = ?")) {
                st.setString(1, hash);
                st.setBytes(2, bytes);
                st.setString(3, ORIGIN);
                st.setLong(4, now);
                st.setString(5, path);
                st.executeUpdate();
            }
            long eventId;
            try (PreparedStatement st = c.prepareStatement(
                    "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, '*', 'settings', NULL, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                st.setLong(1, now);
                st.setString(2, ORIGIN);
                st.setString(3, path);
                st.executeUpdate();
                try (ResultSet keys = st.getGeneratedKeys()) {
                    keys.next();
                    eventId = keys.getLong(1);
                }
            }
            long id;
            try (PreparedStatement st = c.prepareStatement(
                    "INSERT INTO studio_publishes (time, username, path, hash, event_id) VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                st.setLong(1, now);
                st.setString(2, user);
                st.setString(3, path);
                st.setString(4, hash);
                st.setLong(5, eventId);
                st.executeUpdate();
                try (ResultSet keys = st.getGeneratedKeys()) {
                    keys.next();
                    id = keys.getLong(1);
                }
            }
            log(c, now, user, "published", path + " (was " + current.substring(0, 12) + ", now " + hash.substring(0, 12) + ")");
            c.commit();
            return Map.of("id", id, "path", path, "hash", hash);
        } catch (RuntimeException | SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }

    /** Gives one server its own version of a file (a copy of the shared one, to change from there), or takes it away again. */
    private static String ownVersion(Connection c, JsonObject in, long now) throws SQLException {
        String server = text(in, "server"), path = text(in, "path"), own = "@" + server + "/" + path;
        if (Publishing.owner(own) == null || Publishing.owner(path) != null || !Publishing.validPath(path)) {
            throw new Refused(400, "That is not a settings file.");
        }
        if (Reading.rows(c, "SELECT 1 AS x FROM server_status WHERE server = ?", server).isEmpty()) {
            throw new Refused(400, "There is no server called " + server + ".");
        }
        if (Design.OWN.contains(path)) {
            throw new Refused(400, "Every server has its own " + path + " already.");
        }
        boolean make = text(in, "action").equals("make");
        update(c, "INSERT INTO shared_file_history (path, hash, content, origin, updated) SELECT path, hash, content, origin, updated FROM shared_files WHERE path = ?", own);
        int n = make ? update(c, "INSERT IGNORE INTO shared_files (path, hash, content, origin, updated) SELECT ?, hash, content, 'studio', ? FROM shared_files WHERE path = ?", own, now, path)
                : update(c, "DELETE FROM shared_files WHERE path = ?", own);
        if (n == 0) {
            throw new Refused(409, make ? server + " has its own version already, or no server has shared this file." : server + " has no version of its own.");
        }
        Upkeep.event(c, now, "*", "settings", path);
        return server + (make ? " has its own " : " uses the shared ") + path;
    }

    /** As many earlier versions of a file as the Core keeps (SharedSettings.KEPT). */
    static final int KEPT = 10;

    static void forgetOldVersions(Connection c, String path) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT id FROM shared_file_history WHERE path = ? ORDER BY id DESC")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        for (int i = KEPT; i < ids.size(); i++) {
            update(c, "DELETE FROM shared_file_history WHERE id = ?", ids.get(i));
        }
    }

    /** The versions of a file that were replaced, newest first. */
    private List<Map<String, Object>> history(Connection c, String path) throws SQLException {
        if (!Publishing.validPath(path)) {
            throw new Refused(400, "That is not a settings file.");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT id, hash, origin, updated FROM shared_file_history WHERE path = ? ORDER BY id DESC LIMIT 10")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong(1));
                    row.put("hash", rs.getString(2));
                    row.put("origin", rs.getString(3));
                    row.put("updated", rs.getLong(4));
                    out.add(row);
                }
            }
        }
        return out;
    }

    /** An earlier version's text. Restoring one is an ordinary publish of it, with the same checks and the same record. */
    private Object version(Connection c, String path, String id) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT content FROM shared_file_history WHERE path = ? AND id = ?")) {
            st.setString(1, path);
            st.setLong(2, id.matches("[0-9]{1,18}") ? Long.parseLong(id) : -1);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next()) {
                    throw new Refused(404, "That version is no longer kept.");
                }
                return Map.of("content", new String(rs.getBytes(1), StandardCharsets.UTF_8));
            }
        }
    }

    /** Every shared file, and whether this server says it runs the network's version of it. */
    private List<Map<String, Object>> serverFiles(Connection c, String server) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT s.path, COALESCE(o.hash, s.hash), f.hash, f.updated, o.hash IS NOT NULL FROM shared_files s"
                + " LEFT JOIN shared_files o ON o.path = CONCAT('@', ?, '/', s.path)"
                + " LEFT JOIN server_files f ON f.path = s.path AND f.server = ? WHERE s.path NOT LIKE '@%' ORDER BY s.path")) {
            st.setString(1, server);
            st.setString(2, server);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("path", rs.getString(1));
                    row.put("inStep", rs.getString(2).equals(rs.getString(3)));
                    row.put("reported", rs.getString(3) != null);
                    row.put("own", rs.getBoolean(5));
                    row.put("updated", rs.getLong(4));
                    out.add(row);
                }
            }
        }
        return out;
    }

    /** Where a publish stands on each server. A server is "applied" only once it has said it runs that version. */
    private Object published(Connection c, long now, String idText) throws SQLException {
        long id;
        try {
            id = Long.parseLong(idText);
        } catch (NumberFormatException e) {
            throw new Refused(400, "That publish does not exist.");
        }
        String path;
        String hash;
        try (PreparedStatement st = c.prepareStatement("SELECT path, hash FROM studio_publishes WHERE id = ?")) {
            st.setLong(1, id);
            try (ResultSet rs = st.executeQuery()) {
                if (!rs.next()) {
                    throw new Refused(404, "That publish does not exist.");
                }
                path = rs.getString(1);
                hash = rs.getString(2);
            }
        }
        // What each server says it runs. Copied into the Studio's own table, so an older publish still shows who had it.
        try (PreparedStatement st = c.prepareStatement("SELECT server, updated FROM server_files WHERE path = ? AND hash = ?")) {
            st.setString(1, Publishing.plain(path));
            st.setString(2, hash);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    update(c, "INSERT IGNORE INTO studio_applied (publish_id, server, time) VALUES (?, ?, ?)", id, rs.getString(1), rs.getLong(2));
                }
            }
        }
        boolean replaced;
        try (PreparedStatement st = c.prepareStatement("SELECT hash FROM shared_files WHERE path = ?")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                replaced = !rs.next() || !rs.getString(1).equals(hash);
            }
        }
        Map<String, Long> applied = new LinkedHashMap<>();
        try (PreparedStatement st = c.prepareStatement("SELECT server, time FROM studio_applied WHERE publish_id = ?")) {
            st.setLong(1, id);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    applied.put(rs.getString(1), rs.getLong(2));
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean all = true;
        for (Map<String, Object> server : servers(c, now)) {
            String name = (String) server.get("server");
            // One server's own version is only for that server, and a server with its own is not waited for on the shared one.
            if (Publishing.owner(path) != null ? !Publishing.owner(path).equals(name)
                    : !Reading.rows(c, "SELECT 1 AS x FROM shared_files WHERE path = ?", "@" + name + "/" + path).isEmpty()) {
                continue;
            }
            boolean done = applied.containsKey(name);
            all &= done;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("server", name);
            row.put("state", Publishing.state(done, replaced, (Boolean) server.get("online")));
            row.put("appliedAt", applied.get(name));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("path", path);
        out.put("hash", hash);
        out.put("replaced", replaced);
        // A theme is only kept here: there is no server to wait for.
        out.put("appliedEverywhere", all && !rows.isEmpty() || Design.isTheme(path));
        out.put("servers", rows);
        return out;
    }

    // ---- To-do and future projects ----------------------------------------------------------

    private List<Map<String, Object>> todo(Connection c) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, title, note, status, updated FROM studio_todo ORDER BY id DESC LIMIT 500")) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong(1));
                row.put("title", rs.getString(2));
                row.put("note", rs.getString(3));
                row.put("status", rs.getString(4));
                row.put("updated", rs.getLong(5));
                out.add(row);
            }
        }
        return out;
    }

    /** With an id: changes that item. Without: adds one. */
    private Object saveTodo(Connection c, long now, JsonObject in) throws SQLException {
        String title = text(in, "title").strip();
        String note = text(in, "note").strip();
        String status = text(in, "status");
        if (title.isEmpty() || title.length() > 200) {
            throw new Refused(400, "Give it a title of up to 200 characters.");
        }
        if (note.length() > 5000) {
            throw new Refused(400, "The note is longer than 5000 characters.");
        }
        if (!java.util.Set.of("idea", "todo", "doing", "done").contains(status)) {
            throw new Refused(400, "That status does not exist.");
        }
        if (!in.has("id")) {
            update(c, "INSERT INTO studio_todo (title, note, status, updated) VALUES (?, ?, ?, ?)", title, note, status, now);
        } else if (update(c, "UPDATE studio_todo SET title = ?, note = ?, status = ?, updated = ? WHERE id = ?",
                title, note, status, now, number(in, "id")) == 0) {
            throw new Refused(404, "That item is no longer on the list.");
        }
        return Map.of("ok", true);
    }

    // ---- Audit log --------------------------------------------------------------------------

    static void log(Connection c, long now, String user, String action, String detail) throws SQLException {
        update(c, "INSERT INTO studio_audit (time, username, action, detail) VALUES (?, ?, ?, ?)", now, user, action, detail);
    }

    private List<Map<String, Object>> audit(Connection c) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT time, username, action, detail FROM studio_audit ORDER BY id DESC LIMIT 200")) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("time", rs.getLong(1));
                row.put("username", rs.getString(2));
                row.put("action", rs.getString(3));
                row.put("detail", rs.getString(4));
                out.add(row);
            }
        }
        return out;
    }

    // ---- Small helpers ----------------------------------------------------------------------

    static int update(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement st = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                st.setObject(i + 1, values[i]);
            }
            return st.executeUpdate();
        }
    }

    private static JsonObject json(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] raw = in.readNBytes(2 * Publishing.MAX_BYTES + 1);
            if (raw.length > 2 * Publishing.MAX_BYTES) {
                throw new Refused(413, "That request is too large.");
            }
            return JsonParser.parseString(new String(raw, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            if (e instanceof Refused r) {
                throw r;
            }
            throw new Refused(400, "That request could not be read.");
        }
    }

    static String text(JsonObject in, String key) {
        if (in == null || !in.has(key) || !in.get(key).isJsonPrimitive()) {
            throw new Refused(400, "The request is missing \"" + key + "\".");
        }
        return in.get(key).getAsString();
    }

    static long number(JsonObject in, String key) {
        try {
            return Long.parseLong(text(in, key));
        } catch (NumberFormatException e) {
            throw new Refused(400, "\"" + key + "\" must be a whole number.");
        }
    }

    private static String param(String query, String key) {
        if (query != null) {
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).equals(key)) {
                    return java.net.URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
                }
            }
        }
        throw new Refused(400, "The request is missing \"" + key + "\".");
    }
}
