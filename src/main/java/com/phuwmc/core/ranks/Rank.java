package com.phuwmc.core.ranks;

import com.phuwmc.core.core.ColorSpec;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One rank from ranks.yml. Immutable, so the asynchronous chat thread can read it safely.
 *
 * @param prefix       the tag text; full MiniMessage, so it may contain colours, gradients,
 *                     Unicode symbols and resource pack textures (<glyph:name> or :name:)
 * @param prefixColor  colour or gradient wrapped around the prefix (tags inside the prefix win)
 * @param nameColor    username colour or gradient in chat, tab and nametags
 * @param chatColor    message colour or gradient override, or null to use chat.yml's
 * @param chatFormat   chat format override, or empty to use chat.yml's format
 * @param tabFormat    tab list name format override, or empty to use tab.yml's format
 * @param nametagLines nametag lines override, or empty to use nametags.yml's lines
 * @param picture      which picture of the resource pack this rank has, such as "manager", or null for words alone
 * @param canManage    rank ids this rank may assign and remove
 * @param permissions  every node this rank grants (true) or denies (false), inheritance included
 */
public record Rank(
        String id,
        String displayName,
        int weight,
        boolean showPrefix,
        String prefix,
        ColorSpec prefixColor,
        boolean prefixBold,
        ColorSpec nameColor,
        ColorSpec chatColor,
        String chatFormat,
        String tabFormat,
        List<String> nametagLines,
        Set<String> canManage,
        Map<String, Boolean> permissions,
        double coinMultiplier,
        double xpMultiplier,
        String picture
) {

    /** A rank with no earning boost (x1 coins and XP). */
    public Rank(String id, String displayName, int weight, boolean showPrefix, String prefix, ColorSpec prefixColor,
                boolean prefixBold, ColorSpec nameColor, ColorSpec chatColor, String chatFormat, String tabFormat,
                List<String> nametagLines, Set<String> canManage, Map<String, Boolean> permissions) {
        this(id, displayName, weight, showPrefix, prefix, prefixColor, prefixBold, nameColor, chatColor, chatFormat,
                tabFormat, nametagLines, canManage, permissions, 1.0, 1.0, null);
    }

    /** Every player holds phuwmc.group.<id> for their rank, so other plugins can check it. */
    public String groupPermission() {
        return "phuwmc.group." + id;
    }

    /**
     * The prefix as MiniMessage. Everything is inside the colour tag, and closing a
     * MiniMessage tag also closes any tags opened inside it, so nothing leaks into the text after it.
     */
    public String prefixMiniMessage() {
        return prefixColor.wrap(prefixBold ? "<bold>" + prefix + "</bold>" : prefix);
    }

    /**
     * The rank in the row in front of a name: its tag with the word, or only the icon (the tab list). Null when it has
     * none. A Guest has no tag in words, and still a picture.
     */
    public com.phuwmc.core.core.Pictures.Part part(boolean iconOnly) {
        if (!showPrefix && !"guest".equals(picture)) {
            return null;
        }
        return new com.phuwmc.core.core.Pictures.Part(picture == null ? null : (iconOnly ? "rank_icon_" : "rank_") + picture, showPrefix ? prefixMiniMessage() : "", "");
    }

    /** The prefix tag, e.g. bold red "ADMIN", a gradient, or a resource pack texture. */
    public Component prefixComponent() {
        return Text.parse(prefixMiniMessage());
    }

    /** The rank's name in its prefix colour, as MiniMessage. */
    public String displayMiniMessage() {
        return prefixColor.wrap(styledName());
    }

    /**
     * display-name as MiniMessage: colours written into it (&c, &#FF1C1C, &l or MiniMessage tags) are
     * kept; a plain name is escaped.
     */
    public String styledName() {
        boolean styled = displayName.indexOf('&') >= 0 || displayName.indexOf('§') >= 0 || displayName.indexOf('<') >= 0;
        return styled ? Text.convertLegacy(displayName) : Text.escape(displayName);
    }

    /** display-name without its colour codes, for logs and plain text. */
    public String plainName() {
        return Text.plain(Text.parse(styledName()));
    }

    /** The rank's name in its prefix colour, used in command messages. */
    public Component displayComponent() {
        return Text.parse(displayMiniMessage());
    }
}
