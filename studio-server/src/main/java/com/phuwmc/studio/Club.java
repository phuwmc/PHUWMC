package com.phuwmc.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.phuwmc.studio.DiscordApi.Failed;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the Discord bot does for the community: support tickets in private threads, player cards, game nights as Discord
 * events that people sign up for, and the post about the game of the week. {@link Discord} calls it.
 */
final class Club {

    private static final int GOLD = 0xFFAA00, GREEN = 0x30A46C, GREY = 0x99A1AF;
    private static final long DAY = 24 * 3600_000L, REMIND = 30 * 60_000L;
    private static final int TICKETS_A_DAY = 5;

    private final DiscordApi api;

    Club(DiscordApi api) {
        this.api = api;
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_tickets (id BIGINT AUTO_INCREMENT PRIMARY KEY, discord_id VARCHAR(24) NOT NULL, name VARCHAR(80) NOT NULL, about TEXT NOT NULL,"
                + " opened BIGINT NOT NULL, thread VARCHAR(24) NOT NULL DEFAULT '', staff_message VARCHAR(24) NOT NULL DEFAULT '', claimed_by VARCHAR(80), closed_by VARCHAR(80), closed BIGINT) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_nights (id BIGINT AUTO_INCREMENT PRIMARY KEY, title VARCHAR(100) NOT NULL, body TEXT NOT NULL, starts BIGINT NOT NULL, ends BIGINT NOT NULL,"
                + " event_id VARCHAR(24) NOT NULL, state VARCHAR(16) NOT NULL, reminded TINYINT NOT NULL DEFAULT 0, people INT NOT NULL DEFAULT 0) DEFAULT CHARSET=utf8mb4");
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static Map<String, Object> button(int style, String id, String label) {
        return Map.of("type", 2, "style", style, "custom_id", id, "label", label);
    }

    private static List<Object> row(Object... parts) {
        return List.of(Map.of("type", 1, "components", List.of(parts)));
    }

    private static final Map<String, Object> NOBODY = Map.of("parse", List.of());

    // ---- Tickets ------------------------------------------------------------------------------

    private long panelAt;

    /** The message with the button. Looked at every ten minutes, and posted again when someone deleted it. */
    void panel(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        String channel = cfg.getAsJsonObject("tickets").get("channel").getAsString(), place = Outside.setting(c, "discord-tickets");
        boolean here = place.startsWith(channel + ":");
        if (here && now - panelAt < 600_000) {
            return;
        }
        if (here) {
            try {
                api.call("GET", "/channels/" + channel + "/messages/" + place.substring(channel.length() + 1), null);
                panelAt = now;
                return;
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
            }
        }
        JsonElement m = api.call("POST", "/channels/" + channel + "/messages", Map.of("allowed_mentions", NOBODY,
                "embeds", List.of(Map.of("title", "Need help?", "color", GOLD, "description",
                        "Open a ticket and staff will help you in a private chat. Only you and staff can see it.\n\nGood for reports, lost items, bugs, and questions about your account.")),
                "components", row(button(1, "ticket-open", "Open a ticket"))));
        Outside.setting(c, "discord-tickets", channel + ":" + text(m.getAsJsonObject(), "id"));
        panelAt = now;
    }

    void forgetPanel() {
        panelAt = 0;
    }

    private void answer(JsonObject d, int type, Map<String, Object> data) throws Failed {
        api.call("POST", "/interactions/" + text(d, "id") + "/" + text(d, "token") + "/callback", data == null ? Map.of("type", type) : Map.of("type", type, "data", data));
    }

    private void whisper(JsonObject d, String text) throws Failed {
        answer(d, 4, Map.of("content", text, "flags", 64, "allowed_mentions", NOBODY));
    }

    /** Staff: whoever has the staff role, and administrators. */
    static boolean staff(JsonObject cfg, JsonObject member) {
        String role = cfg.getAsJsonObject("staff").get("role").getAsString();
        for (JsonElement r : member.getAsJsonArray("roles")) {
            if (!role.isEmpty() && r.getAsString().equals(role)) {
                return true;
            }
        }
        String powers = text(member, "permissions");
        return powers.matches("\\d{1,18}") && (Long.parseLong(powers) & 1L << 3) != 0;
    }

    /** A button was pressed, or the form behind one was sent. */
    void pressed(Connection c, JsonObject cfg, JsonObject d) throws SQLException, Failed {
        long now = System.currentTimeMillis();
        JsonObject member = d.getAsJsonObject("member"), user = member.getAsJsonObject("user");
        String what = text(d.getAsJsonObject("data"), "custom_id"), who = text(user, "id"), name = Discord.called(member, user);
        if (what.equals("ticket-open") || what.equals("ticket-new")) {
            String no = mayOpen(c, cfg, who, now);
            if (no != null) {
                whisper(d, no);
            } else if (what.equals("ticket-open")) {
                answer(d, 9, Map.of("custom_id", "ticket-new", "title", "Open a ticket", "components", row(Map.of("type", 4, "custom_id", "about", "label", "What do you need help with?",
                        "style", 2, "min_length", 5, "max_length", 1000, "required", true))));
            } else {
                String about = text(d.getAsJsonObject("data").getAsJsonArray("components").get(0).getAsJsonObject().getAsJsonArray("components").get(0).getAsJsonObject(), "value").strip();
                open(c, cfg, d, who, name, about, now);
            }
            return;
        }
        if (!what.matches("ticket-(claim|close):\\d{1,18}")) {
            return;
        }
        long id = Long.parseLong(what.substring(what.indexOf(':') + 1));
        List<Map<String, Object>> found = Reading.rows(c, "SELECT * FROM studio_tickets WHERE id = ?", id);
        boolean staff = staff(cfg, member);
        if (found.isEmpty() || !staff && !(what.startsWith("ticket-close") && who.equals(found.get(0).get("discord_id")))) {
            whisper(d, found.isEmpty() ? "That ticket no longer exists." : "Only staff can do that.");
            return;
        }
        if (what.startsWith("ticket-claim")) {
            boolean mine = StudioServer.update(c, "UPDATE studio_tickets SET claimed_by = ? WHERE id = ? AND closed IS NULL AND claimed_by IS NULL", name, id) == 1;
            Map<String, Object> t = Reading.rows(c, "SELECT * FROM studio_tickets WHERE id = ?", id).get(0);
            whisper(d, mine ? "Ticket " + id + " is yours: <#" + t.get("thread") + ">" : t.get("closed") != null ? "That ticket is closed." : Discord.escape(String.valueOf(t.get("claimed_by"))) + " has it already.");
            if (mine) {
                api.call("PUT", "/channels/" + t.get("thread") + "/thread-members/" + who, null);
                api.call("POST", "/channels/" + t.get("thread") + "/messages", Map.of("content", "**" + Discord.escape(name) + "** is helping you.", "allowed_mentions", NOBODY));
                show(cfg, t);
            }
            return;
        }
        whisper(d, "Closing the ticket.");
        close(c, cfg, id, name, now);
    }

    private static String mayOpen(Connection c, JsonObject cfg, String who, long now) throws SQLException {
        if (!cfg.getAsJsonObject("tickets").get("on").getAsBoolean()) {
            return "Tickets are closed at the moment.";
        }
        List<Map<String, Object>> open = Reading.rows(c, "SELECT thread AS thread FROM studio_tickets WHERE discord_id = ? AND closed IS NULL LIMIT 1", who);
        if (!open.isEmpty()) {
            return "You have a ticket already: <#" + open.get(0).get("thread") + ">";
        }
        long today = ((Number) Reading.rows(c, "SELECT COUNT(*) AS n FROM studio_tickets WHERE discord_id = ? AND opened > ?", who, now - DAY).get(0).get("n")).longValue();
        return today >= TICKETS_A_DAY ? "You have opened a lot of tickets today. Try again tomorrow." : null;
    }

    private void open(Connection c, JsonObject cfg, JsonObject d, String who, String name, String about, long now) throws SQLException, Failed {
        // Discord wants an answer within three seconds, and making the thread can take longer.
        answer(d, 5, Map.of("flags", 64));
        String later = "/webhooks/" + api.appId() + "/" + text(d, "token") + "/messages/@original";
        StudioServer.update(c, "INSERT INTO studio_tickets (discord_id, name, about, opened) VALUES (?, ?, ?, ?)", who, name, about, now);
        long id = ((Number) Reading.rows(c, "SELECT LAST_INSERT_ID() AS n").get(0).get("n")).longValue();
        try {
            JsonObject staffPart = cfg.getAsJsonObject("staff");
            String role = staffPart.get("role").getAsString();
            String thread = text(api.call("POST", "/channels/" + cfg.getAsJsonObject("tickets").get("channel").getAsString() + "/threads",
                    Map.of("name", "ticket-" + id + " " + (name.length() > 60 ? name.substring(0, 60) : name), "type", 12, "invitable", false, "auto_archive_duration", 10080)).getAsJsonObject(), "id");
            StudioServer.update(c, "UPDATE studio_tickets SET thread = ? WHERE id = ?", thread, id);
            api.call("PUT", "/channels/" + thread + "/thread-members/" + who, null);
            Map<String, Object> mentions = new LinkedHashMap<>(Map.of("users", List.of(who)));
            if (!role.isEmpty()) {
                mentions.put("roles", List.of(role));
            }
            // Naming the staff role is also what lets staff into the private thread.
            api.call("POST", "/channels/" + thread + "/messages", Map.of("content", "<@" + who + ">" + (role.isEmpty() ? "" : " <@&" + role + ">"), "allowed_mentions", mentions,
                    "embeds", List.of(Map.of("title", "Ticket " + id, "description", Discord.escape(about), "color", GOLD, "footer", Map.of("text", "Add anything that helps, such as a picture. Staff will answer here."))),
                    "components", row(button(4, "ticket-close:" + id, "Close ticket"))));
            Map<String, Object> t = Reading.rows(c, "SELECT * FROM studio_tickets WHERE id = ?", id).get(0);
            String message = text(api.call("POST", "/channels/" + staffPart.get("channel").getAsString() + "/messages", card(cfg, t)).getAsJsonObject(), "id");
            StudioServer.update(c, "UPDATE studio_tickets SET staff_message = ? WHERE id = ?", message, id);
            api.call("PATCH", later, Map.of("content", "Your ticket is open: <#" + thread + ">"));
        } catch (Failed e) {
            StudioServer.update(c, "UPDATE studio_tickets SET closed = ?, closed_by = 'Studio' WHERE id = ?", now, id);
            api.call("PATCH", later, Map.of("content", "Your ticket could not be opened. Please tell a staff member."));
            throw e;
        }
    }

    /** The ticket as staff see it in their channel. */
    static Map<String, Object> card(JsonObject cfg, Map<String, Object> t) {
        boolean closed = t.get("closed") != null, claimed = t.get("claimed_by") != null;
        String state = closed ? "Closed by " + t.get("closed_by") : claimed ? "With " + t.get("claimed_by") : "Waiting for staff";
        Object link = Map.of("type", 2, "style", 5, "label", "Open", "url", "https://discord.com/channels/" + cfg.get("guild").getAsString() + "/" + t.get("thread"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowed_mentions", NOBODY);
        m.put("embeds", List.of(Map.of("title", "Ticket " + t.get("id") + " from " + Discord.escape(String.valueOf(t.get("name"))), "description", Discord.escape(String.valueOf(t.get("about"))),
                "color", closed ? GREY : claimed ? GREEN : GOLD, "footer", Map.of("text", state), "timestamp", Instant.ofEpochMilli(((Number) t.get("opened")).longValue()).toString())));
        m.put("components", closed ? row(link) : claimed ? row(link, button(4, "ticket-close:" + t.get("id"), "Close"))
                : row(button(3, "ticket-claim:" + t.get("id"), "Claim"), link, button(4, "ticket-close:" + t.get("id"), "Close")));
        return m;
    }

    private void show(JsonObject cfg, Map<String, Object> t) throws Failed {
        if (!String.valueOf(t.get("staff_message")).isEmpty()) {
            try {
                api.call("PATCH", "/channels/" + cfg.getAsJsonObject("staff").get("channel").getAsString() + "/messages/" + t.get("staff_message"), card(cfg, t));
            } catch (Failed e) {
                // Deleted, or staff moved to another channel since.
                if (e.status != 404) {
                    throw e;
                }
            }
        }
    }

    private void close(Connection c, JsonObject cfg, long id, String by, long now) throws SQLException, Failed {
        if (StudioServer.update(c, "UPDATE studio_tickets SET closed = ?, closed_by = ? WHERE id = ? AND closed IS NULL", now, by, id) != 1) {
            return;
        }
        Map<String, Object> t = Reading.rows(c, "SELECT * FROM studio_tickets WHERE id = ?", id).get(0);
        try {
            api.call("POST", "/channels/" + t.get("thread") + "/messages", Map.of("content", "Closed by **" + Discord.escape(by) + "**. Open a new ticket if you need more help.", "allowed_mentions", NOBODY));
            api.call("PATCH", "/channels/" + t.get("thread"), Map.of("archived", true, "locked", true));
        } catch (Failed e) {
            if (e.status != 404) {
                throw e;
            }
        }
        show(cfg, t);
    }

    String closeFromStudio(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        if (Reading.rows(c, "SELECT 1 AS x FROM studio_tickets WHERE id = ? AND closed IS NULL", id).isEmpty()) {
            throw new Refused(409, "That ticket is closed already.");
        }
        try {
            close(c, Discord.config(c), id, "Studio", now);
        } catch (Failed e) {
            throw new Refused(502, Discord.words(e));
        }
        return "Ticket " + id;
    }

    static List<Map<String, Object>> tickets(Connection c) throws SQLException {
        return Reading.rows(c, "SELECT id AS id, name AS name, about AS about, opened AS opened, thread AS thread, claimed_by AS claimedBy, closed_by AS closedBy, closed AS closed"
                + " FROM studio_tickets ORDER BY closed IS NOT NULL, id DESC LIMIT 30");
    }

    // ---- Player cards -------------------------------------------------------------------------

    /** One player: what their picture shows, one line about when they were here, and the card in words for when there is no picture. */
    record Card(PlayerCard.Data data, String line, Map<String, Object> words) {
    }

    /** The pictures of the resource pack for someone's rank and the tags they show, the rank first. */
    private static List<String> pictures(Connection c, String id, Discord.Rank rank) throws SQLException {
        List<String> out = new ArrayList<>();
        String called = rank == null ? "" : rank.name().toLowerCase(java.util.Locale.ROOT);
        for (Map.Entry<String, String> e : Map.of("manager", "manager", "admin", "manager", "owner", "manager", "staff", "staff", "mod", "staff", "patron", "patron", "guest", "guest").entrySet()) {
            if (out.isEmpty() && called.startsWith(e.getKey())) {
                out.add("rank_" + e.getValue());
            }
        }
        if (Tagging.of(c, id).get("shown") instanceof List<?> shown) {
            for (Object o : shown) {
                String key = String.valueOf(o), p = key.startsWith("event-") ? "tag_" + key.substring(6).replace('-', '_') : key.matches("special-(build|bt).*") ? "tag_bt"
                        : key.startsWith("special-") ? "tag_" + key.substring(8).replace('-', '_') : "";
                if (PlayerCard.hasPicture(p)) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    /** How far into their level someone is, 0 to 1, by the levels a running server tells; below 0 when none has. */
    static double progress(String starts, long level, long xp) {
        String[] at = starts.split(",");
        if (starts.isEmpty() || level < 1 || level > at.length) {
            return -1;
        }
        if (level == at.length) {
            return 1;
        }
        try {
            double from = Double.parseDouble(at[(int) level - 1]), to = Double.parseDouble(at[(int) level]);
            return to <= from ? -1 : Math.max(0, Math.min(0.999, (xp - from) / (to - from)));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** One player as a card; null when nobody has that name. */
    static Card player(Connection c, String name, long now) throws SQLException {
        List<Map<String, Object>> found = Reading.rows(c, "SELECT uuid AS uuid FROM players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1", name.toLowerCase(java.util.Locale.ROOT));
        if (found.isEmpty()) {
            return null;
        }
        String id = String.valueOf(found.get(0).get("uuid"));
        Map<String, Object> p = Reading.rows(c, "SELECT p.name AS name, p.last_seen AS seen, r.rank_id AS rank_id, l.level AS level, l.xp AS xp, t.total_ms - t.afk_ms AS played FROM players p LEFT JOIN player_ranks r ON r.uuid = p.uuid"
                + " LEFT JOIN levels l ON l.uuid = p.uuid LEFT JOIN playtime t ON t.uuid = p.uuid WHERE p.uuid = ?", id).get(0);
        Map<String, Object> sum = Reading.rows(c, "SELECT COALESCE(SUM(played), 0) AS played, COALESCE(SUM(wins), 0) AS wins, COALESCE(SUM(kills), 0) AS kills FROM minigame_stats WHERE uuid = ? AND game <> 'party'", id).get(0);
        List<Map<String, Object>> favourite = Reading.rows(c, "SELECT game AS game, played AS played FROM minigame_stats WHERE uuid = ? AND game <> 'party' AND played > 0 ORDER BY played DESC, game LIMIT 1", id);
        long wins = ((Number) sum.get("wins")).longValue(), games = ((Number) sum.get("played")).longValue();
        String rankId = p.get("rank_id") == null ? Discord.fromStatus(c, "ranks.default") : String.valueOf(p.get("rank_id"));
        Discord.Rank rank = Discord.ranks(Discord.fromStatus(c, "ranks.list")).stream().filter(r -> r.id().equals(rankId)).findFirst().orElse(null);
        List<Map<String, Object>> fields = new ArrayList<>();
        if (rank != null) {
            fields.add(field("Rank", Discord.escape(rank.name())));
        }
        fields.add(field("Level", String.valueOf(p.get("level") == null ? 1 : p.get("level"))));
        fields.add(field("Time played", hours(p.get("played") == null ? 0 : ((Number) p.get("played")).longValue())));
        fields.add(field("Wins", String.format(java.util.Locale.ENGLISH, "%,d", wins) + (games > 0 ? " of " + String.format(java.util.Locale.ENGLISH, "%,d", games) + " games" : "")));
        long place = 0;
        if (wins > 0) {
            long above = ((Number) Reading.rows(c, "SELECT COUNT(*) AS n FROM (SELECT s.uuid FROM minigame_stats s WHERE s.game <> 'party'" + Outside.fair(now) + " GROUP BY s.uuid HAVING SUM(s.wins) > ?) x", wins).get(0).get("n")).longValue();
            place = above + 1;
            fields.add(field("Place", "#" + place + " by wins"));
        }
        fields.add(field("Kills", String.format(java.util.Locale.ENGLISH, "%,d", ((Number) sum.get("kills")).longValue())));
        if (!favourite.isEmpty()) {
            fields.add(field("Plays most", Discord.escape(Outside.game(favourite.get(0).get("game")))));
        }
        boolean on = Players.online(c, now).containsKey(String.valueOf(p.get("name")).toLowerCase(java.util.Locale.ROOT));
        long seen = p.get("seen") == null ? 0 : ((Number) p.get("seen")).longValue();
        String line = on ? "🟢 Playing now" : seen > 0 ? "Last seen <t:" + seen / 1000 + ":R>" : "Not seen lately", shown = String.valueOf(p.get("name"));
        long level = p.get("level") == null ? 1 : ((Number) p.get("level")).longValue(), xp = p.get("xp") == null ? 0 : ((Number) p.get("xp")).longValue();
        PlayerCard.Data data = new PlayerCard.Data(id, shown, rank == null ? "" : rank.name(), rank == null ? 0 : rank.color(), pictures(c, id, rank), level, progress(Discord.fromStatus(c, "levels.starts"), level, xp),
                wins, games, hours(p.get("played") == null ? 0 : ((Number) p.get("played")).longValue()), place, favourite.isEmpty() ? "" : Outside.game(favourite.get(0).get("game")));
        return new Card(data, "**" + Discord.escape(shown) + "**  " + line, Map.of("title", Discord.escape(shown), "description", line,
                "color", rank == null || rank.color() == 0 ? GOLD : rank.color(), "fields", fields, "thumbnail", Map.of("url", "https://mc-heads.net/body/" + id + "/200")));
    }

    private static Map<String, Object> field(String name, String value) {
        return Map.of("name", name, "value", value, "inline", true);
    }

    static String hours(long ms) {
        long m = Math.max(0, ms) / 60_000;
        return m < 60 ? m + "m" : m / 60 + "h " + m % 60 + "m";
    }

    // ---- Game nights --------------------------------------------------------------------------

    private static String link(JsonObject cfg, Object event) {
        return "https://discord.com/events/" + cfg.get("guild").getAsString() + "/" + event;
    }

    String addNight(Connection c, JsonObject in, long now) throws SQLException {
        String title = StudioServer.text(in, "title").replaceAll("\\s+", " ").strip(), body = StudioServer.text(in, "body").strip();
        long starts = StudioServer.number(in, "starts"), ends = StudioServer.number(in, "ends");
        if (title.isEmpty() || title.length() > 100 || body.length() > 1000) {
            throw new Refused(400, "Give it a title of up to 100 characters, and a text of up to 1,000.");
        }
        if (starts < now + 5 * 60_000 || starts > now + 366 * DAY || ends <= starts || ends - starts > DAY) {
            throw new Refused(400, "It must start in five minutes or later, and last a day at most.");
        }
        JsonObject cfg = Discord.config(c);
        String guild = cfg.get("guild").getAsString(), channel = cfg.getAsJsonObject("nights").get("channel").getAsString();
        if (!api.connected() || guild.isEmpty()) {
            throw new Refused(409, "The Discord bot is not connected yet. Set it up on the Discord page.");
        }
        try {
            String event = text(api.call("POST", "/guilds/" + guild + "/scheduled-events", Map.of("name", title, "description", body, "privacy_level", 2, "entity_type", 3,
                    "scheduled_start_time", Instant.ofEpochMilli(starts).toString(), "scheduled_end_time", Instant.ofEpochMilli(ends).toString(),
                    "entity_metadata", Map.of("location", "Nano Games on Minecraft"))).getAsJsonObject(), "id");
            StudioServer.update(c, "INSERT INTO studio_nights (title, body, starts, ends, event_id, state) VALUES (?, ?, ?, ?, ?, 'planned')", title, body, starts, ends, event);
            if (!channel.isEmpty()) {
                api.call("POST", "/channels/" + channel + "/messages", Map.of("content", "**" + Discord.escape(title) + "** on <t:" + starts / 1000 + ":F>. Press Interested to sign up, and Discord tells you when it starts.\n"
                        + link(cfg, event), "allowed_mentions", NOBODY));
            }
        } catch (Failed e) {
            throw new Refused(502, e.status == 403 ? "The bot may not make events, or not write in that channel. Use the invite link on the Discord page once more to give it what it needs." : Discord.words(e));
        }
        if (StudioServer.text(in, "tell").equals("true")) {
            String plain = title.replaceAll("[<>]", "");
            for (long before : new long[]{REMIND, 0}) {
                if (starts - before > now) {
                    StudioServer.update(c, "INSERT INTO studio_broadcasts (body, target, in_games, next_at, every_minutes, state, created) VALUES (?, '*', 0, ?, 0, 'waiting', ?)",
                            "<gold><bold>" + plain + "</bold></gold> <gray>" + (before == 0 ? "starts now!" : "starts in <white>30 minutes</white>!"), starts - before, now);
                }
            }
        }
        return title;
    }

    String cancelNight(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        List<Map<String, Object>> n = Reading.rows(c, "SELECT * FROM studio_nights WHERE id = ? AND state IN ('planned', 'on')", id);
        if (n.isEmpty()) {
            throw new Refused(409, "That game night is over or cancelled already.");
        }
        try {
            api.call("PATCH", "/guilds/" + Discord.config(c).get("guild").getAsString() + "/scheduled-events/" + n.get(0).get("event_id"), Map.of("status", n.get(0).get("state").equals("on") ? 3 : 4));
        } catch (Failed e) {
            if (e.status != 404) {
                throw new Refused(502, Discord.words(e));
            }
        }
        StudioServer.update(c, "UPDATE studio_nights SET state = 'cancelled' WHERE id = ?", id);
        String plain = String.valueOf(n.get(0).get("title")).replaceAll("[<>]", "");
        StudioServer.update(c, "UPDATE studio_broadcasts SET next_at = NULL, state = 'cancelled' WHERE next_at IN (?, ?) AND body LIKE ?",
                n.get(0).get("starts"), ((Number) n.get(0).get("starts")).longValue() - REMIND, "<gold><bold>" + plain.replaceAll("([%_\\\\])", "\\\\$1") + "</bold>%");
        return String.valueOf(n.get(0).get("title"));
    }

    static List<Map<String, Object>> nights(Connection c) throws SQLException {
        return Reading.rows(c, "SELECT id AS id, title AS title, body AS body, starts AS starts, ends AS ends, state AS state, people AS people FROM studio_nights ORDER BY state IN ('over', 'cancelled'), starts LIMIT 30");
    }

    private long nightsAt;

    /** Starts and ends the events, reminds once, and counts who signed up. */
    void nightsTick(Connection c, JsonObject cfg, long now) throws SQLException, Failed {
        if (now - nightsAt < 15_000) {
            return;
        }
        nightsAt = now;
        String guild = cfg.get("guild").getAsString(), channel = cfg.getAsJsonObject("nights").get("channel").getAsString();
        for (Map<String, Object> n : Reading.rows(c, "SELECT * FROM studio_nights WHERE state IN ('planned', 'on') ORDER BY starts LIMIT 20")) {
            long starts = ((Number) n.get("starts")).longValue(), ends = ((Number) n.get("ends")).longValue();
            String path = "/guilds/" + guild + "/scheduled-events/" + n.get("event_id"), state = String.valueOf(n.get("state"));
            try {
                JsonObject event = api.call("GET", path + "?with_user_count=true", null).getAsJsonObject();
                int on = event.get("status").getAsInt();
                if (event.has("user_count")) {
                    StudioServer.update(c, "UPDATE studio_nights SET people = ? WHERE id = ?", event.get("user_count").getAsInt(), n.get("id"));
                }
                if (on == 4) {
                    StudioServer.update(c, "UPDATE studio_nights SET state = 'cancelled' WHERE id = ?", n.get("id"));
                    continue;
                }
                if (now >= ends || on == 3) {
                    if (on != 3) {
                        // Discord only lets an event end that has started.
                        if (on == 1) {
                            api.call("PATCH", path, Map.of("status", 2));
                        }
                        api.call("PATCH", path, Map.of("status", 3));
                    }
                    StudioServer.update(c, "UPDATE studio_nights SET state = 'over' WHERE id = ?", n.get("id"));
                } else if (now >= starts && state.equals("planned")) {
                    if (on == 1) {
                        api.call("PATCH", path, Map.of("status", 2));
                    }
                    StudioServer.update(c, "UPDATE studio_nights SET state = 'on' WHERE id = ?", n.get("id"));
                } else if (now < starts && starts - now <= REMIND && ((Number) n.get("reminded")).intValue() == 0) {
                    StudioServer.update(c, "UPDATE studio_nights SET reminded = 1 WHERE id = ?", n.get("id"));
                    if (!channel.isEmpty()) {
                        api.call("POST", "/channels/" + channel + "/messages", Map.of("content", "**" + Discord.escape(String.valueOf(n.get("title"))) + "** starts <t:" + starts / 1000 + ":R>!\n" + link(cfg, n.get("event_id")),
                                "allowed_mentions", NOBODY));
                    }
                }
            } catch (Failed e) {
                if (e.status != 404) {
                    throw e;
                }
                StudioServer.update(c, "UPDATE studio_nights SET state = 'cancelled' WHERE id = ?", n.get("id"));
            }
        }
    }

    // ---- Game of the week ---------------------------------------------------------------------

    void weekPost(Connection c, long now) throws SQLException, Failed {
        String channel = Week.settings(c).channel();
        long id = Week.toPost(c, now);
        if (id == 0 || channel.isEmpty()) {
            return;
        }
        postWeek(c, channel, now);
        StudioServer.update(c, "UPDATE studio_weeks SET posted = 1 WHERE id = ?", id);
    }

    void postWeek(Connection c, String channel, long now) throws SQLException, Failed {
        Map<String, Object> embed = Week.embed(c, now);
        if (embed == null) {
            throw new Refused(409, "There is no game of the week right now.");
        }
        api.call("POST", "/channels/" + channel + "/messages", Map.of("embeds", List.of(embed), "allowed_mentions", NOBODY));
    }
}
