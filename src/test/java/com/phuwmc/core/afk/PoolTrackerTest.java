package com.phuwmc.core.afk;

import org.junit.jupiter.api.Test;

import static com.phuwmc.core.afk.PoolTracker.Step.*;
import static org.junit.jupiter.api.Assertions.*;

/** The AFK Pool's anti-exploit rules: inside and idle are separate, and both must last a whole interval. */
class PoolTrackerTest {

    static final long S = 1000;
    // 45 s idle, 60 s interval, 45 s re-entry cooldown, 3 rewards per session.
    static final PoolTracker.Rules R = new PoolTracker.Rules(45 * S, 60 * S, 45 * S, 3);

    /** Runs one-second checks from {@code from} to {@code to} (inclusive) and counts rewards (paying each at once). */
    static int run(PoolTracker t, long from, long to, boolean inside, boolean blocked) {
        int rewards = 0;
        for (long now = from; now <= to; now += S) {
            if (t.update(now, inside, blocked, R) == REWARD) {
                rewards++;
                t.rewarded(true);
            }
        }
        return rewards;
    }

    @Test
    void beingInsideIsNotEnoughWithoutBeingIdle() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        assertEquals(ENTERED, t.update(0, true, false, R));
        // Input every 30 s (e.g. an autoclicker, jumping, tiny walks): never idle for 45 s, never paid.
        int rewards = 0;
        for (long now = S; now <= 3600 * S; now += S) {
            if (now % (30 * S) == 0) {
                t.input(now);
            }
            if (t.update(now, true, false, R) == REWARD) {
                rewards++;
                t.rewarded(true);
            }
        }
        assertEquals(0, rewards);
        assertFalse(t.eligible());
    }

    @Test
    void firstRewardNeedsIdleTimeThenAFullInterval() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        t.update(0, true, false, R);
        assertEquals(0, run(t, S, 44 * S, true, false));
        assertEquals(IDLE, t.update(45 * S, true, false, R));
        assertEquals(0, run(t, 46 * S, 104 * S, true, false));
        assertEquals(REWARD, t.update(105 * S, true, false, R));
        assertTrue(t.pending());
        // While the payout is being saved, no second reward even if the clock says so.
        assertEquals(0, run(t, 106 * S, 400 * S, true, false));
        t.rewarded(true);
        assertEquals(1, t.sessionRewards());
    }

    @Test
    void idleTimeOutsideThePoolDoesNotCount() {
        // Idle since t=0 somewhere else, drifts into the pool at t=1000 s: the idle clock starts at entry.
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        assertEquals(0, run(t, 0, 999 * S, false, false));
        assertEquals(ENTERED, t.update(1000 * S, true, false, R));
        assertNotEquals(IDLE, t.update(1001 * S, true, false, R));
        assertEquals(0, run(t, 1002 * S, 1044 * S, true, false));
        assertEquals(IDLE, t.update(1045 * S, true, false, R));
    }

    @Test
    void inputCancelsTheIntervalInProgress() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        t.update(0, true, false, R);
        run(t, S, 100 * S, true, false); // idle at 45, 55 s into the interval
        assertTrue(t.input(100 * S));    // reported as "paused"
        assertFalse(t.eligible());
        // 45 s idle again, then a whole 60 s interval: not before 205 s.
        assertEquals(0, run(t, 101 * S, 204 * S, true, false));
        assertEquals(REWARD, t.update(205 * S, true, false, R));
    }

    @Test
    void leavingStopsAtOnceAndReentryHasACooldown() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        t.update(0, true, false, R);
        run(t, S, 100 * S, true, false);
        assertEquals(LEFT, t.update(101 * S, false, false, R));
        assertFalse(t.eligible());
        assertEquals(COOLDOWN, t.update(102 * S, true, false, R));
        assertEquals(0, run(t, 103 * S, 145 * S, true, false)); // still cooling down, nothing counts
        assertFalse(t.inside());
        assertEquals(ENTERED, t.update(146 * S, true, false, R));
    }

    @Test
    void enterLeaveCyclingNeverPays() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        int rewards = 0;
        // In for 50 s, out for 50 s, for two hours.
        for (long now = 0; now <= 7200 * S; now += S) {
            boolean inside = (now / (50 * S)) % 2 == 0;
            if (t.update(now, inside, false, R) == REWARD) {
                rewards++;
                t.rewarded(true);
            }
        }
        assertEquals(0, rewards);
    }

    @Test
    void cooldownSurvivesARelog() {
        PoolTracker before = new PoolTracker(0, Long.MIN_VALUE);
        before.update(0, true, false, R);
        before.leave(10 * S); // logged out inside the pool
        PoolTracker after = new PoolTracker(20 * S, before.leftAt());
        assertEquals(COOLDOWN, after.update(20 * S, true, false, R));
        assertEquals(ENTERED, after.update(55 * S, true, false, R));
    }

    @Test
    void waterDriftStillPaysAndASwimStrokeDoesNot() {
        // Drift is no key at all: the idle player stays eligible and is paid on time.
        PoolTracker drift = new PoolTracker(0, Long.MIN_VALUE);
        drift.update(0, true, false, R);
        assertEquals(0, run(drift, S, 104 * S, true, false));
        assertEquals(REWARD, drift.update(105 * S, true, false, R));

        // A swim stroke (or any movement key) is input: the interval in progress is cancelled.
        PoolTracker swim = new PoolTracker(0, Long.MIN_VALUE);
        swim.update(0, true, false, R);
        run(swim, S, 80 * S, true, false);
        assertTrue(swim.input(80 * S));
        assertEquals(0, run(swim, 81 * S, 184 * S, true, false));
        assertEquals(REWARD, swim.update(185 * S, true, false, R));
    }

    @Test
    void vehiclesAndOtherBlocksPauseRewards() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        t.update(0, true, false, R);
        run(t, S, 100 * S, true, false);
        assertEquals(BLOCKED, t.update(101 * S, true, true, R));
        assertEquals(0, run(t, 102 * S, 1000 * S, true, true));
    }

    @Test
    void stayingBlockedTheWholeVisitPaysNothing() {
        // Creative, spectator, frozen and dead are this "blocked" flag (AfkPool.rewardsBlocked).
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        assertEquals(ENTERED, t.update(0, true, true, R));
        assertEquals(0, run(t, S, 3600 * S, true, true));
        // The block cancels the interval only. The idle clock is untouched, so someone who
        // was already still starts a new interval the moment the block lifts.
        assertEquals(IDLE, t.update(3601 * S, true, false, R));
        assertEquals(0, run(t, 3602 * S, 3660 * S, true, false));
        assertEquals(REWARD, t.update(3661 * S, true, false, R));
    }

    @Test
    void sessionAndDailyCaps() {
        PoolTracker t = new PoolTracker(0, Long.MIN_VALUE);
        t.update(0, true, false, R);
        int rewards = 0;
        boolean capTold = false;
        for (long now = S; now <= 3600 * S; now += S) {
            PoolTracker.Step step = t.update(now, true, false, R);
            if (step == REWARD) {
                rewards++;
                t.rewarded(true);
            }
            capTold |= step == SESSION_CAP;
        }
        assertEquals(3, rewards);
        assertTrue(capTold);

        PoolTracker d = new PoolTracker(0, Long.MIN_VALUE);
        d.update(0, true, false, R);
        long now = S;
        for (; now <= 105 * S; now += S) {
            if (d.update(now, true, false, R) == REWARD) {
                d.rewarded(false); // the database said: daily cap reached
            }
        }
        assertTrue(d.dayCapped());
        assertEquals(0, run(d, now, 1000 * S, true, false));
        d.newDay();
        assertFalse(d.dayCapped());
    }

    @Test
    void lookThresholdIgnoresJitterAndWrapsYaw() {
        assertFalse(PoolTracker.lookCounts(10, 0, 15, 3, 10));
        assertTrue(PoolTracker.lookCounts(10, 0, 25, 0, 10));
        assertTrue(PoolTracker.lookCounts(0, 0, 0, -12, 10));
        assertFalse(PoolTracker.lookCounts(359, 0, 2, 0, 10)); // 3 degrees across the wrap
        assertTrue(PoolTracker.lookCounts(-170, 0, 170, 0, 10)); // 20 degrees across the wrap
    }
}
