package com.phuwmc.core.challenges;

import java.util.Random;
import java.util.function.LongSupplier;

/**
 * When the next challenge may start. Waiting or running, never both.
 * Ticked once a second by the announcements task; this class does not schedule anything.
 */
public final class ChallengeClock {

    public enum Phase { WAITING, RUNNING }

    public enum Action { NONE, START, EXPIRE }

    private Phase phase = Phase.WAITING;
    private long nextAt;
    private long endsAt;
    private boolean armed;

    /** First wait after the module starts or reloads. A challenge that is already running is left alone. */
    public void arm(long now, long startDelayMs) {
        if (phase == Phase.RUNNING) {
            return;
        }
        phase = Phase.WAITING;
        nextAt = now + Math.max(0, startDelayMs);
        endsAt = 0;
        armed = true;
    }

    /**
     * @param canStart the automatic clock is allowed to open one (enough eligible players, feature enabled)
     * @param afterExpire quiet time, used only when this tick closes a challenge that ran out of time
     */
    public Action tick(long now, boolean canStart, long durationMs, LongSupplier afterExpire) {
        if (!armed) {
            return Action.NONE;
        }
        if (phase == Phase.RUNNING) {
            if (now >= endsAt) {
                phase = Phase.WAITING;
                nextAt = now + Math.max(0, afterExpire.getAsLong());
                endsAt = 0;
                return Action.EXPIRE;
            }
            return Action.NONE;
        }
        if (now < nextAt || !canStart) {
            return Action.NONE;
        }
        phase = Phase.RUNNING;
        endsAt = now + Math.max(0, durationMs);
        return Action.START;
    }

    /** A staff member started one now. */
    public void forceStart(long now, long durationMs) {
        phase = Phase.RUNNING;
        endsAt = now + Math.max(0, durationMs);
        armed = true;
    }

    /** A win or a staff stop. The next automatic start waits {@code delayMs}. */
    public void end(long now, long delayMs) {
        phase = Phase.WAITING;
        nextAt = now + Math.max(0, delayMs);
        endsAt = 0;
        armed = true;
    }

    public Phase phase() {
        return phase;
    }

    public long nextAt() {
        return nextAt;
    }

    public long endsAt() {
        return endsAt;
    }

    public boolean running() {
        return phase == Phase.RUNNING;
    }

    /** Inclusive. A max below min means min. */
    public static long between(long minInclusive, long maxInclusive, Random random) {
        if (maxInclusive <= minInclusive) {
            return minInclusive;
        }
        long span = maxInclusive - minInclusive + 1;
        if (span <= Integer.MAX_VALUE) {
            return minInclusive + random.nextInt((int) span);
        }
        return minInclusive + random.nextLong(span);
    }
}
