package com.phuwmc.core.playtime;

import com.phuwmc.core.economy.CoinLedger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Playtime and hourly rewards, in SQL. {@link #add} runs inside one transaction, so the
 * time, the reward bookkeeping and the coins it pays are saved together: a crash or
 * restart can never pay an hour twice or lose part of one.
 *
 * Each player has a reward "window": the playtime since their last reward (window_ms)
 * and how much of it they were AFK (window_afk_ms). When the window reaches the reward
 * interval, one reward is paid (the AFK amount if they were AFK for more than the AFK
 * share of it) and whatever is past the interval carries over into the next window.
 */
public final class PlaytimeStore {

    public record Rules(boolean enabled, long intervalMs, long amount, long afkAmount, double afkShare, long maxBalance) {
    }

    /** One reward paid by {@link #add}. */
    public record Reward(long amount, boolean afk, long balance, long totalMs) {
    }

    public record Totals(long totalMs, long afkMs, long windowMs) {
    }

    private PlaytimeStore() {
    }

    /** Adds played time (active and AFK) and pays any rewards now due. */
    public static List<Reward> add(Connection c, UUID id, long activeMs, long afkMs, Rules rules) throws SQLException {
        return add(c, id, activeMs, afkMs, 0, rules);
    }

    /**
     * As above, plus {@code unrewardedAfkMs}: AFK time that counts as playtime (and AFK time) but not
     * towards the hourly reward, because the AFK Pool paid for it instead (pool.reward-mode: replace).
     */
    public static List<Reward> add(Connection c, UUID id, long activeMs, long afkMs, long unrewardedAfkMs, Rules rules) throws SQLException {
        activeMs = Math.max(0, activeMs);
        afkMs = Math.max(0, afkMs);
        unrewardedAfkMs = Math.max(0, unrewardedAfkMs);
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO playtime(uuid) VALUES(?)")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
        long total, afkTotal, window, windowAfk, paid;
        try (PreparedStatement s = c.prepareStatement(
                "SELECT total_ms, afk_ms, window_ms, window_afk_ms, rewards_paid FROM playtime WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                total = rs.getLong(1);
                afkTotal = rs.getLong(2);
                window = rs.getLong(3);
                windowAfk = rs.getLong(4);
                paid = rs.getLong(5);
            }
        }
        total += activeMs + afkMs + unrewardedAfkMs;
        afkTotal += afkMs + unrewardedAfkMs;
        List<Reward> rewards = new ArrayList<>();
        if (rules.enabled() && rules.intervalMs() > 0) {
            window += activeMs + afkMs;
            windowAfk += afkMs;
            while (window >= rules.intervalMs()) {
                long over = window - rules.intervalMs();
                // The time past the interval was the most recent; count its AFK part towards the next window.
                long afkCarry = Math.min(windowAfk, Math.min(over, afkMs));
                long afkInWindow = windowAfk - afkCarry;
                boolean mostlyAfk = afkInWindow > rules.intervalMs() * rules.afkShare();
                long amount = mostlyAfk ? rules.afkAmount() : rules.amount();
                long balance = -1;
                if (amount > 0) {
                    try {
                        balance = CoinLedger.give(c, id, amount, rules.maxBalance(), "reward", "CONSOLE",
                                mostlyAfk ? "hourly playtime reward (AFK)" : "hourly playtime reward");
                    } catch (CoinLedger.CoinException e) {
                        balance = -2; // at the maximum balance: the hour still counts, nothing is paid
                    }
                }
                rewards.add(new Reward(balance == -2 ? 0 : amount, mostlyAfk, balance, total));
                paid++;
                window = over;
                windowAfk = afkCarry;
            }
        }
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE playtime SET total_ms=?, afk_ms=?, window_ms=?, window_afk_ms=?, rewards_paid=? WHERE uuid=?")) {
            s.setLong(1, total);
            s.setLong(2, afkTotal);
            s.setLong(3, window);
            s.setLong(4, windowAfk);
            s.setLong(5, paid);
            s.setString(6, id.toString());
            s.executeUpdate();
        }
        return rewards;
    }

    public static Totals totals(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT total_ms, afk_ms, window_ms FROM playtime WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Totals(rs.getLong(1), rs.getLong(2), rs.getLong(3)) : new Totals(0, 0, 0);
            }
        }
    }

    public record Entry(int rank, UUID uuid, String name, long totalMs) {
    }

    /** The leaderboard, best first. Players without a known name are listed by UUID. */
    public static List<Entry> top(Connection c, int offset, int limit) throws SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT t.uuid, p.name, t.total_ms FROM playtime t"
                + " LEFT JOIN players p ON p.uuid = t.uuid WHERE t.total_ms > 0"
                + " ORDER BY t.total_ms DESC, t.uuid LIMIT ? OFFSET ?")) {
            s.setInt(1, limit);
            s.setInt(2, offset);
            try (ResultSet rs = s.executeQuery()) {
                int rank = offset;
                while (rs.next()) {
                    String uuid = rs.getString(1);
                    out.add(new Entry(++rank, UUID.fromString(uuid), rs.getString(2) == null ? uuid : rs.getString(2), rs.getLong(3)));
                }
            }
        }
        return out;
    }

    public static int count(Connection c) throws SQLException {
        try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM playtime WHERE total_ms > 0")) {
            return rs.getInt(1);
        }
    }

    /** Position of a player on the leaderboard (1 = most), or 0 if they have no playtime. */
    public static int position(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT 1 + (SELECT COUNT(*) FROM playtime o WHERE o.total_ms > t.total_ms)"
                + " FROM playtime t WHERE t.uuid=? AND t.total_ms > 0")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
