package com.phuwmc.core.minigames.hunters;

/** The Stalker's rules that need no server: how many there are, what it notices, how hard it hits. */
public final class StalkerBrain {

    /** A Minecraft movement-speed value for "1.0 = about a sprinting player" (a zombie's own is 0.23). */
    static final double ATTRIBUTE_PER_SPEED = 0.34;

    private StalkerBrain() {
    }

    /** One Stalker for every so many players, and always at least one. */
    public static int count(int players, int onePer) {
        return Math.max(1, players / Math.max(1, onePer));
    }

    /** From how far it hears this Runner: sneaking or standing still is the quietest, sprinting the loudest. */
    public static double hearing(HuntersGame.Stalker s, boolean sprinting, boolean sneaking, boolean still) {
        if (sneaking || still) {
            return s.hearSneak();
        }
        return sprinting ? s.hearSprint() : s.hearWalk();
    }

    /** Whether it knows where this Runner is: heard, seen in plain view, or glowing. */
    public static boolean notices(double distance, double hearing, double sees, boolean inView, boolean glowing) {
        return glowing || distance <= hearing || inView && distance <= sees;
    }

    /** A hit never takes the whole of a full health bar: at least half a heart of it is left. */
    public static double hit(double damage, double maxHealth) {
        return Math.max(1.0, Math.min(damage, maxHealth - 1.0));
    }

    /** The movement-speed value for a speed setting. */
    public static double attribute(double speed) {
        return Math.max(0.05, Math.min(1.0, speed * ATTRIBUTE_PER_SPEED));
    }

    /**
     * Whether to drop the Runner it is chasing for another one it has noticed: when it has lost the
     * first for too long, or the other is clearly closer.
     */
    public static boolean switches(boolean targetNoticed, long msSinceNoticed, int givesUpSeconds, double targetDistance, double otherDistance) {
        return !targetNoticed && msSinceNoticed > givesUpSeconds * 1000L || otherDistance + 4.0 < targetDistance;
    }
}
