package com.phuwmc.core.core;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Custom textures from the PHUWMC resource pack, by name.
 *
 * The resource pack maps each texture to a private-use Unicode character in its own
 * font (phuwmc:ranks by default). Config text refers to them as {@code <glyph:name>}
 * or the shortcode {@code :name:}; this class turns those into the right character
 * and font. The names come from the pack itself (phuwmc-glyphs.json, or its font files
 * when that is missing), so the pack and the plugin always agree. This is the one glyph
 * registry: /glyphs, /resourcepack glyphs and every :name: read from it.
 *
 * State is replaced atomically, so it is safe to read from the chat thread.
 */
public final class Glyphs {

    /** A :name: that is not the colon inside a MiniMessage tag such as <click:run_command:'...'>. */
    private static final Pattern SHORTCODE = Pattern.compile("(?<![A-Za-z0-9_]):([a-z0-9_\\-]{1,32}):");
    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    /** One glyph: the character(s) it is drawn with and the font they are in. */
    public record Glyph(String chars, Key font) {
    }

    private record State(Map<String, Glyph> glyphs) {
    }

    private static volatile State state = new State(Map.of());
    /** :name: shortcodes for ordinary Unicode symbols from glyphs.yml (no resource pack needed). */
    private static volatile Map<String, String> symbols = Map.of();

    private Glyphs() {
    }

    /** Called by the resource pack module after reading the pack. */
    public static void update(Map<String, Glyph> glyphs) {
        state = new State(Map.copyOf(glyphs));
    }

    /** All glyphs in one font (tests and simple callers). */
    public static void update(Map<String, String> glyphs, Key font) {
        Map<String, Glyph> map = new java.util.LinkedHashMap<>();
        glyphs.forEach((name, chars) -> map.put(name, new Glyph(chars, font)));
        update(map);
    }

    /** Every glyph in the pack, by name. */
    public static Map<String, Glyph> all() {
        return state.glyphs();
    }

    /** Called when glyphs.yml is loaded. Pack textures with the same name win. */
    public static void updateSymbols(Map<String, String> map) {
        symbols = Map.copyOf(map);
    }

    public static Map<String, String> symbols() {
        return symbols;
    }

    public static Set<String> names() {
        return state.glyphs().keySet();
    }

    public static boolean isKnown(String name) {
        return state.glyphs().containsKey(name.toLowerCase(Locale.ROOT));
    }

    /**
     * The glyph as a component. Textures are drawn white with no text shadow, so they
     * appear in their real colours. Unknown names show as grey :name: so mistakes are visible.
     */
    public static Component component(String name) {
        Glyph glyph = state.glyphs().get(name.toLowerCase(Locale.ROOT));
        if (glyph == null) {
            return Component.text(":" + name + ":", NamedTextColor.GRAY);
        }
        var text = Component.text().content(glyph.chars()).color(WHITE).shadowColor(ShadowColor.none());
        if (!glyph.font().equals(Key.key("minecraft", "default"))) {
            text.font(glyph.font());
        }
        return text.build();
    }

    /** The {@code <glyph:name>} MiniMessage tag. A private-use pack character is only inserted for someone with the pack. */
    public static TagResolver resolver() {
        return resolver(true);
    }

    public static TagResolver resolver(boolean packLoaded) {
        return TagResolver.resolver("glyph", (args, context) ->
                Tag.selfClosingInserting(shown(args.popOr("<glyph> needs a name, e.g. <glyph:admin>").value(), packLoaded)));
    }

    /** What one viewer should see for this name. Never a private-use character when the pack is not loaded. */
    public static Component shown(String name, boolean packLoaded) {
        String key = name.toLowerCase(Locale.ROOT);
        Glyph glyph = state.glyphs().get(key);
        if (glyph != null && (!containsPrivateUse(glyph.chars()) || packLoaded)) {
            return component(name);
        }
        String symbol = symbols.get(key);
        if (symbol != null && !containsPrivateUse(symbol)) {
            return Component.text(symbol);
        }
        if (glyph != null && !packLoaded) {
            return Component.empty();
        }
        return component(name);
    }

    /**
     * The glyph as plain MiniMessage text for other plugins (FancyNpcs, holograms, menus):
     * {@code <font:phuwmc:ranks><white>\uE005</white></font>}. Anything that reads MiniMessage shows
     * the texture without knowing about PHUWMC. Without the pack it is the glyphs.yml symbol, or
     * nothing. Returns null for a name that is neither a glyph nor a symbol.
     */
    public static String miniMessage(String name, boolean packLoaded) {
        String key = name.toLowerCase(Locale.ROOT);
        Glyph glyph = state.glyphs().get(key);
        String symbol = symbols.get(key);
        if (glyph != null && (packLoaded || !containsPrivateUse(glyph.chars()))) {
            String chars = escapeMini(glyph.chars());
            if (glyph.font().equals(Key.key("minecraft", "default"))) {
                return "<white>" + chars + "</white>";
            }
            return "<font:" + glyph.font().asString() + "><white>" + chars + "</white></font>";
        }
        if (symbol != null && (packLoaded || !containsPrivateUse(symbol))) {
            return escapeMini(symbol);
        }
        return glyph != null || symbol != null ? "" : null;
    }

    /** The glyph's bare character(s), for plugins that do not read MiniMessage. Null when unknown. */
    public static String chars(String name) {
        Glyph glyph = state.glyphs().get(name.toLowerCase(Locale.ROOT));
        return glyph == null ? null : glyph.chars();
    }

    private static String escapeMini(String s) {
        return s.replace("\\", "\\\\").replace("<", "\\<");
    }

    /** True when the text itself contains a private-use character. */
    public static boolean containsPrivateUse(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return text.codePoints().anyMatch(Glyphs::isPrivateUse);
    }

    /**
     * True when showing this text to someone without the pack would send a private-use
     * character: the text contains one, or a :name: in it is a pack glyph that does.
     */
    public static boolean usesPrivateUse(String text) {
        if (containsPrivateUse(text)) {
            return true;
        }
        if (text == null || text.indexOf(':') < 0) {
            return false;
        }
        Matcher matcher = SHORTCODE.matcher(text);
        while (matcher.find()) {
            Glyph glyph = state.glyphs().get(matcher.group(1));
            if (glyph != null && containsPrivateUse(glyph.chars())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces :name: shortcodes with their glyphs.yml symbols. Returns null when a shortcode
     * has no symbol, so the caller can choose another fallback.
     */
    public static String symbolsFor(String text) {
        if (text == null || text.indexOf(':') < 0) {
            return null;
        }
        Matcher matcher = SHORTCODE.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        boolean any = false;
        while (matcher.find()) {
            String symbol = symbols.get(matcher.group(1));
            if (symbol == null) {
                return null;
            }
            any = true;
            matcher.appendReplacement(out, Matcher.quoteReplacement(symbol));
        }
        if (!any) {
            return null;
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** Removes private-use characters. Used as a last check before text is sent without the pack. */
    public static String stripPrivateUse(String text) {
        if (text == null || text.isEmpty() || !containsPrivateUse(text)) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            if (!isPrivateUse(cp)) {
                out.appendCodePoint(cp);
            }
        });
        return out.toString();
    }

    public static boolean isPrivateUse(int codePoint) {
        return (codePoint >= 0xE000 && codePoint <= 0xF8FF)
                || (codePoint >= 0xF0000 && codePoint <= 0xFFFFD)
                || (codePoint >= 0x100000 && codePoint <= 0x10FFFD);
    }

    /**
     * Turns :name: into <glyph:name> for every name the pack defines, and into the symbol
     * for names in glyphs.yml. Other text is left alone. Pack players see the glyph.
     */
    public static String expandShortcodes(String text) {
        return expandShortcodes(text, true);
    }

    /**
     * Same as {@link #expandShortcodes(String)}, but a player without the pack never receives
     * a private-use pack character. A glyphs.yml symbol is used when there is one.
     * A name the pack does not define stays as typed. A pack glyph with no safe
     * fallback is removed, so a decliner never sees the private-use character.
     */
    public static String expandShortcodes(String text, boolean packLoaded) {
        State current = state;
        Map<String, String> syms = symbols;
        if (text.indexOf(':') < 0) {
            return text;
        }
        if (current.glyphs().isEmpty() && syms.isEmpty()) {
            return text;
        }
        Matcher matcher = SHORTCODE.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (matcher.find()) {
            String name = matcher.group(1);
            Glyph glyph = current.glyphs().get(name);
            String symbol = syms.get(name);
            boolean packGlyph = glyph != null && (packLoaded || !containsPrivateUse(glyph.chars()));
            String replacement;
            if (packGlyph) {
                replacement = "<glyph:" + name + ">";
            } else if (symbol != null && (packLoaded || !containsPrivateUse(symbol))) {
                replacement = symbol;
            } else if (glyph != null && !packLoaded) {
                replacement = "";
            } else {
                replacement = matcher.group();
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
