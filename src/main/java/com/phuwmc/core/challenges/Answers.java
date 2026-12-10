package com.phuwmc.core.challenges;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Compares what a player typed with a question's accepted answers, forgiving the things that
 * shouldn't lose someone a challenge: capitals, spaces at the ends or doubled in the middle, a
 * full stop or question mark at the end, quotes around it, and "120.0" or "1,000" for a number.
 */
public final class Answers {

    private Answers() {
    }

    /** The form answers are compared in. Empty when there is nothing left to compare. */
    public static String normalise(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        // Quotes around it and punctuation after it, in whatever order they were typed: "The End"! or 'the end.'
        String before;
        do {
            before = s;
            s = s.replaceAll("^[\"'`“”‘’]+|[\"'`“”‘’]+$", "").strip();
            s = s.replaceAll("[.!?]+$", "").strip();
        } while (!s.equals(before));
        // Numbers: 1,000 = 1000, 120.0 = 120, +5 = 5.
        if (s.matches("[+-]?[0-9][0-9,]*(\\.[0-9]+)?")) {
            s = s.replace(",", "");
            if (s.startsWith("+")) {
                s = s.substring(1);
            }
            if (s.contains(".")) {
                s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
            }
        }
        return s;
    }

    /** Every accepted answer in its compared form, in the order given, without blanks or repeats. */
    public static Set<String> accepted(Collection<String> answers) {
        Set<String> out = new LinkedHashSet<>();
        for (String a : answers) {
            String n = normalise(a);
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    /** True when the message is one of the accepted answers. Commands never are. */
    public static boolean correct(String message, Set<String> accepted) {
        if (message == null || message.stripLeading().startsWith("/")) {
            return false;
        }
        String n = normalise(message);
        return !n.isEmpty() && accepted.contains(n);
    }
}
