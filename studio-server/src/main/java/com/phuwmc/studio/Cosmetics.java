package com.phuwmc.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The cosmetic maker: trails, arrow trails, win and kill effects and tags. Each is one row; those that are in the game go
 * to the servers together, in the network_flags row "cosmetics". What a cosmetic may be is checked here and once more by
 * the plugin (its class Made).
 */
final class Cosmetics {

    private static final int MOST = 60;

    static final Set<String> PARTICLES = Set.of("DUST", "FLAME", "SOUL_FIRE_FLAME", "HEART", "NOTE", "SNOWFLAKE", "HAPPY_VILLAGER", "CRIT", "ENCHANTED_HIT",
            "CLOUD", "BUBBLE_POP", "CHERRY_LEAVES", "ENCHANT", "PORTAL", "CAMPFIRE_COSY_SMOKE", "DRIPPING_WATER", "DRIPPING_LAVA", "SPORE_BLOSSOM_AIR", "END_ROD",
            "ELECTRIC_SPARK", "SCULK_SOUL", "WITCH", "TOTEM_OF_UNDYING", "DRAGON_BREATH", "FIREWORK", "LAVA", "GLOW");
    private static final Set<String> EFFECT = Set.of("BURST", "RING", "FOUNTAIN", "SPIRAL", "RAIN");
    static final Map<String, Set<String>> MOTIONS = Map.of("trail", Set.of("BEHIND", "RISE", "FALL", "BURST", "DRIFT", "SWIRL", "ORBIT", "HALO", "STEPS"),
            "arrow", Set.of("LINE", "CLOUD", "SPIRAL"), "win", EFFECT, "kill", EFFECT, "tag", Set.of());
    private static final Set<String> SOUNDS = Set.of("", "sparkle", "chime", "level", "pop", "boom", "totem", "souls", "bell", "roar", "teleport");

    private Cosmetics() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_cosmetics (id BIGINT AUTO_INCREMENT PRIMARY KEY, kind VARCHAR(16) NOT NULL, live TINYINT NOT NULL,"
                + " data MEDIUMTEXT NOT NULL, updated BIGINT NOT NULL) DEFAULT CHARSET=utf8mb4");
    }

    /** What was sent, with nothing in it but what a cosmetic is made of. Refuses what the plugin would leave out. */
    static JsonObject clean(JsonObject in) {
        String kind = StudioServer.text(in, "kind"), name = StudioServer.text(in, "name").strip(), icon = StudioServer.text(in, "icon"), get = StudioServer.text(in, "get");
        long price = get.equals("buy") ? StudioServer.number(in, "price") : 0;
        if (!MOTIONS.containsKey(kind) || !Set.of("buy", "free", "gift").contains(get) || !icon.matches("[A-Z0-9_]{1,64}")) {
            throw new Refused(400, "That is not a kind of cosmetic, an icon and a way to get it.");
        }
        plain(name, 40, "The name");
        if (name.isEmpty()) {
            throw new Refused(400, "Give it a name.");
        }
        if (get.equals("buy") && (price < 1 || price > 1_000_000_000)) {
            throw new Refused(400, "The price is at least 1 coin.");
        }
        JsonObject out = new JsonObject();
        out.addProperty("kind", kind);
        out.addProperty("name", name);
        out.addProperty("icon", icon);
        out.addProperty("get", get);
        out.addProperty("price", price);
        JsonArray about = new JsonArray();
        for (String line : StudioServer.text(in, "about").split("\n")) {
            if (!line.isBlank()) {
                plain(line.strip(), 60, "A line of the description");
                about.add(line.strip());
            }
        }
        if (about.size() > 3) {
            throw new Refused(400, "The description is at most three lines.");
        }
        out.add("about", about);
        if (kind.equals("tag")) {
            String text = StudioServer.text(in, "text").strip(), where = StudioServer.text(in, "where");
            plain(text, 24, "The tag");
            if (text.isEmpty() || text.contains("&") || !Set.of("chat", "head", "both").contains(where)) {
                throw new Refused(400, "A tag needs a text without &, and a place.");
            }
            out.addProperty("text", text);
            out.addProperty("where", where);
            out.addProperty("bold", StudioServer.text(in, "bold").equals("true"));
            out.add("colours", colours(in, true));
            return out;
        }
        // One without a sound is kept without it, and comes back that way.
        String sound = in.has("sound") ? StudioServer.text(in, "sound") : "";
        if (!SOUNDS.contains(sound)) {
            throw new Refused(400, "That sound is not known.");
        }
        if ((kind.equals("win") || kind.equals("kill")) && !sound.isEmpty()) {
            out.addProperty("sound", sound);
        }
        JsonArray layers = new JsonArray();
        if (in.has("layers") && in.get("layers").isJsonArray()) {
            for (JsonElement e : in.getAsJsonArray("layers")) {
                if (!e.isJsonObject()) {
                    throw new Refused(400, "That is not a layer.");
                }
                layers.add(layer(kind, e.getAsJsonObject()));
            }
        }
        if (layers.isEmpty() || layers.size() > 3) {
            throw new Refused(400, "It has one to three layers.");
        }
        out.add("layers", layers);
        return out;
    }

    private static JsonObject layer(String kind, JsonObject in) {
        String particle = StudioServer.text(in, "particle"), motion = StudioServer.text(in, "motion");
        long amount = StudioServer.number(in, "amount");
        // The size comes in tenths, as every number the Studio is sent is a whole one.
        long size = StudioServer.number(in, "size");
        if (!PARTICLES.contains(particle) || !MOTIONS.get(kind).contains(motion) || amount < 1 || amount > 5 || size < 3 || size > 30) {
            throw new Refused(400, "That is not a particle, a motion, an amount and a size.");
        }
        JsonObject out = new JsonObject();
        out.addProperty("particle", particle);
        out.addProperty("motion", motion);
        out.addProperty("amount", amount);
        out.addProperty("size", size / 10.0);
        out.add("colours", particle.equals("DUST") ? colours(in, true) : new JsonArray());
        return out;
    }

    private static JsonArray colours(JsonObject in, boolean needed) {
        JsonArray out = new JsonArray();
        if (in.has("colours") && in.get("colours").isJsonArray()) {
            for (JsonElement e : in.getAsJsonArray("colours")) {
                String c = e.isJsonPrimitive() ? e.getAsString() : "";
                if (!c.matches("#[0-9a-fA-F]{6}")) {
                    throw new Refused(400, "That is not a colour.");
                }
                out.add(c.toUpperCase(java.util.Locale.ROOT));
            }
        }
        if (needed && out.isEmpty() || out.size() > 6) {
            throw new Refused(400, "Choose one to six colours.");
        }
        return out;
    }

    private static void plain(String text, int most, String what) {
        if (text.length() > most) {
            throw new Refused(400, what + " is at most " + most + " characters.");
        }
        if (text.matches("(?s).*[<>\\p{Cntrl}§].*")) {
            throw new Refused(400, what + " can't have < or > in it.");
        }
    }

    static String save(Connection c, JsonObject in, long now) throws SQLException {
        JsonObject data = clean(in);
        boolean live = StudioServer.text(in, "live").equals("true");
        long id = in.has("id") ? StudioServer.number(in, "id") : 0;
        String kind = data.get("kind").getAsString(), name = data.get("name").getAsString();
        if (id > 0) {
            List<Map<String, Object>> was = Reading.rows(c, "SELECT kind AS kind FROM studio_cosmetics WHERE id = ? FOR UPDATE", id);
            if (was.isEmpty()) {
                throw new Refused(404, "That cosmetic does not exist any more.");
            }
            if (!was.get(0).get("kind").equals(kind)) {
                throw new Refused(400, "What kind of cosmetic it is can't change.");
            }
            StudioServer.update(c, "UPDATE studio_cosmetics SET live = ?, data = ?, updated = ? WHERE id = ?", live ? 1 : 0, data.toString(), now, id);
        } else {
            if (((Number) Reading.rows(c, "SELECT COUNT(*) AS n FROM studio_cosmetics").get(0).get("n")).longValue() >= MOST) {
                throw new Refused(409, "There are " + MOST + " already. Delete one first.");
            }
            StudioServer.update(c, "INSERT INTO studio_cosmetics (kind, live, data, updated) VALUES (?, ?, ?, ?)", kind, live ? 1 : 0, data.toString(), now);
        }
        send(c, now);
        return name + (live ? ", in the game" : ", not in the game");
    }

    static String delete(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        List<Map<String, Object>> was = Reading.rows(c, "SELECT data AS data FROM studio_cosmetics WHERE id = ?", id);
        if (was.isEmpty()) {
            throw new Refused(404, "That cosmetic does not exist any more.");
        }
        StudioServer.update(c, "DELETE FROM studio_cosmetics WHERE id = ?", id);
        send(c, now);
        return JsonParser.parseString(String.valueOf(was.get(0).get("data"))).getAsJsonObject().get("name").getAsString() + ", deleted";
    }

    private static void send(Connection c, long now) throws SQLException {
        JsonArray list = new JsonArray();
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, data AS data FROM studio_cosmetics WHERE live = 1 ORDER BY id")) {
            JsonObject one = JsonParser.parseString(String.valueOf(r.get("data"))).getAsJsonObject();
            one.addProperty("key", "made-" + r.get("id"));
            list.add(one);
        }
        JsonObject o = new JsonObject();
        o.addProperty("rev", now);
        o.add("list", list);
        String value = o.toString();
        if (value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 60_000) {
            throw new Refused(409, "That is more than fits. Delete a cosmetic first.");
        }
        StudioServer.update(c, "INSERT INTO network_flags (name, value, updated) VALUES ('cosmetics', ?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value), updated = VALUES(updated)", value, now);
        Upkeep.event(c, now, "*", "cosmetics", "");
    }

    /** How many players have each rank and each tag. Players on the usual rank have no row of their own. */
    static Map<String, Object> tags(Connection c) throws SQLException {
        Map<String, Long> ranks = new LinkedHashMap<>(), staff = new LinkedHashMap<>(), earned = new LinkedHashMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT rank_id AS id, tags AS tags FROM player_ranks")) {
            if (r.get("id") != null) {
                ranks.merge(String.valueOf(r.get("id")), 1L, Long::sum);
            }
            for (String tag : r.get("tags") == null ? new String[0] : String.valueOf(r.get("tags")).split(",")) {
                if (!tag.isBlank()) {
                    staff.merge(tag.strip(), 1L, Long::sum);
                }
            }
        }
        for (Map<String, Object> r : Reading.rows(c, "SELECT reward AS reward, COUNT(*) AS n FROM reward_flags WHERE reward LIKE 'cosmetic:tag:%' GROUP BY reward")) {
            earned.put(String.valueOf(r.get("reward")).substring("cosmetic:tag:".length()), ((Number) r.get("n")).longValue());
        }
        return Map.of("players", Reading.rows(c, "SELECT COUNT(*) AS n FROM players").get(0).get("n"), "ranks", ranks, "staff", staff, "earned", earned);
    }

    static Map<String, Object> page(Connection c, long now) throws SQLException {
        Map<String, Long> have = new LinkedHashMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT reward AS reward, COUNT(*) AS n FROM reward_flags WHERE reward LIKE 'cosmetic:%:made-%' OR reward LIKE 'cosmetic-chosen:%:made-%' GROUP BY reward")) {
            have.put(String.valueOf(r.get("reward")), ((Number) r.get("n")).longValue());
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, kind AS kind, live AS live, data AS data, updated AS updated FROM studio_cosmetics ORDER BY id DESC")) {
            Map<String, Object> one = new LinkedHashMap<>();
            String of = r.get("kind") + ":made-" + r.get("id");
            one.put("id", r.get("id"));
            one.put("live", ((Number) r.get("live")).intValue() == 1);
            one.put("updated", r.get("updated"));
            one.put("have", have.getOrDefault("cosmetic:" + of, 0L));
            one.put("wear", have.getOrDefault("cosmetic-chosen:" + of, 0L));
            one.put("data", JsonParser.parseString(String.valueOf(r.get("data"))));
            list.add(one);
        }
        List<Map<String, Object>> flag = Reading.rows(c, "SELECT updated AS updated FROM network_flags WHERE name = 'cosmetics'");
        String rev = flag.isEmpty() ? "" : String.valueOf(flag.get(0).get("updated"));
        List<Map<String, Object>> servers = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT server AS server, data AS data FROM server_status WHERE updated > ? ORDER BY server", now - Publishing.ONLINE_WITHIN_MS)) {
            JsonObject data = Discord.statusData(r.get("data"));
            String state = !data.has("made.rev") ? "old" : !data.get("made.on").getAsString().equals("true") ? "off" : rev.isEmpty() || data.get("made.rev").getAsString().equals(rev) ? "ready" : "waiting";
            servers.add(Map.of("server", r.get("server"), "state", state));
        }
        return Map.of("list", list, "servers", servers);
    }
}
