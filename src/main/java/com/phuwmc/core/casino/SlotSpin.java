package com.phuwmc.core.casino;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * One spin of the slot machine, worked out in full before anything is shown: whether it wins, the
 * symbol each reel stops on, and every step of every reel. The animation only plays this back, so
 * nothing a player does (closing the menu, clicking, leaving) can change the result.
 * <p>
 * Each reel is a strip of symbols scrolling down through a window of three rows (top, middle =
 * the pay line, bottom). It steps quickly at first, then slower and slower, and stops with the
 * planned symbol on the pay line. Reels stop left to right.
 */
final class SlotSpin {

    static final int REELS = 3;

    /** How the spin moves, in server ticks. */
    record Timing(int firstStop, int gap, int fastStep, int slowStep) {
        Timing {
            firstStop = Math.max(5, firstStop);
            gap = Math.max(0, gap);
            fastStep = Math.max(1, fastStep);
            slowStep = Math.max(fastStep, slowStep);
        }
    }

    final boolean win;
    /** The symbol on the pay line of each reel when it stops. */
    final int[] result = new int[REELS];
    /** Each reel's strip of symbols (index into the symbol list). */
    final int[][] strips = new int[REELS][];
    /** For each reel, the tick (counted from the start) of each of its steps. */
    final int[][] steps = new int[REELS][];

    private SlotSpin(boolean win) {
        this.win = win;
    }

    /**
     * Decides and plans a spin. {@code winChance} 0..1 decides the result; {@code symbols} is how
     * many different symbols the reels show (at least 2).
     */
    static SlotSpin plan(double winChance, int symbols, Timing timing, Random random) {
        boolean win = random.nextDouble() < winChance;
        return plan(win, symbols, timing, random);
    }

    static SlotSpin plan(boolean win, int symbols, Timing timing, Random random) {
        if (symbols < 2) {
            throw new IllegalArgumentException("a slot machine needs at least 2 symbols");
        }
        SlotSpin s = new SlotSpin(win);
        if (win) {
            int sym = random.nextInt(symbols);
            for (int i = 0; i < REELS; i++) {
                s.result[i] = sym;
            }
        } else {
            // A loss: never three the same. Often the first two match, so the last reel is the tense one.
            s.result[0] = random.nextInt(symbols);
            s.result[1] = random.nextDouble() < 0.4 ? s.result[0] : random.nextInt(symbols);
            if (s.result[1] == s.result[0]) {
                s.result[2] = other(s.result[0], symbols, random);
            } else {
                s.result[2] = random.nextInt(symbols);
            }
        }
        for (int i = 0; i < REELS; i++) {
            s.steps[i] = stepTicks(timing.firstStop() + i * timing.gap(), timing.fastStep(), timing.slowStep());
            int n = s.steps[i].length;
            int[] strip = new int[n + 3];
            for (int k = 0; k < strip.length; k++) {
                strip[k] = k == 0 ? random.nextInt(symbols) : other(strip[k - 1], symbols, random);
            }
            // Stops with the planned symbol in the middle, and different ones above and below it.
            strip[n + 1] = s.result[i];
            strip[n] = other(s.result[i], symbols, random);
            strip[n + 2] = other(s.result[i], symbols, random);
            if (n > 0 && strip[n - 1] == strip[n]) {
                strip[n - 1] = other3(strip[n], strip[n - 2 >= 0 ? n - 2 : n], symbols, random);
            }
            s.strips[i] = strip;
        }
        return s;
    }

    private static int other(int not, int symbols, Random random) {
        int v = random.nextInt(symbols - 1);
        return v >= not ? v + 1 : v;
    }

    private static int other3(int not1, int not2, int symbols, Random random) {
        for (int tries = 0; tries < 20; tries++) {
            int v = random.nextInt(symbols);
            if (v != not1 && v != not2) {
                return v;
            }
        }
        return other(not1, symbols, random);
    }

    /** The ticks of a reel's steps: every {@code fast} ticks at first, slowing to every {@code slow}, the last at about {@code duration}. */
    static int[] stepTicks(int duration, int fast, int slow) {
        List<Double> raw = new ArrayList<>();
        double t = 0;
        while (t < duration) {
            double progress = Math.min(1, t / duration);
            t += fast + (slow - fast) * progress * progress * progress;
            raw.add(t);
        }
        // Stretched a little so the last step lands exactly on the stop.
        double scale = duration / raw.get(raw.size() - 1);
        int[] a = new int[raw.size()];
        int last = 0;
        for (int i = 0; i < a.length; i++) {
            a[i] = Math.max(last + 1, (int) Math.round(raw.get(i) * scale));
            last = a[i];
        }
        return a;
    }

    /** How many steps a reel has made by this tick. */
    int stepsDone(int reel, int tick) {
        int[] st = steps[reel];
        int n = 0;
        while (n < st.length && st[n] <= tick) {
            n++;
        }
        return n;
    }

    boolean stopped(int reel, int tick) {
        return stepsDone(reel, tick) >= steps[reel].length;
    }

    /** The tick the last reel stops. */
    int lastStop() {
        int t = 0;
        for (int[] st : steps) {
            t = Math.max(t, st[st.length - 1]);
        }
        return t;
    }

    /** The symbol on the pay line of a reel at this tick. */
    int plan_middle(int reel, int tick) {
        return window(reel, stepsDone(reel, tick))[1];
    }

    /** The symbols a reel shows after this many steps: top, middle (the pay line), bottom. Symbols move down. */
    int[] window(int reel, int stepsDone) {
        int[] strip = strips[reel];
        int s = Math.min(stepsDone, steps[reel].length);
        return new int[]{strip[s + 2], strip[s + 1], strip[s]};
    }
}
