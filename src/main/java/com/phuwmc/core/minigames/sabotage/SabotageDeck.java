package com.phuwmc.core.minigames.sabotage;

import java.util.EnumMap;
import java.util.Map;

/**
 * Which sabotage is running and when the next may start: one at a time, a pause after each, and a
 * critical one that loses the match for the Personnel when it runs out. Times are seconds of the match.
 * Pure rules, no server.
 */
public final class SabotageDeck {

    public enum Kind {
        POWER("power", "Power Failure", false),
        MELTDOWN("meltdown", "Reactor Meltdown", true),
        DOORS("doors", "Door Lockdown", false);

        public final String id, title;
        /** Left unfixed, the Saboteurs win. */
        public final boolean critical;

        Kind(String id, String title, boolean critical) {
            this.id = id;
            this.title = title;
            this.critical = critical;
        }
    }

    /** What a second brought. */
    public enum Tick { NOTHING, OVER, FAILED }

    private final int pause;
    private final Map<Kind, Integer> lasts = new EnumMap<>(Kind.class);
    private int readyAt;
    private Kind active;
    private int endsAt;

    /**
     * @param firstAfter seconds from the start before the first one
     * @param pause      seconds after one ends (fixed, run out, or cut short by a meeting) before the next
     * @param lasts      how long each runs when nobody fixes it
     */
    public SabotageDeck(int firstAfter, int pause, Map<Kind, Integer> lasts) {
        this.readyAt = Math.max(0, firstAfter);
        this.pause = Math.max(0, pause);
        this.lasts.putAll(lasts);
    }

    public Kind active() {
        return active;
    }

    /** Seconds the running one has left (0 when none is). */
    public int left(int now) {
        return active == null ? 0 : Math.max(0, endsAt - now);
    }

    /** Seconds until one may be started (0 = now). While one runs, that is not known: -1. */
    public int readyIn(int now) {
        return active != null ? -1 : Math.max(0, readyAt - now);
    }

    public boolean start(Kind kind, int now) {
        if (active != null || now < readyAt) {
            return false;
        }
        active = kind;
        endsAt = now + Math.max(1, lasts.getOrDefault(kind, 30));
        return true;
    }

    /** Once a second. OVER = it ran out and is gone; FAILED = a critical one ran out. */
    public Tick tick(int now) {
        if (active == null || now < endsAt) {
            return Tick.NOTHING;
        }
        boolean critical = active.critical;
        stop(now);
        return critical ? Tick.FAILED : Tick.OVER;
    }

    /** It was fixed, or a meeting cut it short. The pause before the next starts now. */
    public void stop(int now) {
        active = null;
        readyAt = now + pause;
    }

    /** A meeting has ended: the pause is counted from here. */
    public void rest(int now) {
        if (active == null) {
            readyAt = Math.max(readyAt, now + pause);
        }
    }

    /**
     * Whether the reactor is held: that many different players have pressed within {@code holdMs} of each other, each
     * on a panel of their own when the map has enough of them. One player can never do it for two.
     *
     * @param panels how many panels the map has
     * @param people how many players it takes
     * @param held   who (any id) -> {the panel they pressed last, when in ms}
     */
    public static boolean reactorHeld(int panels, int people, Map<Long, long[]> held, long now, long holdMs) {
        if (panels <= 0) {
            return false;
        }
        java.util.Set<Long> touched = new java.util.HashSet<>();
        int hands = 0;
        for (long[] h : held.values()) {
            if (now - h[1] <= holdMs) {
                hands++;
                touched.add(h[0]);
            }
        }
        return hands >= people && touched.size() >= Math.min(panels, people);
    }
}
