package com.phuwmc.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The list of game modes on Discord: every game that is switched on, by kind, how it is played, and whether a map is ready
 * for it now. Which games and maps there are comes from the game server's own status, so nothing has to be kept up by hand.
 */
final class About {

    /** The kinds, in the order they are shown. */
    static final Map<String, String> KINDS = kinds();
    private static final int GOLD = 0xFFAA00;
    /** Discord takes 6000 characters in all the embeds of a message and 4096 in one. */
    private static final int MOST = 5600, MOST_IN_ONE = 4000;

    private static Map<String, String> kinds() {
        Map<String, String> k = new LinkedHashMap<>();
        k.put("standing", "⚔️ Last One Standing");
        k.put("team", "🏳️ Team Games");
        k.put("secret", "🤫 Secret Roles");
        k.put("race", "🏃 Race and Score");
        k.put("other", "🎲 More Games");
        return k;
    }

    private record Known(String kind, String text) {
    }

    /** The owner's own words from the list he kept by hand, where they still hold for every map and setting. */
    private static final Map<String, Known> KNOWN = Map.ofEntries(
            Map.entry("pillars", new Known("standing", "Your own pillar and random items. Last one standing wins.")),
            Map.entry("sumo", new Known("standing", "Bare hands on one platform. Knock everyone off.")),
            Map.entry("tag", new Known("standing", "Whoever is IT has 30 seconds to tag someone. Last one left wins.")),
            Map.entry("blockparty", new Known("standing", "Stand on the right block before the floor disappears.")),
            Map.entry("colourrun", new Known("standing", "Stay on the sliding platform as it speeds up and turns.")),
            Map.entry("slimewalls", new Known("standing", "Stand in a hole to dodge the sliding slime walls.")),
            Map.entry("territory", new Known("standing", "Paint the floor your colour and lock others in.")),
            Map.entry("trivia", new Known("standing", "Place the block that answers the question. Wrong or too slow and you're out.")),
            Map.entry("trytodeath", new Known("standing", "Do what the title says before time runs out.")),
            Map.entry("turfwars", new Known("team", "Two teams with bows. Every kill takes enemy turf. Take it all to win.")),
            Map.entry("ctw", new Known("team", "Steal the enemy's wool and bring it home.")),
            Map.entry("sniper", new Known("team", "Red vs Blue, one arrow kills. Win two rounds.")),
            Map.entry("murder", new Known("secret", "One Murderer, one Detective. Find out who before it's too late.")),
            Map.entry("hunters", new Known("secret", "Runners find 3 gold blocks in the maze before the Hunter catches them.")),
            Map.entry("hide", new Known("secret", "Hiders are blocks. Seekers find them all.")),
            Map.entry("sabotage", new Known("secret", "Some of you are Saboteurs. Do your work and trust nobody.")),
            Map.entry("ladder", new Known("race", "Climb, knock the others off, and ring the bell first.")),
            Map.entry("buildbattle", new Known("race", "Build the theme in 5 minutes, then rate everyone's builds.")),
            Map.entry("snowdown", new Known("race", "Snowballs only. Every hit is a point. Most hits wins.")));

    /** One game as it is now. usual: the words when the owner has not written his own. */
    record Game(String id, String name, String kind, String text, String usualKind, String usualText, boolean online, int maps, boolean hidden) {
    }

    private About() {
    }

    static JsonObject defaults() {
        JsonObject o = new JsonObject();
        o.addProperty("on", false);
        o.addProperty("channel", "");
        o.addProperty("ip", "");
        o.addProperty("note", "Spend your coins in /cosmetics and your stars at the claw machine.");
        o.add("games", new JsonObject());
        return o;
    }

    /** The part of the page's request that is about this, with nothing in it but what belongs there. */
    static JsonObject clean(JsonObject in) {
        JsonObject out = defaults(), games = new JsonObject();
        String ip = in.get("ip").getAsString().strip(), note = in.get("note").getAsString().strip();
        if (!ip.matches("[A-Za-z0-9.:_-]{0,100}")) {
            throw new Refused(400, "The server address can only have letters, digits, dots and dashes.");
        }
        if (note.length() > 300) {
            throw new Refused(400, "The last line is at most 300 characters.");
        }
        out.addProperty("on", in.get("on").getAsBoolean());
        out.addProperty("ip", ip);
        out.addProperty("note", note);
        for (Map.Entry<String, JsonElement> e : in.getAsJsonObject("games").entrySet()) {
            if (!e.getKey().matches("[a-z0-9_-]{1,32}") || games.size() >= 100) {
                continue;
            }
            JsonObject g = e.getValue().getAsJsonObject(), kept = new JsonObject();
            String text = g.has("text") ? g.get("text").getAsString().strip().replaceAll("\\s+", " ") : "", kind = g.has("kind") ? g.get("kind").getAsString() : "";
            if (text.length() > 200) {
                throw new Refused(400, "How a game is played is at most 200 characters.");
            }
            if (!text.isEmpty()) {
                kept.addProperty("text", text);
            }
            if (KINDS.containsKey(kind)) {
                kept.addProperty("kind", kind);
            }
            if (g.has("hidden") && g.get("hidden").getAsBoolean()) {
                kept.addProperty("hidden", true);
            }
            if (!kept.isEmpty()) {
                games.add(e.getKey(), kept);
            }
        }
        out.add("games", games);
        return out;
    }

    /**
     * list: "sumo:ready,hide:no-arena", every game the server knows and whether it can be played. maps: "sumo|Dojo|on|ready|;...".
     * file: the games of the network's minigames.yml. up: whether the game server is on. A game that is switched off is left out.
     */
    static List<Game> games(String list, String maps, Map<?, ?> file, JsonObject own, boolean up) {
        Map<String, Integer> usable = new LinkedHashMap<>();
        TreeSet<String> playing = new TreeSet<>();
        for (String m : maps.split(";")) {
            String[] p = m.split("\\|", -1);
            if (p.length >= 4 && p[2].equals("on") && !p[3].equals("unfinished") && !p[3].equals("off")) {
                usable.merge(p[0], 1, Integer::sum);
                if (p[3].equals("playing")) {
                    playing.add(p[0]);
                }
            }
        }
        List<Game> out = new ArrayList<>();
        for (String one : list.split(",")) {
            String[] p = one.split(":", 2);
            if (p.length != 2 || !p[0].matches("[a-z0-9_-]{1,32}") || p[1].equals("off") || p[1].equals("left-out")) {
                continue;
            }
            String id = p[0], name = "", said = "";
            if (file.get(id) instanceof Map<?, ?> g) {
                name = plain(g.get("name"));
                said = g.get("description") instanceof List<?> lines ? plain(String.join(" ", lines.stream().map(String::valueOf).toList())) : plain(g.get("description"));
            }
            Known known = KNOWN.get(id);
            String usualKind = known == null ? "other" : known.kind(), usualText = known != null ? known.text() : cut(said, 200);
            JsonObject mine = own.has(id) ? own.getAsJsonObject(id) : new JsonObject();
            out.add(new Game(id, name.isEmpty() ? Outside.game(id) : cut(name, 60), mine.has("kind") ? mine.get("kind").getAsString() : usualKind, mine.has("text") ? mine.get("text").getAsString() : usualText,
                    usualKind, usualText, up && (p[1].equals("ready") || playing.contains(id)), usable.getOrDefault(id, 0), mine.has("hidden")));
        }
        out.sort(java.util.Comparator.comparing(g -> g.name().toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    private static String plain(Object s) {
        return s == null ? "" : String.valueOf(s).replaceAll("<[^<>]*>", "").replaceAll("\\s+", " ").strip();
    }

    private static String cut(String s, int most) {
        return s.length() <= most ? s : s.substring(0, most - 1).strip() + "…";
    }

    /** The message: a heading, then one block for each kind that has a game. */
    static List<Map<String, Object>> embeds(List<Game> all, JsonObject cfg, boolean up) {
        List<Game> games = all.stream().filter(g -> !g.hidden()).toList();
        for (int words = 200; ; words -= 40) {
            List<Map<String, Object>> out = new ArrayList<>();
            long online = games.stream().filter(Game::online).count();
            String ip = cfg.get("ip").getAsString(), note = cfg.get("note").getAsString();
            String head = (up ? "" : "🔴 **The server is offline right now.**\n") + (ip.isEmpty() ? "" : "🎮 Join at `" + ip + "`\n") + "🟢 " + online + " of " + games.size() + " games can be played right now.";
            out.add(Map.of("title", "LIST OF GAMEMODES", "description", head, "color", GOLD));
            int size = 20 + head.length();
            boolean fits = true;
            for (Map.Entry<String, String> k : KINDS.entrySet()) {
                StringBuilder text = new StringBuilder();
                for (Game g : games) {
                    if (g.kind().equals(k.getKey())) {
                        text.append("**").append(Discord.escape(g.name())).append("**\n");
                        if (!g.text().isEmpty() && words > 0) {
                            text.append("> ").append(Discord.escape(cut(g.text(), words))).append('\n');
                        }
                        text.append("> Status: ").append(!g.online() ? "🔴 Offline" : "🟢 Online" + (g.maps() > 0 ? " · " + g.maps() + (g.maps() == 1 ? " map" : " maps") : "")).append('\n');
                    }
                }
                if (!text.isEmpty()) {
                    out.add(Map.of("title", k.getValue(), "description", text.toString().strip(), "color", GOLD));
                    size += k.getValue().length() + text.length();
                    fits &= text.length() <= MOST_IN_ONE;
                }
            }
            String foot = (note.isEmpty() ? "" : note + "\n") + "Updates by itself.";
            size += foot.length();
            Map<String, Object> last = new LinkedHashMap<>(out.removeLast());
            last.put("footer", Map.of("text", foot));
            out.add(last);
            if (fits && size <= MOST || words <= 0) {
                return out;
            }
        }
    }

    /** The game server's own words about its games, also when it is off: {list, maps}. Null when none has ever said any. */
    static String[] said(Connection c) throws SQLException {
        for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM server_status ORDER BY updated DESC")) {
            JsonObject data = Discord.statusData(r.get("data"));
            if (data != null && Reading.runsGames(String.valueOf(r.get("data"))) && data.has("party.list")) {
                return new String[]{data.get("party.list").getAsString(), data.has("maps.list") ? data.get("maps.list").getAsString() : ""};
            }
        }
        return null;
    }

    static List<Game> now(Connection c, JsonObject cfg, String[] said, boolean up) throws SQLException {
        return said == null ? List.of() : games(said[0], said[1], Players.settings(c, "minigames.yml").get("games") instanceof Map<?, ?> m ? m : Map.of(), cfg.getAsJsonObject("games"), up);
    }
}
