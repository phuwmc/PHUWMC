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
 * and font. The names come from the phuwmc-glyphs.json file inside the pack, so the
 * pack and the plugin always agree.
 *
 * State is replaced atomically, so it is safe to read from the chat thread.
 */
public final class Glyphs {

    private static final Pattern SHORTCODE = Pattern.compile(":([a-z0-9_\\-]{1,32}):");
    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    private record State(Map<String, String> glyphs, Key font) {
    }

    private static volatile State state = new State(Map.of(), Key.key("phuwmc", "ranks"));
    /** :name: shortcodes for ordinary Unicode symbols from glyphs.yml (no resource pack needed). */
    private static volatile Map<String, String> symbols = Map.of();

    private Glyphs() {
    }

    /** Called by the resource pack module after reading the pack. */
    public static void update(Map<String, String> glyphs, Key font) {
        state = new State(Map.copyOf(glyphs), font);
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
        State current = state;
        String chars = current.glyphs().get(name.toLowerCase(Locale.ROOT));
        if (chars == null) {
            return Component.text(":" + name + ":", NamedTextColor.GRAY);
        }
        return Component.text().content(chars).font(current.font()).color(WHITE)
                .shadowColor(ShadowColor.none()).build();
    }

    /** The {@code <glyph:name>} MiniMessage tag. */
    public static TagResolver resolver() {
        return TagResolver.resolver("glyph", (args, context) ->
                Tag.selfClosingInserting(component(args.popOr("<glyph> needs a name, e.g. <glyph:admin>").value())));
    }

    /**
     * Turns :name: into <glyph:name> for every name the pack defines, and into the symbol
     * for names in glyphs.yml. Other text is left alone.
     */
    public static String expandShortcodes(String text) {
        State current = state;
        Map<String, String> syms = symbols;
        if ((current.glyphs().isEmpty() && syms.isEmpty()) || text.indexOf(':') < 0) {
            return text;
        }
        Matcher matcher = SHORTCODE.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (matcher.find()) {
            String name = matcher.group(1);
            String replacement = current.glyphs().containsKey(name) ? "<glyph:" + name + ">"
                    : syms.containsKey(name) ? syms.get(name) : matcher.group();
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
