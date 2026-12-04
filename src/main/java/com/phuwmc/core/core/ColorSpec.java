package com.phuwmc.core.core;

import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A colour setting from a config file: a single colour or a gradient.
 *
 * Accepted forms:
 *   "#FF5555"  "red"                     a single colour
 *   "#FF0000 to #0000FF"                 a gradient (two or more colours, any of the forms below)
 *   "#8A2BE2:#FF69B4"  "gradient:#8A2BE2:#FF69B4"
 *   "rainbow"
 *
 * It is applied by wrapping MiniMessage text in {@link #open()} and {@link #close()}.
 */
public record ColorSpec(String open, String close, TextColor primary) {

    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    public static ColorSpec of(TextColor color) {
        return new ColorSpec("<color:" + color.asHexString() + ">", "</color>", color);
    }

    public String wrap(String miniMessage) {
        return open + miniMessage + close;
    }

    /** Returns null if the value is not a valid colour or gradient. */
    public static ColorSpec parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("rainbow")) {
            return new ColorSpec("<rainbow>", "</rainbow>", TextColor.color(0xFF5555));
        }
        if (v.startsWith("gradient:")) {
            v = v.substring("gradient:".length());
        }
        String[] parts = v.contains(" to ") ? v.split("\\s+to\\s+") : v.split(":");
        List<TextColor> colors = new ArrayList<>();
        for (String part : parts) {
            TextColor color = Text.parseColor(part.trim());
            if (color == null) {
                return null;
            }
            colors.add(color);
        }
        if (colors.isEmpty()) {
            return null;
        }
        if (colors.size() == 1) {
            return of(colors.getFirst());
        }
        StringBuilder open = new StringBuilder("<gradient");
        for (TextColor color : colors) {
            open.append(':').append(color.asHexString());
        }
        return new ColorSpec(open.append('>').toString(), "</gradient>", colors.getFirst());
    }

    public static ColorSpec parseOr(String value, ColorSpec fallback) {
        ColorSpec parsed = parse(value);
        return parsed != null ? parsed : fallback;
    }

    public static ColorSpec white() {
        return of(WHITE);
    }
}
