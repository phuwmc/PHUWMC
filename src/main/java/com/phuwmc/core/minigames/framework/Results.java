package com.phuwmc.core.minigames.framework;

import com.phuwmc.core.levels.Progression;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Saving a finished match: one row for the match, each player's statistics, and their
 * rewards. Everything is one database transaction, and each reward has a row keyed by match,
 * player and kind, so a reward can never be paid twice for the same match.
 */
public final class Results {

    /** What a game pays (from its settings). */
    public record Rewards(long playCoins, long playXp, long killCoins, long killXp, long winCoins, long winXp,
                          int minSeconds, int maxKillsPaid, long secondCoins, long secondXp, long thirdCoins, long thirdXp) {

        /** The older shape, with nothing for second and third place. */
        public Rewards(long playCoins, long playXp, long killCoins, long killXp, long winCoins, long winXp, int minSeconds, int maxKillsPaid) {
            this(playCoins, playXp, killCoins, killXp, winCoins, winXp, minSeconds, maxKillsPaid, 0, 0, 0, 0);
        }
    }

    /**
     * One player's part in a match.
     *
     * @param left     true when they walked out or disconnected while still alive (no participation pay)
     * @param playedMs how long they were alive in the running game
     * @param bestKillstreak the most kills in a row without dying, in this match (0 when the game has none)
     * @param longestHit     their longest bow hit in this match, in blocks (0 = none)
     * @param xpBonus        extra match XP as a share of what the match pays them (0.25 = a quarter more), 0 = none
     * @param coinBonus      extra match coins as a share of what the match pays them (1.0 = as much again), 0 = none
     * @param bonusCoins     coins on top for something they did in the match (a flat amount), 0 = none
     * @param captures       wool captured in this match (Capture the Wool), 0 = none
     */
    public record PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs, int place, double score,
                               int bestKillstreak, double longestHit, double xpBonus, double coinBonus, long bonusCoins, int captures) {

        /** Without captures. */
        public PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs, int place, double score,
                            int bestKillstreak, double longestHit, double xpBonus, double coinBonus, long bonusCoins) {
            this(id, name, won, kills, left, playedMs, place, score, bestKillstreak, longestHit, xpBonus, coinBonus, bonusCoins, 0);
        }

        /** Without bonus coins. */
        public PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs, int place, double score,
                            int bestKillstreak, double longestHit, double xpBonus) {
            this(id, name, won, kills, left, playedMs, place, score, bestKillstreak, longestHit, xpBonus, 0, 0);
        }

        /** Without a killstreak, a bow hit or an XP bonus. */
        public PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs, int place, double score) {
            this(id, name, won, kills, left, playedMs, place, score, 0, 0, 0);
        }

        /** Without a place (0) or a score (NaN). */
        public PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs) {
            this(id, name, won, kills, left, playedMs, 0, Double.NaN);
        }
    }

    public record MatchResult(String game, String arena, long started, long ended, long playedMs, UUID winner,
                              List<PlayerResult> players) {
    }

    /** What one player was paid, for the message after the transaction. */
    public record Paid(UUID id, long coins, long xp, long balance, List<Progression.Outcome> levels) {
    }

    private Results() {
    }

    public static List<Paid> save(Connection c, MatchResult r, Rewards rewards, Progression.Context ctx) throws SQLException {
        long matchId;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO minigame_matches (game, arena, started, ended, players, winner, result) VALUES (?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, r.game());
            ps.setString(2, r.arena());
            ps.setLong(3, r.started());
            ps.setLong(4, r.ended());
            ps.setInt(5, r.players().size());
            ps.setString(6, r.winner() == null ? null : r.winner().toString());
            ps.setString(7, r.winner() == null ? "draw" : "win");
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                matchId = keys.getLong(1);
            }
        }
        // A real match: at least two players, and it ran long enough. Otherwise nothing is paid
        // (joining alone, or joining and leaving at once, earns nothing).
        boolean counts = r.players().size() >= 2 && r.playedMs() >= rewards.minSeconds() * 1000L;
        List<Paid> out = new ArrayList<>();
        for (PlayerResult p : r.players()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO minigame_stats (uuid, game, played, wins, losses, kills, deaths, streak, best_streak, play_ms, top3, best_score,"
                            + " best_killstreak, longest_hit, captures)"
                            + " VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                            + " ON CONFLICT(uuid, game) DO UPDATE SET played = played + 1, wins = wins + excluded.wins,"
                            + " losses = losses + excluded.losses, kills = kills + excluded.kills, deaths = deaths + excluded.deaths,"
                            // best_streak before streak: MySQL applies these one after another, and it must
                            // read the streak as it was.
                            + " best_streak = MAX(best_streak, CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END),"
                            + " streak = CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END,"
                            + " play_ms = play_ms + excluded.play_ms, top3 = top3 + excluded.top3,"
                            + " best_score = MAX(best_score, excluded.best_score),"
                            + " best_killstreak = MAX(best_killstreak, excluded.best_killstreak),"
                            + " longest_hit = MAX(longest_hit, excluded.longest_hit), captures = captures + excluded.captures")) {
                ps.setString(1, p.id().toString());
                ps.setString(2, r.game());
                ps.setInt(3, p.won() ? 1 : 0);
                ps.setInt(4, p.won() ? 0 : 1);
                ps.setInt(5, p.kills());
                ps.setInt(6, p.won() ? 0 : 1);
                ps.setInt(7, p.won() ? 1 : 0);
                ps.setInt(8, p.won() ? 1 : 0);
                ps.setLong(9, Math.max(0, p.playedMs()));
                // A top-three finish only means something with more than three players.
                ps.setInt(10, p.place() >= 1 && p.place() <= 3 && r.players().size() > 3 ? 1 : 0);
                ps.setDouble(11, Double.isNaN(p.score()) ? 0 : Math.max(0, p.score()));
                ps.setInt(12, Math.max(0, p.bestKillstreak()));
                ps.setDouble(13, Double.isNaN(p.longestHit()) ? 0 : Math.max(0, p.longestHit()));
                ps.setInt(14, Math.max(0, p.captures()));
                ps.executeUpdate();
            }
            if (!counts) {
                continue;
            }
            long coins = 0, xp = 0, balance = -1, killCoins = 0, baseXp = 0, baseCoins = 0;
            List<Progression.Outcome> levels = new ArrayList<>();
            long[][] parts = {
                    p.left() ? null : new long[]{rewards.playCoins(), rewards.playXp()},
                    p.kills() > 0 ? new long[]{rewards.killCoins() * Math.min(p.kills(), rewards.maxKillsPaid()),
                            rewards.killXp() * Math.min(p.kills(), rewards.maxKillsPaid())} : null,
                    p.won() ? new long[]{rewards.winCoins(), rewards.winXp()} : null,
                    // Second place needs at least 3 players and third at least 4: in a 1v1 the loser isn't "second".
                    !p.won() && !p.left() && p.place() == 2 && r.players().size() >= 3 ? new long[]{rewards.secondCoins(), rewards.secondXp()} : null,
                    !p.won() && !p.left() && p.place() == 3 && r.players().size() >= 4 ? new long[]{rewards.thirdCoins(), rewards.thirdXp()} : null};
            String[] kinds = {"play", "kills", "win", "second", "third"};
            for (int i = 0; i < parts.length; i++) {
                if (parts[i] == null || parts[i][0] <= 0 && parts[i][1] <= 0) {
                    continue;
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT OR IGNORE INTO minigame_rewards (match_id, uuid, kind, coins, xp, time) VALUES (?, ?, ?, ?, ?, ?)")) {
                    ps.setLong(1, matchId);
                    ps.setString(2, p.id().toString());
                    ps.setString(3, kinds[i]);
                    ps.setLong(4, parts[i][0]);
                    ps.setLong(5, parts[i][1]);
                    ps.setLong(6, r.ended());
                    if (ps.executeUpdate() == 0) {
                        continue; // already paid
                    }
                }
                Progression.Paid paid = Progression.earn(c, p.id(), parts[i][0], parts[i][1], "minigame",
                        r.game() + " " + kinds[i] + " (match " + matchId + ")", ctx);
                coins += paid.coins();
                xp += paid.xp();
                baseXp += parts[i][1];
                baseCoins += parts[i][0];
                if (kinds[i].equals("kills")) {
                    killCoins += paid.coins();
                }
                if (paid.balance() >= 0) {
                    balance = paid.balance();
                }
                levels.add(paid.levels());
            }
            // A killstreak's bonus: a share of the XP this match paid them, as its own reward (once per match).
            long bonusXp = p.xpBonus() > 0 ? Math.round(baseXp * p.xpBonus()) : 0;
            if (bonusXp > 0) {
                boolean fresh;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT OR IGNORE INTO minigame_rewards (match_id, uuid, kind, coins, xp, time) VALUES (?, ?, 'killstreak', 0, ?, ?)")) {
                    ps.setLong(1, matchId);
                    ps.setString(2, p.id().toString());
                    ps.setLong(3, bonusXp);
                    ps.setLong(4, r.ended());
                    fresh = ps.executeUpdate() > 0;
                }
                if (fresh) {
                    Progression.Paid paid = Progression.earn(c, p.id(), 0, bonusXp, "minigame",
                            r.game() + " killstreak (match " + matchId + ")", ctx);
                    xp += paid.xp();
                    levels.add(paid.levels());
                }
            }
            // Bonus coins: a share of the coins this match paid them (Capture the Wool: per wool they captured)
            // and flat amounts for something they did, as one reward of its own (once per match).
            long bonusCoins = (p.coinBonus() > 0 ? Math.round(baseCoins * p.coinBonus()) : 0) + Math.max(0, p.bonusCoins());
            if (bonusCoins > 0) {
                boolean fresh;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT OR IGNORE INTO minigame_rewards (match_id, uuid, kind, coins, xp, time) VALUES (?, ?, 'bonus', ?, 0, ?)")) {
                    ps.setLong(1, matchId);
                    ps.setString(2, p.id().toString());
                    ps.setLong(3, bonusCoins);
                    ps.setLong(4, r.ended());
                    fresh = ps.executeUpdate() > 0;
                }
                if (fresh) {
                    Progression.Paid paid = Progression.earn(c, p.id(), bonusCoins, 0, "minigame",
                            r.game() + " bonus (match " + matchId + ")", ctx);
                    coins += paid.coins();
                    if (paid.balance() >= 0) {
                        balance = paid.balance();
                    }
                    levels.add(paid.levels());
                }
            }
            if (killCoins > 0) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE minigame_stats SET kill_coins = kill_coins + ? WHERE uuid = ? AND game = ?")) {
                    ps.setLong(1, killCoins);
                    ps.setString(2, p.id().toString());
                    ps.setString(3, r.game());
                    ps.executeUpdate();
                }
            }
            if (coins > 0 || xp > 0) {
                out.add(new Paid(p.id(), coins, xp, balance, levels));
            }
        }
        return out;
    }

    /** One player's statistics in one game. */
    public record Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs, int top3,
                        double bestScore, int bestKillstreak, double longestHit, long killCoins, int captures) {

        public Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs, int top3,
                     double bestScore, int bestKillstreak, double longestHit, long killCoins) {
            this(played, wins, losses, kills, deaths, streak, bestStreak, playMs, top3, bestScore, bestKillstreak, longestHit, killCoins, 0);
        }

        public Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs) {
            this(played, wins, losses, kills, deaths, streak, bestStreak, playMs, 0, 0);
        }

        public Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs, int top3,
                     double bestScore) {
            this(played, wins, losses, kills, deaths, streak, bestStreak, playMs, top3, bestScore, 0, 0, 0);
        }

        public int winPercent() {
            return played == 0 ? 0 : (int) Math.round(wins * 100.0 / played);
        }
    }

    public static Stats stats(Connection c, UUID id, String game) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT played, wins, losses, kills, deaths, streak, best_streak, play_ms, top3, best_score, best_killstreak, longest_hit, kill_coins, captures"
                        + " FROM minigame_stats WHERE uuid = ? AND game = ?")) {
            ps.setString(1, id.toString());
            ps.setString(2, game);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
                        rs.getInt(7), rs.getLong(8), rs.getInt(9), rs.getDouble(10), rs.getInt(11), rs.getDouble(12), rs.getLong(13), rs.getInt(14))
                        : new Stats(0, 0, 0, 0, 0, 0, 0, 0);
            }
        }
    }

    public record Top(String name, long value) {
    }

    /** The leaderboards there are. */
    public static final List<String> BOARDS = List.of("wins", "kills", "played", "winrate", "longest-hit", "killstreak", "captures");

    /** The "game" whose lists cover every game at once (longest-hit: each player's longest in any game). */
    public static final String ALL = "all";

    /**
     * A leaderboard: wins, kills, played, winrate (players with at least 5 games), longest-hit (the longest
     * bow hit, in whole blocks), killstreak (the best in one match) or captures (wool captured). The last three
     * list only players who have one. Game {@link #ALL}: every game together (best of the longest hits and
     * killstreaks, and the totals of the rest).
     */
    public static List<Top> top(Connection c, String game, String by, int limit) throws SQLException {
        if (ALL.equals(game)) {
            return topAll(c, by, limit);
        }
        String order = switch (by) {
            case "kills" -> "s.kills";
            case "played" -> "s.played";
            case "winrate" -> "(s.wins * 100 / s.played)";
            case "longest-hit" -> "CAST(ROUND(s.longest_hit) AS INTEGER)";
            case "killstreak" -> "s.best_killstreak";
            case "captures" -> "s.captures";
            default -> "s.wins";
        };
        String where = switch (by) {
            case "winrate" -> " AND s.played >= 5";
            case "longest-hit" -> " AND s.longest_hit >= 0.5";
            case "killstreak" -> " AND s.best_killstreak > 0";
            case "captures" -> " AND s.captures > 0";
            default -> "";
        };
        List<Top> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(p.name, s.uuid), " + order
                + " FROM minigame_stats s LEFT JOIN players p ON p.uuid = s.uuid WHERE s.game = ? AND s.played > 0" + where
                + " ORDER BY " + order + " DESC, s.played ASC LIMIT ?")) {
            ps.setString(1, game);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Top(rs.getString(1), rs.getLong(2)));
                }
            }
        }
        return out;
    }

    private static List<Top> topAll(Connection c, String by, int limit) throws SQLException {
        String value = switch (by) {
            case "longest-hit" -> "CAST(ROUND(MAX(s.longest_hit)) AS INTEGER)";
            case "killstreak" -> "MAX(s.best_killstreak)";
            case "kills" -> "SUM(s.kills)";
            case "played" -> "SUM(s.played)";
            case "captures" -> "SUM(s.captures)";
            default -> "SUM(s.wins)";
        };
        List<Top> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(p.name), s.uuid), " + value + " AS v"
                + " FROM minigame_stats s LEFT JOIN players p ON p.uuid = s.uuid WHERE s.played > 0 AND s.game <> 'party'"
                + " GROUP BY s.uuid HAVING v > 0 ORDER BY v DESC, SUM(s.played) ASC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Top(rs.getString(1), rs.getLong(2)));
                }
            }
        }
        return out;
    }
}
