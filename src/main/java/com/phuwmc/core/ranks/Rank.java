package com.phuwmc.core.ranks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.Map;
import java.util.Set;

/**
 * One rank from ranks.yml. Immutable, so the asynchronous chat thread can read it safely.
 *
 * @param chatColor   message colour override, or null to use chat.yml's default
 * @param chatFormat  chat format override, or empty to use chat.yml's format
 * @param tabFormat   tab list name format override, or empty to use tab.yml's format
 * @param canManage   rank ids this rank may assign and remove
 * @param permissions every node this rank grants (true) or denies (false), inheritance included
 */
public record Rank(
        String id,
        String displayName,
        int weight,
        boolean showPrefix,
        String prefix,
        TextColor prefixColor,
        boolean prefixBold,
        TextColor nameColor,
        TextColor chatColor,
        String chatFormat,
        String tabFormat,
        Set<String> canManage,
        Map<String, Boolean> permissions
) {

    /** Every player holds phuwmc.group.<id> for their rank, so other plugins can check it. */
    public String groupPermission() {
        return "phuwmc.group." + id;
    }

    /** The prefix tag, e.g. bold red "ADMIN". */
    public Component prefixComponent() {
        return Component.text(prefix, prefixColor).decoration(TextDecoration.BOLD, prefixBold);
    }

    /** The rank's name in its prefix colour, used in command messages. */
    public Component displayComponent() {
        return Component.text(displayName, prefixColor);
    }
}
