package com.phuwmc.core.afk;

/**
 * The AFK Pool's per-player rules, as plain logic (no server), so they can be unit tested.
 *
 * Two separate conditions must both hold for a whole reward interval:
 * <ul>
 *   <li><b>inside</b>: the player is in the pool area (fed in by the caller every check), and</li>
 *   <li><b>idle</b>: no real input (keys, looking around, clicks, chat...) for {@code afkAfterMs},
 *       counted from the later of their last input and when they entered the pool.</li>
 * </ul>
 * Leaving, real input or anything that blocks rewards (a vehicle, creative mode...) resets the
 * interval at once; nothing is paid for part of an interval and nothing is paid on entry.
 * After leaving, entering again only counts once the re-entry cooldown has passed.
 * One reward can be in flight at a time ({@link #pending}).
 */
public final class PoolTracker {

    /** What the pool settings say. Times in milliseconds; caps of 0 mean no limit. */
    public record Rules(long afkAfterMs, long intervalMs, long reentryCooldownMs, int maxPerSession) {
    }

    /** What changed on this check (at most one thing is reported). */
    public enum Step { NONE, ENTERED, COOLDOWN, LEFT, IDLE, PAUSED, BLOCKED, REWARD, SESSION_CAP }

    private boolean inside;
    private long enteredAt;
    /** When the player last left (or logged out while inside); Long.MIN_VALUE = never. */
    private long leftAt;
    private long lastInput;
    /** Start of the current reward interval while eligible, or -1. */
    private long intervalStart = -1;
    private int sessionRewards;
    private boolean pending;
    private boolean cooldownTold;
    private boolean capTold;
    private boolean dayCapped;

    public PoolTracker(long now, long leftAt) {
        this.lastInput = now;
        this.leftAt = leftAt;
    }

    /** Real player input: resets the idle clock and cancels the interval in progress. */
    public boolean input(long now) {
        lastInput = now;
        if (intervalStart >= 0) {
            intervalStart = -1;
            return inside;
        }
        return false;
    }

    /**
     * One check.
     *
     * @param insideNow whether the player is in the pool area now
     * @param blocked   a reason rewards can't run right now (vehicle, game mode, dead, frozen, no permission)
     */
    public Step update(long now, boolean insideNow, boolean blocked, Rules rules) {
        if (!inside) {
            if (!insideNow) {
                cooldownTold = false;
                return Step.NONE;
            }
            if (leftAt != Long.MIN_VALUE && now - leftAt < rules.reentryCooldownMs()) {
                if (cooldownTold) {
                    return Step.NONE;
                }
                cooldownTold = true;
                return Step.COOLDOWN;
            }
            inside = true;
            enteredAt = now;
            intervalStart = -1;
            cooldownTold = false;
            return Step.ENTERED;
        }
        if (!insideNow) {
            leave(now);
            return Step.LEFT;
        }
        if (blocked) {
            boolean was = intervalStart >= 0;
            intervalStart = -1;
            return was ? Step.BLOCKED : Step.NONE;
        }
        if (dayCapped) {
            intervalStart = -1;
            return Step.NONE;
        }
        if (rules.maxPerSession() > 0 && sessionRewards >= rules.maxPerSession()) {
            intervalStart = -1;
            if (capTold) {
                return Step.NONE;
            }
            capTold = true;
            return Step.SESSION_CAP;
        }
        long idleFrom = Math.max(lastInput, enteredAt);
        if (now - idleFrom < rules.afkAfterMs()) {
            return Step.NONE;
        }
        if (intervalStart < 0) {
            intervalStart = now;
            return Step.IDLE;
        }
        if (!pending && now - intervalStart >= rules.intervalMs()) {
            // The next interval starts now, before the payout is even saved: never paid twice.
            intervalStart = now;
            pending = true;
            return Step.REWARD;
        }
        return Step.NONE;
    }

    /** Leaving the area (or logging out while inside). */
    public void leave(long now) {
        if (inside) {
            leftAt = now;
        }
        inside = false;
        intervalStart = -1;
    }

    /** The payout finished: {@code paid} false when the daily cap stopped it. */
    public void rewarded(boolean paid) {
        pending = false;
        if (paid) {
            sessionRewards++;
        } else {
            dayCapped = true;
        }
    }

    /** A new day started: the daily cap no longer applies. */
    public void newDay() {
        dayCapped = false;
    }

    public boolean inside() {
        return inside;
    }

    public boolean eligible() {
        return inside && intervalStart >= 0;
    }

    public boolean pending() {
        return pending;
    }

    public boolean dayCapped() {
        return dayCapped;
    }

    public int sessionRewards() {
        return sessionRewards;
    }

    public long leftAt() {
        return leftAt;
    }

    /** Milliseconds until the next reward, or -1 when not counting. */
    public long untilReward(long now, Rules rules) {
        return intervalStart < 0 ? -1 : Math.max(0, rules.intervalMs() - (now - intervalStart));
    }

    /** True when a look change of this many degrees counts as real input (yaw wraps around). */
    public static boolean lookCounts(float yawFrom, float pitchFrom, float yawTo, float pitchTo, double thresholdDegrees) {
        double dy = Math.abs(((yawTo - yawFrom) % 360 + 540) % 360 - 180);
        double dp = Math.abs(pitchTo - pitchFrom);
        return Math.max(dy, dp) >= thresholdDegrees;
    }
}
