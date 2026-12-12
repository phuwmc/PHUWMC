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
     */
    public record PlayerResult(UUID id, String name, boolean won, int kills, boolean left, long playedMs, int place, double score) {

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
                    "INSERT INTO minigame_stats (uuid, game, played, wins, losses, kills, deaths, streak, best_streak, play_ms, top3, best_score)"
                            + " VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                            + " ON CONFLICT(uuid, game) DO UPDATE SET played = played + 1, wins = wins + excluded.wins,"
                            + " losses = losses + excluded.losses, kills = kills + excluded.kills, deaths = deaths + excluded.deaths,"
                            + " streak = CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END,"
                            + " best_streak = MAX(best_streak, CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END),"
                            + " play_ms = play_ms + excluded.play_ms, top3 = top3 + excluded.top3,"
                            + " best_score = MAX(best_score, excluded.best_score)")) {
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
                ps.executeUpdate();
            }
            if (!counts) {
                continue;
            }
            long coins = 0, xp = 0, balance = -1;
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
                Progression.Paid paid = Progression.reward(c, p.id(), parts[i][0], parts[i][1], "minigame",
                        r.game() + " " + kinds[i] + " (match " + matchId + ")", ctx);
                coins += paid.coins();
                xp += paid.xp();
                if (paid.balance() >= 0) {
                    balance = paid.balance();
                }
                levels.add(paid.levels());
            }
            if (coins > 0 || xp > 0) {
                out.add(new Paid(p.id(), coins, xp, balance, levels));
            }
        }
        return out;
    }

    /** One player's statistics in one game. */
    public record Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs, int top3,
                        double bestScore) {

        public Stats(int played, int wins, int losses, int kills, int deaths, int streak, int bestStreak, long playMs) {
            this(played, wins, losses, kills, deaths, streak, bestStreak, playMs, 0, 0);
        }

        public int winPercent() {
            return played == 0 ? 0 : (int) Math.round(wins * 100.0 / played);
        }
    }

    public static Stats stats(Connection c, UUID id, String game) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT played, wins, losses, kills, deaths, streak, best_streak, play_ms, top3, best_score FROM minigame_stats WHERE uuid = ? AND game = ?")) {
            ps.setString(1, id.toString());
            ps.setString(2, game);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
                        rs.getInt(7), rs.getLong(8), rs.getInt(9), rs.getDouble(10)) : new Stats(0, 0, 0, 0, 0, 0, 0, 0);
            }
        }
    }

    public record Top(String name, long value) {
    }

    /** A leaderboard: wins, kills, played, or winrate (players with at least 5 games). */
    public static List<Top> top(Connection c, String game, String by, int limit) throws SQLException {
        String order = switch (by) {
            case "kills" -> "s.kills";
            case "played" -> "s.played";
            case "winrate" -> "(s.wins * 100 / s.played)";
            default -> "s.wins";
        };
        String where = by.equals("winrate") ? " AND s.played >= 5" : "";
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
}
