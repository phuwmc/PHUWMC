package com.phuwmc.core.core;

import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The PHUWMC palette from branding.yml, usable in every configured text:
 * <ul>
 *   <li>colours as tags: {@code <primary>PHUWMC</primary>}, {@code <accent>}, {@code <success>}...</li>
 *   <li>gradients as tags: {@code <brand>PHUWMC</brand>}, with an optional phase for animations:
 *       {@code <brand:0.5>}</li>
 * </ul>
 * Changing branding.yml recolours everything that uses these tags.
 */
public final class Branding {

    /** Built-in palette, used for any colour missing from branding.yml. */
    public static final Map<String, String> DEFAULT_COLORS = defaults();

    private static volatile Map<String, TextColor> colors = parseColors(DEFAULT_COLORS);
    private static volatile Map<String, List<String>> gradients = Map.of(
            "brand", List.of("#ED1C43", "#FF6F8A", "#ED1C43"),
            "prestige", List.of("#F5B841", "#FFE08A", "#F5B841"));
    private static volatile TagResolver resolver = buildResolver(colors);
    private static volatile Pattern gradientOpen = openPattern(gradients.keySet());
    private static volatile Pattern gradientClose = closePattern(gradients.keySet());

    private Branding() {
    }

    private static Map<String, String> defaults() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("primary", "#ED1C43");
        m.put("primary-dark", "#B3122F");
        m.put("primary-light", "#FF5A75");
        m.put("highlight", "#FFB3C1");
        m.put("background", "#15171D");
        m.put("surface", "#252934");
        m.put("text", "#E8E8E8");
        m.put("muted", "#9AA0AE");
        m.put("accent", "#F5B841");
        m.put("success", "#3DDC84");
        m.put("info", "#4FC3F7");
        m.put("error", "#FF5555");
        return m;
    }

    /** Replaces the palette (from branding.yml). Unknown or invalid entries were already dropped by the loader. */
    public static void update(Map<String, String> newColors, Map<String, List<String>> newGradients) {
        Map<String, String> merged = new LinkedHashMap<>(DEFAULT_COLORS);
        merged.putAll(newColors);
        Map<String, TextColor> parsed = parseColors(merged);
        Map<String, List<String>> grads = new LinkedHashMap<>(newGradients);
        grads.keySet().removeAll(parsed.keySet());
        colors = parsed;
        gradients = grads;
        resolver = buildResolver(parsed);
        gradientOpen = openPattern(grads.keySet());
        gradientClose = closePattern(grads.keySet());
    }

    /** A palette colour by name ("primary", "accent"...), or null. */
    public static TextColor color(String name) {
        return colors.get(name.toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    /** "#RRGGBB" for a palette colour, falling back to the built-in value. */
    public static String hex(String name) {
        TextColor c = color(name);
        return c != null ? c.asHexString().toUpperCase(Locale.ROOT) : DEFAULT_COLORS.getOrDefault(name, "#FFFFFF");
    }

    public static Map<String, TextColor> colors() {
        return colors;
    }

    public static Map<String, List<String>> gradients() {
        return gradients;
    }

    /** The colour tags ({@code <primary>}, {@code <primary_dark>}, {@code <primary-dark>}...). */
    public static TagResolver resolver() {
        return resolver;
    }

    /**
     * Turns gradient tags into MiniMessage gradients before parsing:
     * {@code <brand>} becomes {@code <gradient:#ED1C43:#FF6F8A:#ED1C43>} and {@code </brand>} becomes {@code </gradient>}.
     */
    public static String expandGradients(String text) {
        if (text.indexOf('<') < 0 || gradients.isEmpty()) {
            return text;
        }
        Map<String, List<String>> g = gradients;
        Matcher open = gradientOpen.matcher(text);
        StringBuilder out = new StringBuilder(text.length() + 32);
        while (open.find()) {
            String name = open.group(1).toLowerCase(Locale.ROOT).replace('_', '-');
            String phase = open.group(2) == null ? "" : open.group(2);
            open.appendReplacement(out, Matcher.quoteReplacement("<gradient:" + String.join(":", g.get(name)) + phase + ">"));
        }
        open.appendTail(out);
        return gradientClose.matcher(out).replaceAll("</gradient>");
    }

    private static Map<String, TextColor> parseColors(Map<String, String> source) {
        Map<String, TextColor> out = new LinkedHashMap<>();
        source.forEach((k, v) -> {
            TextColor c = Text.parseColor(v);
            if (c != null) {
                out.put(k.toLowerCase(Locale.ROOT).replace('_', '-'), c);
            }
        });
        return out;
    }

    private static TagResolver buildResolver(Map<String, TextColor> palette) {
        List<TagResolver> list = new ArrayList<>();
        palette.forEach((name, color) -> {
            list.add(TagResolver.resolver(name, Tag.styling(color)));
            if (name.contains("-")) {
                list.add(TagResolver.resolver(name.replace('-', '_'), Tag.styling(color)));
            }
        });
        return TagResolver.resolver(list);
    }

    private static Pattern openPattern(Iterable<String> names) {
        return Pattern.compile("<(" + alternatives(names) + ")(:-?[0-9]*\\.?[0-9]+)?>", Pattern.CASE_INSENSITIVE);
    }

    private static Pattern closePattern(Iterable<String> names) {
        return Pattern.compile("</(" + alternatives(names) + ")>", Pattern.CASE_INSENSITIVE);
    }

    private static String alternatives(Iterable<String> names) {
        List<String> parts = new ArrayList<>();
        for (String n : names) {
            parts.add(Pattern.quote(n));
            if (n.contains("-")) {
                parts.add(Pattern.quote(n.replace('-', '_')));
            }
        }
        // Never matches when there are no gradients.
        return parts.isEmpty() ? "(?!)" : String.join("|", parts);
    }

    /** Reads branding.yml. */
    public static Settings load(Cfg cfg) {
        Map<String, String> c = new LinkedHashMap<>();
        var section = cfg.user().getConfigurationSection("colors");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String name = key.toLowerCase(Locale.ROOT).replace('_', '-');
                String value = section.getString(key, "");
                if (!name.matches("[a-z0-9\\-]{1,32}")) {
                    cfg.warn("colors." + key + ": names use a-z, 0-9 and -. Skipped.");
                } else if (Text.parseColor(value) == null) {
                    cfg.warn("colors." + key + ": '" + value + "' is not a colour (use #RRGGBB). Using the default.");
                } else if (MINIMESSAGE_NAMES.contains(name)) {
                    cfg.warn("colors." + key + ": that name is already a Minecraft colour or tag. Skipped.");
                } else {
                    c.put(name, value);
                }
            }
        }
        Map<String, List<String>> g = new LinkedHashMap<>();
        var gs = cfg.user().getConfigurationSection("gradients");
        if (gs == null) {
            gs = cfg.bundled().getConfigurationSection("gradients");
        }
        if (gs != null) {
            for (String key : gs.getKeys(false)) {
                String name = key.toLowerCase(Locale.ROOT).replace('_', '-');
                List<String> stops = new ArrayList<>();
                boolean ok = name.matches("[a-z0-9\\-]{1,32}") && !MINIMESSAGE_NAMES.contains(name);
                for (String stop : gs.getStringList(key)) {
                    String hex = resolveStop(stop.trim(), c);
                    if (hex == null) {
                        ok = false;
                    } else {
                        stops.add(hex);
                    }
                }
                if (!ok || stops.size() < 2) {
                    cfg.warn("gradients." + key + " needs a valid name and at least two colours (#RRGGBB or a palette name). Skipped.");
                } else {
                    g.put(name, stops);
                }
            }
        }
        return new Settings(c, g);
    }

    /** A gradient stop: "#RRGGBB" or the name of a palette colour. */
    private static String resolveStop(String stop, Map<String, String> palette) {
        String key = stop.toLowerCase(Locale.ROOT).replace('_', '-');
        String value = palette.getOrDefault(key, DEFAULT_COLORS.get(key));
        TextColor c = Text.parseColor(value != null ? value : stop);
        return c == null ? null : c.asHexString().toUpperCase(Locale.ROOT);
    }

    /** Names MiniMessage already uses, which a palette colour may not take over. */
    private static final java.util.Set<String> MINIMESSAGE_NAMES = java.util.Set.of(
            "black", "dark-blue", "dark-green", "dark-aqua", "dark-red", "dark-purple", "gold", "gray", "grey",
            "dark-gray", "dark-grey", "blue", "green", "aqua", "red", "light-purple", "yellow", "white", "color",
            "colour", "c", "bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st", "obfuscated",
            "obf", "reset", "gradient", "rainbow", "transition", "click", "hover", "key", "lang", "tr", "translate",
            "insert", "font", "newline", "br", "selector", "sel", "score", "nbt", "data", "pride", "shadow",
            "glyph", "sprite", "head");

    public record Settings(Map<String, String> colors, Map<String, List<String>> gradients) {
    }
}
