package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.List;
import java.util.Locale;

/** MiniMessage and colour helpers shared by every module. */
public final class Text {

    public static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {
    }

    public static Component parse(String miniMessage, TagResolver... resolvers) {
        return MM.deserialize(miniMessage == null ? "" : miniMessage, resolvers);
    }

    /** Joins lines with real line breaks, which tab headers, MOTDs and holograms all support. */
    public static Component parseLines(List<String> lines, TagResolver... resolvers) {
        return parse(String.join("\n", lines), resolvers);
    }

    /** Escapes text from players or the world so it is shown literally, never parsed as tags. */
    public static String escape(String raw) {
        return MM.escapeTags(raw == null ? "" : raw);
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
