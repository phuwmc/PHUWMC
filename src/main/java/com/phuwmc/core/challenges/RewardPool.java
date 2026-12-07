package com.phuwmc.core.challenges;

import java.util.List;
import java.util.Random;

/** One weighted roll. Amounts are inclusive. A weight of 0 is left out. */
public final class RewardPool {

    public enum Kind { COINS, BONUS_XP, COMMAND }

    /**
     * @param text optional reward sentence (MiniMessage, :name: glyphs, %xp% %coins% %amount% %bonus%).
     *             Empty means the standard line from messages.yml.
     */
    public record Entry(String id, Kind kind, int weight, long min, long max, String command, String text) {
        public Entry(String id, Kind kind, int weight, long min, long max, String command) {
            this(id, kind, weight, min, max, command, "");
        }
    }

    public record Roll(Entry entry, long amount) {
    }

    private RewardPool() {
    }

    public static Roll pick(List<Entry> entries, Random random) {
        int total = 0;
        if (entries != null) {
            for (Entry entry : entries) {
                if (entry.weight() > 0) {
                    total += entry.weight();
                }
            }
        }
        if (total <= 0) {
            return null;
        }
        int roll = random.nextInt(total);
        int cursor = 0;
        for (Entry entry : entries) {
            if (entry.weight() <= 0) {
                continue;
            }
            cursor += entry.weight();
            if (roll < cursor) {
                long span = entry.max() - entry.min() + 1;
                long amount = entry.min();
                if (span > 1) {
                    amount += random.nextInt((int) Math.min(span, Integer.MAX_VALUE));
                }
                return new Roll(entry, amount);
            }
        }
        return null;
    }
}
