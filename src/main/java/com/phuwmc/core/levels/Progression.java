package com.phuwmc.core.levels;

import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.economy.CoinLedger;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rewards (coins + XP) and level milestones, in SQL, inside the caller's transaction.
 *
 * Every reward in PHUWMC goes through here: the first-join gift, the verification reward,
 * community rewards and level milestones. Milestones are claimed with a once-only flag
 * ("level:10") in the same transaction as the XP that reached them, so they can never be
 * paid twice, even if a player is reset and levels up again.
 */
public final class Progression {

    /** A milestone from level-rewards.yml. Commands and permissions are applied by the module after saving. */
    public record Milestone(int level, long coins, long xp, List<String> permissions, List<String> commands,
                            List<String> message) {
    }

    /**
     * A snapshot of the settings a transaction needs (built on the main thread).
     *
     * @param coins      economy is on (coins can be paid)
     * @param levels     levels are on (XP can be given); when off, XP parts of rewards are skipped
     * @param backfill   give XP for playtime from before levels existed (once per player)
     */
    public record Context(boolean coins, long maxBalance, boolean levels, LevelCurve curve, long xpPerHour,
                          long afkXpPerHour, boolean backfill, Map<Integer, Milestone> milestones, Boost boost) {

        public Context(boolean coins, long maxBalance, boolean levels, LevelCurve curve, long xpPerHour,
                       long afkXpPerHour, boolean backfill, Map<Integer, Milestone> milestones) {
            this(coins, maxBalance, levels, curve, xpPerHour, afkXpPerHour, backfill, milestones, Boost.NONE);
        }

        public Context {
            boost = boost == null ? Boost.NONE : boost;
        }
    }

    /**
     * How many times the usual coins and XP a player earns (their rank's coin-multiplier and
     * xp-multiplier). Must be safe to call from the database thread.
     */
    public interface Boost {
        Boost NONE = new Boost() {
            public double coins(UUID id) {
                return 1.0;
            }

            public double xp(UUID id) {
                return 1.0;
            }
        };

        double coins(UUID id);

        double xp(UUID id);
    }

    /** amount x multiplier, rounded; never negative. */
    public static long boosted(long amount, double multiplier) {
        if (amount <= 0 || multiplier == 1.0) {
            return Math.max(0, amount);
        }
        return Math.max(0, Math.round(amount * multiplier));
    }

    /**
     * The result of giving XP: the overall change and the milestones newly reached.
     * {@code milestoneCoins} are coins paid by those milestones; balance is the final balance (-1 if unknown).
     */
    public record Outcome(XpLedger.Change change, List<Milestone> milestones, long milestoneCoins, long balance) {
        public static Outcome none() {
            return new Outcome(null, List.of(), 0, -1);
        }

        public boolean levelledUp() {
            return change != null && change.levelledUp();
        }
    }

    /** What {@link #reward} paid. coins = 0 if the economy is off or the player is at the maximum balance. */
    public record Paid(long coins, long balance, long xp, Outcome levels) {
    }

    private Progression() {
    }

    /**
     * Pays coins and XP the player earned by playing (minigames, challenges, chat, AFK Pool), times
     * their rank's coin-multiplier and xp-multiplier. Gifts and admin rewards use {@link #reward}.
     */
    public static Paid earn(Connection c, UUID id, long coins, long xp, String kind, String note, Context ctx) throws SQLException {
        return reward(c, id, boosted(coins, ctx.boost().coins(id)), boosted(xp, ctx.boost().xp(id)), kind, note, ctx);
    }

    /** Pays coins and XP (either may be 0), then any milestones the XP reached. */
    public static Paid reward(Connection c, UUID id, long coins, long xp, String kind, String note, Context ctx) throws SQLException {
        long paidCoins = 0;
        long balance = -1;
        if (coins > 0 && ctx.coins()) {
            try {
                balance = CoinLedger.give(c, id, coins, ctx.maxBalance(), kind, "CONSOLE", note);
                paidCoins = coins;
            } catch (CoinLedger.CoinException e) {
                balance = CoinLedger.balance(c, id); // at the maximum balance: nothing paid
            }
        }
        Outcome outcome = xp > 0 && ctx.levels() ? xp(c, id, xp, kind, note, ctx) : Outcome.none();
        if (outcome.balance() >= 0) {
            balance = outcome.balance();
        }
        return new Paid(paidCoins, balance, xp > 0 && ctx.levels() ? xp : 0, outcome);
    }

    /** Gives XP and pays any milestones it reached. */
    public static Outcome xp(Connection c, UUID id, long amount, String source, String note, Context ctx) throws SQLException {
        if (!ctx.levels()) {
            return Outcome.none();
        }
        return milestones(c, id, XpLedger.add(c, id, amount, source, note, ctx.curve()), ctx);
    }

    /**
     * Pays the milestones between the change's old and new level that were never paid before.
     * A milestone's own XP can reach further milestones; those are paid too.
     */
    public static Outcome milestones(Connection c, UUID id, XpLedger.Change change, Context ctx) throws SQLException {
        if (change == null) {
            return Outcome.none();
        }
        List<Milestone> reached = new ArrayList<>();
        long coins = 0;
        long balance = -1;
        long xpStart = change.xpBefore();
        int levelStart = change.levelBefore();
        int checkedUpTo = change.levelBefore();
        XpLedger.Change current = change;
        // Bounded: each pass only looks at levels above the last pass.
        while (current.levelAfter() > checkedUpTo) {
            int from = checkedUpTo + 1, to = current.levelAfter();
            checkedUpTo = to;
            for (int level = from; level <= to; level++) {
                Milestone m = ctx.milestones().get(level);
                if (m == null || !RewardFlags.claim(c, id, "level:" + level)) {
                    continue;
                }
                reached.add(m);
                if (m.coins() > 0 && ctx.coins()) {
                    try {
                        balance = CoinLedger.give(c, id, m.coins(), ctx.maxBalance(), "level-reward", "CONSOLE",
                                "level " + level + " reward");
                        coins += m.coins();
                    } catch (CoinLedger.CoinException e) {
                        balance = CoinLedger.balance(c, id);
                    }
                }
                if (m.xp() > 0) {
                    current = XpLedger.add(c, id, m.xp(), "level-reward", "level " + level + " reward", ctx.curve());
                }
            }
        }
        XpLedger.Change overall = new XpLedger.Change(xpStart, current.xpAfter(), levelStart, current.levelAfter());
        return new Outcome(overall, reached, coins, balance);
    }

    /**
     * Pays the milestones up to the player's level that they never got: levels they jumped past when the curve changed, or
     * ones added to level-rewards.yml later. Each once, like any other.
     */
    public static Outcome missed(Connection c, UUID id, Context ctx) throws SQLException {
        long xp = XpLedger.get(c, id).xp();
        int level = ctx.curve().levelFor(xp);
        if (!ctx.levels() || ctx.milestones().keySet().stream().noneMatch(l -> l <= level)) {
            return Outcome.none();
        }
        java.util.Set<String> paid = RewardFlags.all(c, id, "level:");
        return ctx.milestones().keySet().stream().allMatch(l -> l > level || paid.contains("level:" + l)) ? Outcome.none()
                : milestones(c, id, new XpLedger.Change(xp, xp, 1, level), ctx);
    }

    /** Joins two changes made one after the other in the same transaction. */
    public static XpLedger.Change combine(XpLedger.Change first, XpLedger.Change second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return new XpLedger.Change(first.xpBefore(), second.xpAfter(), first.levelBefore(), second.levelAfter());
    }
}
