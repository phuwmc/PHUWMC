package com.phuwmc.core.minigames.sabotage;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Counting a meeting's vote, and what a body still tells: the parts of a meeting that need no server. */
public final class Votes {

    private Votes() {
    }

    /**
     * Who is ejected. Each voter names one player or skips (null). The player with the most votes goes,
     * unless as many or more skipped, or two players share the most: then nobody does. Players who did
     * not vote count as nothing.
     *
     * @param votes voter to the player they chose (null = skip)
     * @return the ejected player, or null
     */
    public static UUID ejected(Map<UUID, UUID> votes) {
        Map<UUID, Integer> count = new HashMap<>();
        int skipped = 0;
        for (UUID choice : votes.values()) {
            if (choice == null) {
                skipped++;
            } else {
                count.merge(choice, 1, Integer::sum);
            }
        }
        UUID top = null;
        int most = 0;
        boolean shared = false;
        for (Map.Entry<UUID, Integer> e : count.entrySet()) {
            if (e.getValue() > most) {
                most = e.getValue();
                top = e.getKey();
                shared = false;
            } else if (e.getValue() == most) {
                shared = true;
            }
        }
        return top == null || shared || skipped >= most ? null : top;
    }

    /** How many votes a player got. */
    public static int votesFor(Map<UUID, UUID> votes, UUID player) {
        int n = 0;
        for (UUID choice : votes.values()) {
            if (player.equals(choice)) {
                n++;
            }
        }
        return n;
    }

    /** What a body tells whoever reports it: less the longer it has lain there. */
    public enum Evidence {
        FRESH("still warm: this happened moments ago"),
        RECENT("this happened a little while ago"),
        COLD("cold: there is no telling how long ago");

        public final String words;

        Evidence(String words) {
            this.words = words;
        }
    }

    public static Evidence evidence(long secondsAgo, int freshFor, int recentFor) {
        return secondsAgo <= freshFor ? Evidence.FRESH : secondsAgo <= recentFor ? Evidence.RECENT : Evidence.COLD;
    }
}
