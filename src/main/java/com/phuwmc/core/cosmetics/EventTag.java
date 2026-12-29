package com.phuwmc.core.cosmetics;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A tag players earn by themselves (cosmetics.yml, tags.earned). One of five sorts: for the first so many players, for being
 * online in a stretch of days (once, or every year), for a login streak, for being the best in a game, or for boosting the
 * Discord server. The first two are kept for good; the others are lost again.
 *
 * @param group     the heading it belongs under, such as "Seasonal"
 * @param first     how many players it is for, in the order they first joined; 0 = not that sort
 * @param from      the first day that counts; null = not that sort
 * @param until     the last day that counts; null = it goes on
 * @param streak    how many days in a row; 0 = not that sort
 * @param booster   for who boosts the Discord server with a linked account; the bot of the Network Studio gives and takes it
 * @param champion  how many wins the player at the top of the leaderboard needs at least; 0 = not that sort
 */
public record EventTag(String id, String name, String group, String text, String colour, String icon, String about, ZoneId zone,
                       int first, Day from, Day until, int streak, int champion, boolean booster) {

    /** The keys of these tags start with this. */
    static final String KEY = "event-";

    /** A day of one year, or of every year (year 0): a date, or so many days from Easter Sunday. */
    record Day(int year, int month, int day, boolean easter, int offset) {

        private static final Pattern DATE = Pattern.compile("(?:(\\d{4})-)?(\\d{1,2})-(\\d{1,2})"), EASTER = Pattern.compile("easter(?:([+-])(\\d{1,2}))?");

        static Day parse(String text) {
            Matcher m = EASTER.matcher(text.toLowerCase(Locale.ROOT).replace(" ", ""));
            if (m.matches()) {
                return new Day(0, 0, 0, true, m.group(1) == null ? 0 : Integer.parseInt(m.group(1) + m.group(2)));
            }
            m = DATE.matcher(text);
            if (!m.matches()) {
                throw new DateTimeException(text);
            }
            Day d = new Day(m.group(1) == null ? 0 : Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), false, 0);
            LocalDate.of(d.year == 0 ? 2028 : d.year, d.month, d.day); // a day there is (2028 has a 29 February)
            return d;
        }

        LocalDate in(int y) {
            return easter ? easterSunday(y).plusDays(offset) : LocalDate.of(year == 0 ? y : year, month, Math.min(day, YearMonth.of(year == 0 ? y : year, month).lengthOfMonth()));
        }
    }

    /** Easter Sunday of the western churches. */
    static LocalDate easterSunday(int y) {
        int a = y % 19, b = y / 100, c = y % 100, h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30, l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7;
        int n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114;
        return LocalDate.of(y, n / 31, n % 31 + 1);
    }

    static List<EventTag> readAll(Cfg c) {
        ZoneId zone;
        try {
            zone = ZoneId.of(c.string("tags.timezone").trim());
        } catch (DateTimeException e) {
            c.warn("tags.timezone is not a time zone like Australia/Brisbane. Using that one.");
            zone = ZoneId.of("Australia/Brisbane");
        }
        ConfigurationSection all = c.section("tags.earned") != null ? c.section("tags.earned") : c.bundledSection("tags.earned");
        List<EventTag> out = new ArrayList<>();
        for (String key : all == null ? List.<String>of() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(key);
            String id = key.toLowerCase(Locale.ROOT), where = "tags.earned." + key;
            if (s == null || !id.matches("[a-z0-9-]{1,32}")) {
                c.warn(where + " should be a section (ids: a-z, 0-9 and -). Skipped.");
                continue;
            }
            int first = Math.max(0, s.getInt("first-players", 0)), streak = Math.max(0, s.getInt("streak-days", 0)), champion = Math.max(0, s.getInt("champion-wins", 0));
            boolean booster = s.getBoolean("discord-booster", false);
            Day from, until;
            try {
                from = day(s, "played-from");
                until = day(s, "played-until");
            } catch (DateTimeException e) {
                c.warn(where + ": a day is written 2026-12-31, 12-31 (every year) or easter-7 (days before Easter Sunday). Skipped.");
                continue;
            }
            if ((first > 0 ? 1 : 0) + (from != null ? 1 : 0) + (streak > 0 ? 1 : 0) + (champion > 0 ? 1 : 0) + (booster ? 1 : 0) != 1 || from != null && until != null && (from.year == 0) != (until.year == 0)
                    || from != null && until != null && from.year > 0 && until.in(0).isBefore(from.in(0)) || from != null && until == null && from.year == 0) {
                c.warn(where + " needs one of first-players, played-from (with played-until), streak-days, champion-wins and discord-booster. Skipped.");
                continue;
            }
            String name = s.getString("name", key), colour = s.getString("colour", "#FFFFFF").trim();
            if (!colour.matches("#[0-9a-fA-F]{6}")) {
                c.warn(where + ".colour is not a colour like #FFAA00. It is white.");
                colour = "#FFFFFF";
            }
            out.add(new EventTag(id, name, s.getString("group", ""), s.getString("text", name), colour, s.getString("icon", "NAME_TAG"), s.getString("about", ""), zone, first, from, until, streak, champion, booster));
        }
        return List.copyOf(out);
    }

    private static Day day(ConfigurationSection s, String key) {
        Object value = s.get(key);
        // YAML reads a day without quotes as a date, at midnight UTC.
        String text = value instanceof java.util.Date d ? LocalDate.ofInstant(d.toInstant(), java.time.ZoneOffset.UTC).toString() : value == null ? "" : String.valueOf(value).trim();
        return text.isEmpty() ? null : Day.parse(text);
    }

    /** The stretch of days that is on at this moment, or else the last one there was: {first moment, first moment after it}. */
    long[] window(long now) {
        int y = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).getYear();
        LocalDate start = from.in(y);
        if (from.year == 0 && start.atStartOfDay(zone).toInstant().toEpochMilli() > now) {
            start = from.in(--y);
        }
        LocalDate end = until == null ? null : until.in(y);
        if (end != null && end.isBefore(start)) {
            end = until.in(y + 1); // over New Year
        }
        return new long[]{start.atStartOfDay(zone).toInstant().toEpochMilli(), end == null ? Long.MAX_VALUE : end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()};
    }

    /** Whether someone who is online at this moment earns it for being there now. */
    boolean open(long now) {
        long[] w = from == null ? new long[2] : window(now);
        return now >= w[0] && now < w[1];
    }

    /** Whether its days are over for good. */
    boolean over(long now) {
        return from != null && from.year > 0 && until != null && now >= window(now)[1];
    }

    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH), DAY_OF_YEAR = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    /** How to get it, in words. Days of every year are those that are on now, or the next ones. */
    String when(long now) {
        if (first > 0) {
            return "Be one of the first " + first + " players";
        }
        if (streak > 0) {
            return "Come online " + streak + " days in a row";
        }
        if (champion > 0) {
            return "Be #1 on the leaderboard for the most wins (at least " + champion + ")";
        }
        if (booster) {
            return "Boost our Discord server (/discord link first)";
        }
        LocalDate today = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone);
        if (until == null) {
            return today.isBefore(from.in(0)) ? "Play from " + DAY_OF_YEAR.format(from.in(0)) : "Play on the server now";
        }
        int y = today.getYear();
        LocalDate start = from.in(y), end = until.in(y);
        if (from.year == 0) {
            if (open(now)) {
                long[] w = window(now);
                start = LocalDate.ofInstant(Instant.ofEpochMilli(w[0]), zone);
                end = LocalDate.ofInstant(Instant.ofEpochMilli(w[1] - 1), zone);
            } else if (start.isBefore(today)) {
                start = from.in(++y);
                end = until.in(y);
            }
            if (end.isBefore(start)) {
                end = until.in(y + 1);
            }
        }
        var form = from.year == 0 ? DAY : DAY_OF_YEAR;
        return "Play from " + form.format(start) + " to " + form.format(end);
    }

    /** A streak ends and a champion is beaten: then the tag is gone. */
    boolean canBeLost() {
        return streak > 0 || champion > 0 || booster;
    }

    /** The reward_flags row of who has it. */
    String flag() {
        return CosmeticsModule.owned(CosmeticsSettings.Kind.TAG, KEY + id);
    }

    Made made() {
        return new Made("tag", KEY + id, name, icon, 0, "gift", about.isBlank() ? List.of() : List.of(about), null, null, text, List.of(colour), false, "both");
    }
}
