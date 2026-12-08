package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text formatting shared by every module. All configured text goes through
 * {@link #parse}, which understands:
 * <ul>
 *   <li>MiniMessage: {@code <red>}, {@code <#FF5555>}, {@code <gradient:#FF0000:#0000FF>}, {@code <bold>}...</li>
 *   <li>Legacy codes: {@code &c}, {@code &l}, {@code &#FF5555}, {@code &x&F&F&5&5&5&5} (and the same with §)</li>
 *   <li>Resource pack textures: {@code <glyph:name>} and {@code :name:}</li>
 * </ul>
 */
public final class Text {

    public static final MiniMessage MM = MiniMessage.miniMessage();

    /** The pack flag of the parse currently running, so a nested tag such as <prefix> matches it. */
    private static final ThreadLocal<Boolean> PACK_NOW = ThreadLocal.withInitial(() -> Boolean.TRUE);

    public static boolean packNow() {
        return Boolean.TRUE.equals(PACK_NOW.get());
    }

    /** What players with phuwmc.chat.color may use in their own messages: styling only, never click, hover or insert. */
    private static final MiniMessage PLAYER_STYLE = MiniMessage.builder()
            .tags(TagResolver.builder()
                    .resolver(StandardTags.color())
                    .resolver(StandardTags.decorations())
                    .resolver(StandardTags.gradient())
                    .resolver(StandardTags.rainbow())
                    .resolver(StandardTags.reset())
                    .resolver(Glyphs.resolver())
                    .build())
            .build();

    /** Players without colour permission but with glyph permission: only {@code <glyph:...>}. */
    private static final MiniMessage PLAYER_GLYPHS = MiniMessage.builder()
            .tags(Glyphs.resolver())
            .build();

    private static final Pattern LEGACY_HEX = Pattern.compile("[&§]#([0-9a-fA-F]{6})");
    private static final Pattern LEGACY_BUNGEE_HEX = Pattern.compile(
            "[&§]x[&§]([0-9a-fA-F])[&§]([0-9a-fA-F])[&§]([0-9a-fA-F])[&§]([0-9a-fA-F])[&§]([0-9a-fA-F])[&§]([0-9a-fA-F])");
    private static final Pattern LEGACY_CODE = Pattern.compile("[&§]([0-9a-fA-Fk-oK-OrR])");

    private Text() {
    }

    /** Parses configured text for a player who has the resource pack. */
    public static Component parse(String text, TagResolver... resolvers) {
        return parse(text, true, resolvers);
    }

    /**
     * Parses configured text for one viewer. When {@code packLoaded} is false, a private-use
     * pack character is never included: shortcodes use the glyphs.yml symbol instead.
     */
    public static Component parse(String text, boolean packLoaded, TagResolver... resolvers) {
        Boolean previous = PACK_NOW.get();
        PACK_NOW.set(packLoaded);
        try {
            String prepared = Currency.expand(convertLegacy(text == null ? "" : text), packLoaded);
            prepared = Glyphs.expandShortcodes(prepared, packLoaded);
            if (!packLoaded) {
                prepared = Glyphs.stripPrivateUse(prepared);
            }
            prepared = Branding.expandGradients(prepared);
            return MM.deserialize(prepared, TagResolver.resolver(TagResolver.resolver(resolvers), coinTag(packLoaded),
                    Glyphs.resolver(packLoaded), Branding.resolver(), Heads.RESOLVER));
        } finally {
            PACK_NOW.set(previous);
        }
    }

    /** {@code <coin>} inside a placeholder, resolved for this viewer. The symbol itself is not parsed as {@code <coin>}. */
    private static TagResolver coinTag(boolean packLoaded) {
        return TagResolver.resolver("coin", (args, context) -> {
            String symbol = Glyphs.expandShortcodes(Currency.symbolFor(packLoaded), packLoaded);
            if (!packLoaded) {
                symbol = Glyphs.stripPrivateUse(symbol);
            }
            return Tag.selfClosingInserting(MM.deserialize(symbol, Glyphs.resolver(packLoaded), Branding.resolver()));
        });
    }

    /** Joins lines with real line breaks, which tab headers, MOTDs and holograms all support. */
    public static Component parseLines(List<String> lines, TagResolver... resolvers) {
        return parse(String.join("\n", lines), resolvers);
    }

    /**
     * A chat message typed by a player.
     *
     * @param colors allow colours, gradients and bold/italic (legacy & codes too)
     * @param glyphs allow resource pack textures through :name: shortcodes and <glyph:name>
     */
    public static Component parsePlayer(String raw, boolean colors, boolean glyphs) {
        if (colors) {
            String prepared = convertLegacy(raw);
            return PLAYER_STYLE.deserialize(glyphs ? Glyphs.expandShortcodes(prepared) : stripGlyphTags(prepared));
        }
        if (glyphs) {
            // Escape everything the player typed, then turn known shortcodes into glyph tags.
            return PLAYER_GLYPHS.deserialize(Glyphs.expandShortcodes(PLAYER_GLYPHS.escapeTags(raw)));
        }
        return Component.text(raw);
    }

    private static String stripGlyphTags(String text) {
        return text.replace("<glyph:", "\\<glyph:");
    }

    /** Converts &c, &l, &#RRGGBB and &x&R&R&G&G&B&B codes into MiniMessage tags. */
    public static String convertLegacy(String text) {
        if (text.indexOf('&') < 0 && text.indexOf('§') < 0) {
            return text;
        }
        String out = LEGACY_BUNGEE_HEX.matcher(text).replaceAll("<#$1$2$3$4$5$6>");
        out = LEGACY_HEX.matcher(out).replaceAll("<#$1>");
        Matcher matcher = LEGACY_CODE.matcher(out);
        StringBuilder result = new StringBuilder(out.length() + 16);
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(legacyTag(matcher.group(1).toLowerCase(Locale.ROOT).charAt(0))));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String legacyTag(char code) {
        return switch (code) {
            case '0' -> "<black>";
            case '1' -> "<dark_blue>";
            case '2' -> "<dark_green>";
            case '3' -> "<dark_aqua>";
            case '4' -> "<dark_red>";
            case '5' -> "<dark_purple>";
            case '6' -> "<gold>";
            case '7' -> "<gray>";
            case '8' -> "<dark_gray>";
            case '9' -> "<blue>";
            case 'a' -> "<green>";
            case 'b' -> "<aqua>";
            case 'c' -> "<red>";
            case 'd' -> "<light_purple>";
            case 'e' -> "<yellow>";
            case 'f' -> "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            default -> "<reset>";
        };
    }

    /** Escapes text from players or the world so it is shown literally, never parsed as tags. */
    public static String escape(String raw) {
        return MM.escapeTags(raw == null ? "" : raw);
    }

    /** Plain text, for logs. */
    public static String plain(Component component) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(component);
    }

    public static String serialize(Component component) {
        return MM.serialize(component);
    }

    /**
     * Parses "#RRGGBB" or a Minecraft colour name (red, aqua, gray...).
     * Returns null when the value is missing or invalid.
     */
    public static TextColor parseColor(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.trim().toLowerCase(Locale.ROOT);
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.startsWith("&#")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.startsWith("#")) {
            return cleaned.length() == 7 ? TextColor.fromHexString(cleaned) : null;
        }
        if (cleaned.equals("grey")) {
            cleaned = "gray";
        }
        return NamedTextColor.NAMES.value(cleaned);
    }

    /** MiniMessage opening tag for a colour, e.g. "<color:#FF5555>". Close it with "</color>". */
    public static String colorTag(TextColor color) {
        return "<color:" + color.asHexString() + ">";
    }
}
