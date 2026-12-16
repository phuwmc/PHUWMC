package com.phuwmc.core.core;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Validated reads from a user's config file. A missing or wrongly typed value
 * falls back to the value in the bundled file and produces a clear warning,
 * so a typo never stops a module from working.
 *
 * Map-like sections (ranks, holograms, MOTDs) are read from the user's file
 * only, so deleting an entry really deletes it.
 */
public final class Cfg {

    private final String file;
    private final YamlConfiguration user;
    private final YamlConfiguration bundled;
    private final Consumer<String> warnings;

    public Cfg(String file, YamlConfiguration user, YamlConfiguration bundled, Consumer<String> warnings) {
        this.file = file;
        this.user = user;
        this.bundled = bundled;
        this.warnings = warnings;
    }

    public YamlConfiguration user() {
        return user;
    }

    /** The built-in copy of this file (for defaults of new settings). */
    public YamlConfiguration bundled() {
        return bundled;
    }

    public void warn(String message) {
        warnings.accept(message);
    }

    public String file() {
        return file;
    }

    public String string(String path) {
        if (user.isSet(path)) {
            if (user.isString(path) || user.isInt(path) || user.isDouble(path) || user.isBoolean(path)) {
                return user.getString(path);
            }
            warn(path + " should be text. Using the default.");
        }
        return bundled.getString(path, "");
    }

    public boolean bool(String path) {
        if (user.isSet(path)) {
            if (user.isBoolean(path)) {
                return user.getBoolean(path);
            }
            warn(path + " should be true or false. Using the default.");
        }
        return bundled.getBoolean(path);
    }

    public int integer(String path, int min, int max) {
        if (user.isSet(path)) {
            if (user.isInt(path) && user.getInt(path) >= min && user.getInt(path) <= max) {
                return user.getInt(path);
            }
            warn(path + " should be a whole number from " + min + " to " + max + ". Using the default.");
        }
        return bundled.getInt(path);
    }

    public double decimal(String path, double min, double max) {
        if (user.isSet(path)) {
            Object raw = user.get(path);
            if (raw instanceof Number number && number.doubleValue() >= min && number.doubleValue() <= max) {
                return number.doubleValue();
            }
            warn(path + " should be a number from " + min + " to " + max + ". Using the default.");
        }
        return bundled.getDouble(path);
    }

    /** A list of lines. A single line of text is accepted as a one-line list. */
    public List<String> lines(String path) {
        if (user.isSet(path)) {
            List<String> result = linesFrom(user, path);
            if (result != null) {
                return result;
            }
            warn(path + " should be a list of lines. Using the default.");
        }
        List<String> fallback = linesFrom(bundled, path);
        return fallback == null ? List.of() : fallback;
    }

    public static List<String> linesFrom(ConfigurationSection section, String path) {
        if (section.isList(path)) {
            List<String> lines = new ArrayList<>();
            for (Object item : section.getList(path, List.of())) {
                lines.add(item == null ? "" : String.valueOf(item));
            }
            return List.copyOf(lines);
        }
        if (section.isString(path)) {
            return List.of(section.getString(path, "").split("\n", -1));
        }
        return null;
    }

    public TextColor color(String path) {
        if (user.isSet(path)) {
            TextColor parsed = Text.parseColor(user.getString(path));
            if (parsed != null) {
                return parsed;
            }
            warn(path + " is not a valid colour (use \"#RRGGBB\" in quotes, or a name like gray). Using the default.");
        }
        TextColor fallback = Text.parseColor(bundled.getString(path));
        return fallback == null ? TextColor.color(0xFFFFFF) : fallback;
    }

    /** A colour or gradient ("#FF0000 to #0000FF"). Invalid values fall back to the default. */
    public ColorSpec colorSpec(String path) {
        if (user.isSet(path)) {
            ColorSpec parsed = ColorSpec.parse(user.getString(path));
            if (parsed != null) {
                return parsed;
            }
            warn(path + " is not a valid colour. Use \"#RRGGBB\" in quotes, a name like gray,"
                    + " or a gradient like \"#FF0000 to #0000FF\". Using the default.");
        }
        return ColorSpec.parseOr(bundled.getString(path), ColorSpec.white());
    }

    /** Optional colour: empty or missing means "none". */
    public TextColor optionalColor(String path) {
        String raw = user.getString(path, "");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        TextColor parsed = Text.parseColor(raw);
        if (parsed == null) {
            warn(path + " is not a valid colour, so it is ignored.");
        }
        return parsed;
    }

    /** A list of maps (like Trivia's questions): the user's when they have the list, else the bundled one. */
    public List<java.util.Map<?, ?>> mapList(String path) {
        return user.isList(path) ? user.getMapList(path) : bundled == null ? List.of() : bundled.getMapList(path);
    }

    /** A section from the bundled file, or null. */
    public ConfigurationSection bundledSection(String path) {
        return bundled == null ? null : bundled.getConfigurationSection(path);
    }

    /** A section from the user's file only, or null. */
    public ConfigurationSection section(String path) {
        return user.getConfigurationSection(path);
    }

    /** One of the given choices (case-insensitive). */
    public String choice(String path, String... choices) {
        String value = string(path).trim().toLowerCase(java.util.Locale.ROOT);
        for (String choice : choices) {
            if (choice.equals(value)) {
                return value;
            }
        }
        warn(path + " must be one of " + String.join(", ", choices) + ". Using the default.");
        return bundled.getString(path, choices[0]).toLowerCase(java.util.Locale.ROOT);
    }
}
