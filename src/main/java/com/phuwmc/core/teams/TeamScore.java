package com.phuwmc.core.teams;

import java.util.Locale;

/**
 * Team names and the /topteams score. Plain logic, unit-tested.
 *
 * <p>The score adds up every member: {@code score = total levels × levelWeight + total coins × coinWeight}.
 * With the defaults (100 and 1), one level is worth 100 coins.
 */
public final class TeamScore {

    private TeamScore() {
    }

    public static long score(double totalLevels, double totalCoins, double levelWeight, double coinWeight) {
        return Math.round(totalLevels * levelWeight + totalCoins * coinWeight);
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
