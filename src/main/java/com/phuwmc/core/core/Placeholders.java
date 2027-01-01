package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.ranks.Rank;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces %placeholders% in configured text before it is parsed as MiniMessage.
 * Values that come from players or the world are escaped, so they can never inject tags.
 * Placeholders that need a player are left untouched when there is no player.
 */
public final class Placeholders {

    private static final Pattern TOKEN = Pattern.compile("%([a-zA-Z0-9_:\\-]+)%");

    private final PHUWMCCore plugin;

    public Placeholders(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    private PapiHook papi;

    /** Turns PlaceholderAPI support on (hook) or off (null). */
    public void setPapi(PapiHook hook) {
        this.papi = hook;
    }

    public boolean hasPapi() {
        return papi != null;
    }

    /**
     * @param player the viewer or subject, or null for server-wide text such as the MOTD
     */
    public String apply(String text, Player player) {
        String own = applyOwn(text, player);
        if (papi == null || own.indexOf('%') < 0) {
            return own;
        }
        try {
            return papi.apply(own, player);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("PlaceholderAPI failed on '" + own + "': " + e + ". PlaceholderAPI support is off until /phuwmc reload.");
            papi = null;
            return own;
        }
    }

    /** Only PHUWMC's own placeholders (used by the %phuwmc_...% expansion). */
    public String applyOwn(String text, Player player) {
        if (text == null || text.indexOf('%') < 0) {
            return text == null ? "" : text;
        }
        // Animations first, so their frames can contain other placeholders.
        String withAnimations = replace(text, key -> animation(key));
        return replace(withAnimations, key -> value(key, player));
    }

    /** True when text contains anything that changes over time and needs refreshing. */
    public static boolean isDynamic(String text) {
        return text != null && TOKEN.matcher(text).find();
    }

    private interface Resolver {
        String resolve(String key);
    }

    private static String replace(String text, Resolver resolver) {
        Matcher matcher = TOKEN.matcher(text);
        StringBuilder out = new StringBuilder(text.length() + 16);
        while (matcher.find()) {
            String value = resolver.resolve(matcher.group(1).toLowerCase(Locale.ROOT));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? matcher.group() : value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private String animation(String key) {
        if (!key.startsWith("animation:")) {
            return null;
        }
        CoreSettings.Animation animation = plugin.coreSettings().animations().get(key.substring("animation:".length()));
        return animation == null ? null : animation.frame(Bukkit.getCurrentTick());
    }

    /** Placeholders added by modules (coins, playtime...). The function gets the player, which may be null. */
    private final java.util.Map<String, java.util.function.Function<Player, String>> extra = new java.util.concurrent.ConcurrentHashMap<>();

    public void register(String key, java.util.function.Function<Player, String> value) {
        extra.put(key.toLowerCase(Locale.ROOT), value);
    }

    public void unregister(String key) {
        extra.remove(key.toLowerCase(Locale.ROOT));
    }

    /** Module placeholders that become empty (not left as "%level%") while their module is off. */
    private static final java.util.Set<String> OPTIONAL = java.util.Set.of("level", "level_tag", "level_small", "level_gap", "xp", "xp_next",
            "xp_progress", "level_bar", "verified", "verified_status", "community_progress", "community_goal",
            "coins", "coins_name", "playtime", "playtime_hours", "team", "team_tag", "team_members", "team_leader", "team_rank", "region",
            "challenge", "challenge_time", "afk_score");

    private String value(String key, Player player) {
        var module = extra.get(key);
        if (module != null) {
            return module.apply(player);
        }
        if (OPTIONAL.contains(key)) {
            return "";
        }
        switch (key) {
            case "online_players":
                return String.valueOf(plugin.visibleOnlineCount());
            case "network_online": // one server on its own; a network has its own number (Network.java)
                return String.valueOf(plugin.visibleOnlineCount());
            case "max_players":
                return String.valueOf(Bukkit.getMaxPlayers());
            case "server_name":
                return plugin.coreSettings().serverName();
            case "tps":
                return String.format(Locale.ROOT, "%.1f", Math.min(20.0, Bukkit.getTPS()[0]));
            case "mc_version":
                return Bukkit.getMinecraftVersion();
            default:
                break;
        }
        if (player == null) {
            return null;
        }
        Rank rank = plugin.rankOf(player.getUniqueId());
        return switch (key) {
            case "player_name" -> player.getName();
            // Plain text, so another plugin's nickname formatting cannot leak into the surrounding text.
            case "player_displayname" -> Text.escape(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(player.displayName()));
            case "player_name_colored" -> plugin.nameColor(rank).wrap(player.getName());
            case "player_ping" -> String.valueOf(player.getPing());
            case "player_world" -> Text.escape(player.getWorld().getName());
            case "rank" -> rank == null ? "" : rank.displayMiniMessage();
            case "rank_name" -> rank == null ? "" : rank.styledName();
            case "rank_id" -> rank == null ? "" : rank.id();
            // Every tag is closed explicitly, so the colour and bold never spill onto the text after it.
            // Extra tags (Build Team...) come first, to the left of the rank tag.
            case "rank_prefix" -> plugin.tagRow(player.getUniqueId(), PHUWMCCore.Tags.TEXT, true);
            // The prefix without the trailing space; used on nametags.
            case "rank_tag" -> plugin.tagRow(player.getUniqueId(), PHUWMCCore.Tags.TEXT, false);
            case "rank_tags" -> plugin.rankTags(player.getUniqueId());
            case "rank_prefix_only" -> rank == null || rank.part(false) == null ? "" : Pictures.row(java.util.List.of(rank.part(false)), true);
            // The rank alone, for over a head (no space after it, so it stands in the middle) and, as its icon, the tab list.
            case "rank_tag_only" -> rank == null || rank.part(false) == null ? "" : Pictures.row(java.util.List.of(rank.part(false)), false);
            case "rank_icon" -> rank == null || rank.part(true) == null ? "" : Pictures.row(java.util.List.of(rank.part(true)), true);
            case "rank_color" -> rank == null ? "<white>" : Text.colorTag(plugin.nameColor(rank).primary());
            case "afk" -> plugin.afkTag(player);
            default -> null;
        };
    }
}
