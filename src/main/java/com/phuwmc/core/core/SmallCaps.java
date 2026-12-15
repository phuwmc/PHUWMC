package com.phuwmc.core.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small capitals (ᴀʙᴄ), the same as the Studio's Small Text tool (studio/shared/small-text.js):
 * letters become small capitals, while MiniMessage tags, %placeholders%, {variables}, :glyph:
 * shortcodes, & and § colour codes and links stay as they are.
 */
public final class SmallCaps {

    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
    private static final Pattern KEEP = Pattern.compile(
            "<[^<>\\n]*>|%[A-Za-z0-9_:.\\-]+%|\\{[A-Za-z0-9_.\\-]+}|:[a-z0-9_\\-]{1,32}:|&#[0-9a-fA-F]{6}|[&§][0-9a-fk-orA-FK-OR]|https?://\\S+");

    private SmallCaps() {
    }

    /** The text in small capitals (capital letters too), keeping tags, placeholders and codes. */
    public static String convert(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        StringBuilder out = new StringBuilder(text.length());
        Matcher m = KEEP.matcher(text);
        int last = 0;
        while (m.find()) {
            letters(text.substring(last, m.start()), out);
            out.append(m.group());
            last = m.end();
        }
        letters(text.substring(last), out);
        return out.toString();
    }

    private static void letters(String part, StringBuilder out) {
        for (int i = 0; i < part.length(); i++) {
            char c = Character.toLowerCase(part.charAt(i));
            out.append(c >= 'a' && c <= 'z' ? SMALL.charAt(c - 'a') : part.charAt(i));
        }
    }
}
