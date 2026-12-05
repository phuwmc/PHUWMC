package com.phuwmc.core.antispam;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The anti-spam rules, without any server code, so they can be tested directly.
 * One {@link History} per player; {@link #check} decides about one message.
 *
 * The rules are meant to stop spam without getting in the way of a normal conversation:
 * short replies ("ok", "lol"), quick back-and-forth and the occasional capital are fine.
 */
public final class SpamFilter {

    public enum Kind { COOLDOWN, DUPLICATE, FLOOD, REPEATED_CHARACTERS, CAPS, FORMATTING }

    /** Options from antispam.yml. Any check can be switched off. */
    public record Rules(boolean cooldownOn, boolean duplicatesOn, long duplicateWindowMs, int duplicateAllowed,
                        boolean floodOn, int floodMessages, long floodWindowMs,
                        boolean repeatsOn, int maxRun, boolean repeatsShorten,
                        boolean capsOn, int capsMinLength, int capsMaxPercent, boolean capsLowercase,
                        boolean formattingOn, int maxFormatting) {
    }

    /**
     * @param blocked  the rule that blocked it, or null if the message may be sent
     * @param message  the message to send (changed when a rule fixes it instead of blocking)
     * @param waitMs   for COOLDOWN, how long until they may talk again
     */
    public record Verdict(Kind blocked, String message, long waitMs) {
        public boolean allowed() {
            return blocked == null;
        }
    }

    /** Recent messages of one player. Not thread-safe: synchronise on it. */
    public static final class History {
        long lastSent = Long.MIN_VALUE / 2;
        final Deque<long[]> times = new ArrayDeque<>();
        final Deque<Recent> recent = new ArrayDeque<>();
        /** Blocked messages, for auto-mute. */
        final Deque<Long> blocks = new ArrayDeque<>();
    }

    private record Recent(long time, String normalized) {
    }

    /** Messages shorter than this (letters and digits) are never treated as duplicates. */
    public static final int DUPLICATE_MIN_LENGTH = 4;

    private static final Pattern FORMAT = Pattern.compile("<[^<>]{1,64}>|[&§][0-9a-fk-orx#]", Pattern.CASE_INSENSITIVE);

    private SpamFilter() {
    }

    /**
     * Decides about one message and, if it is allowed, remembers it.
     *
     * @param cooldownMs this player's cooldown (from their rank); 0 = none
     */
    public static Verdict check(History h, String raw, long now, long cooldownMs, Rules r) {
        String message = raw;
        if (r.cooldownOn() && cooldownMs > 0 && now - h.lastSent < cooldownMs) {
            return new Verdict(Kind.COOLDOWN, message, cooldownMs - (now - h.lastSent));
        }
        if (r.floodOn()) {
            while (!h.times.isEmpty() && now - h.times.peekFirst()[0] > r.floodWindowMs()) {
                h.times.pollFirst();
            }
            if (h.times.size() >= r.floodMessages()) {
                return new Verdict(Kind.FLOOD, message, 0);
            }
        }
        if (r.formattingOn() && countFormatting(message) > r.maxFormatting()) {
            return new Verdict(Kind.FORMATTING, message, 0);
        }
        if (r.repeatsOn()) {
            String shortened = shortenRuns(message, r.maxRun());
            if (!shortened.equals(message)) {
                if (!r.repeatsShorten()) {
                    return new Verdict(Kind.REPEATED_CHARACTERS, message, 0);
                }
                message = shortened;
            }
        }
        if (r.capsOn() && tooManyCaps(message, r.capsMinLength(), r.capsMaxPercent())) {
            if (!r.capsLowercase()) {
                return new Verdict(Kind.CAPS, message, 0);
            }
            message = message.toLowerCase(Locale.ROOT);
        }
        String normalized = normalize(message);
        // Very short replies ("ok", "lol", "ty") may repeat: that's conversation, not spam.
        if (r.duplicatesOn() && normalized.length() >= DUPLICATE_MIN_LENGTH) {
            while (!h.recent.isEmpty() && now - h.recent.peekFirst().time() > r.duplicateWindowMs()) {
                h.recent.pollFirst();
            }
            int same = 0;
            for (Recent past : h.recent) {
                if (past.normalized().equals(normalized)) {
                    same++;
                }
            }
            if (same >= r.duplicateAllowed()) {
                return new Verdict(Kind.DUPLICATE, message, 0);
            }
        }
        // Allowed: remember it.
        h.lastSent = now;
        h.times.addLast(new long[]{now});
        h.recent.addLast(new Recent(now, normalized));
        while (h.recent.size() > 20) {
            h.recent.pollFirst();
        }
        return new Verdict(null, message, 0);
    }

    /** Records a blocked message and returns how many were blocked within the window (for auto-mute). */
    public static int recordBlock(History h, long now, long windowMs) {
        h.blocks.addLast(now);
        while (!h.blocks.isEmpty() && now - h.blocks.peekFirst() > windowMs) {
            h.blocks.pollFirst();
        }
        return h.blocks.size();
    }

    public static void clearBlocks(History h) {
        h.blocks.clear();
    }

    /**
     * What makes two messages "the same": case, spaces, punctuation and stretched letters
     * don't matter, so "Hello!!", "hello" and "HELLOOOO" are duplicates.
     */
    public static String normalize(String message) {
        StringBuilder out = new StringBuilder(message.length());
        int last = -1;
        for (int i = 0; i < message.length(); ) {
            int cp = message.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetterOrDigit(cp)) {
                continue;
            }
            cp = Character.toLowerCase(cp);
            if (cp != last) {
                out.appendCodePoint(cp);
            }
            last = cp;
        }
        return out.toString();
    }

    /** Shortens any run of the same character longer than max ("heyyyyyyy" with max 3 -> "heyyy"). */
    public static String shortenRuns(String message, int max) {
        StringBuilder out = new StringBuilder(message.length());
        int last = -1;
        int run = 0;
        for (int i = 0; i < message.length(); ) {
            int cp = message.codePointAt(i);
            i += Character.charCount(cp);
            int key = Character.toLowerCase(cp);
            run = key == last ? run + 1 : 1;
            last = key;
            // Numbers ("1000000") and spaces are never changed.
            if (run <= max || cp == ' ' || Character.isDigit(cp)) {
                out.appendCodePoint(cp);
            }
        }
        return out.toString();
    }

    static boolean tooManyCaps(String message, int minLetters, int maxPercent) {
        int letters = 0, upper = 0;
        for (int i = 0; i < message.length(); ) {
            int cp = message.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.isUpperCase(cp)) {
                    upper++;
                }
            }
        }
        return letters >= minLetters && upper * 100 > letters * maxPercent;
    }

    /** Colour codes and tags in a message ("&c", "<bold>"). */
    static int countFormatting(String message) {
        Matcher m = FORMAT.matcher(message);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}
