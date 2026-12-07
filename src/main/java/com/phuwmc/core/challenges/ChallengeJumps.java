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

    /** The jump event and the jump statistic are one jump when they arrive inside this window. */
    public static boolean firstOfPair(Long previousMs, long nowMs, long windowMs) {
        return previousMs == null || nowMs - previousMs >= windowMs;
    }
}
