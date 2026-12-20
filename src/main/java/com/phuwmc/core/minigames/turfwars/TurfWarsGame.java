package com.phuwmc.core.minigames.turfwars;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turf Wars, as Mineplex ran it: Red against Blue on a floor split into lines. Build time
 * (wool forts, no fighting) and combat time (bows; an arrow hit kills) take turns; every kill
 * takes lines from the other team, more each round. You can't step onto the other team's turf
 * (Infiltrators can, getting slower). A team with no lines left loses; after 15 minutes the
 * team with more lines wins. Settings are in turfwars.yml.
 */
public final class TurfWarsGame implements GameType {

    public static final String ID = "turfwars";

    public enum KitId {
        MARKSMAN, INFILTRATOR, SHREDDER;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static KitId of(String key) {
            for (KitId k : values()) {
                if (k.key().equalsIgnoreCase(key)) {
                    return k;
                }
            }
            return null;
        }
    }

    /**
     * One kit.
     *
     * @param arrowEvery  seconds for each new arrow
     * @param maxArrows   most arrows held at once
     * @param arrowDamage damage of one arrow; 0 = any hit kills
     * @param swordDamage damage of a sword hit (Infiltrator); 0 = no sword
     * @param barrage     extra arrows fired by a fully drawn bow (Shredder); 0 = none
     */
    public record Kit(KitId id, String name, Material icon, List<String> lore, long price, int arrowEvery, int maxArrows,
                      double arrowDamage, double swordDamage, int barrage, boolean entersEnemyTurf) {
    }

    public record Settings(int startCountdown, int maxSeconds, int firstBuild, int laterBuild, int combat, int linesStart,
                           int linesGrowth, int woolFirst, int woolLater, int woolRespawn, int woolRegenEvery, int woolRegenUpTo,
                           Material red, Material blue, Material neutral, double push, int slowEvery, int spawnRadius,
                           double spawnDamage, int spawnDamageEvery, Map<KitId, Kit> kits, String menuTitle,
                           List<String> boardTitle, List<String> boardLines, int longShot, int streakKills, double streakXpBonus,
                           int lives, int returnSeconds, int returnWarn, boolean fallDamage) {

        static Settings from(Cfg c) {
            Map<KitId, Kit> kits = new java.util.EnumMap<>(KitId.class);
            for (KitId id : KitId.values()) {
                String k = "kits." + id.key() + ".";
                kits.put(id, new Kit(id, c.string(k + "name"), material(c, k + "icon", Material.BOW), List.copyOf(c.lines(k + "description")),
                        c.integer(k + "price", 0, 1_000_000_000), c.integer(k + "arrow-every-seconds", 1, 600),
                        c.integer(k + "max-arrows", 0, 64), c.decimal(k + "arrow-damage", 0.0, 1000.0),
                        id == KitId.INFILTRATOR ? c.decimal(k + "sword-damage", 0.0, 1000.0) : 0.0,
                        id == KitId.SHREDDER ? c.integer(k + "barrage-arrows", 0, 20) : 0, id == KitId.INFILTRATOR));
            }
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 7200),
                    c.integer("build.first-seconds", 5, 600), c.integer("build.later-seconds", 5, 600),
                    c.integer("combat-seconds", 10, 1200), c.integer("lines-per-kill.first-round", 1, 100),
                    c.integer("lines-per-kill.more-each-round", 0, 100), c.integer("wool.first-round", 0, 256),
                    c.integer("wool.later-rounds", 0, 256), c.integer("wool.after-respawn", 0, 256),
                    c.integer("wool.regen.every-seconds", 1, 600), c.integer("wool.regen.up-to", 0, 64),
                    material(c, "floor.red", Material.RED_TERRACOTTA), material(c, "floor.blue", Material.BLUE_TERRACOTTA),
                    material(c, "floor.neutral", Material.WHITE_TERRACOTTA), c.decimal("border.push", 0.2, 5.0),
                    c.integer("infiltrator.slower-every-seconds", 1, 60), c.integer("enemy-spawn.radius", 0, 32),
                    c.decimal("enemy-spawn.damage", 0.0, 40.0), c.integer("enemy-spawn.every-seconds", 1, 60),
                    kits, c.string("kit-menu-title"), List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")),
                    c.integer("long-shot-blocks", 0, 500), c.integer("killstreak.kills", 0, 1000), c.decimal("killstreak.xp-bonus", 0.0, 10.0),
                    c.integer("lives", 0, 99), c.integer("return-to-turf.seconds", 0, 600), c.integer("return-to-turf.warn-at-seconds", 0, 600),
                    c.bool("fall-damage"));
        }

        private static Material material(Cfg c, String path, Material fallback) {
            Material m = Material.matchMaterial(c.string(path));
            if (m == null || !m.isBlock() && !m.isItem()) {
                c.warn(path + ": \"" + c.string(path) + "\" is not a Minecraft block or item. Using " + fallback.name() + ".");
                return fallback;
            }
            return m;
        }

        /** How many lines a kill takes in a round (1-based). */
        public int linesPerKill(int round) {
            return linesStart + Math.max(0, round - 1) * linesGrowth;
        }
    }

    private ConfigFile file;
    private volatile Settings settings;
    private PHUWMCCore plugin;
    /** The kit each player last picked (kept until a restart). */
    private final Map<UUID, KitId> chosen = new ConcurrentHashMap<>();
    /** The paid kits each player owns, once read from the database. */
    private final Map<UUID, Set<KitId>> owned = new ConcurrentHashMap<>();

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
        // Where each team appears, and two opposite corners of the floor that gets coloured.
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("red", 1, false, false),
                new ArenaRequirements.Group("blue", 1, false, false), new ArenaRequirements.Group("floor", 2, false, false)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        this.plugin = plugin;
        if (file == null) {
            file = new ConfigFile(plugin, "turfwars.yml");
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
        return new TurfMatch(minigames, this, arena);
    }

    // ---- Kits -------------------------------------------------------------------------------

    public KitId chosen(UUID id) {
        return chosen.getOrDefault(id, KitId.MARKSMAN);
    }

    /** Remembers a player's kit, in the database too, so it is still theirs after a restart. */
    void choose(UUID id, KitId kit) {
        if (chosen.put(id, kit) == kit || plugin == null || plugin.database() == null) {
            return;
        }
        plugin.database().transaction(c -> {
            try (java.sql.PreparedStatement s = c.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward LIKE ?")) {
                s.setString(1, id.toString());
                s.setString(2, CHOSEN + "%");
                s.executeUpdate();
            }
            return RewardFlags.claim(c, id, CHOSEN + kit.key());
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Turf Wars] Could not save the kit " + id + " picked: " + e);
            return false;
        });
    }

    /** reward_flags row holding the kit a player picked last ("turfwars-chosen:infiltrator"). */
    static final String CHOSEN = ID + "-chosen:";

    static String flag(KitId kit) {
        return ID + "-kit:" + kit.key();
    }

    /** True when the player may use the kit: it's free, or they bought it. */
    public boolean owns(UUID id, KitId kit) {
        Kit k = settings.kits().get(kit);
        return k.price() <= 0 || owned.getOrDefault(id, Set.of()).contains(kit);
    }

    /**
     * Reads which paid kits a player owns and the kit they picked last (once per player until a
     * restart), then runs {@code loaded} on the server thread. Already known: runs it at once.
     */
    void loadOwned(UUID id, Runnable loaded) {
        if (owned.containsKey(id) || plugin == null || plugin.database() == null) {
            loaded.run();
            return;
        }
        plugin.database().query(c -> {
            Set<KitId> have = new HashSet<>();
            for (KitId k : KitId.values()) {
                if (RewardFlags.has(c, id, flag(k))) {
                    have.add(k);
                }
            }
            KitId last = null;
            try (java.sql.PreparedStatement s = c.prepareStatement("SELECT reward FROM reward_flags WHERE uuid = ? AND reward LIKE ? LIMIT 1")) {
                s.setString(1, id.toString());
                s.setString(2, CHOSEN + "%");
                try (java.sql.ResultSet rs = s.executeQuery()) {
                    if (rs.next()) {
                        last = KitId.of(rs.getString(1).substring(CHOSEN.length()));
                    }
                }
            }
            return new Object[]{have, last};
        }).whenComplete((r, error) -> plugin.sync(() -> {
            if (r != null) {
                @SuppressWarnings("unchecked") Set<KitId> have = (Set<KitId>) r[0];
                owned.put(id, java.util.Collections.synchronizedSet(have));
                if (r[1] instanceof KitId last) {
                    chosen.putIfAbsent(id, last);
                }
            }
            loaded.run();
        }));
    }

    /** What happened when someone tried to buy a kit. */
    public enum Bought { BOUGHT, ALREADY, NOT_ENOUGH, NO_COINS, FAILED }

    /** Buys a kit with coins: the coins and the ownership are one transaction. Completes on the server thread's side of nothing: callers sync. */
    CompletableFuture<Bought> buy(UUID id, KitId kit) {
        Kit k = settings.kits().get(kit);
        if (plugin == null || plugin.database() == null || plugin.economy() == null || !plugin.economy().isEnabled()) {
            return CompletableFuture.completedFuture(Bought.NO_COINS);
        }
        return plugin.database().transaction(c -> {
            if (RewardFlags.has(c, id, flag(kit))) {
                return -1L;
            }
            long balance = CoinLedger.spend(c, id, k.price(), "turfwars-kit", "Turf Wars kit " + kit.key());
            RewardFlags.claim(c, id, flag(kit));
            return balance;
        }).handle((balance, error) -> {
            if (error != null) {
                Throwable t = error;
                while (t.getCause() != null && !(t instanceof CoinLedger.CoinException)) {
                    t = t.getCause();
                }
                return t instanceof CoinLedger.CoinException ? Bought.NOT_ENOUGH : Bought.FAILED;
            }
            owned.computeIfAbsent(id, x -> java.util.Collections.synchronizedSet(new HashSet<>())).add(kit);
            if (balance >= 0) {
                plugin.economy().cached(id, balance);
                return Bought.BOUGHT;
            }
            return Bought.ALREADY;
        });
    }

    List<Kit> kits() {
        return new ArrayList<>(settings.kits().values());
    }
}
