package com.phuwmc.core.cosmetics;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A tag for having been there (cosmetics.yml, tags.earned): for the first so many players of the server, or for everyone
 * who came online in a stretch of days. Given by itself, kept for good. Times are epoch ms.
 *
 * @param first how many players it is for, in the order they first joined; 0 = not that kind
 * @param from  the first moment that counts; 0 = not that kind
 * @param until the first moment that counts no more; Long.MAX_VALUE while no end is set
 */
public record EventTag(String id, String name, String text, String colour, String icon, String about, int first, long from, long until) {

    /** The keys of these tags start with this. */
    static final String KEY = "event-";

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
            int first = Math.max(0, s.getInt("first-players", 0));
            long from = day(c, s, where, "played-from", zone, 0), until = day(c, s, where, "played-until", zone, 1);
            until = until == 0 ? Long.MAX_VALUE : until;
            if (from < 0 || until < 0 || first == 0 && from == 0 || until <= from) {
                c.warn(where + " needs first-players, or played-from and perhaps played-until (days like 2026-12-31). Skipped.");
                continue;
            }
            String name = s.getString("name", key), colour = s.getString("colour", "#FFFFFF").trim();
            if (!colour.matches("#[0-9a-fA-F]{6}")) {
                c.warn(where + ".colour is not a colour like #FFAA00. It is white.");
                colour = "#FFFFFF";
            }
            out.add(new EventTag(id, name, s.getString("text", name), colour, s.getString("icon", "NAME_TAG"), s.getString("about", ""), first, first > 0 ? 0 : from, until));
        }
        return List.copyOf(out);
    }

    /** The start of the day that is written there, plus some days. 0 when nothing is, -1 when it is not a day. */
    private static long day(Cfg c, ConfigurationSection s, String where, String key, ZoneId zone, int plus) {
        Object value = s.get(key);
        // YAML reads a day without quotes as a date, at midnight UTC.
        String text = value instanceof java.util.Date d ? LocalDate.ofInstant(d.toInstant(), java.time.ZoneOffset.UTC).toString() : value == null ? "" : String.valueOf(value).trim();
        if (text.isEmpty()) {
            return 0;
        }
        try {
            return LocalDate.parse(text).plusDays(plus).atStartOfDay(zone).toInstant().toEpochMilli();
        } catch (DateTimeException e) {
            c.warn(where + "." + key + ": \"" + text + "\" is not a day like 2026-12-31.");
            return -1;
        }
    }

    /** Whether someone who is online at this moment earns it for being there now. */
    boolean open(long now) {
        return from > 0 && now >= from && now < until;
    }

    /** The reward_flags row of who has it. */
    String flag() {
        return CosmeticsModule.owned(CosmeticsSettings.Kind.TAG, KEY + id);
    }

    Made made() {
        return new Made("tag", KEY + id, name, icon, 0, "gift", about.isBlank() ? List.of() : List.of(about), null, null, text, List.of(colour), false, "both");
    }
}
