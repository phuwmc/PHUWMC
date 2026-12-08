package com.phuwmc.core.challenges;

/**
 * Which jumps count. Flight, elytra, vehicles, ladders and liquids never do.
 * Both the jump event and the jump statistic use this, so one of them cannot
 * count a jump the other correctly ignored.
 */
public final class ChallengeJumps {

    private ChallengeJumps() {
    }

    public static boolean counts(boolean flying, boolean gliding, boolean vehicle, boolean climbing, boolean liquid) {
        return !flying && !gliding && !vehicle && !climbing && !liquid;
    }

    /**
     * The jump event and the jump statistic are one jump only when they land on the same
     * server tick or the next one. A later jump, even a few ticks later, counts again.
     */
    public static boolean firstOfPair(Integer previousTick, int nowTick) {
        if (previousTick == null) {
            return true;
        }
        int delta = nowTick - previousTick;
        return delta < 0 || delta > 1;
    }
}
