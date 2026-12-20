package com.phuwmc.core.minigames.pillars;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pillars of Fortune, Solo: up to 8 players, each on their own pillar, random items on a
 * timer, last one alive wins. Settings and the loot table are in pillars.yml.
 */
public final class PillarsGame implements GameType {

    public static final String ID = "pillars";

    public record Settings(int startCountdown, Material cage, PotionEffectType startEffect, int startEffectSeconds,
                           int startEffectLevel, int lootInterval, int maxMinutes, LootTable loot, List<Material> anything,
                           List<String> boardTitle, List<String> boardLines) {

        static Settings from(Cfg c) {
            Material cage = Material.matchMaterial(c.string("cage.material"));
            if (cage == null || !cage.isBlock()) {
                c.warn("cage.material: \"" + c.string("cage.material") + "\" is not a block. Using GLASS.");
                cage = Material.GLASS;
            }
            PotionEffectType effect = null;
            String effectName = c.string("start-effect.type").toLowerCase(Locale.ROOT);
            if (!effectName.isBlank() && !effectName.equals("none")) {
                NamespacedKey key = NamespacedKey.fromString(effectName);
                effect = key == null ? null : Registry.POTION_EFFECT_TYPE.get(key);
                if (effect == null) {
                    c.warn("start-effect.type: \"" + effectName + "\" is not an effect (e.g. slow_falling, resistance, none).");
                }
            }
            // Loot: bans first, then every category's entries checked against real items.
            List<String> bannedNames = new ArrayList<>();
            for (String b : c.lines("loot.banned")) {
                bannedNames.add(b.toUpperCase(Locale.ROOT).replace("MINECRAFT:", ""));
            }
            List<LootTable.Category> categories = new ArrayList<>();
            ConfigurationSection section = c.user().isConfigurationSection("loot.categories")
                    ? c.user().getConfigurationSection("loot.categories")
                    : c.bundled() == null ? null : c.bundled().getConfigurationSection("loot.categories");
            if (section != null) {
                for (String name : section.getKeys(false)) {
                    ConfigurationSection cat = section.getConfigurationSection(name);
                    if (cat == null) {
                        continue;
                    }
                    List<LootTable.Entry> entries = new ArrayList<>();
                    List<String> problems = new ArrayList<>();
                    for (String line : cat.getStringList("items")) {
                        LootTable.Entry e = LootTable.parse(line, problems);
                        if (e == null) {
                            continue;
                        }
                        if (!e.item().equals("ANY")) {
                            Material m = Material.matchMaterial(e.item());
                            if (m == null || !m.isItem()) {
                                problems.add("\"" + line + "\": " + e.item() + " is not an item");
                                continue;
                            }
                            if (LootTable.alwaysBanned(e.item()) || bannedNames.contains(e.item())) {
                                problems.add("\"" + line + "\": " + e.item() + " is banned, so it is never given");
                                continue;
                            }
                            if (e.max() > m.getMaxStackSize() * 4) {
                                problems.add("\"" + line + "\": at most " + m.getMaxStackSize() * 4 + " of this item");
                                continue;
                            }
                        }
                        entries.add(e);
                    }
                    for (String p : problems) {
                        c.warn("loot.categories." + name + ": " + p + ".");
                    }
                    categories.add(new LootTable.Category(name, Math.max(0, cat.getInt("weight", 1)), entries));
                }
            }
            LootTable loot = new LootTable(categories);
            if (loot.isEmpty()) {
                c.warn("loot.categories has nothing that can be given, so players would get no items.");
            }
            List<Material> anything = new ArrayList<>();
            for (Material m : Material.values()) {
                String n = m.name();
                if (m.isItem() && !m.isLegacy() && !m.isAir() && !LootTable.alwaysBanned(n) && !bannedNames.contains(n)) {
                    anything.add(m);
                }
            }
            return new Settings(c.integer("start-countdown-seconds", 3, 60), cage, effect,
                    c.integer("start-effect.seconds", 0, 600), c.integer("start-effect.level", 1, 10),
                    c.integer("loot.interval-seconds", 1, 120), c.integer("max-minutes", 1, 120), loot, List.copyOf(anything),
                    List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")));
        }
    }

    private ConfigFile file;
    private volatile Settings settings;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int defaultMinPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return maxPlayers;
    }

    /** max-players in the game's file (16 when it isn't set). */
    private volatile int maxPlayers = 16;

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(
                // Where each player stands on top of their pillar.
                new ArenaRequirements.Group("pillar", 2, true, false),
                // Where each starting cage is built. Left out = the cage is built around the pillar point.
                new ArenaRequirements.Group("cage", 2, true, true)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "pillars.yml");
        }
        ConfigFile.Loaded<Settings> loaded = file.load(c -> {
            maxPlayers = c.integer("max-players", 2, 100);
            return Settings.from(c);
        });
        if (loaded.value() != null) {
            settings = loaded.value();
        } else if (settings == null) {
            settings = file.loadBundled(Settings::from);
        }
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    @Override
    public List<String> scoreboardTitle() {
        return settings == null ? List.of() : settings.boardTitle();
    }

    @Override
    public List<String> scoreboardLines() {
        return settings == null ? List.of() : settings.boardLines();
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new PillarsMatch(minigames, this, arena);
    }
}
