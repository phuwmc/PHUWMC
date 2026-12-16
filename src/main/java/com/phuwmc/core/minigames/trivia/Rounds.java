package com.phuwmc.core.minigames.trivia;

import org.bukkit.Material;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/** Trivia's choices, with no Minecraft in it: which question next, and the five blocks for it. */
final class Rounds {

    /** The questions asked lately on this server, so the next matches don't start with the same ones. */
    private static final Deque<String> RECENT = new ArrayDeque<>();
    private static final int REMEMBER = 40;

    private final List<TriviaGame.Question> bag = new ArrayList<>();
    private final List<TriviaGame.Question> all;
    private final Random random;

    Rounds(List<TriviaGame.Question> all, Random random) {
        this.all = all;
        this.random = random;
    }

    /** The next question: every question once, shuffled, before any comes round again; the lately asked last. */
    TriviaGame.Question next() {
        if (all.isEmpty()) {
            return null;
        }
        if (bag.isEmpty()) {
            List<TriviaGame.Question> fresh = new ArrayList<>(), stale = new ArrayList<>();
            for (TriviaGame.Question q : all) {
                (RECENT.contains(q.text()) ? stale : fresh).add(q);
            }
            Collections.shuffle(fresh, random);
            Collections.shuffle(stale, random);
            bag.addAll(fresh);
            bag.addAll(stale);
        }
        TriviaGame.Question q = bag.remove(0);
        synchronized (RECENT) {
            RECENT.remove(q.text());
            RECENT.addLast(q.text());
            while (RECENT.size() > REMEMBER) {
                RECENT.removeFirst();
            }
        }
        return q;
    }

    /** Five different blocks, the answer always one of them: its own wrong blocks first, then others from the pool. */
    static List<Material> choices(TriviaGame.Question q, List<Material> pool, Random random) {
        List<Material> out = new ArrayList<>();
        out.add(q.answer());
        List<Material> wrong = new ArrayList<>(q.wrong());
        Collections.shuffle(wrong, random);
        for (Material m : wrong) {
            if (out.size() < 5 && !out.contains(m)) {
                out.add(m);
            }
        }
        List<Material> others = new ArrayList<>(pool);
        Collections.shuffle(others, random);
        for (Material m : others) {
            if (out.size() < 5 && !out.contains(m)) {
                out.add(m);
            }
        }
        Collections.shuffle(out, random);
        return out;
    }

    /** How long a round's answer lasts: a second shorter every two rounds, down to the shortest. */
    static int answerSeconds(int first, int shortest, int round) {
        return Math.max(Math.min(first, shortest), first - (round - 1) / 2);
    }
}
