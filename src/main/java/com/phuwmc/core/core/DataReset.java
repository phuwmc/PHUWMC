package com.phuwmc.core.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * /phuwmc resetdata: wipes what players have earned (coins, levels, cosmetics...) for every player,
 * for a fresh start.
 * <p>
 * The reset is not done while the server runs: many modules keep balances, levels and bought items
 * in memory, and would write the old values back. The command writes data/reset-pending.txt; at the
 * next start, before any module loads, a copy of the database is saved to data/backups/ and then the
 * chosen parts are wiped in one transaction (all of it, or nothing).
 * <p>
 * Something new that players earn and keep: add a {@link Part} to {@link #PARTS}, and to
 * {@link #ALL} if "all" should wipe it.
 */
public final class DataReset {

    /** One kind of player data: its name in the command, what it is, how to count it and the SQL that wipes it. */
    public record Part(String id, String description, String count, String... wipe) {
    }

    public static final List<Part> PARTS = List.of(
            new Part("coins", "every balance back to 0 and the coin history",
                    "SELECT COUNT(*) FROM balances WHERE coins > 0",
                    // Rows stay (with 0) so nobody is given the starting balance a second time.
                    "UPDATE balances SET coins = 0",
                    "DELETE FROM coin_log",
                    // A bet that was still running would be paid back.
                    "DELETE FROM party_bets"),
            new Part("levels", "XP and levels back to level 1, the XP history and the level rewards already claimed",
                    "SELECT COUNT(*) FROM levels WHERE xp > 0 OR level > 1",
                    // backfilled stays 1: old playtime must not be turned into XP again.
                    "UPDATE levels SET xp = 0, level = 1, carry_ms = 0, backfilled = 1",
                    "DELETE FROM xp_log",
                    "DELETE FROM reward_flags WHERE reward LIKE 'level:%'"),
            new Part("cosmetics", "every cosmetic bought (win effects, cages, tags) and the ones picked; tags given by hand stay",
                    "SELECT COUNT(*) FROM reward_flags WHERE reward LIKE 'cosmetic:%'",
                    "DELETE FROM reward_flags WHERE reward LIKE 'cosmetic%' AND reward NOT LIKE 'cosmetic-given:%' AND reward NOT LIKE 'cosmetic-taken:%'"),
            new Part("kits", "Turf Wars kits bought and the kit picked",
                    "SELECT COUNT(*) FROM reward_flags WHERE reward LIKE 'turfwars-kit:%'",
                    "DELETE FROM reward_flags WHERE reward LIKE 'turfwars-%'"),
            new Part("stats", "minigame and Nano Games statistics (wins, kills, stars, leaderboards) and match history",
                    "SELECT COUNT(DISTINCT uuid) FROM minigame_stats",
                    "DELETE FROM minigame_rewards",
                    "DELETE FROM minigame_matches",
                    "DELETE FROM minigame_stats"),
            new Part("quests", "daily quests, login streaks and achievements (achievements of what is not wiped are earned again)",
                    "SELECT COUNT(*) FROM login_streaks",
                    "DELETE FROM quest_progress",
                    "DELETE FROM login_streaks",
                    "DELETE FROM reward_flags WHERE reward LIKE 'achievement:%' OR reward LIKE 'quests-all:%' OR reward LIKE 'daily:%' OR reward LIKE 'welcome-back:%'"),
            new Part("parkour", "the times of the lobby parkour (/parkour)",
                    "SELECT COUNT(*) FROM parkour_times",
                    "DELETE FROM parkour_times",
                    "DELETE FROM reward_flags WHERE reward = 'parkour:first'"),
            new Part("playtime", "playtime totals (the /playtime leaderboard) and the playtime rewards claimed",
                    "SELECT COUNT(*) FROM playtime WHERE total_ms > 0",
                    "DELETE FROM playtime",
                    "DELETE FROM reward_flags WHERE reward LIKE 'playtime:%'"),
            new Part("afk", "AFK Pool scores and today's AFK Pool rewards",
                    "SELECT COUNT(*) FROM afk_scores WHERE score > 0",
                    "DELETE FROM afk_scores",
                    "DELETE FROM reward_flags WHERE reward LIKE 'afk-pool:%'"));

    /** What "all" wipes: everything earned with play. Playtime and AFK scores are only wiped when named. */
    public static final List<String> ALL = List.of("coins", "levels", "cosmetics", "kits", "stats", "quests", "parkour");

    private static final String FILE = "reset-pending.txt";
    private static final String LAST = "reset-last.txt";

    private DataReset() {
    }

    public static Part part(String id) {
        for (Part p : PARTS) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Part p : PARTS) {
            out.add(p.id());
        }
        return out;
    }

    /**
     * The parts named in a command ("all", "coins", "coins,levels", "coins levels"), in {@link #PARTS}
     * order, or null when a name is unknown.
     */
    public static List<String> parse(List<String> words) {
        Set<String> wanted = new LinkedHashSet<>();
        for (String word : words) {
            for (String w : word.toLowerCase(Locale.ROOT).split(",")) {
                if (w.isBlank()) {
                    continue;
                }
                if (w.equals("all")) {
                    wanted.addAll(ALL);
                } else if (part(w) != null) {
                    wanted.add(w);
                } else {
                    return null;
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (Part p : PARTS) {
            if (wanted.contains(p.id())) {
                out.add(p.id());
            }
        }
        return out;
    }

    /** How many players each part would touch, part id -> count. */
    public static Map<String, Long> counts(Connection c, List<String> parts) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        try (Statement s = c.createStatement()) {
            for (String id : parts) {
                try (var rs = s.executeQuery(part(id).count())) {
                    out.put(id, rs.next() ? rs.getLong(1) : 0L);
                }
            }
        }
        return out;
    }

    /** Wipes these parts. Call inside a transaction. */
    public static void wipe(Connection c, List<String> parts) throws SQLException {
        try (Statement s = c.createStatement()) {
            for (String id : parts) {
                for (String sql : part(id).wipe()) {
                    s.executeUpdate(sql);
                }
            }
        }
    }

    // ---- Waiting for the next start ------------------------------------------------------------

    /** Saves the reset for the next start. */
    public static void schedule(Path dataDir, List<String> parts, String by) throws IOException {
        Files.createDirectories(dataDir);
        String text = "# PHUWMC Core: these parts are wiped for every player at the next server start.\n"
                + "# Delete this file (or /phuwmc resetdata cancel) to call it off.\n"
                + "# by " + by.replaceAll("[\\r\\n]", "") + " at " + LocalDateTime.now().withNano(0) + "\n"
                + String.join(",", parts) + "\n";
        Files.writeString(dataDir.resolve(FILE), text, StandardCharsets.UTF_8);
    }

    /** The parts waiting for the next start, or an empty list. */
    public static List<String> pending(Path dataDir) {
        Path f = dataDir.resolve(FILE);
        if (!Files.isRegularFile(f)) {
            return List.of();
        }
        try {
            List<String> words = new ArrayList<>();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (!line.isBlank() && !line.startsWith("#")) {
                    words.add(line.trim());
                }
            }
            List<String> parts = parse(words);
            return parts == null ? List.of() : parts;
        } catch (IOException e) {
            return List.of();
        }
    }

    public static boolean cancel(Path dataDir) throws IOException {
        return Files.deleteIfExists(dataDir.resolve(FILE));
    }

    /**
     * At startup, after the database opened and before any module loads: does a waiting reset.
     * A copy of the database goes to data/backups/ first; if the copy fails nothing is wiped.
     *
     * On a network's shared database no other server may be running: it has the old coins and levels in memory and
     * would write them back.
     *
     * @param self this server's name on the network
     * @return null when nothing was waiting or it was done, else why it wasn't
     */
    public static String applyPending(Logger log, Database db, Path dataDir, String self) {
        boolean waiting = Files.isRegularFile(dataDir.resolve(FILE));
        String problem = apply(log, db, dataDir, self);
        if (waiting) {
            try {
                Files.writeString(dataDir.resolve(LAST), LocalDateTime.now().withNano(0).toString().replace('T', ' ') + ": "
                        + (problem == null ? "done" : "NOT done, " + problem) + "\n", StandardCharsets.UTF_8);
            } catch (IOException e) {
                // only for looking it up
            }
        }
        return problem;
    }

    /** What became of the last reset, in words, or null when there never was one. */
    public static String last(Path dataDir) {
        try {
            return Files.isRegularFile(dataDir.resolve(LAST)) ? Files.readString(dataDir.resolve(LAST), StandardCharsets.UTF_8).strip() : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** The other servers of the network that said they were running in the last half minute. */
    static List<String> running(Connection c, String self, long now) throws SQLException {
        List<String> out = new ArrayList<>();
        try (var st = c.prepareStatement("SELECT server FROM server_status WHERE updated > ? AND server <> ? ORDER BY server")) {
            st.setLong(1, now - 30_000);
            st.setString(2, self);
            try (var rs = st.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    private static String apply(Logger log, Database db, Path dataDir, String self) {
        Path f = dataDir.resolve(FILE);
        if (!Files.isRegularFile(f)) {
            return null;
        }
        List<String> parts = pending(dataDir);
        if (parts.isEmpty()) {
            log.warning("[Reset] data/" + FILE + " names nothing PHUWMC knows, so nothing was reset. Delete the file.");
            return "nothing known to reset";
        }
        if (!db.isOpen()) {
            log.severe("[Reset] The database is not open, so the waiting reset of " + String.join(", ", parts) + " was not done. It stays waiting.");
            return "database not open";
        }
        try {
            boolean shared = db.kind() == Database.Kind.MYSQL;
            if (shared) {
                List<String> on = db.query(c -> running(c, self, System.currentTimeMillis())).get(30, TimeUnit.SECONDS);
                if (!on.isEmpty()) {
                    String why = String.join(" and ", on) + " was still running. Stop every server, then start this one first";
                    log.severe("[Reset] Nothing was wiped: " + why + ". The reset stays waiting.");
                    return why;
                }
            }
            Path backups = dataDir.resolve("backups");
            Files.createDirectories(backups);
            LocalDateTime now = LocalDateTime.now();
            Path copy = backups.resolve("phuwmc-before-reset-" + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + (shared ? ".jsonl.gz" : ".db"));
            if (shared) {
                // The network's own kind of copy, which the Studio can put one player back from; and the same under a name
                // that is never cleared away.
                try (Connection apart = db.apart()) {
                    Files.copy(NetworkBackup.write(apart, backups, now), copy);
                }
            } else {
                String target = copy.toAbsolutePath().toString().replace("'", "''");
                db.query(c -> {
                    try (Statement s = c.createStatement()) {
                        s.execute("VACUUM INTO '" + target + "'");
                    }
                    return null;
                }).get(120, TimeUnit.SECONDS);
            }
            Map<String, Long> counts = db.transaction(c -> {
                Map<String, Long> before = counts(c, parts);
                wipe(c, parts);
                return before;
            }).get(120, TimeUnit.SECONDS);
            Files.deleteIfExists(f);
            List<String> done = new ArrayList<>();
            counts.forEach((id, n) -> done.add(id + " (" + n + " player(s))"));
            log.warning("[Reset] Wiped for every player: " + String.join(", ", done) + ". The database from before is saved as data/backups/"
                    + copy.getFileName() + ".");
            return null;
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.severe("[Reset] The waiting reset of " + String.join(", ", parts) + " failed, so nothing was wiped (it stays waiting): " + cause);
            return cause.toString();
        }
    }
}
