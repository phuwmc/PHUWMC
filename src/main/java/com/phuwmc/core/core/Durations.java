package com.phuwmc.core.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one duration format used by every PHUWMC command.
 *
 * <pre>
 * y   years   (365 days)        1y
 * m   months  (30 days)         1m
 * w   weeks                     3w
 * d   days                      2d
 * h   hours                     5h
 * min minutes                   30min
 * s   seconds                   45s
 * </pre>
 * Units combine in any order: 1w2d, 2d5h, 1h30min. "perm", "permanent" or "forever"
 * mean no end. "mo" is also accepted for months.
 */
public final class Durations {

    public static final long PERMANENT = -1;
    public static final long SECOND = 1000, MINUTE = 60 * SECOND, HOUR = 60 * MINUTE, DAY = 24 * HOUR,
            WEEK = 7 * DAY, MONTH = 30 * DAY, YEAR = 365 * DAY;
    /** Nothing longer than this (100 years) is accepted; use permanent instead. */
    public static final long MAX = 100 * YEAR;

    private static final Pattern PART = Pattern.compile("(\\d{1,9})(min|mins|mo|y|m|w|d|h|s)");

    private Durations() {
    }

    /**
     * @return milliseconds, {@link #PERMANENT}, or null if the text is not a duration
     */
    /**
     * For timers (announcements, intervals): like {@link #parse} but "m" means MINUTES,
     * so "10m" is ten minutes and "1h30m" an hour and a half. Never permanent.
     */
    public static Long parseInterval(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT).replaceAll("(\\d+)m(?![a-z])", "$1min");
        Long ms = parse(t);
        return ms == null || ms == PERMANENT ? null : ms;
    }

    public static Long parse(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.equals("perm") || t.equals("permanent") || t.equals("forever")) {
            return PERMANENT;
        }
        if (t.isEmpty()) {
            return null;
        }
        Matcher m = PART.matcher(t);
        long total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) {
                return null;
            }
            end = m.end();
            long n = Long.parseLong(m.group(1));
            long unit = switch (m.group(2)) {
                case "y" -> YEAR;
                case "m", "mo" -> MONTH;
                case "w" -> WEEK;
                case "d" -> DAY;
                case "h" -> HOUR;
                case "min", "mins" -> MINUTE;
                default -> SECOND;
            };
            if (n > MAX / unit) {
                return null;
            }
            total += n * unit;
            if (total > MAX) {
                return null;
            }
        }
        if (end != t.length() || total <= 0) {
            return null;
        }
        return total;
    }

    /** True if the text looks like a duration (so a command can tell it apart from the first word of a reason). */
    public static boolean isDuration(String text) {
        return parse(text) != null;
    }

    /** "12d 4h 32m"; under a minute "45s"; zero "0m". */
    public static String format(long millis) {
        if (millis == PERMANENT) {
            return "permanent";
        }
        long ms = Math.max(0, millis);
        if (ms < MINUTE) {
            return ms == 0 ? "0m" : Math.max(1, ms / SECOND) + "s";
        }
        long days = ms / DAY, hours = ms % DAY / HOUR, minutes = ms % HOUR / MINUTE;
        StringBuilder b = new StringBuilder();
        if (days > 0) {
            b.append(days).append("d ");
        }
        if (hours > 0 || days > 0) {
            b.append(hours).append("h ");
        }
        b.append(minutes).append('m');
        return b.toString();
    }

    /** A duration as written in commands, for limits in messages: 1d, 2w, 1h30min. */
    public static String formatShort(long millis) {
        if (millis == PERMANENT) {
            return "permanent";
        }
        StringBuilder b = new StringBuilder();
        long ms = millis;
        long[][] units = {{YEAR, 'y'}, {MONTH, 'm'}, {WEEK, 'w'}, {DAY, 'd'}, {HOUR, 'h'}};
        for (long[] u : units) {
            if (ms >= u[0]) {
                b.append(ms / u[0]).append((char) u[1]);
                ms %= u[0];
            }
        }
        if (ms >= MINUTE) {
            b.append(ms / MINUTE).append("min");
            ms %= MINUTE;
        }
        if (ms >= SECOND) {
            b.append(ms / SECOND).append('s');
        }
        return b.isEmpty() ? "0s" : b.toString();
    }
}
