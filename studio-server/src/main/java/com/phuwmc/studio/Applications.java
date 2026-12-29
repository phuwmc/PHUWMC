package com.phuwmc.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.DiscordApi.Failed;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Applications for staff and the Build Team. /apply on Discord gives a link to a form on the public site, for who is linked and meets the requirements.
 * Staff score each from 1 to 10 in a private channel; an admin has the final say, and below 5 on average nobody is accepted.
 */
final class Applications {

    private static final int GOLD = 0xFFAA00, GREEN = 0x30A46C, GREY = 0x99A1AF;
    private static final long HOUR = 3600_000L, DAY = 24 * HOUR;
    /** The owner's rule: an average below this is never accepted. */
    static final double PASS = 5;
    static final Map<String, String> KINDS = kinds();
    private static final Map<String, Object> NOBODY = Map.of("parse", List.of());

    private static Map<String, String> kinds() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("staff", "Staff");
        m.put("build", "Build Team");
        return m;
    }

    private final DiscordApi api;

    private final Discord.Database db;
    /** Told what is wrong with the site, or null when it is fine. */
    private final java.util.function.Consumer<String> trouble;

    Applications(DiscordApi api, Discord.Database db, java.util.function.Consumer<String> trouble) {
        this.api = api;
        this.db = db;
        this.trouble = trouble;
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_applications (id BIGINT AUTO_INCREMENT PRIMARY KEY, kind VARCHAR(16) NOT NULL, uuid CHAR(36) NOT NULL, player VARCHAR(40) NOT NULL,"
                + " discord_id VARCHAR(24) NOT NULL, name VARCHAR(80) NOT NULL, time BIGINT NOT NULL, answers MEDIUMTEXT NOT NULL, facts VARCHAR(400) NOT NULL, state VARCHAR(12) NOT NULL DEFAULT 'open',"
                + " message VARCHAR(48) NOT NULL DEFAULT '', decided_by VARCHAR(80), decided BIGINT, KEY by_player (uuid, time)) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_application_links (token CHAR(43) PRIMARY KEY, kind VARCHAR(16) NOT NULL, uuid CHAR(36) NOT NULL, discord_id VARCHAR(24) NOT NULL, name VARCHAR(80) NOT NULL,"
                + " questions TEXT NOT NULL, expires BIGINT NOT NULL, result VARCHAR(400) NOT NULL DEFAULT '') DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
        st.execute("CREATE TABLE IF NOT EXISTS studio_application_votes (app BIGINT NOT NULL, voter VARCHAR(24) NOT NULL, name VARCHAR(80) NOT NULL, score TINYINT NOT NULL, time BIGINT NOT NULL,"
                + " PRIMARY KEY (app, voter)) DEFAULT CHARSET=utf8mb4");
    }

    // ---- Settings -----------------------------------------------------------------------------

    static JsonObject defaults() {
        return JsonParser.parseString("""
                {"on":false,"channel":"","decide":"","votes":2,"wait":24,
                 "staff":{"open":true,"hours":10,"days":7,"clean":30,"questions":[
                  ["Are you 16 or older, and what is your time zone?",""],
                  ["When can you usually be online, and about how many hours a week?",""],
                  ["Why do you want to be staff on Nano Games?",""],
                  ["Two players are arguing in chat and one starts swearing at the other. What do you do?",""],
                  ["Your friend is caught cheating. What do you do?",""]]},
                 "build":{"open":true,"hours":3,"days":3,"clean":0,"questions":[
                  ["What is your time zone, and how many hours a week could you build?",""],
                  ["What do you build best?","Maps, terrain, interiors, detail and so on."],
                  ["Links to pictures of three or more builds","Only builds you made yourself."],
                  ["Have you built for a server or team before? What did you do there?",""],
                  ["If you could build one new map for Nano Games, what would it be?",""]]}}""").getAsJsonObject();
    }

    private static int number(JsonObject o, String key, int least, int most) {
        double n = o.get(key).getAsDouble();
        if (n != Math.rint(n) || n < least || n > most) {
            throw new Refused(400, "One of the numbers for applications is not possible. Use " + least + " to " + String.format(Locale.ENGLISH, "%,d", most) + ".");
        }
        return (int) n;
    }

    /** From the page, every part by name. The channel and the role are checked by {@link Discord}. */
    static JsonObject clean(JsonObject in) {
        JsonObject out = new JsonObject();
        out.addProperty("on", in.get("on").getAsBoolean());
        out.addProperty("votes", number(in, "votes", 1, 20));
        out.addProperty("wait", number(in, "wait", 0, 720));
        for (String kind : KINDS.keySet()) {
            JsonObject from = in.getAsJsonObject(kind), to = new JsonObject();
            to.addProperty("open", from.get("open").getAsBoolean());
            to.addProperty("hours", number(from, "hours", 0, 1000));
            to.addProperty("days", number(from, "days", 0, 365));
            to.addProperty("clean", number(from, "clean", 0, 365));
            JsonArray questions = new JsonArray();
            for (JsonElement e : from.getAsJsonArray("questions")) {
                String ask = e.getAsJsonArray().get(0).getAsString().strip(), more = e.getAsJsonArray().get(1).getAsString().strip();
                if (ask.isEmpty()) {
                    continue;
                }
                if (ask.length() > 100 || more.length() > 200) {
                    throw new Refused(400, "A question can have 100 characters, and its extra line 200.");
                }
                JsonArray q = new JsonArray();
                q.add(ask);
                q.add(more);
                questions.add(q);
            }
            if (questions.isEmpty() || questions.size() > 5) {
                throw new Refused(400, "A form has one to five questions, so all answers fit in one Discord message.");
            }
            to.add("questions", questions);
            out.add(kind, to);
        }
        return out;
    }

    // ---- Who may apply ------------------------------------------------------------------------

    /** One requirement: met or not, in words. */
    record Need(boolean met, String words) {
    }

    record Applicant(String uuid, String player) {
    }

    static Applicant linked(Connection c, String discord) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT l.uuid AS uuid, p.name AS name FROM studio_discord_links l JOIN players p ON p.uuid = l.uuid WHERE l.discord_id = ?", discord);
        return r.isEmpty() ? null : new Applicant(String.valueOf(r.get(0).get("uuid")), String.valueOf(r.get(0).get("name")));
    }

    private static long one(Connection c, String sql, Object... args) throws SQLException {
        Object v = Reading.rows(c, sql, args).get(0).get("v");
        return v == null ? 0 : ((Number) v).longValue();
    }

    private static long played(Connection c, String uuid) throws SQLException {
        return one(c, "SELECT COALESCE(SUM(total_ms - afk_ms), 0) AS v FROM playtime WHERE uuid = ?", uuid);
    }

    /** When someone was here for the first time, by the oldest thing that was written down about them; 0 when there is nothing. */
    private static long since(Connection c, String uuid) throws SQLException {
        return one(c, "SELECT MIN(t) AS v FROM (SELECT MIN(time) AS t FROM reward_flags WHERE uuid = ? AND time > 0 UNION ALL SELECT MIN(time) AS t FROM xp_log WHERE uuid = ? AND time > 0) x", uuid, uuid);
    }

    static List<Need> needs(Connection c, JsonObject of, String uuid, long now) throws SQLException {
        List<Need> out = new ArrayList<>();
        int hours = of.get("hours").getAsInt(), days = of.get("days").getAsInt(), clean = of.get("clean").getAsInt();
        if (hours > 0) {
            long played = played(c, uuid);
            out.add(new Need(played >= hours * HOUR, hours + (hours == 1 ? " hour" : " hours") + " played" + (played >= hours * HOUR ? "" : " (you have " + Club.hours(played) + ")")));
        }
        if (days > 0) {
            long since = since(c, uuid);
            boolean met = since == 0 || now - since >= days * DAY;
            out.add(new Need(met, "First joined " + days + (days == 1 ? " day" : " days") + " ago or more" + (met ? "" : " (<t:" + (since + days * DAY) / 1000 + ":R>)")));
        }
        boolean banned = !Reading.rows(c, "SELECT 1 AS x FROM punishments WHERE uuid = ? AND type = 'ban' AND ended IS NULL AND (expires IS NULL OR expires > ?) LIMIT 1", uuid, now).isEmpty();
        boolean marked = clean > 0 && !Reading.rows(c, "SELECT 1 AS x FROM punishments WHERE uuid = ? AND type IN ('mute', 'kick', 'ban') AND created > ? LIMIT 1", uuid, now - clean * DAY).isEmpty();
        out.add(new Need(!banned && !marked, clean > 0 ? "No mute, kick or ban in the last " + clean + (clean == 1 ? " day" : " days") : "Not banned"));
        return out;
    }

    /** Why nobody can send this one now, whatever their playtime; null when they can. */
    private static String closed(Connection c, JsonObject cfg, String kind, Applicant who, String discord, long now) throws SQLException {
        JsonObject a = cfg.getAsJsonObject("apply");
        if (!a.get("on").getAsBoolean() || !a.getAsJsonObject(kind).get("open").getAsBoolean()) {
            return "Applications for " + KINDS.get(kind) + " are closed at the moment.";
        }
        if (!Reading.rows(c, "SELECT 1 AS x FROM studio_applications WHERE kind = ? AND state = 'open' AND (uuid = ? OR discord_id = ?) LIMIT 1", kind, who.uuid(), discord).isEmpty()) {
            return "Your application for " + KINDS.get(kind) + " is still being looked at.";
        }
        // By the Minecraft account and by the Discord account, so linking another one does not get around it.
        long wait = a.get("wait").getAsInt() * HOUR, last = one(c, "SELECT COALESCE(MAX(time), 0) AS v FROM studio_applications WHERE uuid = ? OR discord_id = ?", who.uuid(), discord);
        return last > 0 && now - last < wait ? "You sent an application already. You can send another <t:" + (last + wait) / 1000 + ":R>." : null;
    }

    // ---- On Discord ---------------------------------------------------------------------------

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private void answer(JsonObject d, int type, Map<String, Object> data) throws Failed {
        api.call("POST", "/interactions/" + text(d, "id") + "/" + text(d, "token") + "/callback", Map.of("type", type, "data", data));
    }

    private void whisper(JsonObject d, String text) throws Failed {
        answer(d, 4, Map.of("content", text, "flags", 64, "allowed_mentions", NOBODY));
    }

    private static Map<String, Object> button(int style, String id, String label, boolean off) {
        return Map.of("type", 2, "style", style, "custom_id", id, "label", label, "disabled", off);
    }

    private static Map<String, Object> row(Object... parts) {
        return Map.of("type", 1, "components", List.of(parts));
    }

    private static final String LINK_FIRST = "Link your Minecraft account first: type **/discord link** in the game, then **/link** here with the code you get. After that, use **/apply** again.";

    /** /apply: what can be applied for, what is still missing, and how earlier ones are doing. Only the one who asked sees it. */
    Map<String, Object> menu(Connection c, JsonObject cfg, String discord, long now) throws SQLException {
        JsonObject a = cfg.getAsJsonObject("apply");
        if (!a.get("on").getAsBoolean()) {
            return Map.of("content", "Applications are closed at the moment.");
        }
        Applicant who = linked(c, discord);
        if (who == null) {
            return Map.of("content", LINK_FIRST);
        }
        List<Object> fields = new ArrayList<>(), buttons = new ArrayList<>();
        for (Map.Entry<String, String> k : KINDS.entrySet()) {
            JsonObject of = a.getAsJsonObject(k.getKey());
            if (!of.get("open").getAsBoolean()) {
                continue;
            }
            String no = closed(c, cfg, k.getKey(), who, discord, now);
            List<Need> needs = needs(c, of, who.uuid(), now);
            StringBuilder lines = new StringBuilder();
            if (no != null) {
                lines.append(no);
            } else {
                needs.forEach(n -> lines.append(n.met() ? "✅ " : "❌ ").append(n.words()).append('\n'));
            }
            fields.add(Map.of("name", k.getValue(), "value", lines.toString().strip(), "inline", false));
            buttons.add(button(1, "apply-form:" + k.getKey(), "Apply for " + k.getValue(), no != null || needs.stream().anyMatch(n -> !n.met())));
        }
        StringBuilder before = new StringBuilder();
        for (Map<String, Object> r : Reading.rows(c, "SELECT kind AS kind, state AS state, time AS time FROM studio_applications WHERE uuid = ? OR discord_id = ? ORDER BY id DESC LIMIT 3", who.uuid(), discord)) {
            before.append(KINDS.get(String.valueOf(r.get("kind")))).append(", <t:").append(((Number) r.get("time")).longValue() / 1000).append(":d>: ")
                    .append(r.get("state").equals("open") ? "being looked at" : r.get("state").equals("accepted") ? "**accepted**" : "not accepted").append('\n');
        }
        if (!before.isEmpty()) {
            fields.add(Map.of("name", "Yours", "value", before.toString().strip(), "inline", false));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content", "");
        out.put("embeds", List.of(Map.of("title", "Join the Nano Games team", "color", GOLD, "description",
                buttons.isEmpty() ? "Nothing is open at the moment." : "You are applying as **" + Discord.escape(who.player()) + "**.", "fields", fields)));
        if (!buttons.isEmpty()) {
            out.put("components", List.of(row(buttons.toArray())));
        }
        return out;
    }

    /** Who has the final say: administrators, and the role chosen for it. */
    static boolean decides(JsonObject cfg, JsonObject member) {
        String role = text(cfg.getAsJsonObject("apply"), "decide"), powers = text(member, "permissions");
        for (JsonElement r : member.getAsJsonArray("roles")) {
            if (!role.isEmpty() && r.getAsString().equals(role)) {
                return true;
            }
        }
        return powers.matches("\\d{1,18}") && (Long.parseLong(powers) & 1L << 3) != 0;
    }

    /** A button, a score or a sent form; everything of an application starts with "apply-". */
    void pressed(Connection c, JsonObject cfg, JsonObject d) throws SQLException, Failed {
        long now = System.currentTimeMillis();
        JsonObject member = d.getAsJsonObject("member"), user = member.getAsJsonObject("user"), data = d.getAsJsonObject("data");
        String what = text(data, "custom_id"), discord = text(user, "id"), name = Discord.called(member, user), arg = what.substring(what.indexOf(':') + 1);
        if (what.startsWith("apply-form:")) {
            if (!KINDS.containsKey(arg)) {
                return;
            }
            Applicant who = linked(c, discord);
            String no = who == null ? LINK_FIRST : closed(c, cfg, arg, who, discord, now);
            JsonObject of = cfg.getAsJsonObject("apply").getAsJsonObject(arg);
            if (no == null) {
                no = missing(c, of, who, now);
            }
            if (no != null) {
                whisper(d, no);
            } else {
                link(c, d, arg, of, who, discord, name, now);
            }
            return;
        }
        if (!what.matches("apply-(vote|end|yes|no):\\d{1,18}")) {
            return;
        }
        long id = Long.parseLong(arg);
        List<Map<String, Object>> found = Reading.rows(c, "SELECT * FROM studio_applications WHERE id = ?", id);
        boolean decides = decides(cfg, member);
        if (found.isEmpty() || !decides && !(what.startsWith("apply-vote") && Club.staff(cfg, member))) {
            whisper(d, found.isEmpty() ? "That application no longer exists." : what.startsWith("apply-vote") ? "Only staff can score applications." : "Only an admin can finalise an application.");
            return;
        }
        Map<String, Object> app = found.get(0);
        if (!app.get("state").equals("open")) {
            whisper(d, "This application is finished already.");
            return;
        }
        if (what.startsWith("apply-vote")) {
            JsonArray values = data.has("values") ? data.getAsJsonArray("values") : new JsonArray();
            if (discord.equals(app.get("discord_id"))) {
                whisper(d, "You can't score your own application.");
                return;
            }
            if (values.size() != 1 || !values.get(0).getAsString().matches("[1-9]|10")) {
                return;
            }
            int score = Integer.parseInt(values.get(0).getAsString());
            StudioServer.update(c, "INSERT INTO studio_application_votes (app, voter, name, score, time) VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE score = VALUES(score), name = VALUES(name), time = VALUES(time)",
                    id, discord, name, score, now);
            Tally t = tally(c, id);
            whisper(d, "You gave **" + score + "**. The average is now **" + t.average() + "** from " + t.count() + (t.count() == 1 ? " vote" : " votes") + ". You can change yours until it is finalised.");
            show(c, app);
        } else if (what.startsWith("apply-end")) {
            answer(d, 4, verdict(c, cfg, app));
        } else {
            String said;
            try {
                said = decide(c, cfg, id, what.startsWith("apply-yes"), name, now);
            } catch (Refused e) {
                said = e.getMessage();
            }
            answer(d, 7, Map.of("content", said, "embeds", List.of(), "components", List.of(), "allowed_mentions", NOBODY));
        }
    }

    // ---- The form on the public site ----------------------------------------------------------

    private static final long LINK_LASTS = 2 * HOUR;

    static boolean site(Connection c) throws SQLException {
        return !Outside.setting(c, "board-url").isEmpty() && !Outside.setting(c, "board-key").isEmpty();
    }

    /** A link to a form for one player, good for two hours and one application. Discord waits meanwhile: a sleeping site can take a minute to wake up. */
    private void link(Connection c, JsonObject d, String kind, JsonObject of, Applicant who, String discord, String name, long now) throws SQLException, Failed {
        StudioServer.update(c, "DELETE FROM studio_application_links WHERE expires < ? OR (uuid = ? AND result = '')", now, who.uuid());
        String token = Passwords.token(32), base = Outside.setting(c, "board-url"), later = "/webhooks/" + api.appId() + "/" + text(d, "token") + "/messages/@original";
        StudioServer.update(c, "INSERT INTO studio_application_links (token, kind, uuid, discord_id, name, questions, expires) VALUES (?, ?, ?, ?, ?, ?, ?)",
                token, kind, who.uuid(), discord, name, of.getAsJsonArray("questions").toString(), now + LINK_LASTS);
        answer(d, 5, Map.of("flags", 64));
        Thread.ofVirtual().start(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("allowed_mentions", NOBODY);
            if (sync()) {
                m.put("content", "Here is your form for **" + KINDS.get(kind) + "**. The link is only for you and works until <t:" + (now + LINK_LASTS) / 1000 + ":t>.");
                m.put("components", List.of(row(Map.of("type", 2, "style", 5, "label", "Open the form", "url", base + "/apply/" + token))));
            } else {
                m.put("content", "The page with the form can't be reached at the moment. Please try again in a few minutes.");
            }
            try {
                api.call("PATCH", later, m);
            } catch (Failed e) {
                System.out.println("[Discord] The link to a form could not be given: " + e.getMessage());
            }
        });
    }

    /** While a form is open, every few seconds. The site can't ask for anything, so what was filled in is fetched from it. */
    void start() {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("discord-forms").factory()).scheduleWithFixedDelay(() -> {
            try (Connection c = db.open()) {
                if (Reading.rows(c, "SELECT 1 AS x FROM studio_application_links WHERE result = '' AND expires > ? LIMIT 1", System.currentTimeMillis()).isEmpty()) {
                    return;
                }
            } catch (SQLException | RuntimeException e) {
                return; // the database is away for a moment
            }
            sync();
        }, 5, 4, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static String line(Object s) {
        return String.valueOf(s).replaceAll("[\\t\\r\\n]", " ");
    }

    /** Tells the site which forms are open and takes in what was sent. False when the site can't be reached. */
    private synchronized boolean sync() {
        try {
            // The second round tells the site at once what became of what it just gave.
            for (boolean again = true; again; ) {
                String url, key;
                StringBuilder open = new StringBuilder();
                long now = System.currentTimeMillis();
                try (Connection c = db.open()) {
                    url = Outside.setting(c, "board-url");
                    key = Outside.setting(c, "board-key");
                    if (url.isEmpty() || key.isEmpty()) {
                        return false;
                    }
                    for (Map<String, Object> l : Reading.rows(c, "SELECT l.*, p.name AS player FROM studio_application_links l JOIN players p ON p.uuid = l.uuid WHERE l.expires > ? ORDER BY l.expires DESC LIMIT 200", now)) {
                        open.append("form\t").append(l.get("token")).append("\tApply for ").append(KINDS.get(String.valueOf(l.get("kind")))).append('\t').append(line(l.get("player"))).append('\t')
                                .append(l.get("expires")).append('\t').append(line(l.get("result"))).append('\n');
                        for (JsonElement e : JsonParser.parseString(String.valueOf(l.get("questions"))).getAsJsonArray()) {
                            open.append("ask\t").append(l.get("token")).append('\t').append(line(e.getAsJsonArray().get(0).getAsString())).append('\t').append(line(e.getAsJsonArray().get(1).getAsString())).append('\n');
                        }
                    }
                }
                String got = Outside.forms(url, key, open.toString());
                if (got == null) {
                    trouble.accept("The public site with the form can't be reached, or its BOARD_KEY is not the key from the Public leaderboard page.");
                    return false;
                }
                trouble.accept(null);
                again = false;
                for (String sent : got.split("\n")) {
                    String[] f = sent.split("\t", -1);
                    if (f.length < 2) {
                        continue;
                    }
                    try (Connection c = db.open()) {
                        again |= taken(c, f);
                    } catch (Failed e) {
                        trouble.accept(Discord.words(e)); // it stays on the site, and is tried again
                    }
                }
            }
            return true;
        } catch (SQLException | RuntimeException e) {
            System.out.println("[Discord] The forms could not be looked at: " + e);
            return false;
        }
    }

    /** One filled in form. Everything is checked again: a lot can happen in two hours. */
    private boolean taken(Connection c, String[] f) throws SQLException, Failed {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> found = Reading.rows(c, "SELECT * FROM studio_application_links WHERE token = ? AND result = '' AND expires > ?", f[0], now);
        if (found.isEmpty()) {
            return false;
        }
        Map<String, Object> l = found.get(0);
        JsonObject cfg = Discord.config(c);
        String kind = String.valueOf(l.get("kind")), discord = String.valueOf(l.get("discord_id"));
        JsonArray questions = JsonParser.parseString(String.valueOf(l.get("questions"))).getAsJsonArray(), answers = new JsonArray();
        if (f.length != questions.size() + 1) {
            return false;
        }
        for (int i = 0; i < questions.size(); i++) {
            String said = new String(java.util.Base64.getDecoder().decode(f[i + 1]), java.nio.charset.StandardCharsets.UTF_8).strip();
            JsonArray a = new JsonArray();
            a.add(questions.get(i).getAsJsonArray().get(0).getAsString());
            a.add(said.length() > 900 ? said.substring(0, 900) : said);
            answers.add(a);
        }
        Applicant who = linked(c, discord);
        String no = who == null || !who.uuid().equals(l.get("uuid")) ? "Your Minecraft account is no longer linked to your Discord account." : closed(c, cfg, kind, who, discord, now);
        if (no == null) {
            no = missing(c, cfg.getAsJsonObject("apply").getAsJsonObject(kind), who, now);
        }
        if (no == null) {
            send(c, cfg, kind, answers, who, discord, String.valueOf(l.get("name")), now);
        }
        StudioServer.update(c, "UPDATE studio_application_links SET result = ? WHERE token = ?", no != null ? "no " + no.replaceAll(" ?<t:\\d+:R>", " later").replace("*", "")
                : "yes Your application for " + KINDS.get(kind) + " has arrived. Staff will look at it, and the Nano Games bot sends you a message on Discord when there is an answer.", f[0]);
        return true;
    }

    private static String missing(Connection c, JsonObject of, Applicant who, long now) throws SQLException {
        return needs(c, of, who.uuid(), now).stream().filter(n -> !n.met()).findFirst().map(n -> "You can't apply yet. Still missing: " + n.words() + ".").orElse(null);
    }

    private void send(Connection c, JsonObject cfg, String kind, JsonArray answers, Applicant who, String discord, String name, long now) throws SQLException, Failed {
        long punished = one(c, "SELECT COUNT(*) AS v FROM punishments WHERE uuid = ?", who.uuid()), since = since(c, who.uuid());
        long level = one(c, "SELECT COALESCE(MAX(level), 1) AS v FROM levels WHERE uuid = ?", who.uuid());
        String facts = "Played " + Club.hours(played(c, who.uuid())) + " · level " + level + (since > 0 ? " · first joined <t:" + since / 1000 + ":d>" : "")
                + " · " + (punished == 0 ? "never punished" : punished + (punished == 1 ? " punishment" : " punishments"));
        StudioServer.update(c, "INSERT INTO studio_applications (kind, uuid, player, discord_id, name, time, answers, facts) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", kind, who.uuid(), who.player(), discord, name, now, answers.toString(), facts);
        long id = one(c, "SELECT LAST_INSERT_ID() AS v");
        Map<String, Object> app = Reading.rows(c, "SELECT * FROM studio_applications WHERE id = ?", id).get(0);
        String channel = text(cfg.getAsJsonObject("apply"), "channel"), role = cfg.getAsJsonObject("staff").get("role").getAsString();
        Map<String, Object> m = new LinkedHashMap<>(card(c, app));
        if (!role.isEmpty()) {
            m.put("content", "<@&" + role + "> a new application to score");
            m.put("allowed_mentions", Map.of("roles", List.of(role)));
        }
        String message;
        try {
            message = text(api.call("POST", "/channels/" + channel + "/messages", m).getAsJsonObject(), "id");
        } catch (Failed e) {
            // Staff would never see it, so it does not count. It is tried again.
            StudioServer.update(c, "DELETE FROM studio_applications WHERE id = ?", id);
            throw e;
        }
        StudioServer.update(c, "UPDATE studio_applications SET message = ? WHERE id = ?", channel + ":" + message, id);
    }

    // ---- Votes and the final say --------------------------------------------------------------

    record Tally(int count, double value) {
        String average() {
            return count == 0 ? "-" : String.format(Locale.ENGLISH, "%.1f", value);
        }

        /** Why this can't be accepted, or null. */
        String against(int least) {
            return count < least ? "It needs " + least + (least == 1 ? " vote" : " votes") + " before it can be accepted, and has " + count + "."
                    : value < PASS ? "The average is " + average() + ", and below 5 nobody is accepted." : null;
        }
    }

    static Tally tally(Connection c, long id) throws SQLException {
        Map<String, Object> r = Reading.rows(c, "SELECT COUNT(*) AS n, COALESCE(AVG(score), 0) AS a FROM studio_application_votes WHERE app = ?", id).get(0);
        return new Tally(((Number) r.get("n")).intValue(), ((Number) r.get("a")).doubleValue());
    }

    private static List<Map<String, Object>> votes(Connection c, long id) throws SQLException {
        return Reading.rows(c, "SELECT name AS name, score AS score FROM studio_application_votes WHERE app = ? ORDER BY score DESC, name", id);
    }

    private static String votesLine(Connection c, long id) throws SQLException {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> v : votes(c, id)) {
            out.add(Discord.escape(String.valueOf(v.get("name"))) + " **" + v.get("score") + "**");
        }
        String s = String.join(", ", out);
        return s.length() > 1500 ? s.substring(0, 1500) + "..." : s;
    }

    /** For an admin only: every score, and the two buttons that end it. */
    private static Map<String, Object> verdict(Connection c, JsonObject cfg, Map<String, Object> app) throws SQLException {
        long id = ((Number) app.get("id")).longValue();
        Tally t = tally(c, id);
        String no = t.against(cfg.getAsJsonObject("apply").get("votes").getAsInt());
        return Map.of("content", "**" + Discord.escape(String.valueOf(app.get("player"))) + "** for " + KINDS.get(String.valueOf(app.get("kind"))) + ": **" + t.average() + " / 10** from " + t.count()
                        + (t.count() == 1 ? " vote" : " votes") + (t.count() == 0 ? "" : "\n" + votesLine(c, id)) + (no == null ? "" : "\n" + no), "flags", 64, "allowed_mentions", NOBODY,
                "components", List.of(row(button(3, "apply-yes:" + id, "Accept", no != null), button(4, "apply-no:" + id, "Don't accept", false))));
    }

    /** Ends an application. What the admin is told. */
    String decide(Connection c, JsonObject cfg, long id, boolean accept, String by, long now) throws SQLException, Failed {
        List<Map<String, Object>> found = Reading.rows(c, "SELECT * FROM studio_applications WHERE id = ? AND state = 'open'", id);
        if (found.isEmpty()) {
            throw new Refused(409, "This application is finished already.");
        }
        String no = accept ? tally(c, id).against(cfg.getAsJsonObject("apply").get("votes").getAsInt()) : null;
        if (no != null) {
            throw new Refused(409, no);
        }
        if (StudioServer.update(c, "UPDATE studio_applications SET state = ?, decided_by = ?, decided = ? WHERE id = ? AND state = 'open'", accept ? "accepted" : "declined", by, now, id) != 1) {
            throw new Refused(409, "This application is finished already.");
        }
        Map<String, Object> app = Reading.rows(c, "SELECT * FROM studio_applications WHERE id = ?", id).get(0);
        String kind = KINDS.get(String.valueOf(app.get("kind"))), player = String.valueOf(app.get("player"));
        int wait = cfg.getAsJsonObject("apply").get("wait").getAsInt();
        boolean told = tell(String.valueOf(app.get("discord_id")), accept ? "Good news: your application for **" + kind + "** on Nano Games was accepted! An admin will get in touch with you."
                : "Thank you for applying for **" + kind + "** on Nano Games. It was not accepted this time." + (wait > 0 ? " You are welcome to try again later." : ""));
        try {
            show(c, app);
        } catch (Failed e) {
            System.out.println("[Discord] The message of application " + id + " could not be updated: " + e.getMessage()); // it is decided all the same
        }
        return (accept ? "Accepted: **" : "Not accepted: **") + Discord.escape(player) + "**. " + (told ? "They have been told in a private message." : "They don't take private messages from the bot, so tell them yourself: <@" + app.get("discord_id") + ">.")
                + (accept ? " Give them the rank yourself, on their page in the Studio or with /rank." : "");
    }

    private boolean tell(String discord, String words) {
        try {
            String channel = text(api.call("POST", "/users/@me/channels", Map.of("recipient_id", discord)).getAsJsonObject(), "id");
            api.call("POST", "/channels/" + channel + "/messages", Map.of("content", words, "allowed_mentions", NOBODY));
            return true;
        } catch (Failed | RuntimeException e) {
            return false; // they left, or don't take messages from the server's people
        }
    }

    /** The application as staff see it. The average stays out of it until it is finished, so nobody copies the others. */
    private static Map<String, Object> card(Connection c, Map<String, Object> app) throws SQLException {
        long id = ((Number) app.get("id")).longValue();
        boolean open = app.get("state").equals("open"), yes = app.get("state").equals("accepted");
        Tally t = tally(c, id);
        List<Object> fields = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(String.valueOf(app.get("answers"))).getAsJsonArray()) {
            String said = Discord.escape(e.getAsJsonArray().get(1).getAsString());
            fields.add(Map.of("name", e.getAsJsonArray().get(0).getAsString(), "value", said.isEmpty() ? "-" : said.length() > 1000 ? said.substring(0, 1000) + "..." : said, "inline", false));
        }
        String count = t.count() + (t.count() == 1 ? " vote" : " votes");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowed_mentions", NOBODY);
        m.put("embeds", List.of(Map.of("title", KINDS.get(String.valueOf(app.get("kind"))) + ": " + Discord.escape(String.valueOf(app.get("player"))), "color", open ? GOLD : yes ? GREEN : GREY,
                "description", "<@" + app.get("discord_id") + ">\n" + app.get("facts"), "fields", fields, "footer", Map.of("text", open ? count + " so far"
                        : (yes ? "Accepted" : "Not accepted") + " by " + app.get("decided_by") + ", " + t.average() + " / 10 from " + count))));
        if (open) {
            List<Object> scores = new ArrayList<>();
            for (int i = 1; i <= 10; i++) {
                scores.add(Map.of("label", i + (i == 1 ? " (bad)" : i == 10 ? " (great)" : ""), "value", String.valueOf(i)));
            }
            m.put("components", List.of(row(Map.of("type", 3, "custom_id", "apply-vote:" + id, "placeholder", "Your score, 1 to 10", "options", scores)), row(button(2, "apply-end:" + id, "Finalise (admins)", false))));
        } else {
            m.put("components", List.of());
        }
        return m;
    }

    private void show(Connection c, Map<String, Object> app) throws SQLException, Failed {
        String[] at = String.valueOf(app.get("message")).split(":");
        if (at.length == 2) {
            try {
                api.call("PATCH", "/channels/" + at[0] + "/messages/" + at[1], card(c, app));
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
            }
        }
    }

    // ---- In the Studio ------------------------------------------------------------------------

    static List<Map<String, Object>> list(Connection c) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> a : Reading.rows(c, "SELECT * FROM studio_applications ORDER BY state <> 'open', id DESC LIMIT 60")) {
            long id = ((Number) a.get("id")).longValue();
            Tally t = tally(c, id);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", KINDS.get(String.valueOf(a.get("kind"))));
            for (String k : List.of("uuid", "player", "name", "time", "state")) {
                m.put(k, a.get(k));
            }
            m.put("by", a.get("decided_by") == null ? "" : a.get("decided_by"));
            m.put("facts", String.valueOf(a.get("facts")).replaceAll(" · first joined <t:\\d+:d>", ""));
            List<List<String>> answers = new ArrayList<>();
            JsonParser.parseString(String.valueOf(a.get("answers"))).getAsJsonArray().forEach(e -> answers.add(List.of(e.getAsJsonArray().get(0).getAsString(), e.getAsJsonArray().get(1).getAsString())));
            m.put("answers", answers);
            m.put("votes", votes(c, id));
            m.put("average", t.average());
            out.add(m);
        }
        return out;
    }
}
