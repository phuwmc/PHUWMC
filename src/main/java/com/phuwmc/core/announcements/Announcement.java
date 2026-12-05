package com.phuwmc.core.announcements;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Durations;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One announcement from announcements.yml, already checked. Plain data (no server objects),
 * so the same shape can be read from and written to by a future Creator Studio editor.
 *
 * @param mode     rotate (in order), random, or fixed (always the first message)
 * @param style    a style from messages.yml, or null for the file's default style
 * @param spacing  empty line above and below; null = the file's default
 */
public record Announcement(String id, boolean enabled, long intervalMs, Mode mode, List<String> messages, String style,
                           Boolean spacing, String permission, List<String> worlds) {

    public enum Mode { ROTATE, RANDOM, FIXED }

    /** Shortest interval allowed, so a typo can't flood the chat. */
    public static final long MIN_INTERVAL = 10 * Durations.SECOND;

    /** Reads every announcement under "announcements", skipping (and explaining) broken ones. */
    static List<Announcement> readAll(Cfg c, Map<String, Boolean> knownStyles) {
        List<Announcement> out = new ArrayList<>();
        ConfigurationSection all = c.user().getConfigurationSection("announcements");
        if (all == null) {
            if (c.user().isSet("announcements")) {
                c.warn("announcements should be a list of named announcements. None are running.");
            }
            return out;
        }
        for (String id : all.getKeys(false)) {
            String where = "announcements." + id;
            ConfigurationSection a = all.getConfigurationSection(id);
            if (a == null) {
                c.warn(where + " should have interval and messages. Skipped.");
                continue;
            }
            if (!id.matches("[A-Za-z0-9_-]{1,32}")) {
                c.warn(where + ": names use letters, numbers, - and _ (up to 32). Skipped.");
                continue;
            }
            Long interval = Durations.parseInterval(a.getString("interval", ""));
            if (interval == null) {
                c.warn(where + ".interval '" + a.getString("interval", "") + "' isn't a time like 30s, 10m or 1h. Skipped.");
                continue;
            }
            if (interval < MIN_INTERVAL) {
                c.warn(where + ".interval is under 10 seconds. Using 10s.");
                interval = MIN_INTERVAL;
            }
            List<String> messages = new ArrayList<>();
            List<String> raw = Cfg.linesFrom(a, "messages");
            if (raw != null) {
                for (String m : raw) {
                    String cleaned = clean(m);
                    if (!cleaned.isEmpty()) {
                        messages.add(cleaned);
                    }
                }
            }
            if (messages.isEmpty()) {
                c.warn(where + " has no messages. Skipped.");
                continue;
            }
            Mode mode;
            String modeName = a.getString("mode", "rotate").toLowerCase(Locale.ROOT);
            switch (modeName) {
                case "rotate", "rotating", "cycle" -> mode = Mode.ROTATE;
                case "random" -> mode = Mode.RANDOM;
                case "fixed", "single" -> mode = Mode.FIXED;
                default -> {
                    c.warn(where + ".mode '" + modeName + "' should be rotate, random or fixed. Using rotate.");
                    mode = Mode.ROTATE;
                }
            }
            String style = a.getString("style", null);
            if (style != null && !knownStyles.containsKey(style.toLowerCase(Locale.ROOT))) {
                c.warn(where + ".style '" + style + "' isn't in messages.yml's styles. Using the default.");
                style = null;
            }
            if (a.isSet("enabled") && !a.isBoolean("enabled")) {
                c.warn(where + ".enabled should be true or false. Using true.");
            }
            out.add(new Announcement(id, !a.isBoolean("enabled") || a.getBoolean("enabled"), interval, mode,
                    List.copyOf(messages), style, a.isBoolean("spacing") ? a.getBoolean("spacing") : null,
                    a.getString("permission", ""), List.copyOf(a.getStringList("worlds"))));
        }
        return out;
    }

    /** Removes empty lines at the start and end (from YAML's | blocks), keeping blank lines inside. */
    static String clean(String message) {
        String m = message.replace("\r", "");
        while (m.startsWith("\n") || (m.contains("\n") && m.substring(0, m.indexOf('\n')).isBlank())) {
            m = m.substring(m.indexOf('\n') + 1);
        }
        while (m.endsWith("\n")) {
            m = m.substring(0, m.length() - 1);
        }
        int last = m.lastIndexOf('\n');
        while (last >= 0 && m.substring(last + 1).isBlank()) {
            m = m.substring(0, last);
            last = m.lastIndexOf('\n');
        }
        return m.isBlank() ? "" : m;
    }
}
