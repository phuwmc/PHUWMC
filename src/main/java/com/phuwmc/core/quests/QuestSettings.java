package com.phuwmc.core.quests;

import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** quests.yml. */
public record QuestSettings(ZoneId zone, boolean greet, int minSeconds, Map<String, List<Quest>> daily, long allCoins, long allXp,
                            List<Long> streakCoins, long weekBonus, String title, String subtitle, List<Sounds.Entry> sound, List<Achievement> achievements, List<Tier> tiers, List<Gift> gifts, List<PlayReward> playtime) {

    static final Set<String> QUEST_TYPES = Set.of("play", "play-game", "different", "win", "podium", "kills", "minutes", "session", "challenge");
    static final Set<String> ACHIEVEMENT_TYPES = Set.of("games", "wins", "kills", "every-game", "sessions", "session-wins", "hours", "level", "streak", "quests");
    static final List<String> SIZES = List.of("easy", "medium", "hard");

    /** What waits for someone who was away for at least so many days. */
    public record Gift(int days, long coins, long xp) {
    }

    /** What can be claimed once after playing for so many hours in all. */
    public record PlayReward(int hours, long coins, long xp) {
    }

    /** One quest that can be picked for a day. */
    public record Quest(String id, String type, int amount, long coins, long xp, String text) {
    }

    /** One achievement. amount is 0 for "every game": how many there are is only known by the servers. */
    public record Achievement(String id, String type, int amount, long coins, long xp, String icon, String name, String text) {
    }

    /** What is made for every game: "play", "win" or "hours", in steps. */
    public record Tier(String type, List<Long> needs, List<Long> coins, List<Long> xp, String text) {
    }

    public static QuestSettings from(Cfg c) {
        ZoneId zone;
        try {
            zone = ZoneId.of(c.string("timezone").trim());
        } catch (DateTimeException e) {
            c.warn("timezone: \"" + c.string("timezone") + "\" is not a time zone like Australia/Brisbane. Using that one.");
            zone = ZoneId.of("Australia/Brisbane");
        }
        Map<String, List<Quest>> daily = new LinkedHashMap<>();
        for (String size : SIZES) {
            List<Quest> list = new ArrayList<>();
            ConfigurationSection section = section(c, "daily." + size);
            for (String id : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(id);
                String where = "daily." + size + "." + id;
                if (s == null || !QUEST_TYPES.contains(s.getString("type", ""))) {
                    c.warn(where + ": type must be one of " + String.join(", ", QUEST_TYPES.stream().sorted().toList()) + ". Left out.");
                    continue;
                }
                list.add(new Quest(id, s.getString("type"), Math.max(1, s.getInt("amount", 1)), pay(s, "coins"), pay(s, "xp"), s.getString("text", id)));
            }
            daily.put(size, List.copyOf(list));
        }
        List<Achievement> achievements = new ArrayList<>();
        ConfigurationSection all = section(c, "achievements");
        for (String id : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null || !ACHIEVEMENT_TYPES.contains(s.getString("type", ""))) {
                c.warn("achievements." + id + ": type must be one of " + String.join(", ", ACHIEVEMENT_TYPES.stream().sorted().toList()) + ". Left out.");
                continue;
            }
            String type = s.getString("type");
            achievements.add(new Achievement(id, type, type.equals("every-game") ? 0 : Math.max(1, s.getInt("amount", 1)), pay(s, "coins"), pay(s, "xp"),
                    s.getString("icon", "PAPER"), s.getString("name", id), s.getString("text", "")));
        }
        List<Tier> tiers = new ArrayList<>();
        ConfigurationSection per = section(c, "per-game");
        for (String type : List.of("play", "win", "hours")) {
            ConfigurationSection s = per.getConfigurationSection(type);
            if (s != null && !s.getLongList("needs").isEmpty()) {
                tiers.add(new Tier(type, s.getLongList("needs").stream().map(n -> Math.max(1, n)).toList(), s.getLongList("coins"), s.getLongList("xp"), s.getString("text", type)));
            }
        }
        List<Gift> gifts = new ArrayList<>();
        ConfigurationSection back = section(c, "welcome-back");
        for (String id : back.getKeys(false)) {
            ConfigurationSection s = back.getConfigurationSection(id);
            if (s == null || s.getInt("days", 0) < 2) {
                c.warn("welcome-back." + id + ": days must be a number of 2 or more. Left out.");
                continue;
            }
            gifts.add(new Gift(s.getInt("days"), pay(s, "coins"), pay(s, "xp")));
        }
        gifts.sort(java.util.Comparator.comparingInt(Gift::days));
        List<PlayReward> playtime = new ArrayList<>();
        ConfigurationSection hours = section(c, "playtime-rewards");
        for (String id : hours.getKeys(false)) {
            ConfigurationSection s = hours.getConfigurationSection(id);
            if (s == null || !id.matches("[1-9]\\d{0,4}h")) {
                c.warn("playtime-rewards." + id + ": must be called after its hours, like 10h. Left out.");
                continue;
            }
            playtime.add(new PlayReward(Integer.parseInt(id.substring(0, id.length() - 1)), pay(s, "coins"), pay(s, "xp")));
        }
        playtime.sort(java.util.Comparator.comparingInt(PlayReward::hours));
        List<Long> streak = c.lines("streak.coins").stream().map(x -> {
            try {
                return Math.max(0L, Long.parseLong(x.trim()));
            } catch (NumberFormatException e) {
                c.warn("streak.coins: \"" + x + "\" is not a number. Using 0.");
                return 0L;
            }
        }).toList();
        return new QuestSettings(zone, c.bool("greet"), c.integer("min-seconds", 0, 3600), daily, c.integer("all-three.coins", 0, 1_000_000), c.integer("all-three.xp", 0, 1_000_000),
                streak, c.integer("streak.week-bonus", 0, 1_000_000), c.string("streak.title"), c.string("streak.subtitle"), Sounds.parse(c, "streak.sound"), List.copyOf(achievements), List.copyOf(tiers), List.copyOf(gifts), List.copyOf(playtime));
    }

    private static ConfigurationSection section(Cfg c, String path) {
        ConfigurationSection s = c.section(path);
        s = s != null ? s : c.bundled().getConfigurationSection(path);
        return s != null ? s : new org.bukkit.configuration.MemoryConfiguration();
    }

    private static long pay(ConfigurationSection s, String key) {
        return Math.max(0, Math.min(1_000_000, s.getLong(key, 0)));
    }

    /** The gift for being away this many days, or null: not long enough. */
    Gift gift(int away) {
        return gifts.stream().filter(g -> away >= g.days()).reduce((a, b) -> b).orElse(null);
    }

    /** What the so-manieth day in a row pays. */
    long streakPay(int day) {
        if (day < 1) {
            return 0;
        }
        long coins = streakCoins.isEmpty() ? 0 : streakCoins.get(Math.min(day, streakCoins.size()) - 1);
        return coins + (day % 7 == 0 ? weekBonus : 0);
    }
}
