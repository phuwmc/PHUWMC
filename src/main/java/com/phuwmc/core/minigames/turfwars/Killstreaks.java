package com.phuwmc.core.minigames.turfwars;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Kills in a row in one match. A kill adds one to the killer's streak and dying ends the victim's.
 * Reaching the streak that is needed unlocks a bonus, once per player per match: the streak can
 * end and be built again, but the bonus is kept until the match is over and is never given twice.
 */
final class Killstreaks {

    private final int needed;
    private final Map<UUID, Integer> current = new HashMap<>(), best = new HashMap<>();
    private final Set<UUID> bonus = new HashSet<>();

    /** @param needed kills in a row for the bonus; 0 = there is no bonus */
    Killstreaks(int needed) {
        this.needed = needed;
    }

    /** One more kill for this player. True when this kill unlocked their bonus (the first time they reach the streak). */
    boolean kill(UUID killer) {
        int now = current.merge(killer, 1, Integer::sum);
        best.merge(killer, now, Math::max);
        return needed > 0 && now == needed && bonus.add(killer);
    }

    /** The player died: their streak starts again. Their bonus, once unlocked, stays. */
    void death(UUID player) {
        current.remove(player);
    }

    int current(UUID id) {
        return current.getOrDefault(id, 0);
    }

    int best(UUID id) {
        return best.getOrDefault(id, 0);
    }

    boolean bonus(UUID id) {
        return bonus.contains(id);
    }

    /** The distance of a bow hit in blocks, as it is shown: a whole number, at least 1. */
    static int blocks(double distance) {
        return (int) Math.max(1, Math.round(distance));
    }

    /** 0.25 -> "0.25", 0.5 -> "0.5", 1.0 -> "1". */
    static String bonusText(double bonus) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", bonus);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }
}
