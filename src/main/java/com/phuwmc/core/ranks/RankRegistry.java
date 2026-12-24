package com.phuwmc.core.ranks;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ColorSpec;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** All ranks from ranks.yml, highest weight first. Immutable once built. */
public final class RankRegistry {

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final TextColor WHITE = TextColor.color(0xFFFFFF);
    private static final TextColor GRAY = TextColor.color(0xAAAAAA);

    /** Nodes a default rank must never hand to every new player. */
    private static final Set<String> DANGEROUS_FOR_DEFAULT = Set.of("phuwmc.admin", "phuwmc.rank.set", "*");

    private final Map<String, Rank> ranks;
    private final Rank defaultRank;

    private boolean defaultRankUsesRankCommand;

    /** Whether players on the default rank may use /rank at all (ranks.yml default-rank-can-use-rank-command). */
    public boolean defaultRankUsesRankCommand() {
        return defaultRankUsesRankCommand;
    }

    private RankRegistry(Map<String, Rank> ranks, Rank defaultRank) {
        this.ranks = ranks;
        this.defaultRank = defaultRank;
    }

    public Optional<Rank> get(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(ranks.get(id.toLowerCase(Locale.ROOT)));
    }

    public Collection<Rank> all() {
        return ranks.values();
    }

    public List<String> ids() {
        return List.copyOf(ranks.keySet());
    }

    public Rank defaultRank() {
        return defaultRank;
    }

    private record RawRank(String id, ConfigurationSection section) {
    }

    /** @throws IllegalStateException if ranks.yml defines no usable ranks */
    public static RankRegistry from(Cfg cfg) {
        ConfigurationSection section = cfg.section("ranks");
        if (section == null || section.getKeys(false).isEmpty()) {
            throw new IllegalStateException("ranks.yml must have a 'ranks:' section with at least one rank.");
        }

        Map<String, RawRank> raw = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            if (!ID.matcher(id).matches()) {
                cfg.warn("Rank '" + key + "' has an invalid id. Use letters, numbers, - and _ only. Skipping it.");
                continue;
            }
            ConfigurationSection rankSection = section.getConfigurationSection(key);
            if (rankSection == null) {
                cfg.warn("Rank '" + key + "' is not a section. Skipping it.");
                continue;
            }
            raw.put(id, new RawRank(id, rankSection));
        }
        if (raw.isEmpty()) {
            throw new IllegalStateException("ranks.yml has no valid ranks.");
        }

        Map<String, Map<String, Boolean>> resolved = new HashMap<>();
        List<Rank> built = new ArrayList<>();
        for (RawRank rank : raw.values()) {
            built.add(build(cfg, rank, raw, resolved));
        }
        built.sort(Comparator.comparingInt(Rank::weight).reversed());
        Map<String, Rank> ranks = new LinkedHashMap<>();
        built.forEach(rank -> ranks.put(rank.id(), rank));

        Rank defaultRank = ranks.get(cfg.string("default-rank").toLowerCase(Locale.ROOT));
        Rank lowest = built.getLast();
        if (defaultRank == null) {
            cfg.warn("default-rank '" + cfg.string("default-rank") + "' does not exist. Using '" + lowest.id() + "'.");
            defaultRank = lowest;
        }
        if (grantsDangerous(defaultRank)) {
            cfg.warn("default-rank '" + defaultRank.id() + "' grants rank management or full admin, which would give it to"
                    + " every new player. Using the lowest rank '" + lowest.id() + "' instead.");
            defaultRank = grantsDangerous(lowest) ? null : lowest;
            if (defaultRank == null) {
                throw new IllegalStateException("Every possible default rank grants admin permissions. Fix ranks.yml.");
            }
        }
        RankRegistry registry = new RankRegistry(java.util.Collections.unmodifiableMap(ranks), defaultRank);
        registry.defaultRankUsesRankCommand = cfg.bool("default-rank-can-use-rank-command");
        return registry;
    }

    private static boolean grantsDangerous(Rank rank) {
        return DANGEROUS_FOR_DEFAULT.stream().anyMatch(node -> Boolean.TRUE.equals(rank.permissions().get(node)));
    }

    private static Rank build(Cfg cfg, RawRank raw, Map<String, RawRank> all,
                              Map<String, Map<String, Boolean>> resolved) {
        ConfigurationSection s = raw.section();
        String where = "ranks." + raw.id() + ".";

        String displayName = s.getString("display-name", raw.id().toUpperCase(Locale.ROOT));
        String prefix = s.getString("prefix", displayName);
        ColorSpec prefixColor = color(cfg, s, where, "prefix-color", ColorSpec.of(WHITE));
        ColorSpec nameColor = color(cfg, s, where, "name-color", ColorSpec.of(GRAY));
        ColorSpec chatColor = null;
        String chatColorRaw = s.getString("chat-color", "");
        if (!chatColorRaw.isBlank()) {
            chatColor = ColorSpec.parse(chatColorRaw);
            if (chatColor == null) {
                cfg.warn(where + "chat-color is not a valid colour or gradient, so it is ignored.");
            }
        }
        List<String> nametag = Cfg.linesFrom(s, "nametag");
        String chatFormat = s.getString("chat-format", "");
        if (!chatFormat.isBlank() && !chatFormat.contains("<message>")) {
            cfg.warn(where + "chat-format must contain <message>, so it is ignored.");
            chatFormat = "";
        }

        Set<String> canManage = new LinkedHashSet<>();
        for (String target : s.getStringList("can-manage")) {
            String id = target.toLowerCase(Locale.ROOT).trim();
            if (id.equals("*")) {
                canManage.addAll(all.keySet());
            } else if (all.containsKey(id)) {
                canManage.add(id);
            } else {
                cfg.warn(where + "can-manage lists unknown rank '" + target + "'. Ignoring it.");
            }
        }

        return new Rank(
                raw.id(),
                displayName,
                s.getInt("weight", 0),
                s.getBoolean("show-prefix", true),
                prefix,
                prefixColor,
                s.getBoolean("prefix-bold", false),
                nameColor,
                chatColor,
                chatFormat,
                s.getString("tab-format", ""),
                nametag == null ? List.of() : nametag,
                Set.copyOf(canManage),
                Map.copyOf(permissions(cfg, raw.id(), all, resolved, new HashSet<>())),
                multiplier(cfg, s, where, "coin-multiplier"),
                multiplier(cfg, s, where, "xp-multiplier"),
                picture(cfg, s, where, com.phuwmc.core.core.Pictures.rank(raw.id(), com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(displayName)))));
    }

    /** ranks.yml "picture": a name in the resource pack, "none", or nothing for the one that fits. */
    static String picture(Cfg cfg, ConfigurationSection s, String where, String fits) {
        String own = s.getString("picture", "").trim().toLowerCase(Locale.ROOT);
        if (own.isEmpty()) {
            return fits;
        }
        if (!own.equals("none") && !com.phuwmc.core.core.Pictures.name(own)) {
            cfg.warn(where + "picture can only have letters, digits and _. Using the usual one.");
            return fits;
        }
        return own.equals("none") ? null : own;
    }

    /** How many times the usual coins or XP this rank earns: 1 = normal, 0 to 10. */
    private static double multiplier(Cfg cfg, ConfigurationSection s, String where, String key) {
        if (!s.contains(key)) {
            return 1.0;
        }
        double value = s.getDouble(key, 1.0);
        if (!(value >= 0 && value <= 10)) {
            cfg.warn(where + key + " must be between 0 and 10. Using 1.");
            return 1.0;
        }
        return value;
    }

    private static ColorSpec color(Cfg cfg, ConfigurationSection s, String where, String key, ColorSpec fallback) {
        String value = s.getString(key);
        if (value == null) {
            return fallback;
        }
        ColorSpec parsed = ColorSpec.parse(value);
        if (parsed == null) {
            cfg.warn(where + key + " is not a valid colour. Use \"#RRGGBB\" in quotes, a name like gray,"
                    + " or a gradient like \"#FF0000 to #0000FF\".");
            return fallback;
        }
        return parsed;
    }

    /** Parent ranks first, then this rank's own nodes, so a child can override what it inherits. */
    private static Map<String, Boolean> permissions(Cfg cfg, String id, Map<String, RawRank> all,
                                                    Map<String, Map<String, Boolean>> resolved, Set<String> visiting) {
        Map<String, Boolean> cached = resolved.get(id);
        if (cached != null) {
            return cached;
        }
        if (!visiting.add(id)) {
            cfg.warn("ranks." + id + ".inherits creates a loop. Inheritance stops here.");
            return Map.of();
        }
        ConfigurationSection s = all.get(id).section();
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (String parent : s.getStringList("inherits")) {
            String parentId = parent.toLowerCase(Locale.ROOT).trim();
            if (!all.containsKey(parentId)) {
                cfg.warn("ranks." + id + ".inherits lists unknown rank '" + parent + "'. Ignoring it.");
                continue;
            }
            result.putAll(permissions(cfg, parentId, all, resolved, visiting));
        }
        for (String entry : s.getStringList("permissions")) {
            String node = entry.trim();
            boolean value = true;
            if (node.startsWith("-")) {
                value = false;
                node = node.substring(1).trim();
            }
            if (node.isEmpty() || node.contains(" ")) {
                cfg.warn("ranks." + id + ".permissions has an invalid entry '" + entry + "'. Ignoring it.");
                continue;
            }
            if (node.equals("*")) {
                cfg.warn("ranks." + id + ".permissions: '*' is not supported. List nodes explicitly"
                        + " (phuwmc.admin covers all PHUWMC commands).");
                continue;
            }
            result.put(node.toLowerCase(Locale.ROOT), value);
        }
        visiting.remove(id);
        resolved.put(id, result);
        return result;
    }
}
