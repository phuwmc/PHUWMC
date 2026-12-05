package com.phuwmc.core.teams;

import java.util.Locale;

/**
 * Team names and the /topteams score. Plain logic, unit-tested.
 *
 * <p>The score uses each team's <b>average</b> member, so a team can't win by size alone:
 * {@code score = average level × levelWeight + average coins × coinWeight}.
 * With the defaults (100 and 1), one level is worth 100 coins.
 */
public final class TeamScore {

    private TeamScore() {
    }

    public static long score(double averageLevel, double averageCoins, double levelWeight, double coinWeight) {
        return Math.round(averageLevel * levelWeight + averageCoins * coinWeight);
    }

    /** Why a team name can't be used, or null if it's fine. */
    public static String nameProblem(String name, int min, int max) {
        if (name == null || name.length() < min || name.length() > max) {
            return "length";
        }
        if (!name.matches("[A-Za-z0-9_\\-]+")) {
            return "characters";
        }
        return null;
    }

    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
