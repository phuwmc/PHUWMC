package com.phuwmc.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.DiscordApi.Failed;
import com.phuwmc.studio.StudioServer.Refused;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The Discord bot: public chat both ways, the live list of most wins, pings for staff, roles that follow the rank in
 * the game, and a weekly summary. Everything is set on the Studio's Discord page. The bot has four commands (/link,
 * /unlink, /online, /top) and none of them changes anything on a server; ranks, coins and punishments stay in the Studio.
 */
final class Discord {

    interface Database {
        Connection open() throws SQLException;
    }

    private static final int GOLD = 0xFFAA00, RED = 0xE5484D, GREEN = 0x30A46C, BLUE = 0x6475F5;
    /** View, send, embed, history, react, ping any role, manage roles, manage webhooks; manage and create events; manage, make and write in private threads. */
    static final long NEEDS = 1L << 10 | 1L << 11 | 1L << 14 | 1L << 16 | 1L << 6 | 1L << 17 | 1L << 28 | 1L << 29
            | 1L << 33 | 1L << 44 | 1L << 34 | 1L << 36 | 1L << 38;
    /** A role with one of these is never handed out because of a rank: kick, ban, administrator, manage channels, server, messages, roles, webhooks. */
    static final long POWERS = 1L << 1 | 1L << 2 | 1L << 3 | 1L << 4 | 1L << 5 | 1L << 13 | 1L << 28 | 1L << 29;
    private static final long LINE_KEPT = 5 * 60_000L, SILENT = 90_000L, OFF_TOO_LONG = 5 * 60_000L, ROLE_AGAIN = 6 * 3600_000L, WELCOME_AGAIN = 10 * 60_000L;
    private static final List<String> MODES = List.of("off", "post", "ping");

    private final Database db;
    private final DiscordApi api;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("discord-clock").factory());
    private final java.util.concurrent.ExecutorService heard = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("discord-heard").factory());
    private final Club club;
    private final Applications applications;
    private final Limiter codes = new Limiter(5, 15 * 60_000L);

    /** What is not working, by part, in words for the page. */
    private final Map<String, String> problems = new ConcurrentHashMap<>();
    private final Map<String, Long> waitUntil = new HashMap<>();

    Discord(Database db, String base, String token) {
        this.db = db;
        this.api = new DiscordApi(base, token, this::event);
        this.club = new Club(api);
        this.applications = new Applications(api, db, e -> {
            if (e == null) {
                problems.remove("forms");
            } else {
                problems.put("forms", e);
            }
        });
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_discord_links (uuid CHAR(36) PRIMARY KEY, discord_id VARCHAR(24) NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,"
                + " time BIGINT NOT NULL, role VARCHAR(24) NOT NULL DEFAULT '', checked BIGINT NOT NULL DEFAULT 0, here TINYINT NOT NULL DEFAULT 1) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_discord_boosts (uuid CHAR(36) PRIMARY KEY, boosts TINYINT NOT NULL, checked BIGINT NOT NULL)");
        st.execute("CREATE TABLE IF NOT EXISTS studio_discord_codes (code VARCHAR(16) PRIMARY KEY, uuid CHAR(36) NOT NULL, expires BIGINT NOT NULL, used TINYINT NOT NULL DEFAULT 0)");
    }

    void start() {
        if (!api.hasToken()) {
            System.out.println("[Discord] No bot token (DISCORD_BOT_TOKEN), so the bot is off.");
            return;
        }
        api.start();
        clock.scheduleWithFixedDelay(this::tick, 3, 2, TimeUnit.SECONDS);
        applications.start();
    }

    // ---- Settings -----------------------------------------------------------------------------

    static JsonObject defaults() {
        JsonObject out = JsonParser.parseString("""
                {"guild":"","chat":{"on":false,"channel":"","toGame":true,"servers":true},"top":{"on":false,"channel":""},
                 "staff":{"on":false,"channel":"","role":"","servers":"ping","reports":"ping","fresh":"ping","punishments":"post"},
                 "weekly":{"on":false,"channel":"","day":1,"hour":9,"zone":"Australia/Brisbane"},"roles":{"on":false,"both":true,"map":{}},
                 "welcome":{"on":false,"role":""},"tickets":{"on":false,"channel":""},"nights":{"channel":""}}""").getAsJsonObject();
        out.add("about", About.defaults());
        out.add("apply", Applications.defaults());
        return out;
    }

    static JsonObject config(Connection c) throws SQLException {
        return merged(Outside.setting(c, "discord"));
    }

    /** What was saved, with the default for anything a newer version added. */
    static JsonObject merged(String saved) {
        JsonObject out = defaults();
        try {
            JsonObject have = JsonParser.parseString(saved).getAsJsonObject();
            for (String part : have.keySet()) {
                if (have.get(part).isJsonObject() && out.has(part)) {
                    have.getAsJsonObject(part).asMap().forEach(out.getAsJsonObject(part)::add);
                } else {
                    out.add(part, have.get(part));
                }
            }
        } catch (RuntimeException e) {
            // nothing saved yet
        }
        return out;
    }

    private static String str(JsonObject o, String part, String key) {
        return o.getAsJsonObject(part).get(key).getAsString();
    }

    private static boolean on(JsonObject o, String part) {
        return o.getAsJsonObject(part).get("on").getAsBoolean();
    }

    private static String id(String s) {
        if (!s.matches("\\d{0,20}")) {
            throw new Refused(400, "That is not something on Discord.");
        }
        return s;
    }

    /** From the page. Every part is read by name, so nothing else can be stored. */
    String save(Connection c, JsonObject in, long now) throws SQLException {
        JsonObject before = config(c), out = defaults();
        try {
            out.addProperty("guild", id(in.get("guild").getAsString()));
            out.getAsJsonObject("nights").addProperty("channel", id(in.getAsJsonObject("nights").get("channel").getAsString()));
            for (String part : List.of("chat", "top", "staff", "weekly", "tickets")) {
                JsonObject from = in.getAsJsonObject(part), to = out.getAsJsonObject(part);
                to.addProperty("on", from.get("on").getAsBoolean());
                to.addProperty("channel", id(from.get("channel").getAsString()));
                if (on(out, part) && str(out, part, "channel").isEmpty()) {
                    throw new Refused(400, "Choose a channel for everything that is switched on.");
                }
            }
            out.getAsJsonObject("chat").addProperty("toGame", in.getAsJsonObject("chat").get("toGame").getAsBoolean());
            out.getAsJsonObject("chat").addProperty("servers", in.getAsJsonObject("chat").get("servers").getAsBoolean());
            // A page from before this was added does not send it.
            JsonObject about = in.has("about") ? About.clean(in.getAsJsonObject("about")) : before.getAsJsonObject("about");
            about.addProperty("channel", id((in.has("about") ? in : before).getAsJsonObject("about").get("channel").getAsString()));
            out.add("about", about);
            if (on(out, "about") && str(out, "about", "channel").isEmpty()) {
                throw new Refused(400, "Choose a channel for everything that is switched on.");
            }
            JsonObject applying = (in.has("apply") ? in : before).getAsJsonObject("apply"), apply = Applications.clean(applying);
            apply.addProperty("channel", id(applying.get("channel").getAsString()));
            apply.addProperty("decide", id(applying.get("decide").getAsString()));
            out.add("apply", apply);
            if (on(out, "apply") && str(out, "apply", "channel").isEmpty()) {
                throw new Refused(400, "Choose a channel for everything that is switched on.");
            }
            if (str(out, "apply", "decide").equals(out.get("guild").getAsString()) && !str(out, "apply", "decide").isEmpty()) {
                throw new Refused(400, "Not everyone can have the final say about applications. Choose another role.");
            }
            JsonObject staff = in.getAsJsonObject("staff"), weekly = in.getAsJsonObject("weekly");
            String role = id(staff.get("role").getAsString());
            if (!role.isEmpty() && role.equals(out.get("guild").getAsString())) {
                throw new Refused(400, "Choose a staff role to ping, not everyone.");
            }
            out.getAsJsonObject("staff").addProperty("role", role);
            if (on(out, "tickets") && (!on(out, "staff") || role.isEmpty())) {
                throw new Refused(400, "Tickets go to the staff channel, so switch the staff log on first and choose the staff role.");
            }
            if (on(out, "apply") && !Applications.site(c)) {
                throw new Refused(400, "The form is on your public site. Set that up first, on the Public leaderboard page.");
            }
            if (on(out, "apply") && role.isEmpty()) {
                throw new Refused(400, "Staff score the applications, so choose the staff role under Staff log first.");
            }
            if (on(out, "apply") && List.of(str(out, "chat", "channel"), str(out, "tickets", "channel"), str(out, "top", "channel"), str(out, "about", "channel")).contains(str(out, "apply", "channel"))) {
                throw new Refused(400, "Applications need a channel only staff can see, not one players use.");
            }
            for (String k : List.of("servers", "reports", "fresh", "punishments")) {
                String mode = staff.get(k).getAsString();
                if (!MODES.contains(mode)) {
                    throw new Refused(400, "That is not a way to tell staff.");
                }
                out.getAsJsonObject("staff").addProperty(k, mode);
            }
            int day = weekly.get("day").getAsInt(), hour = weekly.get("hour").getAsInt();
            if (day < 1 || day > 7 || hour < 0 || hour > 23) {
                throw new Refused(400, "That is not a day and an hour.");
            }
            out.getAsJsonObject("weekly").addProperty("day", day);
            out.getAsJsonObject("weekly").addProperty("hour", hour);
            out.getAsJsonObject("weekly").addProperty("zone", ZoneId.of(weekly.get("zone").getAsString()).getId());
            JsonObject roles = in.getAsJsonObject("roles"), map = new JsonObject();
            out.getAsJsonObject("roles").addProperty("on", roles.get("on").getAsBoolean());
            out.getAsJsonObject("roles").addProperty("both", (roles.has("both") ? roles : before.getAsJsonObject("roles")).get("both").getAsBoolean());
            for (Map.Entry<String, JsonElement> e : roles.getAsJsonObject("map").entrySet()) {
                if (!e.getValue().getAsString().isEmpty() && e.getKey().matches("[A-Za-z0-9_-]{1,64}")) {
                    map.addProperty(e.getKey(), id(e.getValue().getAsString()));
                }
            }
            out.getAsJsonObject("roles").add("map", map);
            // (A page from before this was added does not send it.)
            JsonObject welcome = (in.has("welcome") ? in : before).getAsJsonObject("welcome");
            out.getAsJsonObject("welcome").addProperty("on", welcome.get("on").getAsBoolean());
            out.getAsJsonObject("welcome").addProperty("role", id(welcome.get("role").getAsString()));
            if (on(out, "welcome") && str(out, "welcome", "role").isEmpty()) {
                throw new Refused(400, "Choose the role that new people get.");
            }
            checkOnDiscord(out);
        } catch (DateTimeException e) {
            throw new Refused(400, "That time zone does not exist.");
        } catch (NullPointerException | IllegalStateException | NumberFormatException | ClassCastException e) {
            throw new Refused(400, "The request is missing something.");
        }
        if (on(out, "weekly") && !on(before, "weekly")) {
            // Switched on just now: the first one is at the next set time, not straight away.
            Outside.setting(c, "discord-weekly", String.valueOf(now));
        }
        if (on(out, "staff") && !on(before, "staff")) {
            seen(c);
        }
        if (!out.getAsJsonObject("roles").equals(before.getAsJsonObject("roles"))) {
            StudioServer.update(c, "UPDATE studio_discord_links SET checked = 0");
        }
        Outside.setting(c, "discord", out.toString());
        problems.clear();
        club.forgetPanel();
        welcomeAt = 0;
        rolesAt = 0;
        synchronized (waitUntil) {
            waitUntil.clear();
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> e : Map.of("chat", "chat", "top", "most wins", "staff", "staff messages", "weekly", "weekly summary", "roles", "roles", "tickets", "tickets", "about", "game modes", "welcome", "role for new people", "apply", "applications").entrySet()) {
            if (on(out, e.getKey())) {
                parts.add(e.getValue());
            }
        }
        parts.sort(null);
        return parts.isEmpty() ? "Everything off" : "On: " + String.join(", ", parts);
    }

    /** Channels and roles must be the chosen Discord server's own, and a rank never leads to a role with staff powers. */
    private void checkOnDiscord(JsonObject cfg) {
        String guild = cfg.get("guild").getAsString();
        if (guild.isEmpty() || !api.connected()) {
            if (on(cfg, "chat") || on(cfg, "top") || on(cfg, "staff") || on(cfg, "weekly") || on(cfg, "roles") || on(cfg, "tickets") || on(cfg, "about") || on(cfg, "welcome") || on(cfg, "apply")) {
                throw new Refused(409, "The bot is not connected to your Discord server yet.");
            }
            return;
        }
        try {
            Set<String> channels = new HashSet<>();
            channels(guild).forEach(ch -> channels.add((String) ch.get("id")));
            for (String part : List.of("chat", "top", "staff", "weekly", "tickets", "nights", "about", "apply")) {
                String ch = str(cfg, part, "channel");
                if (!ch.isEmpty() && !channels.contains(ch)) {
                    throw new Refused(400, "One of the channels no longer exists. Choose it again.");
                }
            }
            Map<String, Map<String, Object>> roles = new HashMap<>();
            roles(guild).forEach(r -> roles.put((String) r.get("id"), r));
            for (Map.Entry<String, JsonElement> e : cfg.getAsJsonObject("roles").getAsJsonObject("map").entrySet()) {
                Map<String, Object> r = roles.get(e.getValue().getAsString());
                if (r == null || !r.get("why").equals("")) {
                    throw new Refused(400, r == null ? "One of the roles no longer exists. Choose it again." : "The role " + r.get("name") + " can't be given for a rank: " + r.get("why") + ".");
                }
            }
            String first = str(cfg, "welcome", "role");
            Map<String, Object> r = roles.get(first);
            if (!first.isEmpty() && (r == null || !r.get("why").equals(""))) {
                throw new Refused(400, r == null ? "The role for new people no longer exists. Choose it again." : "The role " + r.get("name") + " can't be given to new people: " + r.get("why") + ".");
            }
        } catch (Failed e) {
            throw new Refused(502, e.getMessage());
        }
    }

    // ---- What is on Discord -------------------------------------------------------------------

    private static JsonArray list(JsonElement e) {
        return e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private List<Map<String, Object>> channels(String guild) throws Failed {
        List<JsonObject> found = new ArrayList<>();
        for (JsonElement e : list(api.call("GET", "/guilds/" + guild + "/channels", null))) {
            int type = e.getAsJsonObject().get("type").getAsInt();
            if (type == 0 || type == 5) {
                found.add(e.getAsJsonObject());
            }
        }
        found.sort(java.util.Comparator.comparingInt(o -> o.get("position").getAsInt()));
        List<Map<String, Object>> out = new ArrayList<>();
        found.forEach(o -> out.add(Map.of("id", text(o, "id"), "name", text(o, "name"))));
        return out;
    }

    /** Every role but @everyone, the highest first. "why" says why the bot must not or can't give it. */
    private List<Map<String, Object>> roles(String guild) throws Failed {
        List<JsonObject> all = new ArrayList<>();
        list(api.call("GET", "/guilds/" + guild + "/roles", null)).forEach(e -> all.add(e.getAsJsonObject()));
        Set<String> mine = new HashSet<>();
        list(api.call("GET", "/guilds/" + guild + "/members/" + api.botId(), null).getAsJsonObject().get("roles")).forEach(e -> mine.add(e.getAsString()));
        long may = 0;
        for (JsonObject r : all) {
            may |= mine.contains(text(r, "id")) || text(r, "id").equals(guild) ? Long.parseLong(text(r, "permissions")) : 0;
        }
        lacks = lacking(may);
        int top = all.stream().filter(r -> mine.contains(text(r, "id"))).mapToInt(r -> r.get("position").getAsInt()).max().orElse(0);
        all.sort(java.util.Comparator.comparingInt((JsonObject r) -> r.get("position").getAsInt()).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonObject r : all) {
            if (!text(r, "id").equals(guild)) {
                out.add(Map.of("id", text(r, "id"), "name", text(r, "name"), "color", r.get("color").getAsInt(), "why",
                        whyNot(Long.parseLong(text(r, "permissions")), r.get("managed").getAsBoolean(), r.get("position").getAsInt(), top)));
            }
        }
        return out;
    }

    private volatile List<String> lacks = List.of();

    /** What the bot is not allowed to do yet, in words. An administrator may do everything. */
    static List<String> lacking(long may) {
        if ((may & 1L << 3) != 0) {
            return List.of();
        }
        Map<Long, String> words = new LinkedHashMap<>();
        words.put(1L << 28, "manage roles");
        words.put(1L << 29, "manage webhooks (for the chat)");
        words.put(1L << 17, "ping the staff role");
        words.put(1L << 33, "manage events");
        words.put(1L << 36, "make private threads (for tickets)");
        words.put(1L << 34, "manage threads (for tickets)");
        return words.entrySet().stream().filter(e -> (may & e.getKey()) == 0).map(Map.Entry::getValue).toList();
    }

    static String whyNot(long permissions, boolean managed, int position, int botTop) {
        return managed ? "it belongs to a bot" : (permissions & POWERS) != 0 ? "it has staff powers" : position >= botTop ? "it is above the bot's own role" : "";
    }

    record Rank(String id, String name, int color) {
    }

    /** The ranks as a running server has them, the highest first; the last entry of "default" is the one for players without a rank. */
    static List<Rank> ranks(String list) {
        List<Rank> out = new ArrayList<>();
        for (String one : list.split(";")) {
            String[] p = one.split("\\|", -1);
            if (p.length == 3 && !p[0].isEmpty()) {
                out.add(new Rank(p[0], p[1], p[2].matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(p[2].substring(1), 16) : 0));
            }
        }
        return out;
    }

    static JsonObject statusData(Object status) {
        try {
            return JsonParser.parseString(String.valueOf(status)).getAsJsonObject().getAsJsonObject("data");
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    /** One value from the status of a server, a running one if there is one. */
    static String fromStatus(Connection c, String key) throws SQLException {
        for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM server_status ORDER BY updated DESC")) {
            String got = text(statusData(r.get("data")), key);
            if (!got.isEmpty()) {
                return got;
            }
        }
        return "";
    }

    /** Everything the Discord page shows. The token is not part of it, only whether there is one. */
    Map<String, Object> page(Connection c) throws SQLException {
        JsonObject cfg = config(c);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", api.hasToken());
        out.put("connected", api.connected());
        out.put("problem", api.problem());
        out.put("reads", api.reads());
        out.put("joins", api.members());
        out.put("usualRank", fromStatus(c, "ranks.default"));
        out.put("bot", api.botName());
        out.put("invite", api.appId().isEmpty() ? "" : "https://discord.com/oauth2/authorize?client_id=" + api.appId() + "&scope=bot%20applications.commands&permissions=" + NEEDS);
        List<Map<String, Object>> guilds = new ArrayList<>(), channels = List.of(), roles = List.of();
        String said = "";
        if (api.connected()) {
            try {
                for (JsonElement e : list(api.call("GET", "/users/@me/guilds", null))) {
                    guilds.add(Map.of("id", text(e.getAsJsonObject(), "id"), "name", text(e.getAsJsonObject(), "name")));
                }
                String guild = cfg.get("guild").getAsString();
                if (guild.isEmpty() && guilds.size() == 1) {
                    guild = (String) guilds.get(0).get("id");
                    cfg.addProperty("guild", guild);
                }
                String chosen = guild;
                if (!guild.isEmpty() && guilds.stream().anyMatch(g -> g.get("id").equals(chosen))) {
                    channels = channels(guild);
                    roles = roles(guild);
                }
            } catch (Failed e) {
                said = e.getMessage();
            }
        }
        out.put("said", said);
        out.put("lacks", api.connected() && !roles.isEmpty() ? lacks : List.of());
        out.put("tickets", Club.tickets(c));
        out.put("applications", Applications.list(c));
        out.put("site", Applications.site(c));
        out.put("guilds", guilds);
        out.put("channels", channels);
        out.put("roles", roles);
        out.put("ranks", ranks(fromStatus(c, "ranks.list")).stream().map(r -> Map.of("id", r.id(), "name", r.name(), "color", r.color())).toList());
        out.put("config", cfg);
        out.put("games", About.now(c, cfg.getAsJsonObject("about"), About.said(c), Reading.gameServer(c, System.currentTimeMillis()) != null));
        out.put("kinds", About.KINDS);
        out.put("problems", new TreeMap<>(problems));
        out.put("links", Reading.rows(c, "SELECT l.uuid AS uuid, COALESCE(p.name, l.uuid) AS player, l.name AS name, l.discord_id AS discord, l.time AS time, l.here AS here, COALESCE(b.boosts, 0) AS boosts"
                + " FROM studio_discord_links l LEFT JOIN players p ON p.uuid = l.uuid LEFT JOIN studio_discord_boosts b ON b.uuid = l.uuid ORDER BY l.time DESC LIMIT 500"));
        return out;
    }

    /** The Discord channels to choose from; none while the bot is not connected. */
    List<Map<String, Object>> channelsNow(Connection c) throws SQLException {
        String guild = config(c).get("guild").getAsString();
        try {
            return api.connected() && !guild.isEmpty() ? channels(guild) : List.of();
        } catch (Failed e) {
            return List.of();
        }
    }

    Club club() {
        return club;
    }

    /** The final say from the Studio, by the same rules as on Discord. */
    String finalise(Connection c, JsonObject in, long now) throws SQLException {
        if (!api.connected()) {
            throw new Refused(409, "The bot is not connected.");
        }
        try {
            return applications.decide(c, config(c), StudioServer.number(in, "id"), StudioServer.text(in, "accept").equals("true"), "the Studio", now).replaceAll("\\*\\*|\\\\", "").replaceAll(": <@\\d+>", " on Discord");
        } catch (Failed e) {
            throw new Refused(502, words(e));
        }
    }

    String postWeek(Connection c, JsonObject in, long now) throws SQLException {
        String channel = Week.settings(c).channel();
        if (channel.isEmpty() || !api.connected()) {
            throw new Refused(409, channel.isEmpty() ? "Choose a channel and save first." : "The bot is not connected.");
        }
        try {
            club.postWeek(c, channel, now);
        } catch (Failed e) {
            throw new Refused(502, words(e));
        }
        return "Posted the game of the week";
    }

    // ---- Buttons on the page ------------------------------------------------------------------

    String act(Connection c, JsonObject in, long now) throws SQLException {
        String what = StudioServer.text(in, "what");
        if (what.equals("reconnect")) {
            api.reconnect();
            return "Connecting again";
        }
        JsonObject cfg = config(c);
        if (!api.connected()) {
            throw new Refused(409, "The bot is not connected.");
        }
        try {
            switch (what) {
                case "test-chat" -> {
                    String ch = need(cfg, "chat");
                    speak(ch, "green", "**Lobby** ✅ is up. This is a test.");
                    speak(ch, "red", "**Lobby** 🛑 is stopping. This is a test.");
                    speak(ch, "grey", "**Alex**: hello! This is a test.");
                    return "Three test messages in the chat channel";
                }
                case "test-staff" -> {
                    staff(cfg, "ping", "Test", "This is how staff are told about something.", BLUE);
                    return "Test ping for staff";
                }
                case "weekly" -> {
                    post(need(cfg, "weekly"), Map.of("embeds", List.of(weekly(c, now))));
                    return "Weekly summary sent";
                }
                case "make-roles" -> {
                    return makeRoles(c, cfg);
                }
                default -> throw new Refused(400, "That can't be done.");
            }
        } catch (Failed e) {
            throw new Refused(502, words(e));
        }
    }

    private static String need(JsonObject cfg, String part) {
        String ch = str(cfg, part, "channel");
        if (ch.isEmpty()) {
            throw new Refused(400, "Choose a channel and save first.");
        }
        return ch;
    }

    /** A role for every rank that has none: one with the same name if it is harmless, otherwise a new one without any powers. */
    private String makeRoles(Connection c, JsonObject cfg) throws SQLException, Failed {
        String guild = cfg.get("guild").getAsString();
        List<Rank> ranks = ranks(fromStatus(c, "ranks.list"));
        if (guild.isEmpty() || ranks.isEmpty()) {
            throw new Refused(409, guild.isEmpty() ? "Save your Discord server first." : "No server has told the Studio its ranks yet. It needs PHUWMC 3.79.0 or newer.");
        }
        List<Map<String, Object>> have = roles(guild);
        JsonObject map = cfg.getAsJsonObject("roles").getAsJsonObject("map");
        List<String> made = new ArrayList<>(), found = new ArrayList<>();
        for (Rank r : ranks) {
            String mapped = map.has(r.id()) ? map.get(r.id()).getAsString() : "";
            if (have.stream().anyMatch(x -> x.get("id").equals(mapped))) {
                continue;
            }
            Map<String, Object> same = have.stream().filter(x -> ((String) x.get("name")).equalsIgnoreCase(r.name()) && x.get("why").equals("")).findFirst().orElse(null);
            if (same == null) {
                JsonObject role = api.call("POST", "/guilds/" + guild + "/roles",
                        Map.of("name", r.name(), "color", r.color(), "permissions", "0", "hoist", true, "mentionable", false)).getAsJsonObject();
                map.addProperty(r.id(), text(role, "id"));
                made.add(r.name());
            } else {
                map.addProperty(r.id(), (String) same.get("id"));
                found.add(r.name());
            }
        }
        Outside.setting(c, "discord", cfg.toString());
        StudioServer.update(c, "UPDATE studio_discord_links SET checked = 0");
        return made.isEmpty() && found.isEmpty() ? "Every rank already has a role" : (made.isEmpty() ? "" : "Made: " + String.join(", ", made))
                + (found.isEmpty() ? "" : (made.isEmpty() ? "" : ". ") + "Used the role that was there: " + String.join(", ", found));
    }

    /** By hand from the page: for someone who can't come into the game to type the code. */
    String link(Connection c, JsonObject in, long now) throws SQLException {
        String player = StudioServer.text(in, "player").strip(), discord = StudioServer.text(in, "discord").strip();
        List<Map<String, Object>> p = Reading.rows(c, "SELECT uuid AS uuid, name AS name FROM players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1", player.toLowerCase(java.util.Locale.ROOT));
        if (p.isEmpty() || !discord.matches("\\d{15,20}")) {
            throw new Refused(400, p.isEmpty() ? "No player called " + player + " has been on your servers." : "That is not a Discord user ID. It is a number of 17 to 19 digits.");
        }
        try {
            JsonObject m = api.call("GET", "/guilds/" + config(c).get("guild").getAsString() + "/members/" + discord, null).getAsJsonObject();
            String name = called(m, m.getAsJsonObject("user"));
            linked(c, String.valueOf(p.get(0).get("uuid")), discord, name, now);
            return p.get(0).get("name") + " is " + name + " on Discord";
        } catch (Failed e) {
            throw new Refused(e.status == 404 ? 400 : 502, e.status == 404 ? "Nobody with that ID is in your Discord server." : words(e));
        }
    }

    String unlink(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid"));
        String who = drop(c, "uuid", id);
        if (who == null) {
            throw new Refused(404, "They are not linked.");
        }
        return Players.name(c, id) + " is no longer linked to " + who;
    }

    // ---- Links --------------------------------------------------------------------------------

    private void linked(Connection c, String uuid, String discord, String name, long now) throws SQLException {
        // One account each way: an older link of either goes, with the role it gave.
        drop(c, "uuid", uuid);
        drop(c, "discord_id", discord);
        StudioServer.update(c, "INSERT INTO studio_discord_links (uuid, discord_id, name, time) VALUES (?, ?, ?, ?)", uuid, discord, name, now);
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, '*', 'discord-linked', ?, ?)", now, StudioServer.ORIGIN, uuid, name);
    }

    /** Forgets a link and takes its role back. Returns the name it had, or null when there was none. */
    private String drop(Connection c, String column, String value) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT uuid AS uuid, discord_id AS discord, role AS role, name AS name FROM studio_discord_links WHERE "
                + (column.equals("uuid") ? "uuid" : "discord_id") + " = ?", value);
        if (r.isEmpty()) {
            return null;
        }
        String role = String.valueOf(r.get(0).get("role"));
        if (!role.isEmpty() && api.connected()) {
            try {
                api.call("DELETE", "/guilds/" + config(c).get("guild").getAsString() + "/members/" + r.get(0).get("discord") + "/roles/" + role, null);
            } catch (Failed e) {
                if (e.status != 404) {
                    throw new Refused(502, "Their role could not be taken back. " + words(e));
                }
            }
        }
        StudioServer.update(c, "DELETE FROM studio_discord_links WHERE discord_id = ?", r.get(0).get("discord"));
        String linked = String.valueOf(r.get(0).get("uuid"));
        boosts(c, linked, false, System.currentTimeMillis());
        StudioServer.update(c, "DELETE FROM studio_discord_boosts WHERE uuid = ?", linked);
        return String.valueOf(r.get(0).get("name"));
    }

    // ---- The clock ----------------------------------------------------------------------------

    private interface Part {
        void run() throws SQLException, Failed;
    }

    private JsonObject last;
    private long dbSince;
    private boolean dbTold;

    private void tick() {
        long now = System.currentTimeMillis();
        try (Connection c = db.open()) {
            JsonObject cfg = last = config(c);
            if (dbTold && on(cfg, "staff")) {
                part("staff", now, () -> staff(cfg, "post", "The database is back", "The Studio can reach it again.", GREEN));
            }
            dbSince = 0;
            dbTold = false;
            asks(c, now);
            if (!api.connected() || cfg.get("guild").getAsString().isEmpty()) {
                return;
            }
            commands(cfg);
            if (on(cfg, "chat")) {
                part("chat", now, () -> chatOut(c, cfg, now));
            } else {
                baseline = -1;
            }
            if (on(cfg, "top") && now - topAt >= 60_000) {
                part("top", now, () -> top(c, cfg, now));
            }
            if (on(cfg, "about") && now - aboutAt >= 10_000) {
                part("about", now, () -> about(c, cfg, now));
            }
            if (on(cfg, "staff")) {
                part("staff", now, () -> watch(c, cfg, now));
            }
            if (on(cfg, "tickets")) {
                part("tickets", now, () -> club.panel(c, cfg, now));
            }
            part("nights", now, () -> club.nightsTick(c, cfg, now));
            part("week", now, () -> club.weekPost(c, now));
            if (on(cfg, "weekly")) {
                part("weekly", now, () -> weeklyIfDue(c, cfg, now));
            }
            if (now - boostsAt >= 10_000) {
                boostsAt = now;
                part("boosts", now, () -> boosters(c, cfg, now));
            }
            if (on(cfg, "roles") && now - rolesAt >= 10_000) {
                rolesAt = now;
                part("roles", now, () -> giveRoles(c, cfg, now));
            }
            if (on(cfg, "welcome") && api.members() && now >= welcomeAt) {
                welcomeAt = now + WELCOME_AGAIN;
                part("welcome", now, () -> welcomeAll(c, cfg, now));
            }
        } catch (SQLException e) {
            dbSince = dbSince == 0 ? now : dbSince;
            if (now - dbSince > 120_000 && !dbTold && last != null && on(last, "staff") && api.connected()) {
                dbTold = true;
                part("staff", now, () -> staff(last, str(last, "staff", "servers"), "The database can't be reached", "The Studio has not reached it for two minutes. Coins, ranks and saves may not work in the game.", RED));
            }
        } catch (RuntimeException e) {
            System.out.println("[Discord] Error: " + e);
        }
    }

    /** One part's work. When Discord refuses it, the page says so and that part rests for a minute; the others go on. */
    private void part(String name, long now, Part work) {
        synchronized (waitUntil) {
            if (waitUntil.getOrDefault(name, 0L) > now) {
                return;
            }
        }
        try {
            work.run();
            problems.remove(name);
        } catch (Failed e) {
            problems.put(name, words(e));
            synchronized (waitUntil) {
                waitUntil.put(name, now + 60_000);
            }
        } catch (SQLException | RuntimeException e) {
            System.out.println("[Discord] " + name + ": " + e);
            synchronized (waitUntil) {
                waitUntil.put(name, now + 60_000);
            }
        }
    }

    static String words(Failed e) {
        return switch (e.status) {
            case 403 -> "The bot is not allowed to do that. Check that it can see and write in that channel, and that its role is above the rank roles.";
            case 404 -> "That channel or role no longer exists on Discord. Choose it again.";
            default -> e.getMessage();
        };
    }

    private JsonElement post(String channel, Map<String, Object> message) throws Failed {
        Map<String, Object> m = new LinkedHashMap<>(message);
        m.putIfAbsent("allowed_mentions", Map.of("parse", List.of()));
        return api.call("POST", "/channels/" + channel + "/messages", m);
    }

    // ---- Chat: from the game to Discord -------------------------------------------------------

    private long baseline = -1, saidSeen;
    private final Set<Long> sent = new LinkedHashSet<>();
    private final Map<String, State> shown = new HashMap<>();
    private String hook = "", hookChannel = "";
    static final String FROM_DISCORD = "Discord: ";
    /** The cube in three moods: red for what is bad news, green for what is good, grey for chat. From this public repository. */
    private static final String LOGOS = "https://raw.githubusercontent.com/phuwmc/PHUWMC/phuwmc-core/studio-server/logos/";

    /** Everything public goes to one channel, under the name Nano Games: how the servers are, and what players say. */
    private void chatOut(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        Watch.copyChat(c);
        String channel = str(cfg, "chat", "channel");
        if (baseline < 0) {
            baseline = one(c, "SELECT COALESCE(MAX(event_id), 0) AS n FROM studio_chat");
            saidSeen = one(c, "SELECT COALESCE(MAX(id), 0) AS n FROM network_events WHERE kind = 'server-said'");
            sent.clear();
            shown.clear();
        }
        if (cfg.getAsJsonObject("chat").get("servers").getAsBoolean()) {
            serverLines(c, channel, now);
        }
        List<Map<String, Object>> lines = Reading.rows(c, "SELECT event_id AS id, name AS name, body AS body FROM studio_chat WHERE event_id > ? AND time > ? ORDER BY event_id LIMIT 200",
                baseline, now - LINE_KEPT);
        lines.removeIf(l -> sent.contains(((Number) l.get("id")).longValue()) || String.valueOf(l.get("name")).startsWith(FROM_DISCORD));
        for (Bundle b : bundles(lines)) {
            speak(channel, "grey", b.text());
            sent.addAll(b.ids());
        }
        while (sent.size() > 2000) {
            sent.remove(sent.iterator().next());
        }
    }

    /** Up, stopping and gone are read from the servers' own status; restarts and maintenance are what a server said itself. */
    private void serverLines(Connection c, String channel, long now) throws SQLException, Failed {
        for (Map<String, Object> r : Reading.rows(c, "SELECT server AS server, updated AS updated, data AS data FROM server_status ORDER BY server")) {
            String name = String.valueOf(r.get("server"));
            State state = state(((Number) r.get("updated")).longValue(), now), before = shown.get(name);
            String line = change(before, state, text(statusData(r.get("data")), "server.version"));
            if (line != null) {
                speak(channel, state == State.ON ? "green" : "red", "**" + escape(display(name)) + "** " + line);
            }
            shown.put(name, state);
        }
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, time AS time, origin AS origin, data AS data FROM network_events WHERE kind = 'server-said' AND id > ? ORDER BY id LIMIT 10", saidSeen)) {
            String[] said = String.valueOf(r.get("data")).split("\\|", 3);
            if (said.length == 3 && now - ((Number) r.get("time")).longValue() < LINE_KEPT) {
                speak(channel, said[0].equals("good") ? "green" : "red", "**" + escape(said[1].isEmpty() ? display(String.valueOf(r.get("origin"))) : said[1]) + "** " + said[2]);
            }
            saidSeen = ((Number) r.get("id")).longValue();
        }
    }

    /** What to say when a server went from one state to another; null for nothing new. */
    static String change(State before, State now, String version) {
        if (before == null || before == now || now == State.STOPPED && before == State.SILENT) {
            return null;
        }
        return switch (now) {
            case ON -> "✅ is up" + (version.isEmpty() ? "." : " (PHUWMC Core " + version + ").");
            case STOPPED -> "🛑 is stopping.";
            case SILENT -> before == State.STOPPED ? null : "🔴 has stopped answering.";
        };
    }

    static String display(String server) {
        return server.isEmpty() ? server : Character.toUpperCase(server.charAt(0)) + server.substring(1);
    }

    record Bundle(String text, List<Long> ids) {
    }

    /** Chat lines as few messages as possible, so the channel never falls behind Discord's limit when many talk at once. */
    static List<Bundle> bundles(List<Map<String, Object>> lines) {
        List<Bundle> out = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            String line = "**" + escape(String.valueOf(l.get("name"))) + "**: " + escape(String.valueOf(l.get("body")));
            line = line.length() > 1800 ? line.substring(0, 1800) : line;
            if (text.length() + line.length() > 1850) {
                out.add(new Bundle(text.toString(), List.copyOf(ids)));
                text.setLength(0);
                ids.clear();
            }
            text.append(text.isEmpty() ? "" : "\n").append(line);
            ids.add(((Number) l.get("id")).longValue());
        }
        if (!ids.isEmpty()) {
            out.add(new Bundle(text.toString(), List.copyOf(ids)));
        }
        return out;
    }

    /** What a player wrote, so that Discord shows it as written: no bold, no hidden links, no pings. Plain web addresses stay whole. */
    static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (String word : s.split("(?<= )|(?= )")) {
            out.append(word.matches("https?://[A-Za-z0-9./?=&%_#:~+-]+") ? word : word.replaceAll("([\\\\*_~`|>#\\[\\]()<@:-])", "\\\\$1"));
        }
        return out.toString();
    }

    /** Through a webhook of the bot's own, because only that can change its picture from message to message. */
    private void speak(String channel, String logo, String content) throws Failed {
        for (int turn = 0; ; turn++) {
            if (hook.isEmpty() || !hookChannel.equals(channel)) {
                hook = "";
                for (JsonElement e : list(api.call("GET", "/channels/" + channel + "/webhooks", null))) {
                    JsonObject h = e.getAsJsonObject();
                    if (text(h, "application_id").equals(api.appId()) && !text(h, "token").isEmpty()) {
                        hook = text(h, "id") + "/" + text(h, "token");
                    }
                }
                if (hook.isEmpty()) {
                    JsonObject h = api.call("POST", "/channels/" + channel + "/webhooks", Map.of("name", "Nano Games")).getAsJsonObject();
                    hook = text(h, "id") + "/" + text(h, "token");
                }
                hookChannel = channel;
            }
            try {
                api.call("POST", "/webhooks/" + hook, Map.of("username", "Nano Games", "avatar_url", LOGOS + logo + ".png", "content", content,
                        "allowed_mentions", Map.of("parse", List.of())));
                return;
            } catch (Failed e) {
                // Someone deleted the webhook: make another, once.
                if (e.status != 404 || turn > 0) {
                    throw e;
                }
                hook = "";
            }
        }
    }

    // ---- What Discord tells the bot -----------------------------------------------------------

    private final Map<String, Long> spoke = new ConcurrentHashMap<>();

    private void event(String kind, JsonObject d) {
        if (kind.equals("READY")) {
            commandsFor = "";
        } else if (kind.equals("MESSAGE_CREATE") || kind.equals("INTERACTION_CREATE") || kind.equals("GUILD_MEMBER_ADD") || kind.equals("GUILD_MEMBER_UPDATE")) {
            heard.execute(() -> {
                try (Connection c = db.open()) {
                    JsonObject cfg = config(c);
                    if (!text(d, "guild_id").equals(cfg.get("guild").getAsString()) || text(d, "guild_id").isEmpty()) {
                        return;
                    }
                    if (kind.equals("MESSAGE_CREATE")) {
                        chatIn(c, cfg, d);
                    } else if (kind.startsWith("GUILD_MEMBER_")) {
                        if (on(cfg, "roles")) {
                            // Only a mark: the clock looks at them afresh, so a half-done change of the bot's own is never taken for a person's.
                            String who = text(d.getAsJsonObject("user"), "id");
                            StudioServer.update(c, "UPDATE studio_discord_links SET checked = 0 WHERE discord_id = ? AND here = 0", who);
                            StudioServer.update(c, "UPDATE studio_discord_links SET checked = 1 WHERE discord_id = ? AND checked > 1", who);
                            rolesAt = 0;
                        }
                        if (on(cfg, "welcome")) {
                            part("welcome", System.currentTimeMillis(), () -> welcome(c, cfg, d, powers));
                        }
                    } else {
                        command(c, cfg, d);
                    }
                } catch (SQLException | Failed | RuntimeException e) {
                    System.out.println("[Discord] " + kind + ": " + e);
                }
            });
        }
    }

    /** The name someone goes by in the Discord server. */
    static String called(JsonObject member, JsonObject user) {
        String n = member != null && !text(member, "nick").isEmpty() ? text(member, "nick") : !text(user, "global_name").isEmpty() ? text(user, "global_name") : text(user, "username");
        n = n.replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}§]", "").replaceAll("\\s+", " ").strip();
        n = n.isEmpty() ? "Someone" : n;
        return n.codePointCount(0, n.length()) > 32 ? n.substring(0, n.offsetByCodePoints(0, 32)) : n;
    }

    /** A Discord message as one line for the game: names for pings, words for pictures and emoji. */
    static String line(JsonObject d) {
        String s = text(d, "content");
        for (JsonElement e : list(d.has("mentions") ? d.get("mentions") : new JsonArray())) {
            JsonObject u = e.getAsJsonObject();
            s = s.replaceAll("<@!?" + text(u, "id") + ">", java.util.regex.Matcher.quoteReplacement("@" + called(u.has("member") ? u.getAsJsonObject("member") : null, u)));
        }
        s = s.replaceAll("<a?(:\\w+:)\\d+>", "$1").replaceAll("<@&\\d+>", "@role").replaceAll("<#\\d+>", "#channel").replaceAll("<t:\\d+(:\\w)?>", "[time]");
        if (!list(d.has("attachments") ? d.get("attachments") : new JsonArray()).isEmpty()) {
            s += " [picture or file]";
        }
        s = s.replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}§]", " ").replaceAll("\\s+", " ").strip();
        return s.length() > 256 ? s.substring(0, 253) + "..." : s;
    }

    private void chatIn(Connection c, JsonObject cfg, JsonObject d) throws SQLException, Failed {
        JsonObject author = d.getAsJsonObject("author");
        int type = d.has("type") ? d.get("type").getAsInt() : 0;
        if (!on(cfg, "chat") || !cfg.getAsJsonObject("chat").get("toGame").getAsBoolean() || !text(d, "channel_id").equals(str(cfg, "chat", "channel"))
                || d.has("webhook_id") || author.has("bot") && author.get("bot").getAsBoolean() || type != 0 && type != 19) {
            return;
        }
        String said = line(d), who = text(author, "id");
        if (said.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        List<Map<String, Object>> l = Reading.rows(c, "SELECT p.name AS name, l.uuid AS uuid FROM studio_discord_links l JOIN players p ON p.uuid = l.uuid WHERE l.discord_id = ?", who);
        // Muted or banned in the game means quiet here too, and nobody floods the game from outside.
        boolean quiet = !l.isEmpty() && !Reading.rows(c, "SELECT 1 AS x FROM punishments WHERE uuid = ? AND type IN ('mute', 'ban') AND ended IS NULL AND (expires IS NULL OR expires > ?) LIMIT 1",
                l.get(0).get("uuid"), now).isEmpty();
        Long before = spoke.put(who, now);
        if (quiet || before != null && now - before < 1000) {
            api.call("PUT", "/channels/" + text(d, "channel_id") + "/messages/" + text(d, "id") + "/reactions/" + URLEncoder.encode(quiet ? "🔇" : "🐢", StandardCharsets.UTF_8) + "/@me", null);
            return;
        }
        String name = l.isEmpty() ? called(d.has("member") ? d.getAsJsonObject("member") : null, author) : String.valueOf(l.get(0).get("name"));
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("text", said);
        Upkeep.event(c, now, "*", "discord-chat", data.toString());
        StudioServer.update(c, "INSERT IGNORE INTO studio_chat (event_id, time, uuid, name, body, in_game) VALUES (LAST_INSERT_ID(), ?, NULL, ?, ?, 0)", now, FROM_DISCORD + name, said);
    }

    // ---- Commands -----------------------------------------------------------------------------

    private volatile String commandsFor = "";

    private void commands(JsonObject cfg) {
        String guild = cfg.get("guild").getAsString();
        if (commandsFor.equals(guild)) {
            return;
        }
        commandsFor = guild;
        try {
            api.call("PUT", "/applications/" + api.appId() + "/guilds/" + guild + "/commands", List.of(
                    Map.of("name", "link", "description", "Link your Minecraft account (type /discord link in the game for a code)", "options",
                            List.of(Map.of("type", 3, "name", "code", "description", "The code from the game", "required", true))),
                    Map.of("name", "unlink", "description", "Unlink your Minecraft account"),
                    Map.of("name", "online", "description", "Who is playing now"),
                    Map.of("name", "apply", "description", "Apply for staff or the Build Team, and see how it is doing"),
                    Map.of("name", "top", "description", "The players with the most wins"),
                    Map.of("name", "stats", "description", "A player's card: rank, level, wins and more", "options",
                            List.of(Map.of("type", 3, "name", "player", "description", "Their Minecraft name. Leave it out for your own.", "required", false)))));
            problems.remove("commands");
        } catch (Failed e) {
            problems.put("commands", "The bot's commands could not be set up. " + words(e));
        }
    }

    private void command(Connection c, JsonObject cfg, JsonObject d) throws SQLException, Failed {
        int type = d.get("type").getAsInt();
        if (d.has("member") && (type == 3 || type == 5) && text(d.getAsJsonObject("data"), "custom_id").startsWith("apply-")) {
            try {
                applications.pressed(c, cfg, d);
                problems.remove("apply");
            } catch (Failed e) {
                problems.put("apply", words(e));
            }
            return;
        }
        if (d.has("member") && (type == 3 || type == 5)) {
            try {
                club.pressed(c, cfg, d);
                problems.remove("tickets");
            } catch (Failed e) {
                problems.put("tickets", words(e));
            }
            return;
        }
        if (type != 2 || !d.has("member")) {
            return;
        }
        long now = System.currentTimeMillis();
        JsonObject member = d.getAsJsonObject("member"), user = member.getAsJsonObject("user"), data = d.getAsJsonObject("data");
        String id = text(user, "id"), answer;
        boolean all = false;
        Map<String, Object> embed = null;
        switch (text(data, "name")) {
            case "link" -> {
                asks(c, now);
                String code = text(list(data.get("options")).get(0).getAsJsonObject(), "value").strip().toUpperCase(java.util.Locale.ROOT);
                if (codes.blockedFor(id, now) > 0) {
                    answer = "Too many wrong codes. Try again in a while.";
                    break;
                }
                List<Map<String, Object>> r = Reading.rows(c, "SELECT uuid AS uuid FROM studio_discord_codes WHERE code = ? AND expires > ? AND used = 0", code, now);
                if (r.isEmpty() || StudioServer.update(c, "UPDATE studio_discord_codes SET used = 1 WHERE code = ? AND used = 0", code) != 1) {
                    codes.failed(id, now);
                    answer = "That code is not right, or it is too old. Type **/discord link** in the game for a new one.";
                    break;
                }
                String uuid = String.valueOf(r.get(0).get("uuid"));
                linked(c, uuid, id, called(member, user), now);
                rolesAt = 0;
                answer = "Linked! You are **" + escape(Players.name(c, uuid)) + "** in the game." + (on(cfg, "roles") ? " Your role follows in a moment." : "");
            }
            case "unlink" -> answer = drop(c, "discord_id", id) == null ? "Your account is not linked." : "Your Minecraft account is no longer linked.";
            case "online" -> {
                List<String> names = new ArrayList<>(Players.online(c, now).keySet());
                names.sort(null);
                answer = names.isEmpty() ? "Nobody is playing right now." : "**" + names.size() + (names.size() == 1 ? " player:** " : " players:** ") + escape(String.join(", ", online(c, now)));
                answer = answer.length() > 1900 ? answer.substring(0, 1900) + "..." : answer;
                all = true;
            }
            case "top" -> {
                answer = "";
                embed = topEmbed(Outside.topWins(c, now));
                all = true;
            }
            case "apply" -> {
                Map<String, Object> m = new LinkedHashMap<>(applications.menu(c, cfg, id, now));
                m.put("flags", 64);
                m.put("allowed_mentions", Map.of("parse", List.of()));
                api.call("POST", "/interactions/" + text(d, "id") + "/" + text(d, "token") + "/callback", Map.of("type", 4, "data", m));
                return;
            }
            case "stats" -> {
                var options = list(data.has("options") ? data.get("options") : new JsonArray());
                String name = options.isEmpty() ? "" : text(options.get(0).getAsJsonObject(), "value").strip();
                if (name.isEmpty()) {
                    var mine = Reading.rows(c, "SELECT p.name AS name FROM studio_discord_links l JOIN players p ON p.uuid = l.uuid WHERE l.discord_id = ?", id);
                    name = mine.isEmpty() ? "" : String.valueOf(mine.get(0).get("name"));
                }
                Club.Card card = name.isEmpty() ? null : Club.player(c, name, now);
                if (card != null) {
                    // The skin comes from another site, so Discord is told to wait for the picture.
                    api.call("POST", "/interactions/" + text(d, "id") + "/" + text(d, "token") + "/callback", Map.of("type", 5));
                    String place = "/webhooks/" + api.appId() + "/" + text(d, "token") + "/messages/@original";
                    byte[] picture = null;
                    try {
                        picture = PlayerCard.draw(card.data(), PlayerCard.skin(card.data().uuid(), now));
                    } catch (java.io.IOException | RuntimeException | LinkageError e) {
                        System.out.println("[Discord] The player card could not be drawn: " + e);
                    }
                    if (picture == null) {
                        api.call("PATCH", place, Map.of("embeds", List.of(card.words()), "allowed_mentions", Map.of("parse", List.of())));
                    } else {
                        api.call("PATCH", place, Map.of("content", card.line(), "allowed_mentions", Map.of("parse", List.of()), "attachments",
                                List.of(Map.of("id", 0, "filename", "card.png", "description", card.data().inWords()))), "card.png", picture);
                    }
                    return;
                }
                answer = name.isEmpty() ? "Your account is not linked, so add a name: **/stats player**." : "Nobody called " + escape(name.length() > 40 ? name.substring(0, 40) : name) + " has played here.";
            }
            default -> {
                return;
            }
        }
        Map<String, Object> reply = new LinkedHashMap<>(Map.of("content", answer, "allowed_mentions", Map.of("parse", List.of())));
        if (embed != null) {
            reply.put("embeds", List.of(embed));
        }
        if (!all) {
            reply.put("flags", 64);
        }
        api.call("POST", "/interactions/" + text(d, "id") + "/" + text(d, "token") + "/callback", Map.of("type", 4, "data", reply));
    }

    private static List<String> online(Connection c, long now) throws SQLException {
        Set<String> out = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM server_status WHERE updated >= ?", now - Publishing.ONLINE_WITHIN_MS)) {
            try {
                JsonParser.parseString(String.valueOf(r.get("data"))).getAsJsonObject().getAsJsonArray("players").forEach(p -> out.add(p.getAsString()));
            } catch (RuntimeException e) {
                // a status that can't be read counts as nobody
            }
        }
        return List.copyOf(out);
    }

    /** What players asked for in the game: a code to link with, or to be unlinked. */
    private synchronized void asks(Connection c, long now) throws SQLException {
        for (Map<String, Object> e : Reading.rows(c, "SELECT time AS time, kind AS kind, uuid AS uuid, data AS data FROM network_events WHERE kind IN ('discord-link', 'discord-unlink') AND id > ?"
                + " AND uuid IS NOT NULL ORDER BY id", asked)) {
            long time = ((Number) e.get("time")).longValue();
            if (e.get("kind").equals("discord-link") && String.valueOf(e.get("data")).matches("[A-Z0-9]{8}")) {
                StudioServer.update(c, "INSERT IGNORE INTO studio_discord_codes (code, uuid, expires) VALUES (?, ?, ?)", e.get("data"), e.get("uuid"), time + 10 * 60_000L);
            } else if (e.get("kind").equals("discord-unlink")
                    && !Reading.rows(c, "SELECT 1 AS x FROM studio_discord_links WHERE uuid = ? AND time < ?", e.get("uuid"), time).isEmpty()) {
                try {
                    drop(c, "uuid", String.valueOf(e.get("uuid")));
                } catch (Refused r) {
                    problems.put("roles", r.getMessage());
                }
            }
        }
        Object most = Reading.rows(c, "SELECT COALESCE(MAX(id), 0) AS m FROM network_events WHERE kind IN ('discord-link', 'discord-unlink')").get(0).get("m");
        asked = Math.max(asked, ((Number) most).longValue());
        StudioServer.update(c, "DELETE FROM studio_discord_codes WHERE expires < ?", now - 3600_000);
    }

    private long asked;

    // ---- Most wins ----------------------------------------------------------------------------

    private long topAt;
    private String topShown = "";

    static Map<String, Object> topEmbed(List<Map<String, Object>> rows) {
        StringBuilder text = new StringBuilder();
        String[] medals = {"🥇", "🥈", "🥉"};
        for (int i = 0; i < rows.size(); i++) {
            long wins = ((Number) rows.get(i).get("wins")).longValue();
            text.append(i < 3 ? medals[i] : "`" + (i < 9 ? " " : "") + (i + 1) + "`").append("  **").append(escape(String.valueOf(rows.get(i).get("name")))).append("**  ")
                    .append(String.format(java.util.Locale.ENGLISH, "%,d", wins)).append(wins == 1 ? " win" : " wins").append('\n');
        }
        return Map.of("title", "Most wins", "description", text.isEmpty() ? "Nobody has won a game yet." : text.toString().strip(), "color", GOLD,
                "footer", Map.of("text", "All games together, all time. Updates by itself."));
    }

    /** One message that is changed whenever the list does. A new one is posted when it is gone or the channel is another. */
    private void top(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        topAt = now;
        topShown = keep(c, str(cfg, "top", "channel"), "discord-top", topShown, List.of(topEmbed(Outside.topWins(c, now))));
    }

    // ---- The list of game modes ---------------------------------------------------------------

    /** A restart takes less than this, and does not turn every game red. */
    private static final long GAMES_GONE = 180_000;
    private long aboutAt, gamesSeen = System.currentTimeMillis();
    private String aboutShown = "";

    private void about(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        aboutAt = now;
        boolean on = Reading.gameServer(c, now) != null;
        if (on) {
            gamesSeen = now;
        } else if (now - gamesSeen < GAMES_GONE) {
            return; // the message stays as it is
        }
        String[] said = About.said(c);
        if (said != null) {
            JsonObject own = cfg.getAsJsonObject("about");
            aboutShown = keep(c, str(cfg, "about", "channel"), "discord-about", aboutShown, About.embeds(About.now(c, own, said, on), own, on));
        }
    }

    /** One message that is kept up to date: changed when what it shows does, posted when it is gone or belongs in another channel. What it shows now. */
    private String keep(Connection c, String channel, String setting, String shown, List<Map<String, Object>> embeds) throws SQLException, Failed {
        String place = Outside.setting(c, setting), shows = channel + embeds;
        if (shows.equals(shown)) {
            return shown;
        }
        if (place.startsWith(channel + ":")) {
            try {
                api.call("PATCH", "/channels/" + channel + "/messages/" + place.substring(channel.length() + 1), Map.of("embeds", embeds));
                return shows;
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
            }
        }
        String id = text(post(channel, Map.of("embeds", embeds)).getAsJsonObject(), "id");
        Outside.setting(c, setting, channel + ":" + id);
        return shows;
    }

    // ---- Staff --------------------------------------------------------------------------------

    /** mode: off, post or ping. Only the chosen role can be pinged, whatever the text holds. */
    private void staff(JsonObject cfg, String mode, String title, String text, int color) throws Failed {
        if (mode.equals("off")) {
            return;
        }
        String role = str(cfg, "staff", "role");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("embeds", List.of(Map.of("author", Map.of("name", title, "icon_url", LOGOS + (color == RED ? "red" : color == GREEN ? "green" : "grey") + ".png"),
                "description", text, "color", color, "timestamp", Instant.now().toString())));
        if (mode.equals("ping") && !role.isEmpty()) {
            m.put("content", "<@&" + role + ">");
            m.put("allowed_mentions", Map.of("roles", List.of(role)));
        }
        post(need(cfg, "staff"), m);
    }

    /** How a server is doing, from the time it last wrote (below zero: it was stopped). */
    enum State { ON, STOPPED, SILENT }

    static State state(long updated, long now) {
        return updated < 0 ? State.STOPPED : now - updated > SILENT ? State.SILENT : State.ON;
    }

    private static final Map<String, String> DONE = Map.of("warn", "warned", "kick", "kicked", "mute", "muted", "ban", "banned", "freeze", "frozen", "banish", "banished");

    /** offSince: when it was first seen off; told: staff know; known: it has been on while the bot was watching. */
    private static final class Seen {
        long offSince;
        boolean told, known;
    }

    private final Map<String, Seen> servers = new HashMap<>();

    /** From now on: what happened before the bot was switched on is not news. */
    private static void seen(Connection c) throws SQLException {
        Outside.setting(c, "discord-report", String.valueOf(Reading.rows(c, "SELECT COALESCE(MAX(id), 0) AS m FROM reports").get(0).get("m")));
        Outside.setting(c, "discord-punished", String.valueOf(one(c, "SELECT COALESCE(MAX(id), 0) AS n FROM punishments")));
        Outside.setting(c, "discord-lifted", String.valueOf(System.currentTimeMillis()));
        Outside.setting(c, "discord-fresh", String.valueOf(Reading.rows(c, "SELECT COALESCE(MAX(time), 0) AS m FROM reward_flags WHERE reward = 'first-join'").get(0).get("m")));
    }

    private static long number(String s) {
        return s.matches("\\d{1,18}") ? Long.parseLong(s) : 0;
    }

    private void watch(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        for (Map<String, Object> r : Reading.rows(c, "SELECT server AS server, updated AS updated FROM server_status")) {
            String name = String.valueOf(r.get("server")), called = display(name), mode = str(cfg, "staff", "servers");
            Seen s = servers.computeIfAbsent(name, k -> new Seen());
            State state = state(((Number) r.get("updated")).longValue(), now);
            if (state == State.ON) {
                if (s.told) {
                    staff(cfg, mode.equals("off") ? "off" : "post", called + " is back", "It was away for " + minutes(now - s.offSince) + ".", GREEN);
                }
                s.known = true;
                s.told = false;
                s.offSince = 0;
            } else if (s.known && !s.told) {
                s.offSince = s.offSince == 0 ? now : s.offSince;
                // A restart is short: a server that was stopped properly gets five minutes to come back.
                if (state == State.SILENT || now - s.offSince >= OFF_TOO_LONG) {
                    staff(cfg, mode, state == State.SILENT ? called + " has stopped answering" : called + " is still off",
                            state == State.SILENT ? "It did not shut down properly. It may have crashed, or lost its connection to the database." : "It was stopped five minutes ago and has not come back.", RED);
                    s.told = true;
                }
            }
        }
        long report = number(Outside.setting(c, "discord-report")), fresh = number(Outside.setting(c, "discord-fresh"));
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, reporter_name AS reporter, target_name AS target, reason AS reason FROM reports WHERE id > ? ORDER BY id LIMIT 5", report)) {
            staff(cfg, str(cfg, "staff", "reports"), r.get("target") + " was reported",
                    "**Reason:** " + escape(String.valueOf(r.get("reason"))) + "\n**By:** " + escape(String.valueOf(r.get("reporter"))), GOLD);
            Outside.setting(c, "discord-report", String.valueOf(r.get("id")));
        }
        for (Map<String, Object> r : Reading.rows(c, "SELECT f.time AS time, p.name AS name FROM reward_flags f JOIN players p ON p.uuid = f.uuid WHERE f.reward = 'first-join' AND f.time > ? ORDER BY f.time LIMIT 5", fresh)) {
            staff(cfg, str(cfg, "staff", "fresh"), r.get("name") + " is new", "They joined for the first time. Say hello!", BLUE);
            Outside.setting(c, "discord-fresh", String.valueOf(r.get("time")));
        }
        String punished = str(cfg, "staff", "punishments");
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, name AS name, type AS type, reason AS reason, actor_name AS actor, created AS created, expires AS expires FROM punishments WHERE id > ? ORDER BY id LIMIT 5",
                number(Outside.setting(c, "discord-punished")))) {
            String type = String.valueOf(r.get("type")), length = r.get("expires") == null ? "" : "\n**For:** " + minutes(((Number) r.get("expires")).longValue() - ((Number) r.get("created")).longValue());
            staff(cfg, punished, r.get("name") + " was " + DONE.getOrDefault(type, "punished (" + type + ")"),
                    "**Reason:** " + escape(String.valueOf(r.get("reason"))) + "\n**By:** " + escape(String.valueOf(r.get("actor"))) + length, RED);
            Outside.setting(c, "discord-punished", String.valueOf(r.get("id")));
        }
        for (Map<String, Object> r : Reading.rows(c, "SELECT name AS name, type AS type, ended AS ended, ended_by AS actor FROM punishments WHERE ended > ? AND ended_by IS NOT NULL AND COALESCE(end_note, '') <> 'expired' ORDER BY ended LIMIT 5",
                number(Outside.setting(c, "discord-lifted")))) {
            String type = String.valueOf(r.get("type"));
            staff(cfg, punished, r.get("name") + " is no longer " + DONE.getOrDefault(type, "punished (" + type + ")"), "**By:** " + escape(String.valueOf(r.get("actor"))), GREEN);
            Outside.setting(c, "discord-lifted", String.valueOf(r.get("ended")));
        }
    }

    static String minutes(long ms) {
        long m = Math.max(1, Math.round(ms / 60_000.0));
        return m < 120 ? m + (m == 1 ? " minute" : " minutes") : Math.round(m / 60.0) + " hours";
    }

    // ---- Weekly summary -----------------------------------------------------------------------

    /** The last time the summary was due, at or before now. */
    static long due(int day, int hour, ZoneId zone, long now) {
        ZonedDateTime at = Instant.ofEpochMilli(now).atZone(zone);
        ZonedDateTime then = at.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(day))).withHour(hour).withMinute(0).withSecond(0).withNano(0);
        return (then.isAfter(at) ? then.minusWeeks(1) : then).toInstant().toEpochMilli();
    }

    private void weeklyIfDue(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        JsonObject w = cfg.getAsJsonObject("weekly");
        long due = due(w.get("day").getAsInt(), w.get("hour").getAsInt(), ZoneId.of(w.get("zone").getAsString()), now);
        if (number(Outside.setting(c, "discord-weekly")) >= due || now - due > 24 * 3600_000L) {
            return;
        }
        post(str(cfg, "weekly", "channel"), Map.of("embeds", List.of(weekly(c, now))));
        Outside.setting(c, "discord-weekly", String.valueOf(now));
    }

    private static long one(Connection c, String sql, Object... values) throws SQLException {
        Object v = Reading.rows(c, sql, values).get(0).get("n");
        return v == null ? 0 : ((Number) v).longValue();
    }

    static Map<String, Object> weekly(Connection c, long now) throws SQLException {
        long from = now - 7 * 24 * 3600_000L;
        long players = one(c, "SELECT COUNT(DISTINCT uuid) AS n FROM studio_visits WHERE last >= ?", from),
                ms = one(c, "SELECT SUM(last - GREATEST(started, ?)) AS n FROM studio_visits WHERE last >= ?", from, from),
                fresh = one(c, "SELECT COUNT(*) AS n FROM reward_flags WHERE reward = 'first-join' AND time >= ?", from),
                games = one(c, "SELECT COUNT(*) AS n FROM minigame_matches WHERE game <> 'party' AND started >= ?", from),
                most = one(c, "SELECT MAX(players) AS n FROM studio_samples WHERE time >= ?", from);
        List<Map<String, Object>> fields = new ArrayList<>();
        fields.add(Map.of("name", "Players", "value", players + (fresh > 0 ? " (" + fresh + " new)" : ""), "inline", true));
        fields.add(Map.of("name", "Time played", "value", Math.round(ms / 3600_000.0) + " hours", "inline", true));
        fields.add(Map.of("name", "Games", "value", String.valueOf(games), "inline", true));
        fields.add(Map.of("name", "Most online at once", "value", String.valueOf(most), "inline", true));
        List<String> liked = new ArrayList<>(), won = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT game AS game, COUNT(*) AS n FROM minigame_matches WHERE game <> 'party' AND started >= ? GROUP BY game ORDER BY n DESC, game LIMIT 3", from)) {
            liked.add(Outside.game(r.get("game")) + " (" + r.get("n") + ")");
        }
        for (Map<String, Object> r : Reading.rows(c, "SELECT p.name AS name, COUNT(*) AS n FROM minigame_matches m JOIN players p ON p.uuid = m.winner WHERE m.game <> 'party' AND m.started >= ?"
                + Outside.fair(now).replace("s.uuid", "p.uuid") + " GROUP BY p.uuid, p.name ORDER BY n DESC, p.name LIMIT 3", from)) {
            won.add(escape(String.valueOf(r.get("name"))) + " (" + r.get("n") + ")");
        }
        if (!liked.isEmpty()) {
            fields.add(Map.of("name", "Most played", "value", String.join("\n", liked), "inline", true));
        }
        if (!won.isEmpty()) {
            fields.add(Map.of("name", "Most games won", "value", String.join("\n", won), "inline", true));
        }
        return Map.of("title", "This week on Nano Games", "color", GOLD, "fields", fields, "footer", Map.of("text", "The last seven days"));
    }

    // ---- Boosters ------------------------------------------------------------------------------

    /** The tag of who boosts the Discord server, as the plugin keeps it (EventTag "booster" in cosmetics.yml). */
    private static final String BOOSTER = "cosmetic:tag:event-booster";
    private static final long BOOST_AGAIN = 600_000;
    private long boostsAt;

    /** Whether this member boosts the server now (Discord says since when). */
    static boolean boosting(JsonObject member) {
        return member.has("premium_since") && !member.get("premium_since").isJsonNull();
    }

    /** Looks at linked players: straight away after linking, then every ten minutes. */
    private void boosters(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        for (Map<String, Object> l : Reading.rows(c, "SELECT l.uuid AS uuid, l.discord_id AS discord FROM studio_discord_links l LEFT JOIN studio_discord_boosts b ON b.uuid = l.uuid"
                + " WHERE COALESCE(b.checked, 0) < ? ORDER BY COALESCE(b.checked, 0) LIMIT 10", now - BOOST_AGAIN)) {
            boolean boosts;
            try {
                boosts = boosting(api.call("GET", "/guilds/" + cfg.get("guild").getAsString() + "/members/" + l.get("discord"), null).getAsJsonObject());
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
                boosts = false; // they left the Discord server
            }
            boosts(c, String.valueOf(l.get("uuid")), boosts, now);
        }
    }

    /** Gives the tag or takes it back, and tells the servers when that changed something. */
    private static void boosts(Connection c, String uuid, boolean boosts, long now) throws SQLException {
        StudioServer.update(c, "INSERT INTO studio_discord_boosts (uuid, boosts, checked) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE boosts = VALUES(boosts), checked = VALUES(checked)", uuid, boosts ? 1 : 0, now);
        boolean had = !Reading.rows(c, "SELECT 1 AS x FROM reward_flags WHERE uuid = ? AND reward = ?", uuid, BOOSTER).isEmpty();
        if (had == boosts) {
            return;
        }
        // Decided by hand on the player's page: that stays.
        if (!Reading.rows(c, "SELECT 1 AS x FROM reward_flags WHERE uuid = ? AND reward = ?", uuid, (boosts ? Tagging.TAKEN : Tagging.GIVEN) + "event-booster").isEmpty()) {
            return;
        }
        if (boosts) {
            StudioServer.update(c, "INSERT IGNORE INTO reward_flags (uuid, reward, time) VALUES (?, ?, ?)", uuid, BOOSTER, now);
        } else {
            StudioServer.update(c, "DELETE FROM reward_flags WHERE uuid = ? AND reward = ?", uuid, BOOSTER);
        }
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, '*', 'discord-boost', ?, ?)", now, StudioServer.ORIGIN, uuid, boosts ? "1" : "0");
    }

    // ---- Roles --------------------------------------------------------------------------------

    private volatile long rolesAt;

    /** What to change: the roles to take and the one to give, among the ones that stand for ranks. Every other role is left alone. */
    static Map.Entry<Set<String>, String> swap(Set<String> has, Set<String> ours, String wanted) {
        Set<String> take = new java.util.TreeSet<>(has);
        take.retainAll(ours);
        take.remove(wanted);
        return Map.entry(take, wanted.isEmpty() || has.contains(wanted) ? "" : wanted);
    }

    /**
     * The rank someone's roles on Discord ask for, after a person changed them there; null for no change. The highest role
     * counts, and none at all is the rank everyone starts with. The highest rank is neither given nor taken from Discord:
     * it has full control of the servers.
     *
     * @param ranks the ranks, the highest first
     * @param map   the Discord role of each rank
     */
    static String fromDiscord(List<String> ranks, Map<String, String> map, String fallback, String rank, Set<String> has) {
        String wanted = map.getOrDefault(rank, "");
        if (ranks.isEmpty() || !ranks.contains(rank) || rank.equals(ranks.get(0)) || wanted.isEmpty() && !rank.equals(fallback)) {
            return null;
        }
        for (String r : ranks.subList(1, ranks.size())) {
            String role = map.getOrDefault(r, "");
            if (!role.isEmpty() && has.contains(role)) {
                return role.equals(wanted) ? null : r;
            }
        }
        return rank.equals(fallback) ? null : fallback;
    }

    // ---- The role for new people --------------------------------------------------------------

    private volatile long welcomeAt;
    /** The roles with staff powers, as they were when everyone was last looked through; null before that. */
    private volatile Set<String> powers;

    /**
     * Whether someone gets the role for new people: not a bot, through the server's rules, and with neither a rank's role nor
     * one with staff powers. Linked accounts are not decided here while roles follow the ranks.
     */
    static boolean newcomer(JsonObject member, Set<String> ranks, Set<String> powers) {
        JsonObject user = member.has("user") && member.get("user").isJsonObject() ? member.getAsJsonObject("user") : new JsonObject();
        if (text(user, "id").isEmpty() || text(user, "bot").equals("true") || text(member, "pending").equals("true")) {
            return false;
        }
        for (JsonElement e : member.has("roles") ? list(member.get("roles")) : new JsonArray()) {
            if (ranks.contains(e.getAsString()) || powers.contains(e.getAsString())) {
                return false;
            }
        }
        return true;
    }

    /** Gives one person the role, if they are to have it. True when it was given. */
    private boolean welcome(Connection c, JsonObject cfg, JsonObject member, Set<String> powers) throws SQLException, Failed {
        String role = str(cfg, "welcome", "role");
        Set<String> ranks = new HashSet<>(Set.of(role));
        cfg.getAsJsonObject("roles").getAsJsonObject("map").asMap().values().forEach(v -> ranks.add(v.getAsString()));
        if (powers == null || !newcomer(member, ranks, powers)) {
            return false;
        }
        String id = text(member.getAsJsonObject("user"), "id");
        if (on(cfg, "roles") && !Reading.rows(c, "SELECT 1 AS x FROM studio_discord_links WHERE discord_id = ?", id).isEmpty()) {
            return false;
        }
        try {
            api.call("PUT", "/guilds/" + cfg.get("guild").getAsString() + "/members/" + id + "/roles/" + role, null);
            return true;
        } catch (Failed e) {
            if (e.status == 404 && e.getMessage().contains("Member")) {
                return false; // gone again already
            }
            throw e;
        }
    }

    /** Everyone who is there already, and who came while the bot was away. A few at a time, so the rest never waits long. */
    private void welcomeAll(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        String guild = cfg.get("guild").getAsString(), after = "0";
        Set<String> strong = new HashSet<>();
        for (JsonElement e : list(api.call("GET", "/guilds/" + guild + "/roles", null))) {
            if ((Long.parseLong(text(e.getAsJsonObject(), "permissions")) & POWERS) != 0 && !text(e.getAsJsonObject(), "id").equals(guild)) {
                strong.add(text(e.getAsJsonObject(), "id"));
            }
        }
        powers = strong;
        int given = 0;
        while (true) {
            JsonArray page = list(api.call("GET", "/guilds/" + guild + "/members?limit=1000&after=" + after, null));
            for (JsonElement e : page) {
                if (welcome(c, cfg, e.getAsJsonObject(), strong) && ++given >= 10) {
                    welcomeAt = now + 10_000;
                    return;
                }
                after = text(e.getAsJsonObject().getAsJsonObject("user"), "id");
            }
            if (page.size() < 1000) {
                return;
            }
        }
    }

    private void giveRoles(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        JsonObject map = cfg.getAsJsonObject("roles").getAsJsonObject("map");
        String fallback = fromStatus(c, "ranks.default"), guild = cfg.get("guild").getAsString();
        if (map.isEmpty() || fallback.isEmpty()) {
            return;
        }
        Set<String> ours = new HashSet<>();
        map.asMap().values().forEach(v -> ours.add(v.getAsString()));
        int done = 0;
        for (Map<String, Object> l : Reading.rows(c, "SELECT l.uuid AS uuid, l.discord_id AS discord, l.role AS role, l.checked AS checked, l.here AS here, r.rank_id AS rank_id"
                + " FROM studio_discord_links l LEFT JOIN player_ranks r ON r.uuid = l.uuid ORDER BY l.checked")) {
            String rank = l.get("rank_id") == null ? fallback : String.valueOf(l.get("rank_id"));
            String wanted = map.has(rank) ? map.get(rank).getAsString() : "", had = String.valueOf(l.get("role"));
            long since = now - ((Number) l.get("checked")).longValue();
            boolean here = ((Number) l.get("here")).intValue() == 1;
            // Someone who left the Discord server is looked for again every ten minutes; everyone is checked every six hours.
            if (since < (here ? ROLE_AGAIN : 600_000) && (!here || wanted.equals(had)) || ++done > 10) {
                continue;
            }
            String member = "/guilds/" + guild + "/members/" + l.get("discord");
            try {
                Set<String> has = new HashSet<>();
                list(api.call("GET", member, null).getAsJsonObject().get("roles")).forEach(e -> has.add(e.getAsString()));
                // What the bot gave last still fits the rank, so what differs was changed by a person on Discord. (checked 0: a new link or
                // new settings, where the game decides.)
                if (cfg.getAsJsonObject("roles").get("both").getAsBoolean() && here && wanted.equals(had) && ((Number) l.get("checked")).longValue() > 0) {
                    Map<String, String> plain = new HashMap<>();
                    map.asMap().forEach((k, v) -> plain.put(k, v.getAsString()));
                    List<Rank> ranks = ranks(fromStatus(c, "ranks.list"));
                    String to = fromDiscord(ranks.stream().map(Rank::id).toList(), plain, fallback, rank, has);
                    // A role that was deleted on Discord takes nobody's rank away.
                    if (to != null && (wanted.isEmpty() || list(api.call("GET", "/guilds/" + guild + "/roles", null)).asList().stream().anyMatch(e -> text(e.getAsJsonObject(), "id").equals(had)))) {
                        String uuid = String.valueOf(l.get("uuid")), name = Players.name(c, uuid);
                        Players.setRank(c, uuid, name, to.equals(fallback) ? "" : to, now);
                        StudioServer.log(c, now, "Discord", "rank-changed", name + ": " + rank + " to " + to);
                        wanted = plain.getOrDefault(to, "");
                    }
                }
                Set<String> managed = new HashSet<>(ours);
                if (on(cfg, "welcome") && !wanted.isEmpty()) {
                    managed.add(str(cfg, "welcome", "role"));
                }
                if (!had.isEmpty()) {
                    managed.add(had);
                }
                var change = swap(has, managed, wanted);
                for (String role : change.getKey()) {
                    api.call("DELETE", member + "/roles/" + role, null);
                }
                if (!change.getValue().isEmpty()) {
                    api.call("PUT", member + "/roles/" + change.getValue(), null);
                }
                StudioServer.update(c, "UPDATE studio_discord_links SET role = ?, checked = ?, here = 1 WHERE uuid = ?", wanted, now, l.get("uuid"));
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
                StudioServer.update(c, "UPDATE studio_discord_links SET role = '', checked = ?, here = 0 WHERE uuid = ?", now, l.get("uuid"));
            }
        }
    }
}
