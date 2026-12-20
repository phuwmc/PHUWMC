package com.phuwmc.core.minigames.ctw;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Capture the Wool: Red against Blue (2 to 20 players) on floating islands. Each team's wool
 * sits at its base; a player takes the other team's wool, carries it home and places it in one
 * of their own monument's slots. Three captures win. Players build and dig freely inside the
 * arena, respawn with a fresh kit, and the arena is put back afterwards by the framework.
 * Settings are in ctw.yml.
 */
public final class CtwGame implements GameType {

    public static final String ID = "ctw";

    /** One line of the kit: a Minecraft item's name (upper case) and how many. */
    public record KitItem(String item, int amount) {

        /**
         * "IRON_SWORD", "arrow 64", "minecraft:cooked_beef 32": an item's name and how many (1 when left
         * out). Null when the line isn't written like that. Whether Minecraft has such an item is
         * checked when the settings are loaded.
         */
        public static KitItem parse(String line) {
            String[] parts = line == null ? new String[0] : line.trim().split("\\s+");
            if (parts.length == 0 || parts.length > 2) {
                return null;
            }
            String name = parts[0].toUpperCase(Locale.ROOT);
            if (name.startsWith("MINECRAFT:")) {
                name = name.substring(10);
            }
            if (!name.matches("[A-Z][A-Z0-9_]*")) {
                return null;
            }
            int amount = 1;
            if (parts.length == 2) {
                try {
                    amount = Integer.parseInt(parts[1]);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return amount < 1 || amount > 2304 ? null : new KitItem(name, amount);
        }

        /** The item, or null when Minecraft has none of that name. */
        public Material material() {
            Material m = Material.matchMaterial(item);
            return m == null || !m.isItem() || m.isAir() ? null : m;
        }
    }

    /**
     * @param capturesToWin    wool a team must capture to win
     * @param dropOnDeath      true: a carrier who dies leaves the wool where they died; false: it goes straight back
     * @param returnSeconds    how long a dropped wool lies there before it goes back by itself (0 = until someone touches it)
     * @param pickupRadius     how close a player must be to a dropped wool to touch it
     * @param spawnProtection  seconds after a respawn in which a player can't be hurt (0 = none)
     * @param spawnRadius      nobody can build or dig this close to a spawn point (0 = no protection)
     * @param captureXp        extra match XP for each wool a player captures, as a share of their match XP
     * @param captureCoins     the same for coins
     * @param perfectCoins     coins for capturing every wool your team needed yourself
     * @param perfectMinPlayers the fewest players a match must start with for that to count
     * @param firstBowCoins    coins for the first bow kill of the match
     */
    public record Settings(int startCountdown, int maxSeconds, int capturesToWin, boolean dropOnDeath, int returnSeconds,
                           double pickupRadius, int spawnProtection, int spawnRadius, List<KitItem> kit, double captureXp,
                           double captureCoins, long perfectCoins, int perfectMinPlayers, long firstBowCoins,
                           List<String> boardTitle, List<String> boardLines, int woolPadRadius, int monumentRadius,
                           boolean crafting, boolean fire, boolean containers, boolean drops,
                           boolean explosions, int speed, boolean suddenDeath, int suddenDeathSeconds) {

        static Settings from(Cfg c) {
            List<KitItem> kit = new ArrayList<>();
            for (String line : c.lines("kit.items")) {
                KitItem item = KitItem.parse(line);
                if (item == null || item.material() == null) {
                    c.warn("kit.items: \"" + line + "\" should be a Minecraft item and an amount, like \"ARROW 64\". Left out.");
                } else {
                    kit.add(item);
                }
            }
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 7200),
                    c.integer("captures-to-win", 1, 9), c.bool("wool.drop-on-death"), c.integer("wool.return-seconds", 0, 600),
                    c.decimal("wool.pickup-radius", 0.5, 5.0), c.integer("respawn-protection-seconds", 0, 30),
                    c.integer("spawn-protection-radius", 0, 16), List.copyOf(kit),
                    c.decimal("rewards.capture.xp-multiplier", 0.0, 10.0), c.decimal("rewards.capture.coin-multiplier", 0.0, 10.0),
                    c.integer("rewards.perfect-run.coins", 0, 1_000_000), c.integer("rewards.perfect-run.min-players", 2, 20),
                    c.integer("rewards.first-bow-kill.coins", 0, 1_000_000),
                    List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")),
                    c.integer("wool.pad-protection-radius", 0, 16), c.integer("monument-protection-radius", 0, 16),
                    c.bool("crafting-tables"), c.bool("fire"), c.bool("containers"), c.bool("drop-items"),
                    c.bool("explosions"), c.integer("speed-boost", 0, 10),
                    !"draw".equalsIgnoreCase(c.string("time-up-tie").trim()), c.integer("sudden-death-seconds", 10, 600));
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
        // Where each team appears, where each team's wool sits, and the three slots of each team's monument.
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("red", 1, false, false),
                new ArenaRequirements.Group("blue", 1, false, false),
                new ArenaRequirements.Group("redwool", 1, false, false), new ArenaRequirements.Group("bluewool", 1, false, false),
                new ArenaRequirements.Group("redmonument", 1, false, false),
                new ArenaRequirements.Group("bluemonument", 1, false, false)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "ctw.yml");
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
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return com.phuwmc.core.minigames.framework.BetSide.RED_BLUE;
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new CtwMatch(minigames, this, arena);
    }
}
