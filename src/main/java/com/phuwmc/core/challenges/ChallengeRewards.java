package com.phuwmc.core.challenges;

import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.levels.Progression;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Pays one challenge. The claim and the coins and XP are one transaction on the database thread.
 *
 * {@code reward_flags} is keyed by player and reward, so the event itself is claimed under a
 * fixed id. A second call inserts nothing and pays nothing, whichever player it is for.
 * The winner's own row is only a record of who was paid.
 */
public final class ChallengeRewards {

    public static final UUID EVENT = UUID.fromString("00000000-0000-0000-0000-000000000c11");

    public record Result(boolean paid, long coins, long xp, long balance, Progression.Outcome levels) {
        public static Result unpaid() {
            return new Result(false, 0, 0, -1, Progression.Outcome.none());
        }
    }

    private ChallengeRewards() {
    }

    /**
     * @param bonusCoins coins from the rolled reward, or 0
     * @param bonusXp    extra XP from the rolled reward, added to {@code guaranteedXp}, or 0
     */
    public static Result pay(Connection c, UUID winner, String eventId, long guaranteedXp, long bonusCoins, long bonusXp,
                              Progression.Context ctx) throws SQLException {
        if (c == null || winner == null || eventId == null || eventId.isBlank() || ctx == null) {
            return Result.unpaid();
        }
        if (!RewardFlags.claim(c, EVENT, "challenge:" + eventId)) {
            return Result.unpaid();
        }
        RewardFlags.claim(c, winner, "challenge:" + eventId);
        long coins = Math.max(0, bonusCoins);
        long xp = Math.max(0, guaranteedXp) + Math.max(0, bonusXp);
        Progression.Paid paid = Progression.reward(c, winner, coins, xp, "challenge", "challenge " + eventId, ctx);
        return new Result(true, paid.coins(), paid.xp(), paid.balance(), paid.levels());
    }
}
