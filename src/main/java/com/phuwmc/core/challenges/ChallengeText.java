package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Currency;

/** Putting the question and the reward into the challenge lines of messages.yml. */
public final class ChallengeText {

    private ChallengeText() {
    }

    /**
     * Puts the objective and the reward sentence into the message before it is parsed,
     * so :name: glyphs and the coin symbol in either of them go through the same
     * MiniMessage pass as the rest of the line.
     */
    public static String splice(String template, String objective, String reward) {
        String out = template == null ? "" : template;
        if (objective != null) {
            out = out.replace("<objective>", objective);
        }
        if (reward != null) {
            out = out.replace("<reward>", reward);
        }
        return out;
    }

    /**
     * Fills a reward sentence. {@code %coins%} is the configured coin amount, symbol included
     * ({@link Currency#display(long)}), the same text /coins and /pay use.
     */
    public static String fillReward(String template, long xp, long coins, long bonus, long amount) {
        String body = template == null ? "" : template;
        return body.replace("%xp%", Long.toString(Math.max(0, xp)))
                .replace("%bonus%", Long.toString(Math.max(0, bonus)))
                .replace("%coins%", coins > 0 ? Currency.display(coins) : "")
                .replace("%coin_name%", Currency.name(Math.max(0, coins)))
                .replace("%amount%", Long.toString(Math.max(0, amount)));
    }

    /** The log line, without glyphs: "15 XP and 7 Coins". */
    public static String plainReward(long xp, long coins, boolean commandBonus) {
        StringBuilder out = new StringBuilder();
        if (xp > 0) {
            out.append(xp).append(" XP");
        }
        if (coins > 0) {
            if (!out.isEmpty()) {
                out.append(" and ");
            }
            out.append(Currency.plain(coins));
        } else if (commandBonus) {
            if (!out.isEmpty()) {
                out.append(" and ");
            }
            out.append("a bonus reward");
        }
        return out.isEmpty() ? "nothing" : out.toString();
    }

    /** "4m 12s", "5m", or "12s". */
    public static String clock(long millis) {
        long seconds = Math.max(0, millis / 1000);
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        long rest = seconds % 60;
        return rest == 0 ? minutes + "m" : minutes + "m " + rest + "s";
    }
}
