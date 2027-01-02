package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.ArenaStore;
import com.phuwmc.core.minigames.framework.GameInfo;
import com.phuwmc.core.minigames.framework.GameRegistry;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.Sessions;
import com.phuwmc.core.minigames.framework.VoidGenerator;
import com.phuwmc.core.minigames.pillars.PillarsGame;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The minigames framework (module "minigames", minigames.yml). It owns what every game
 * shares: the registry of games, arenas (boxes with numbered points, independent of any game's
 * rules), the worlds arenas are built in, the hub, and the saving and restoring of what a
 * player had before a game. Games (first: Pillars of Fortune) plug into it.
 */
public final class MinigamesModule extends Module implements Listener {

    public static final String USE = "phuwmc.minigames", MOD = "phuwmc.minigames.mod", ADMIN = "phuwmc.minigames.admin";

    /**
     * Moves a player for a game. Anything riding the player (their name tag) is let go first,
     * because a player who is being ridden can't be sent to another world.
     *
     * The destination's chunk is loaded first and the player is then moved in one step. Letting
     * go and moving must happen in the same tick: the name tag is put back on the player a tick
     * later, so a teleport that waits for a chunk in between finds them ridden again and is
     * refused (players stayed in the waiting lobby while their match started without them).
     */
    public java.util.concurrent.CompletableFuture<Boolean> move(Player p, Location to) {
        if (to == null || to.getWorld() == null) {
            plugin.getLogger().warning("[Minigames] " + p.getName() + " could not be moved: the destination's world is not loaded.");
            return java.util.concurrent.CompletableFuture.completedFuture(false);
        }
        return to.getWorld().getChunkAtAsync(to).thenApply(chunk -> {
            if (!p.isOnline()) {
                return false;
            }
            p.leaveVehicle();
            p.eject();
            boolean ok = p.teleport(to, PlayerTeleportEvent.TeleportCause.PLUGIN);
            if (!ok) {
                plugin.getLogger().warning("[Minigames] " + p.getName() + " could not be moved to " + to.getWorld().getName()
                        + " " + to.getBlockX() + " " + to.getBlockY() + " " + to.getBlockZ() + ": the teleport was refused.");
            }
            return ok;
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Minigames] " + p.getName() + " could not be moved to " + to.getWorld().getName()
                    + ": " + e);
            return false;
        });
    }

    public record Settings(Map<String, GameInfo> games, int lobbyCountdown, int fullCountdown, int endSeconds,
                           int resetBlocksPerTick, java.util.Set<String> allowedCommands, boolean separateChat,
                           String chatFormat, List<String> lobbyBoardTitle, List<String> lobbyBoardLines,
                           Podium.Settings results, long maxArenaBlocks, boolean keepParties, int maxTeamDifference,
                           boolean joinNotice, int joinNoticeDelay, int joinNoticeCooldown, Rejoin rejoin,
                           String wordOne, String wordMany, java.util.Set<String> lobbyCommands, NowPlaying nowPlaying) {

        /** minigames.yml's now-playing: %mg_now_game% and %mg_now_time% for the sidebar. */
        public record NowPlaying(String none, String time, String waiting) {
        }

        /**
         * minigames.yml's rejoin: whether a living player who leaves keeps their place, how long they may stay
         * away, how recent a hit makes leaving count as running from a fight, and whether new players can join
         * a match that has started.
         */
        public record Rejoin(boolean enabled, int keepSeconds, int combatSeconds, boolean lateJoin, boolean lateJoinPlaysNow, boolean ghosts,
                             boolean afkOut) {
        }
        /** Second and third place pay came later: a minigames.yml without them uses the built-in amounts. */
        private static long placeAmount(ConfigurationSection rewards, ConfigurationSection bundledGames, String game, String path) {
            if (rewards != null && rewards.contains(path)) {
                return amount(rewards, path);
            }
            ConfigurationSection built = bundledGames == null ? null : bundledGames.getConfigurationSection(game + ".rewards");
            return amount(built, path);
        }

        static Settings from(Cfg c) {
            Map<String, GameInfo> games = new LinkedHashMap<>();
            ConfigurationSection user = c.user().getConfigurationSection("games");
            ConfigurationSection bundled = c.bundled() == null ? null : c.bundled().getConfigurationSection("games");
            ConfigurationSection section = user != null ? user : bundled;
            if (section != null) {
                int next = 0;
                // A game added by a newer version isn't in an older minigames.yml yet: it is shown
                // with its built-in settings until the owner adds their own section for it.
                List<String> ids = new ArrayList<>(section.getKeys(false));
                if (bundled != null && section != bundled) {
                    for (String id : bundled.getKeys(false)) {
                        if (!section.contains(id)) {
                            ids.add(id);
                        }
                    }
                }
                for (String id : ids) {
                    ConfigurationSection g = section.contains(id) ? section.getConfigurationSection(id) : bundled.getConfigurationSection(id);
                    if (g == null) {
                        c.warn("games." + id + " should be a section with name, icon and description.");
                        continue;
                    }
                    String key = id.toLowerCase(Locale.ROOT);
                    String material = g.getString("material", "PAPER").toUpperCase(Locale.ROOT);
                    if (Material.matchMaterial(material) == null) {
                        c.warn("games." + id + ".material: \"" + material + "\" is not an item. Using PAPER.");
                        material = "PAPER";
                    }
                    List<String> description = Cfg.linesFrom(g, "description");
                    ConfigurationSection r = g.getConfigurationSection("rewards");
                    com.phuwmc.core.minigames.framework.Results.Rewards rewards = new com.phuwmc.core.minigames.framework.Results.Rewards(
                            amount(r, "play.coins"), amount(r, "play.xp"), amount(r, "kill.coins"), amount(r, "kill.xp"),
                            amount(r, "win.coins"), amount(r, "win.xp"),
                            r == null ? 30 : Math.max(0, r.getInt("min-seconds", 30)), r == null ? 7 : Math.max(0, r.getInt("max-kills-paid", 7)),
                            placeAmount(r, bundled, id, "second.coins"), placeAmount(r, bundled, id, "second.xp"),
                            placeAmount(r, bundled, id, "third.coins"), placeAmount(r, bundled, id, "third.xp"));
                    games.put(key, new GameInfo(key, g.getString("name", id), g.getString("icon", ""), material,
                            description == null ? List.of() : List.copyOf(description), g.getBoolean("enabled", false),
                            g.getInt("slot", next), Math.max(1, g.getInt("min-players", 2)), rewards,
                            List.copyOf(r != null && r.contains("party-coins") ? r.getIntegerList("party-coins")
                                    : bundled == null ? List.<Integer>of() : bundled.getIntegerList(id + ".rewards.party-coins"))));
                    next++;
                }
            }
            java.util.Set<String> inLobby = new java.util.HashSet<>();
            for (String cmd : c.lines("lobby-commands")) {
                inLobby.add(cmd.toLowerCase(Locale.ROOT).replace("/", "").trim());
            }
            java.util.Set<String> allowed = new java.util.HashSet<>();
            for (String cmd : c.lines("allowed-commands")) {
                allowed.add(cmd.toLowerCase(Locale.ROOT).replace("/", "").trim());
            }
            return new Settings(Collections.unmodifiableMap(games), c.integer("lobby.countdown-seconds", 3, 600),
                    c.integer("lobby.full-countdown-seconds", 1, 600), c.integer("end-seconds", 2, 60),
                    c.integer("reset-blocks-per-tick", 2000, 500000), java.util.Set.copyOf(allowed),
                    c.bool("chat.separate"), c.string("chat.spectator-prefix"),
                    List.of(c.string("lobby.scoreboard.title")), List.copyOf(c.lines("lobby.scoreboard.lines")),
                    new Podium.Settings(c.bool("results.enabled"), c.integer("results.stay-seconds", 0, 86_400),
                            List.copyOf(c.lines("results.names")), List.copyOf(c.lines("results.descriptions")),
                            c.integer("results.return-seconds", 0, 3600), c.bool("results.win-effects"),
                            List.of(List.copyOf(c.lines("results.poses.first")), List.copyOf(c.lines("results.poses.second")),
                                    List.copyOf(c.lines("results.poses.third")))),
                    c.integer("max-arena-blocks", 100_000, com.phuwmc.core.minigames.framework.ArenaSnapshot.MAX_BLOCKS),
                    c.bool("team-balance.keep-parties-together"), c.integer("team-balance.max-size-difference", 0, 16),
                    c.bool("join-notice.enabled"), c.integer("join-notice.delay-seconds", 0, 120),
                    c.integer("join-notice.cooldown-seconds", 0, 86_400),
                    new Rejoin(c.bool("rejoin.enabled"), c.integer("rejoin.keep-seconds", 0, 86_400),
                            c.integer("rejoin.combat-seconds", 0, 600), c.bool("rejoin.late-join"), c.bool("rejoin.late-join-plays-now"), c.bool("rejoin.ghosts"),
                            c.bool("remove-afk-players")),
                    c.string("participant-words.one"), c.string("participant-words.many"), java.util.Set.copyOf(inLobby),
                    new NowPlaying(c.string("now-playing.none"), c.string("now-playing.time"), c.string("now-playing.waiting")));
        }

        private static long amount(ConfigurationSection s, String path) {
            return s == null ? 0 : Math.max(0, s.getLong(path, 0));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final GameRegistry registry = new GameRegistry();
    private final ArenaStore arenas;
    private final Sessions sessions;
    private final File folder;
    /** Worlds PHUWMC creates and loads for arenas (minigames/worlds.yml), and the hub (minigames/locations.yml). */
    private final List<String> worlds = new ArrayList<>();
    private Pos hub;
    private final Map<String, Pos> waiting = new LinkedHashMap<>();
    /** Each game's results area: where players arrive, and its three pedestals (key "game.1" to "game.3"). */
    private final Map<String, Pos> results = new LinkedHashMap<>();
    private final Map<String, Pos> pedestals = new LinkedHashMap<>();
    private Podium podium;
    private final StatBoard board = new StatBoard(plugin, this);

    private int partyPlayers() {
        String id = PartyGames.ID;
        return runtime.inGame(id) + (party.session() == null ? 0
                : (int) party.session().names.keySet().stream().filter(x -> runtime.matchOf(x) != null).count());
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * A Nano Games value: this server's own, or on the lobby server of a network the game server's
     * (Offline / 0 when it isn't running).
     */
    private String party(String key, java.util.function.Supplier<String> here) {
        var net = plugin.network();
        if (net == null || !net.routesGames()) {
            return here.get();
        }
        var status = net.status(net.settings().games());
        if (status == null || !status.online()) {
            return switch (key) {
                case "status" -> "Offline";
                case "players", "waiting", "games" -> "0";
                case "starts-in" -> "-1";
                case "name" -> party.settings().name();
                default -> "";
            };
        }
        return status.data().getOrDefault("party." + key, key.equals("name") ? party.settings().name() : "");
    }

    /** "participant" for 1, "participants" for any other number. */
    String participants(int n) {
        Settings s = settings;
        return participantWord(n, s == null ? "ᴘᴀʀᴛɪᴄɪᴘᴀɴᴛ" : s.wordOne(), s == null ? "ᴘᴀʀᴛɪᴄɪᴘᴀɴᴛꜱ" : s.wordMany());
    }

    /** The word for one (exactly 1) or for any other number (0, 2, 3...). */
    static String participantWord(int n, String one, String many) {
        return n == 1 ? one : many;
    }

    /** How many stars a player has (Nano Games wins they keep; /claw spends them). */
    public int stars(java.util.UUID id) {
        return board.of(id, PartyGames.ID).captures();
    }

    /**
     * Takes one star from a player, in the database, only if they have one. True when one was taken.
     * Runs off the main thread; the sidebar and menus show the new count once it is done.
     */
    public java.util.concurrent.CompletableFuture<Boolean> spendStar(java.util.UUID id) {
        if (plugin.database() == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(false);
        }
        return plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("UPDATE minigame_stats SET captures = captures - 1 WHERE uuid = ? AND game = ? AND captures > 0")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                return st.executeUpdate() == 1;
            }
        }).whenComplete((ok, e) -> plugin.sync(() -> board.refresh(id)));
    }

    /** Sets a player's stars to exactly this many: /star set. */
    public java.util.concurrent.CompletableFuture<Integer> setStars(java.util.UUID id, int n) {
        if (plugin.database() == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(-1);
        }
        int to = Math.max(0, n);
        return plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("INSERT INTO minigame_stats (uuid, game, captures) VALUES (?, ?, ?)"
                    + " ON CONFLICT(uuid, game) DO UPDATE SET captures = excluded.captures")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                st.setInt(3, to);
                st.executeUpdate();
            }
            return to;
        }).whenComplete((v, e) -> plugin.sync(() -> board.refresh(id)));
    }

    /** Gives (or with a negative number takes, never below 0) stars: /claw give. */
    public java.util.concurrent.CompletableFuture<Integer> addStars(java.util.UUID id, int n) {
        if (plugin.database() == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(-1);
        }
        return plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("INSERT INTO minigame_stats (uuid, game, captures) VALUES (?, ?, ?)"
                    + " ON CONFLICT(uuid, game) DO UPDATE SET captures = MAX(0, captures + excluded.captures)")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                st.setInt(3, n);
                st.executeUpdate();
            }
            try (var st = c.prepareStatement("UPDATE minigame_stats SET captures = MAX(0, captures) WHERE uuid = ? AND game = ?")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                st.executeUpdate();
            }
            try (var st = c.prepareStatement("SELECT captures FROM minigame_stats WHERE uuid = ? AND game = ?")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                try (var rs = st.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        }).whenComplete((v, e) -> plugin.sync(() -> board.refresh(id)));
    }

    /** Reads a player's stars again (after /claw spent one in its own transaction). */
    public void refreshStars(java.util.UUID id) {
        board.refresh(id);
    }

    /** Gives a star back (a /claw pull that could not be finished). */
    public java.util.concurrent.CompletableFuture<Boolean> refundStar(java.util.UUID id) {
        if (plugin.database() == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(false);
        }
        return plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("UPDATE minigame_stats SET captures = captures + 1 WHERE uuid = ? AND game = ?")) {
                st.setString(1, id.toString());
                st.setString(2, PartyGames.ID);
                return st.executeUpdate() == 1;
            }
        }).whenComplete((ok, e) -> plugin.sync(() -> board.refresh(id)));
    }
    /** /minigames debug (see HitDebug). */
    private HitDebug hitDebug;

    /** A game's top ten by "wins" or "kills", for menus: name and value. */
    public List<com.phuwmc.core.minigames.framework.Results.Top> top(String game, String by) {
        return board.top(game.toLowerCase(Locale.ROOT), by);
    }

    Podium podium() {
        return podium;
    }

    /** In a waiting lobby or a match right now. */
    boolean inAnyGame(java.util.UUID id) {
        return runtime.lobbyOf(id) != null || runtime.matchOf(id) != null;
    }

    /**
     * The results area of a game. Nano Games has one ("party"), where a session ends; a game tried
     * on its own (/game test) only has one if it was set by name, and otherwise ends at the hub.
     */
    public Pos resultsPlace(String game) {
        return results.get(game.toLowerCase(Locale.ROOT));
    }

    public Pos podiumPlace(String game, int place) {
        return pedestals.get(Podium.key(game, place));
    }

    private final Runtime runtime;
    private final PartyGames party;

    public MinigamesModule(PHUWMCCore plugin) {
        super(plugin, "minigames");
        this.file = new ConfigFile(plugin, "minigames.yml");
        this.folder = new File(plugin.getDataFolder(), "minigames");
        this.arenas = new ArenaStore(new File(folder, "arenas"));
        this.sessions = new Sessions(new File(plugin.getDataFolder(), "data/minigames/sessions"), plugin.getLogger());
        this.sessions.beforeBegin(p -> {
            var cosmetics = plugin.cosmetics();
            if (cosmetics != null) {
                cosmetics.leaveWardrobe(p);
            }
        });
        registry.register(new PillarsGame());
        registry.register(new com.phuwmc.core.minigames.sumo.SumoGame());
        registry.register(new com.phuwmc.core.minigames.buildbattle.BuildBattleGame());
        registry.register(new com.phuwmc.core.minigames.turfwars.TurfWarsGame());
        registry.register(new com.phuwmc.core.minigames.ctw.CtwGame());
        registry.register(new com.phuwmc.core.minigames.tag.TagGame());
        registry.register(new com.phuwmc.core.minigames.blockparty.BlockPartyGame());
        registry.register(new com.phuwmc.core.minigames.ladder.LadderGame());
        registry.register(new com.phuwmc.core.minigames.sniper.SniperGame());
        registry.register(new com.phuwmc.core.minigames.murder.MurderGame());
        registry.register(new com.phuwmc.core.minigames.hunters.HuntersGame());
        registry.register(new com.phuwmc.core.minigames.hide.HideGame());
        registry.register(new com.phuwmc.core.minigames.colourrun.ColourRunGame());
        registry.register(new com.phuwmc.core.minigames.territory.TerritoryGame());
        registry.register(new com.phuwmc.core.minigames.trivia.TriviaGame());
        registry.register(new com.phuwmc.core.minigames.trytodeath.TryToDeathGame());
        registry.register(new com.phuwmc.core.minigames.slimewalls.SlimeWallsGame());
        registry.register(new com.phuwmc.core.minigames.snowdown.SnowdownGame());
        registry.register(new com.phuwmc.core.minigames.sabotage.SabotageGame());
        this.runtime = new Runtime(this, plugin);
        this.party = new PartyGames(this, plugin, runtime);
    }

    private BetMenu betMenu;
    private ArenaSetup setup;
    private ArenaTools tools;

    ArenaTools tools() {
        return tools;
    }

    ArenaSetup setup() {
        return setup;
    }

    /** Nano Games' BET menu: the players' heads, then how much to stake. */
    BetMenu betMenu() {
        return betMenu;
    }

    /** Nano Games: the one queue and session that plays every game back to back (party.yml). */
    PartyGames party() {
        return party;
    }

    /** True for a game's id and for Nano Games' own: both have a waiting lobby and a results area. */
    private boolean hasPlaces(String id) {
        return id != null && (registry.get(id.toLowerCase(Locale.ROOT)) != null || PartyGames.ID.equalsIgnoreCase(id));
    }

    public PHUWMCCore plugin() {
        return plugin;
    }

    File folder() {
        return folder;
    }

    final ArenaPacks packs = new ArenaPacks(plugin);

    /** The game a player is playing right now (in a match, still in it), or null. For other modules. */
    /** minigames.yml sounds (countdown ticks, the whoosh back to the hub). */
    private volatile GameSounds sounds = GameSounds.NONE;

    private void loadSounds() {
        ConfigFile.Loaded<GameSounds> loaded = file.load(GameSounds::from);
        sounds = loaded.value() != null ? loaded.value() : GameSounds.NONE;
    }

    public GameSounds sounds() {
        return sounds;
    }

    /** Takes a player back to where they came from (or the hub) after a game, with the return sound on arrival. */
    public java.util.concurrent.CompletableFuture<Boolean> moveBack(Player p, Location to) {
        return move(p, to).thenApply(ok -> {
            // A moment later, so it plays where they arrive (a change of world cuts sounds off).
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> sounds.back(p), 3L);
            return ok;
        });
    }

    private volatile Map<String, String> mapsSaid = Map.of("list", "");
    private long mapsLooked;

    /** For the Network Studio: every arena as "game|name|on or off|state|what is wrong", with ; between them. Looked at every ten seconds. */
    private Map<String, String> mapsStatus() {
        long now = System.currentTimeMillis();
        if (isEnabled() && runtime != null && now - mapsLooked > 10_000) {
            mapsLooked = now;
            List<String> out = new ArrayList<>();
            for (com.phuwmc.core.minigames.framework.Arena a : arenas.all()) {
                List<String> problems = problemsOf(a);
                String state = runtime.busy(a) ? "playing" : !problems.isEmpty() ? "unfinished" : !runtime.snapshotFits(a) || tools != null && tools.unsaved(a) ? "unsaved" : a.enabled() ? "ready" : "off";
                out.add(a.game() + "|" + a.name() + "|" + (a.enabled() ? "on" : "off") + "|" + state + "|"
                        + (problems.isEmpty() ? "" : com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(problems.get(0))).replaceAll("[|;]", " ")));
            }
            mapsSaid = Map.of("list", String.join(";", out));
        }
        return mapsSaid;
    }

    /** The Network Studio switches an arena on or off: "ask:on:name". The same as /minigames enable and disable, but never saves blocks. */
    private void switchMap(com.phuwmc.core.network.Network.Event e) {
        String[] parts = e.data() == null ? new String[0] : e.data().split(":", 3);
        if (parts.length != 3 || !e.origin().equals("studio")) {
            return;
        }
        boolean on = parts[1].equals("on");
        com.phuwmc.core.minigames.framework.Arena a = isEnabled() ? arenas.get(parts[2]) : null;
        String no = null;
        if (a == null) {
            no = "There is no map called " + parts[2] + " here.";
        } else if (runtime.busy(a)) {
            no = a.name() + " is being played. Try again after the game.";
        } else if (on && !problemsOf(a).isEmpty()) {
            no = a.name() + " is not finished: " + com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(problemsOf(a).get(0)));
        } else if (on && !runtime.snapshotFits(a)) {
            no = a.name() + " has no saved copy of its blocks. In the game, run /minigames save " + a.name() + " first.";
        } else {
            boolean was = a.enabled();
            a.enabled(on);
            try {
                arenas.save(a);
            } catch (java.io.IOException x) {
                a.enabled(was);
                no = "It could not be saved: " + x.getMessage();
            }
        }
        mapsLooked = 0;
        plugin.network().publish("studio", "studio-did", null, parts[0] + ":" + (no == null ? "yes:" + a.name() + (on ? " can be played again." : " is not played any more.") : "no:" + no));
    }

    /** The games a Nano Games session can play here now: none on a server without arenas. */
    public List<String> readyGames() {
        return !isEnabled() || settings == null ? List.of() : settings.games().keySet().stream().filter(id -> party.problem(id) == null).toList();
    }

    /** Waiting for, playing or watching a game: what the player had before is saved until they are back. */
    public boolean inSession(java.util.UUID player) {
        return isEnabled() && runtime != null && (sessions != null && sessions.has(player) || runtime.lobbyOf(player) != null
                || runtime.matchOf(player) != null || runtime.watched(player) != null);
    }

    /** True while a player is alive in a game that hides who is who (Murder Mystery): no rank tag above their head. */
    public boolean hidesNames(java.util.UUID player) {
        if (!isEnabled() || runtime == null) {
            return false;
        }
        com.phuwmc.core.minigames.framework.Match match = runtime.matchOf(player);
        return match != null && match.hidesNames() && match.isAlive(player);
    }

    public String gameOf(java.util.UUID player) {
        if (!isEnabled() || runtime == null) {
            return null;
        }
        com.phuwmc.core.minigames.framework.Match match = runtime.matchOf(player);
        return match == null || !match.alive().contains(player) ? null : match.game().id();
    }

    /** A click a game has just used for something of its own (this tick): the hotbar items leave it alone. */
    private final java.util.Map<java.util.UUID, Integer> usedClicks = new java.util.HashMap<>();

    void clickUsed(java.util.UUID id) {
        usedClicks.put(id, plugin.getServer().getCurrentTick());
    }

    boolean wasClickUsed(java.util.UUID id) {
        Integer tick = usedClicks.get(id);
        return tick != null && tick == plugin.getServer().getCurrentTick();
    }

    /** Every value a game has for the sidebar and the tab list: %mg_<key>%. What is not here is shown as it is written. */
    static final List<String> VALUES = List.of("game", "arena", "state", "alive", "players", "out", "kills", "time", "waiting", "max", "min",
                "needed", "countdown", "next_item", "round", "event", "spectators",
                // Sumo's own: the time left in the round and how hard punches push now.
                "time_left", "knockback",
                // Build Battle's own: what is being built, which part of the game it is, whose plot is being rated.
                "theme", "phase", "plot",
                // Turf Wars' own: your team and kit, each team's lines, how many lines a kill takes now.
                "team", "kit", "red", "blue", "red_bar", "blue_bar", "lines_per_kill", "phase_time", "streak",
                // ...your lives, each team's share of the floor and players still in, the seconds left to get back to your turf.
                "lives", "lives_bar", "red_percent", "blue_percent", "red_alive", "blue_alive", "return",
                // Capture the Wool's own (it also uses team, red, blue and time_left): where each team's wool is,
                // what you are carrying, and how many captures win.
                "red_wool", "blue_wool", "carrying", "target",
                // King of the Ladder's own.
                "height",
                // Murder Mystery's own.
                "role", "gold", "detective",
                // Hunters vs Runners's own.
                "found", "runners",
                // Hide and Seek's own.
                "hiders",
                // Slime Walls's own.
                "wall", "walls", "speed",
                // Snowdown's own.
                "hits", "leader", "most_hits", "rank",
                // Sabotage's own (it also uses role): Personnel still in, and everyone still in.
                "personnel", "alive", "tasks", "progress", "sabotage", "room", "post",
                // Territory's, Trivia's, Try To Death's and Colour Run's own.
                "blocks", "answer_time", "challenge", "round_time", "heading",
                // Tag's own: who is IT and how long they have.
                "it", "tag_time",
                // Block Party's own: the round's block and how long is left to stand on it.
                "block", "find_time",
                // Nano Games' own: the session's game number and count, your Total Score and position, who leads, what is next.
                "party_name", "party_game", "party_round", "party_rounds", "party_score", "party_position", "party_players",
                "party_leader", "party_next",
                // ...your stars in this session, and your bet on the next game.
                "party_stars", "party_bet", "party_bet_coins", "party_bet_on");

    /** Whether this match was started with /game test: it counts for nothing. */
    public boolean isTest(com.phuwmc.core.minigames.framework.Match match) {
        return runtime.isTest(match);
    }

    Runtime runtime() {
        return runtime;
    }

    /** Their party's leader joined Nano Games (here or on another server): this member comes too, unless they are playing or away. */
    void follow(java.util.UUID id, String leader) {
        Player member = id == null ? null : plugin.getServer().getPlayer(id);
        if (member != null && !inSession(id) && !plugin.isAfk(id)) {
            plugin.messages().send(member, "minigames.party-follows", Placeholder.unparsed("player", leader));
            party.join(member);
        }
    }

    /** The party a player came with (their PHUWMC team's name), or null: team games keep a party on one side. */
    public String partyOf(java.util.UUID player) {
        var teams = plugin.teams();
        if (teams == null || !teams.isEnabled()) {
            return null;
        }
        String name = teams.teamName(player);
        return name == null || name.isBlank() ? null : name.toLowerCase(Locale.ROOT);
    }

    /** How long a match shows its result before it is closed: in a Nano Games session, the pause before the next game. */
    public int endSeconds(com.phuwmc.core.minigames.framework.Match match) {
        return party.owns(match) ? party.transitionSeconds() : settings.endSeconds();
    }

    /** Who last hit this player (within a few seconds): gets the kill if they then fall. */
    public Player lastAttacker(Player victim) {
        return runtime.lastAttacker(victim);
    }

    /** Who last hit this player in a match, if it was in the last {@code withinMs} milliseconds (and they are online). */
    public Player lastAttacker(Player victim, long withinMs) {
        return runtime.lastAttacker(victim, withinMs);
    }

    /** Called by a match when it has a result. */
    public void finished(com.phuwmc.core.minigames.framework.Match match) {
        runtime.finished(match);
    }

    /** Called by a match when its end screen is over. */
    public void close(com.phuwmc.core.minigames.framework.Match match) {
        runtime.close(match);
    }

    private final Recorder recorder = new Recorder();

    Recorder results() {
        return recorder;
    }

    /** Saves a finished match (statistics, rewards) and tells each player what they earned. */
    final class Recorder {
        /** @param pay false: statistics only (a game of a Nano Games session, which pays once at its end) */
        void record(com.phuwmc.core.minigames.framework.Match match, boolean pay) {
            GameInfo info = settings.games().get(match.game().id());
            if (info == null || plugin.database() == null) {
                return;
            }
            List<com.phuwmc.core.minigames.framework.Results.PlayerResult> players = new ArrayList<>();
            for (Map.Entry<java.util.UUID, String> e : match.names().entrySet()) {
                java.util.UUID id = e.getKey();
                players.add(new com.phuwmc.core.minigames.framework.Results.PlayerResult(id, e.getValue(), match.won(id),
                        match.kills(id), match.left(id), match.lastedMs(id), match.place(id), match.score(id),
                        match.bestKillstreak(id), match.longestHit(id), pay ? match.xpBonus(id) : 0, pay ? match.coinBonus(id) : 0,
                        pay ? match.bonusCoins(id) : 0, match.captures(id)));
            }
            long now = System.currentTimeMillis();
            var result = new com.phuwmc.core.minigames.framework.Results.MatchResult(match.game().id(), match.arena().name(),
                    now - match.playedMs(), now, match.playedMs(), match.winner(), players);
            save(result, pay ? info.rewards() : NOTHING, "minigames.reward");
        }

        /** A Nano Games session's final result: its statistics (game "party") and the one payout. */
        void recordParty(com.phuwmc.core.minigames.framework.Results.MatchResult result, com.phuwmc.core.minigames.framework.Results.Rewards rewards) {
            if (plugin.database() != null) {
                save(result, rewards, "minigames.party.reward");
            }
        }

        private static final com.phuwmc.core.minigames.framework.Results.Rewards NOTHING =
                new com.phuwmc.core.minigames.framework.Results.Rewards(0, 0, 0, 0, 0, 0, 0, 0);

        private void save(com.phuwmc.core.minigames.framework.Results.MatchResult result,
                          com.phuwmc.core.minigames.framework.Results.Rewards rewards, String message) {
            List<com.phuwmc.core.minigames.framework.Results.PlayerResult> players = result.players();
            var ctx = plugin.gameWeek().paying(plugin.rewardContext(), result.game());
            plugin.database().transaction(c -> com.phuwmc.core.minigames.framework.Results.save(c, result, rewards, ctx))
                    .whenComplete((paid, error) -> plugin.sync(() -> {
                        if (error != null) {
                            plugin.getLogger().warning("[Minigames] Could not save the " + result.game() + " match in " + result.arena()
                                    + " (no statistics or rewards for it): " + (error.getCause() != null ? error.getCause() : error));
                            return;
                        }
                        if (plugin.quests() != null) {
                            plugin.quests().finished(result);
                        }
                        if (plugin.mastery() != null) {
                            plugin.mastery().finished(result);
                        }
                        // The menus show the new numbers straight away.
                        players.forEach(pr -> board.refresh(pr.id()));
                        board.refreshTops();
                        for (var p : paid) {
                            if (plugin.economy() != null && p.balance() >= 0) {
                                plugin.economy().cached(p.id(), p.balance());
                            }
                            for (var levels : p.levels()) {
                                plugin.deliverLevels(p.id(), levels);
                            }
                            Player online = Bukkit.getPlayer(p.id());
                            if (online != null) {
                                plugin.messages().send(online, message,
                                        net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("coins", String.valueOf(p.coins())),
                                        net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("xp", String.valueOf(p.xp())));
                            }
                        }
                    }));
        }
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadSounds();
        loadPlaces();
        boolean ok = loadWorlds();
        ReloadResult games = reloadGames().and(party.reload());
        ok &= loadArenas();
        listen(this);
        runtime.decor = new ArenaDecor(this, runtime);
        listen(runtime.decor);
        listen(new MatchListener(this, runtime));
        hitDebug = new HitDebug(this, runtime);
        listen(hitDebug);
        podium = new Podium(plugin, this);
        listen(podium);
        betMenu = new BetMenu(plugin, this);
        listen(betMenu);
        listen(new GhostListener(plugin, this));
        tools = new ArenaTools(plugin, this);
        listen(tools);
        repeat(tools::tick, 10, 10);
        setup = new ArenaSetup(plugin, this);
        listen(setup);
        repeat(setup::tick, 10, 10);
        repeat(runtime::tick, 20, 20);
        // A network: players sent here to play Nano Games join it when they arrive, and the lobby
        // server is told how the session is going.
        var net = plugin.network();
        if (net != null) {
            net.onArrival("party", p -> party.join(p));
            net.statusPart("party", party::networkStatus);
            net.on("session", party::fromStudio);
            net.on("party-follow", e -> follow(e.uuid(), e.data()));
            net.statusPart("maps", this::mapsStatus);
            net.on("map-switch", this::switchMap);
        }
        repeat(board::refreshTops, 60, 1200);
        registerPlaceholders();
        runtime.restoreInterrupted();
        loaded = new ConfigFile.Loaded<>(loaded.value(), loaded.result().and(games));
        // Anyone already online with a saved state (a /phuwmc reload, or the module switched on again).
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            recover(p);
        }
        return ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        loadSounds();
        loadPlaces();
        boolean ok = loadWorlds();
        ReloadResult games = reloadGames().and(party.reload());
        ok &= loadArenas();
        registerPlaceholders();
        return (ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result())).and(games);
    }

    @Override
    protected void onDisable() {
        if (podium != null) {
            podium.clearAll();
        }
        if (setup != null) {
            setup.endAll();
        }
        if (tools != null) {
            tools.endAll();
        }
        runtime.shutdown();
        party.shutdown();
    }

    private ReloadResult reloadGames() {
        ReloadResult r = ReloadResult.SUCCESS;
        for (GameType g : registry.all()) {
            r = r.and(g.reload(plugin));
        }
        return r;
    }

    /** %minigame_<game>_waiting%, _playing, _max, _min, _status: for NPC holograms, menus and scoreboards. */
    private void registerPlaceholders() {
        // For the player's own lobby or match: scoreboards and messages.
        for (String key : VALUES) {
            plugin.placeholders().register("mg_" + key, p -> p == null ? "" : runtime.value(p, key));
        }
        // The game being played on the server right now, for the sidebar: %mg_now_game% (its name)
        // and %mg_now_time% ("Time Left: 3:51", or "Waiting for players..." when nothing is on).
        plugin.placeholders().register("mg_now_game", p -> {
            com.phuwmc.core.minigames.framework.Match m = nowPlaying();
            GameInfo info = m == null ? null : settings().games().get(m.game().id());
            return m == null ? playingElsewhere() : info != null ? info.name() : m.game().id();
        });
        plugin.placeholders().register("mg_now_time", p -> {
            com.phuwmc.core.minigames.framework.Match m = nowPlaying();
            String left = m == null ? null : m.value("time_left", p);
            return m == null || left == null || left.isEmpty() ? settings().nowPlaying().waiting()
                    : settings().nowPlaying().time().replace("<time>", left);
        });
        // A player's numbers across every game, for their profile.
        plugin.placeholders().register("minigames_played", p -> p == null ? "" : String.valueOf(total(p, 0)));
        plugin.placeholders().register("minigames_wins", p -> p == null ? "" : String.valueOf(total(p, 1)));
        plugin.placeholders().register("minigames_losses", p -> p == null ? "" : String.valueOf(total(p, 2)));
        plugin.placeholders().register("minigames_kills", p -> p == null ? "" : String.valueOf(total(p, 3)));
        plugin.placeholders().register("minigames_winrate", p -> {
            if (p == null) {
                return "";
            }
            long played = total(p, 0);
            return (played == 0 ? 0 : Math.round(total(p, 1) * 100.0 / played)) + "%";
        });
        plugin.placeholders().register("minigames_players", p -> String.valueOf(runtime.inGame(null)));
        for (GameInfo info : settings.games().values()) {
            String id = info.id();
            GameType type = registry.get(id);
            plugin.placeholders().register("minigame_" + id + "_players", p -> String.valueOf(runtime.inGame(id)));
            plugin.placeholders().register("minigame_" + id + "_waiting", p -> String.valueOf(runtime.waiting(id)));
            plugin.placeholders().register("minigame_" + id + "_playing", p -> String.valueOf(runtime.playing(id)));
            plugin.placeholders().register("minigame_" + id + "_max", p -> String.valueOf(type == null ? 0 : type.maxPlayers()));
            plugin.placeholders().register("minigame_" + id + "_min", p -> String.valueOf(info.minPlayers()));
            plugin.placeholders().register("minigame_" + id + "_name", p -> info.name());
            plugin.placeholders().register("minigame_" + id + "_status", p -> status(info));
            // The player's own numbers in this game, for the game's page in /menu.
            plugin.placeholders().register("minigame_" + id + "_played", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).played()));
            plugin.placeholders().register("minigame_" + id + "_wins", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).wins()));
            plugin.placeholders().register("minigame_" + id + "_losses", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).losses()));
            plugin.placeholders().register("minigame_" + id + "_kills", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).kills()));
            plugin.placeholders().register("minigame_" + id + "_winrate", p -> p == null ? "" : board.of(p.getUniqueId(), id).winPercent() + "%");
            plugin.placeholders().register("minigame_" + id + "_best_streak", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).bestStreak()));
            plugin.placeholders().register("minigame_" + id + "_time", p -> p == null ? "" : com.phuwmc.core.core.Durations.format(board.of(p.getUniqueId(), id).playMs()));
            plugin.placeholders().register("minigame_" + id + "_top3", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).top3()));
            plugin.placeholders().register("minigame_" + id + "_best_score", p -> p == null ? ""
                    : String.format(Locale.ROOT, "%.1f", board.of(p.getUniqueId(), id).bestScore()));
            // Turf Wars' own: the best killstreak in one match, the longest bow hit, the coins kills have paid.
            plugin.placeholders().register("minigame_" + id + "_best_killstreak", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).bestKillstreak()));
            plugin.placeholders().register("minigame_" + id + "_longest_hit", p -> p == null ? ""
                    : String.valueOf(Math.round(board.of(p.getUniqueId(), id).longestHit())));
            plugin.placeholders().register("minigame_" + id + "_captures", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), id).captures()));
            plugin.placeholders().register("minigame_" + id + "_kill_coins", p -> p == null ? ""
                    : com.phuwmc.core.core.Currency.number(board.of(p.getUniqueId(), id).killCoins()));
            for (String by : StatBoard.BOARDS) {
                plugin.placeholders().register("minigame_" + id + "_top_" + by, p -> {
                    var top = board.top(id, by);
                    return top.isEmpty() ? "-" : com.phuwmc.core.core.Text.escape(top.get(0).name());
                });
            }
        }
        // Nano Games as a whole, for NPC holograms and menus: %phuwmc_minigame_party_players% (waiting and playing),
        // _waiting, _status, and a player's own sessions played, sessions won and best Total Score.
        String partyId = PartyGames.ID;
        // On the lobby server of a network these show the session on the game server (from its status).
        plugin.placeholders().register("minigame_" + partyId + "_players", p -> party("players", () -> String.valueOf(partyPlayers())));
        plugin.placeholders().register("minigame_" + partyId + "_waiting", p -> party("waiting", () -> String.valueOf(party.queue().size())));
        // "participant" or "participants" to go after those numbers (1 = participant, anything else = participants).
        plugin.placeholders().register("minigame_" + partyId + "_waiting_word", p -> participants(number(party("waiting",
                () -> String.valueOf(party.queue().size())))));
        plugin.placeholders().register("minigame_" + partyId + "_players_word", p -> participants(number(party("players",
                () -> String.valueOf(partyPlayers())))));
        plugin.placeholders().register("minigame_" + partyId + "_name", p -> party("name", () -> party.settings().name()));
        plugin.placeholders().register("minigame_" + partyId + "_games", p -> party("games", () -> String.valueOf(party.games().size())));
        plugin.placeholders().register("minigame_" + partyId + "_status", p -> party("status", () -> !party.settings().enabled() ? "Closed"
                : party.games().isEmpty() ? "No arena" : party.session() != null ? "Playing" : party.lobby.countdown >= 0 ? "Starting" : "Open"));
        // The game being played in the session, its number, how many there are, and the countdown (-1: none).
        plugin.placeholders().register("minigame_" + partyId + "_now", p -> party("game", () -> party.networkStatus().getOrDefault("game", "")));
        plugin.placeholders().register("minigame_" + partyId + "_now_round", p -> party("round", () -> party.networkStatus().getOrDefault("round", "")));
        plugin.placeholders().register("minigame_" + partyId + "_now_rounds", p -> party("rounds", () -> party.networkStatus().getOrDefault("rounds", "")));
        plugin.placeholders().register("minigame_" + partyId + "_starts_in", p -> party("starts-in", () -> String.valueOf(party.lobby.countdown)));
        plugin.placeholders().register("minigame_" + partyId + "_played", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), partyId).played()));
        plugin.placeholders().register("minigame_" + partyId + "_wins", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), partyId).wins()));
        plugin.placeholders().register("minigame_" + partyId + "_best_score", p -> p == null ? ""
                : String.valueOf(Math.round(board.of(p.getUniqueId(), partyId).bestScore())));
        // Every star a player has won, in every session.
        plugin.placeholders().register("minigame_" + partyId + "_stars", p -> p == null ? "" : String.valueOf(board.of(p.getUniqueId(), partyId).captures()));
        plugin.placeholders().register("minigame_" + partyId + "_top_wins", p -> {
            var top = board.top(partyId, "wins");
            return top.isEmpty() ? "-" : com.phuwmc.core.core.Text.escape(top.get(0).name());
        });
        // Every game together: the longest bow hit anyone has made (%minigame_all_top_longest-hit% is who,
        // %minigame_all_top_longest-hit_value% how far) and a player's own longest in any game.
        String all = com.phuwmc.core.minigames.framework.Results.ALL;
        for (String by : StatBoard.ALL_BOARDS) {
            plugin.placeholders().register("minigame_" + all + "_top_" + by, p -> {
                var top = board.top(all, by);
                return top.isEmpty() ? "-" : com.phuwmc.core.core.Text.escape(top.get(0).name());
            });
            plugin.placeholders().register("minigame_" + all + "_top_" + by + "_value", p -> {
                var top = board.top(all, by);
                return top.isEmpty() ? "0" : String.valueOf(top.get(0).value());
            });
        }
        plugin.placeholders().register("minigame_" + all + "_longest_hit", p -> {
            if (p == null) {
                return "";
            }
            double best = 0;
            for (String game : settings.games().keySet()) {
                best = Math.max(best, board.of(p.getUniqueId(), game).longestHit());
            }
            return String.valueOf(Math.round(best));
        });
    }

    /** Games played (0), wins (1), losses (2) or kills (3) of a player, added up over every game. */
    private long total(Player p, int what) {
        long sum = 0;
        for (String game : settings.games().keySet()) {
            var s = board.of(p.getUniqueId(), game);
            sum += switch (what) {
                case 0 -> s.played();
                case 1 -> s.wins();
                case 2 -> s.losses();
                default -> s.kills();
            };
        }
        return sum;
    }

    /** One word a player can act on: Open, Starting, Coming soon, Closed, No arena. */
    public String status(GameInfo info) {
        if (registry.get(info.id()) == null) {
            return "Coming soon";
        }
        if (!info.enabled()) {
            return "Closed";
        }
        if (!runtime.anyReady(info.id())) {
            return "No arena";
        }
        Runtime.Lobby lobby = runtime.lobby(info.id());
        return lobby != null && lobby.countdown >= 0 ? "Starting" : "Open";
    }

    /** For menus: every match being played, as arena name, game, state, alive, players, seconds, names, game id. */
    public List<String[]> liveMatches() {
        List<String[]> out = new ArrayList<>();
        for (com.phuwmc.core.minigames.framework.Match match : runtime.matches()) {
            if (match.state() == com.phuwmc.core.minigames.framework.MatchState.RESETTING) {
                continue;
            }
            GameInfo info = settings.games().get(match.game().id());
            out.add(new String[]{match.arena().name(), info == null ? match.game().id() : info.name(),
                    match.state().name().toLowerCase(Locale.ROOT), String.valueOf(match.alive().size()),
                    String.valueOf(match.names().size()), String.valueOf(match.playedMs() / 1000),
                    String.join(", ", match.names().values()), match.game().id()});
        }
        return out;
    }

    public int waiting(String game) {
        return runtime.waiting(game);
    }

    /**
     * For the arena menu: each arena of a game that can be played in, as name, state (waiting,
     * starting, full, playing, resetting), players, most players, seconds (countdown or time
     * played; -1 = no countdown) and, while waiting, how many more players are needed (while
     * playing: how many are queued for the next game).
     */
    public List<String[]> arenaStates(String game) {
        return runtime.arenaStates(game);
    }

    public int playing(String game) {
        return runtime.playing(game);
    }

    /** The match being played now: a running one first, else one counting down. Null when none. */
    /** On the lobby of a network: the game the players on the games server are in. Otherwise now-playing: none. */
    private String playingElsewhere() {
        var net = plugin.network();
        if (net != null && net.active() && !net.settings().runsGames()) {
            var there = net.status(net.settings().games());
            String game = there == null || !there.online() ? null : there.data().get("party.game");
            if (game != null && !game.isBlank()) {
                return game;
            }
        }
        return settings().nowPlaying().none();
    }

    /** The id of the game this player is in, playing or out and watching; null for none. */
    public String gameShown(java.util.UUID player) {
        com.phuwmc.core.minigames.framework.Match m = runtime == null ? null : runtime.matchOf(player);
        return m == null ? null : m.game().id();
    }

    com.phuwmc.core.minigames.framework.Match nowPlaying() {
        com.phuwmc.core.minigames.framework.Match starting = null;
        for (com.phuwmc.core.minigames.framework.Match m : runtime.matches()) {
            if (m.state() == com.phuwmc.core.minigames.framework.MatchState.RUNNING) {
                return m;
            }
            if (starting == null && m.state() == com.phuwmc.core.minigames.framework.MatchState.STARTING) {
                starting = m;
            }
        }
        return starting;
    }

    public Settings settings() {
        return settings;
    }

    public GameRegistry registry() {
        return registry;
    }

    /**
     * True when this player's death, drops and the like belong to a minigame and not to the
     * rest of the server: they are in a waiting lobby or a match, hold a saved session, or stand
     * in a world a minigame uses (one PHUWMC made for arenas, or one an arena is in).
     */
    /** For music: "game" in a match, "podium" at the results area afterwards, "waiting" in a waiting lobby (or between a session's games), null outside minigames. */
    public String musicPlace(Player p) {
        java.util.UUID id = p.getUniqueId();
        if (runtime.matchOf(id) != null) {
            return "game";
        }
        if (podium != null && podium.nearResults(p)) {
            return "podium";
        }
        return runtime.lobbyOf(id) != null || sessions != null && sessions.has(id) ? "waiting" : null;
    }

    /** The id of the game this player is in a match of (sumo, pillars...), or "" outside a match. */
    public String musicGame(Player p) {
        var match = runtime.matchOf(p.getUniqueId());
        return match == null ? "" : match.game().id().toLowerCase(java.util.Locale.ROOT);
    }

    /** For music: one name per running match (its arena), so the players of one match hear the same song in step. "" outside a match. */
    public String musicMatch(Player p) {
        var match = runtime.matchOf(p.getUniqueId());
        return match == null ? "" : match.arena().name().toLowerCase(java.util.Locale.ROOT) + "@" + System.identityHashCode(match);
    }

    /** Whether this player is in a match right now, playing or out of it: not while waiting for one. */
    public boolean inMatch(Player p) {
        return runtime.matchOf(p.getUniqueId()) != null || com.phuwmc.core.minigames.framework.Ghosts.is(p);
    }

    /** Whether this player is in a game: waiting for one, playing or watching it. Standing in an arena's world is not enough. */
    public boolean takesPart(Player p) {
        java.util.UUID id = p.getUniqueId();
        return runtime.lobbyOf(id) != null || runtime.matchOf(id) != null || sessions.has(id) || com.phuwmc.core.minigames.framework.Ghosts.is(p);
    }

    public boolean owns(Player p) {
        java.util.UUID id = p.getUniqueId();
        if (runtime.lobbyOf(id) != null || runtime.matchOf(id) != null || sessions.has(id)) {
            return true;
        }
        String world = p.getWorld().getName();
        synchronized (worlds) {
            if (worlds.stream().anyMatch(w -> w.equalsIgnoreCase(world))) {
                return true;
            }
        }
        for (Arena a : arenas.all()) {
            if (world.equalsIgnoreCase(a.world())) {
                return true;
            }
        }
        return false;
    }

    public ArenaStore arenas() {
        return arenas;
    }

    public Sessions sessions() {
        return sessions;
    }

    // ---- Worlds -----------------------------------------------------------------------------

    private File worldsFile() {
        return new File(folder, "worlds.yml");
    }

    /** Loads (or creates, empty) every world listed in minigames/worlds.yml. */
    private boolean loadWorlds() {
        worlds.clear();
        File f = worldsFile();
        if (f.isFile()) {
            worlds.addAll(YamlConfiguration.loadConfiguration(f).getStringList("worlds"));
        }
        boolean ok = true;
        for (String name : worlds) {
            if (Bukkit.getWorld(name) == null && world(name) == null) {
                plugin.getLogger().warning("[Minigames] Could not load the world '" + name + "' (minigames/worlds.yml).");
                ok = false;
            }
        }
        return ok;
    }

    private void saveWorlds() throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Worlds PHUWMC loads for minigame arenas (empty void worlds).",
                "Managed by /minigames world create|remove."));
        y.set("worlds", worlds);
        folder.mkdirs();
        com.phuwmc.core.core.AsyncWriter.atomicWrite(worldsFile().toPath(), y.saveToString());
    }

    /** Creates or loads an empty world for arenas: no terrain, no mobs, always day, no weather. */
    private World world(String name) {
        try {
            World there = Bukkit.getWorld(name);
            if (there != null && !(there.getGenerator() instanceof VoidGenerator)) {
                // Something else (Multiverse, bukkit.yml) loaded it first, without PHUWMC's empty generator:
                // new chunks would get Minecraft's normal terrain. Loaded again as an empty world, if nobody is in it.
                if (there.getPlayers().isEmpty() && Bukkit.unloadWorld(there, true)) {
                    plugin.getLogger().warning("[Minigames] The world '" + name + "' had been loaded without PHUWMC's empty generator"
                            + " (by another plugin?). It has been loaded again as an empty world.");
                } else {
                    plugin.getLogger().severe("[Minigames] The world '" + name + "' was loaded by something else without PHUWMC's empty"
                            + " generator and could not be loaded again: new chunks in it get normal terrain. With Multiverse, run"
                            + " /mv modify " + name + " set auto-load false and restart.");
                }
            }
            World w = new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false).createWorld();
            if (w != null) {
                // With Multiverse installed, it is told about the world so /mv tp and /mv list know it.
                String mv = com.phuwmc.core.integrations.MultiverseBridge.adopt(plugin, name);
                if (!mv.isEmpty()) {
                    plugin.getLogger().info("[Minigames] Multiverse: the world '" + name + "' was " + mv + ".");
                }
                w.setSpawnFlags(false, false);
                w.setSpawnLocation(0, 65, 0);
                w.setTime(6000);
                w.setStorm(false);
                w.setThundering(false);
                w.setWeatherDuration(Integer.MAX_VALUE);
                w.setAutoSave(true);
            }
            return w;
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Minigames] Creating the world '" + name + "' failed: " + e);
            return null;
        }
    }

    // ---- Hub and waiting places ---------------------------------------------------------------

    private File placesFile() {
        return new File(folder, "locations.yml");
    }

    private void loadPlaces() {
        hub = null;
        waiting.clear();
        results.clear();
        pedestals.clear();
        File f = placesFile();
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        hub = Pos.read(y.getConfigurationSection("hub"));
        ConfigurationSection r = y.getConfigurationSection("results");
        if (r != null) {
            for (String game : r.getKeys(false)) {
                Pos arrive = Pos.read(r.getConfigurationSection(game + ".arrive"));
                if (arrive != null) {
                    results.put(game.toLowerCase(Locale.ROOT), arrive);
                }
                for (int place = 1; place <= 3; place++) {
                    Pos p = Pos.read(r.getConfigurationSection(game + "." + Podium.placeName(place)));
                    if (p != null) {
                        pedestals.put(Podium.key(game, place), p);
                    }
                }
            }
        }
        ConfigurationSection w = y.getConfigurationSection("waiting");
        if (w != null) {
            for (String game : w.getKeys(false)) {
                Pos p = Pos.read(w.getConfigurationSection(game));
                if (p != null) {
                    waiting.put(game.toLowerCase(Locale.ROOT), p);
                }
            }
        }
    }

    private void savePlaces() throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("The minigames hub and each game's waiting lobby. Set with /minigames sethub and /minigames setwaiting (Nano Games)."));
        if (hub != null) {
            hub.write(y.createSection("hub"));
        }
        for (Map.Entry<String, Pos> e : waiting.entrySet()) {
            e.getValue().write(y.createSection("waiting." + e.getKey()));
        }
        for (Map.Entry<String, Pos> e : results.entrySet()) {
            e.getValue().write(y.createSection("results." + e.getKey() + ".arrive"));
        }
        for (Map.Entry<String, Pos> e : pedestals.entrySet()) {
            String[] k = e.getKey().split("\\.");
            e.getValue().write(y.createSection("results." + k[0] + "." + Podium.placeName(Integer.parseInt(k[1]))));
        }
        folder.mkdirs();
        com.phuwmc.core.core.AsyncWriter.atomicWrite(placesFile().toPath(), y.saveToString());
    }

    /** Staff who only watch, and an admin trying a game out, stay on this server when they use /leave. */
    public boolean staysAfterLeaving(Player p) {
        return runtime.watched(p.getUniqueId()) != null || runtime.testing(p.getUniqueId());
    }

    /** The waiting lobby of Nano Games, or null when none is set. */
    Location waitingSpot() {
        Pos spot = waiting.get(PartyGames.ID);
        return spot == null ? null : spot.location();
    }

    /** Where players go after a game: the hub from /minigames sethub, else the server's spawn. */
    public Location hubFor(Player p) {
        Location l = hub == null ? null : hub.location();
        if (l == null && plugin.spawn() != null && plugin.isModuleEnabled("spawn")) {
            l = plugin.spawn().arrivalFor(p);
        }
        return l != null ? l : plugin.getServer().getWorlds().get(0).getSpawnLocation();
    }

    /**
     * What is still to be set up for the games on this server, for /phuwmc check: each entry is what is
     * missing, what to do, and the command to offer. Empty when there is nothing left.
     */
    public List<String[]> setupTodo() {
        List<String[]> out = new ArrayList<>();
        if (hub == null || hub.location() == null) {
            out.add(new String[]{"No games hub is set: after a game, players go to the server's spawn",
                    "Stand where they should go and use /minigames sethub.", "/minigames sethub"});
        }
        PartySettings s = party == null ? null : party.settings();
        if (s != null && s.enabled()) {
            if (waiting.get(PartyGames.ID) == null) {
                out.add(new String[]{"No waiting lobby is set for Nano Games: players wait wherever they are",
                        "Stand where they should wait and use /minigames setwaiting.", "/minigames setwaiting"});
            }
            if (results.get(PartyGames.ID) == null) {
                out.add(new String[]{"No results area is set: a session ends at the hub, with no podium",
                        "Stand where players should arrive when a session ends and use /minigames setresults.", "/minigames setresults"});
            } else {
                List<String> missing = new ArrayList<>();
                for (int place = 1; place <= 3; place++) {
                    if (pedestals.get(Podium.key(PartyGames.ID, place)) == null) {
                        missing.add(String.valueOf(place));
                    }
                }
                if (!missing.isEmpty()) {
                    out.add(new String[]{"The podium has no pedestal for place " + String.join(", ", missing),
                            "Stand on each pedestal, facing the way the figure should look, and use /minigames setpodium <place>.",
                            "/minigames setpodium " + missing.get(0)});
                }
            }
            for (String id : s.order()) {
                if (!s.disabled().contains(id) && registry.get(id) != null && !runtime.anyReady(id)) {
                    GameInfo info = settings == null ? null : settings.games().get(id);
                    out.add(new String[]{(info == null ? id : PartyGames.plain(info.name())) + " is in the rotation but has no arena ready, so it is skipped",
                            "Set one up with the arena guide: /minigames setup " + id + " <name>.", "/minigames setup " + id + " "});
                }
            }
        }
        for (Arena a : arenas.all()) {
            if (tools != null && tools.unsaved(a)) {
                out.add(new String[]{"Arena " + a.name() + " was changed and not saved, so it is out of the games",
                        "/minigames save " + a.name() + " keeps the change; /minigames reset " + a.name() + " drops it.", "/minigames save " + a.name()});
            }
        }
        return out;
    }

    public Pos waitingPlace(String game) {
        return waiting.get(game.toLowerCase(Locale.ROOT));
    }

    // ---- Arenas -------------------------------------------------------------------------------

    private boolean loadArenas() {
        List<String> problems = arenas.load();
        for (String p : problems) {
            plugin.getLogger().warning("[Minigames] " + p);
        }
        int ready = 0;
        for (Arena a : arenas.all()) {
            if (runtime.ready(a)) {
                ready++;
            }
        }
        plugin.getLogger().info("[Minigames] " + registry.all().size() + " game(s), " + arenas.all().size() + " arena(s), "
                + ready + " ready to play.");
        return problems.isEmpty();
    }

    /** Why an arena can't host a match, in words. Empty when it can (it may still be switched off). */
    public List<String> problemsOf(Arena a) {
        GameType game = registry.get(a.game());
        List<String> out = new ArrayList<>();
        if (game == null) {
            out.add("Its game '" + a.game() + "' isn't a game this version of PHUWMC has.");
            return out;
        }
        out.addAll(a.problems(game.requirements(), game.maxPlayers()));
        if (a.game().equals("ctw")) {
            // A captured wool stays in its slot, so two slots in one block leave nowhere for the next capture.
            out.addAll(a.sharedBlocks("redmonument"));
            out.addAll(a.sharedBlocks("bluemonument"));
        }
        String world = a.world();
        if (world != null && Bukkit.getWorld(world) == null) {
            out.add("Its world '" + world + "' isn't loaded. Arena worlds made with /minigames world create load by themselves.");
        }
        long max = settings == null ? 4_000_000L : settings.maxArenaBlocks();
        if (a.hasBounds() && a.volume() > max) {
            out.add("Its box holds " + a.volume() + " blocks; the most is " + String.format(Locale.ROOT, "%,d", max)
                    + " (max-arena-blocks in minigames.yml). Make the box smaller, or raise that.");
        }
        return out;
    }

    // ---- Saved player state ---------------------------------------------------------------------

    /** A player with a saved state who isn't in a game (crash, restart, kick): give it back, send them to the hub. */
    private void recover(Player p) {
        if (!sessions.has(p.getUniqueId()) || runtime.lobbyOf(p.getUniqueId()) != null || runtime.matchOf(p.getUniqueId()) != null
                || runtime.watched(p.getUniqueId()) != null) {
            return;
        }
        if (sessions.end(p) != null) {
            // Then the hub; if that is in another inventory group, the inventories module swaps on arrival.
            moveBack(p, hubFor(p)).thenRun(() -> {
                if (p.isOnline() && plugin.inventories() != null && plugin.inventories().isEnabled()) {
                    plugin.inventories().sync(p);
                }
            });
            plugin.messages().send(p, "minigames.restored");
            plugin.getLogger().info("[Minigames] Gave " + p.getName() + " back what they had before their last game.");
        }
    }

    // LOWEST: before spawn teleports, HUD and the rest look at the player.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        multiverseBypass(event.getPlayer());
        recover(event.getPlayer());
        // Someone who dropped out of a Nano Games session is put back in it, once they have arrived.
        Player p = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (isEnabled()) {
                party.returning(p);
                runtime.returning(p);
            }
        }, 40L);
    }

    /**
     * With Multiverse installed: it sets a player's game mode to the world's own whenever they enter a
     * world, which would undo what a game has just set (spectators, Build Battle's Creative). Players
     * get Multiverse's permission to keep their game mode in the worlds PHUWMC plays in.
     */
    private void multiverseBypass(Player p) {
        if (!com.phuwmc.core.integrations.MultiverseBridge.present()) {
            return;
        }
        java.util.Set<String> names = new java.util.TreeSet<>();
        synchronized (worlds) {
            names.addAll(worlds);
        }
        for (Arena a : arenas.all()) {
            if (a.world() != null) {
                names.add(a.world());
            }
        }
        for (String world : names) {
            String node = "mv.bypass.gamemode." + world;
            if (!p.hasPermission(node)) {
                p.addAttachment(plugin, node, true);
            }
        }
    }

    /** When each player was last told about the games being played, so reconnecting doesn't repeat it. */
    private final Map<java.util.UUID, Long> joinNoticed = new java.util.concurrent.ConcurrentHashMap<>();

    /** A player who joins while a game is being played is told about it, with how to watch. */
    /**
     * Someone the server has just marked AFK (afk.yml auto-afk-minutes without moving, clicking or typing) is
     * taken out of their game or queue, so a match never waits on a player who has walked away
     * (minigames.yml remove-afk-players).
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAfk(com.phuwmc.core.afk.PlayerAfkChangeEvent event) {
        Settings s = settings;
        Player p = event.getPlayer();
        if (s == null || !s.rejoin().afkOut() || !event.isAfk() || !p.isOnline() || !inSession(p.getUniqueId())) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && inSession(p.getUniqueId())) {
                p.performCommand("leave");
                plugin.messages().send(p, "minigames.afk-removed");
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoinNotice(PlayerJoinEvent event) {
        Settings s = settings;
        if (s == null || !s.joinNotice()) {
            return;
        }
        Player p = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> joinNotice(p), Math.max(1L, s.joinNoticeDelay() * 20L));
    }

    /** The matches a player can watch right now: starting or being played. Rows as in {@link #liveMatches()}. */
    public List<String[]> watchableMatches() {
        List<String[]> out = new ArrayList<>();
        for (String[] row : liveMatches()) {
            if (row[2].equals("starting") || row[2].equals("running")) {
                out.add(row);
            }
        }
        return out;
    }

    /** @return true when the player was told */
    boolean joinNotice(Player p) {
        Settings s = settings;
        if (s == null || !s.joinNotice() || !isEnabled() || !p.isOnline() || runtime.matchOf(p.getUniqueId()) != null
                || runtime.lobbyOf(p.getUniqueId()) != null) {
            return false;
        }
        List<String[]> live = watchableMatches();
        if (live.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (!joinNoticeDue(joinNoticed.get(p.getUniqueId()), now, s.joinNoticeCooldown())) {
            return false;
        }
        if (joinNoticed.size() > 5000) {
            joinNoticed.clear();
        }
        joinNoticed.put(p.getUniqueId(), now);
        // Each game once, however many arenas of it are busy.
        java.util.LinkedHashSet<String> games = new java.util.LinkedHashSet<>();
        for (String[] row : live) {
            games.add(row[1]);
        }
        if (games.size() == 1) {
            // <join>...</join> makes its text a button that runs /join <that game>.
            plugin.messages().send(p, "minigames.join-live-one", Placeholder.unparsed("player", p.getName()),
                    Placeholder.parsed("game", live.get(0)[1]), Placeholder.unparsed("arena", live.get(0)[0]),
                    joinButton("/join " + live.get(0)[7]));
        } else {
            // Several games: the button opens the minigames menu to pick one.
            plugin.messages().send(p, "minigames.join-live-many", Placeholder.unparsed("player", p.getName()),
                    Placeholder.parsed("games", String.join("<reset><gray>, ", games)), Placeholder.unparsed("count", String.valueOf(live.size())),
                    joinButton("/menu minigames"));
        }
        return true;
    }

    /** The <join> tag of the join notice: what is inside it runs the command when clicked. */
    private static net.kyori.adventure.text.minimessage.tag.resolver.TagResolver joinButton(String command) {
        return net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.resolver("join", net.kyori.adventure.text.minimessage.tag.Tag.styling(
                net.kyori.adventure.text.event.ClickEvent.runCommand(command),
                net.kyori.adventure.text.event.HoverEvent.showText(net.kyori.adventure.text.Component.text("Click to run " + command))));
    }

    /** Whether a player may be told again: never told, or the cooldown (seconds) has passed. */
    static boolean joinNoticeDue(Long lastToldMs, long nowMs, int cooldownSeconds) {
        return lastToldMs == null || nowMs - lastToldMs >= cooldownSeconds * 1000L;
    }

    // ---- /minigames -----------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, MinigamesModule module) {
        return List.of(new Command(plugin, module), new JoinCommand(plugin, module), new LeaveCommand(plugin, module),
                new SpectateCommand(plugin, module), new PartyCommand(plugin, module), new PartyCommand.ScoresCommand(plugin, module),
                new PartyCommand.BetCommand(plugin, module));
    }

    /** /leave: out of the waiting lobby or the match, back to the hub with what you had before. */
    /**
     * /join &lt;game|arena&gt; [arena] [player]: what NPCs and menus run. A game's name joins it (with
     * several arenas the arena menu opens), an arena's name joins that arena. The player at the end
     * is for NPCs, the console and admins.
     */
    static void join(MinigamesModule m, CommandSender sender, String[] args, boolean quick, boolean queue) {
        var messages = m.plugin().messages();
        // Games are only played in Nano Games: /join, with or without a game's name, joins its queue.
        if (sender instanceof Player self && m.party.funnels(self) && !(args.length > 1 && sender.hasPermission(ADMIN) && Bukkit.getPlayerExact(args[args.length - 1]) != null)) {
            m.party.join(self);
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "minigames.join-usage");
            return;
        }
        String game = args[0];
        String arenaName = null;
        int next = 1;
        // Players join a game and get put in an arena; only admins (and the console) pick the arena.
        boolean pickArena = !(sender instanceof Player) || sender.hasPermission(ADMIN);
        if (!pickArena && (m.registry.get(game.toLowerCase(Locale.ROOT)) == null && m.arenas.get(game) != null
                || args.length > 1 && m.arenas.get(args[1]) != null || queue)) {
            messages.send(sender, "minigames.join-game-only");
            return;
        }
        if (!pickArena) {
            quick = true; // with several arenas: the best one, not the arena menu
        }
        if (m.registry.get(game.toLowerCase(Locale.ROOT)) == null) {
            // Not a game: an arena's own name.
            Arena a = m.arenas.get(game);
            if (a == null) {
                messages.send(sender, "minigames.unknown-game", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("game", game));
                return;
            }
            game = a.game();
            arenaName = a.name();
        } else if (args.length > 1) {
            Arena chosen = m.arenas.get(args[1]);
            if (chosen != null && chosen.game().equalsIgnoreCase(game)) {
                arenaName = chosen.name();
                next = 2;
            }
        }
        boolean forOther = args.length > next && (sender.hasPermission(ADMIN) || !(sender instanceof Player));
        Player target = forOther ? Bukkit.getPlayerExact(args[next]) : sender instanceof Player p ? p : null;
        if (target == null || args.length > next && !forOther) {
            if (args.length > next && !forOther) {
                messages.send(sender, "minigames.unknown-arena", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("input", args[next]));
            } else {
                messages.send(sender, "minigames.join-usage");
            }
            return;
        }
        if (queue && arenaName == null) {
            messages.send(sender, "minigames.join-usage");
            return;
        }
        m.runtime.join(target, game.toLowerCase(Locale.ROOT), arenaName, quick, queue);
    }

    /** /join &lt;game|arena&gt; [arena] */
    static final class JoinCommand extends CoreCommand {
        private final MinigamesModule m;

        JoinCommand(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "join", "Join Nano Games", List.of(), "minigames", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            join(m, sender, args, false, false);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            List<String> out = new ArrayList<>();
            if (args.length == 1) {
                for (GameInfo g : m.settings.games().values()) {
                    if (m.registry.joinable(g)) {
                        out.add(g.id());
                    }
                }
                for (Arena a : m.arenas.all()) {
                    if (a.enabled() && sender.hasPermission(ADMIN)) {
                        out.add(a.name());
                    }
                }
            } else if (args.length == 2 && sender.hasPermission(ADMIN)) {
                for (Arena a : m.arenas.all()) {
                    if (a.enabled() && a.game().equalsIgnoreCase(args[0])) {
                        out.add(a.name());
                    }
                }
            }
            return out;
        }
    }

    static final class LeaveCommand extends CoreCommand {
        private final MinigamesModule m;

        LeaveCommand(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "leave", "Leave the minigame you are in", List.of(), "minigames", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            // Staff who only watch stay here, and so does an admin who is trying a game out (/game test).
            boolean stays = m.staysAfterLeaving(p);
            // On the game server of a network there is nothing else to do: straight to the lobby server, without a
            // stop at this server's own hub (which may be a world players can't enter).
            var net = plugin.network();
            boolean movingOn = !stays && net != null && net.returnsToLobby();
            if (!m.runtime.leave(p, true, movingOn)) {
                messages().send(p, "minigames.not-in");
                return;
            }
            if (movingOn) {
                net.sendToLobby(p);
                // Still here after a while: the lobby server is off or full. Then this server's hub, as without a network.
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (plugin.getServer().getPlayer(p.getUniqueId()) == p && !m.inSession(p.getUniqueId())) { // (not if they came back since)
                        m.moveBack(p, m.hubFor(p));
                    }
                }, 200L);
            }
        }
    }

    /**
     * /spectate, for everyone: watch a game that is being played, as a spectator (flying, unseen by
     * the players, unable to touch anything, no statistics). With one game on, it goes straight
     * there; with several, a menu (or a list in chat) lets the player pick; /leave stops.
     * Staff get their own list (with the matches that are ending too) and watch unseen, vanished.
     * The menus' entries run /spectate <arena>.
     */
    static final class SpectateCommand extends CoreCommand {
        private final MinigamesModule m;

        SpectateCommand(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "spectate", "Watch a minigame that is being played", List.of(), "minigames", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            boolean staff = p.hasPermission(MOD);
            if (args.length == 0) {
                List<String[]> live = staff ? m.liveMatches() : m.watchableMatches();
                if (!staff && live.isEmpty()) {
                    messages().send(p, "minigames.spectate-none");
                    return;
                }
                if (!staff && live.size() == 1) {
                    // One game on: straight in.
                    watch(p, m.arenas.get(live.get(0)[0]), false);
                    return;
                }
                var menus = plugin.menus();
                if (menus == null || !menus.isEnabled() || !menus.open(p, staff ? "live-games" : "spectate")) {
                    // No menus on this server: the same list as text.
                    if (live.isEmpty()) {
                        messages().send(p, "minigames.spectate-none");
                    }
                    for (String[] row : live) {
                        messages().sendText(p, "info", "<white>" + com.phuwmc.core.core.Text.escape(row[0]) + "</white> <gray>" + com.phuwmc.core.core.Text.escape(row[1])
                                + " <dark_gray>·</dark_gray> <click:run_command:'/spectate " + row[0] + "'><highlight>[Watch]</highlight></click>");
                    }
                }
                return;
            }
            watch(p, m.arenas.get(args[0]), staff);
        }

        /** Staff watch unseen (vanished, not part of the match); everyone else is an ordinary spectator of it. */
        private void watch(Player p, Arena a, boolean staff) {
            com.phuwmc.core.minigames.framework.Match match = a == null ? null : m.runtime.matchIn(a);
            var state = match == null ? null : match.state();
            if (match == null || state == com.phuwmc.core.minigames.framework.MatchState.RESETTING
                    || !staff && state != com.phuwmc.core.minigames.framework.MatchState.STARTING
                    && state != com.phuwmc.core.minigames.framework.MatchState.RUNNING) {
                messages().send(p, "minigames.spectate-gone");
                return;
            }
            if (staff) {
                m.runtime.watch(p, match);
            } else {
                m.runtime.spectate(p, match);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            List<String> out = new ArrayList<>();
            if (args.length == 1) {
                for (String[] row : sender.hasPermission(MOD) ? m.liveMatches() : m.watchableMatches()) {
                    out.add(row[0]);
                }
            }
            return out;
        }
    }

    static final class Command extends CoreCommand {
        private final MinigamesModule m;

        Command(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "minigames", "Minigames: games, arenas and setup", List.of("mg"), "minigames", USE);
            this.m = m;
        }

        private void say(CommandSender to, String style, String text) {
            messages().sendText(to, style, text);
        }

        private static String esc(String s) {
            return s.replace("\\", "\\\\").replace("<", "\\<");
        }

        /**
         * /minigames unpack <pack> [here] [as <name>]: the pack's arena on this server, where it was (same world
         * and place) or, with "here", with its lowest corner at the block the admin stands in.
         */
        private void unpack(CommandSender sender, String[] args) {
            if (args.length < 2) {
                say(sender, "error", "Usage: <white>/minigames unpack <pack> [here] [as <new name>]</white>. <white>here</white>: its lowest corner goes where you stand."
                        + " See <white>/minigames packs</white>.");
                return;
            }
            boolean here = false;
            String as = null;
            for (int i = 2; i < args.length; i++) {
                if (args[i].equalsIgnoreCase("here")) {
                    here = true;
                } else if (args[i].equalsIgnoreCase("as") && i + 1 < args.length) {
                    as = args[++i];
                }
            }
            if (here && !(sender instanceof Player)) {
                say(sender, "error", "Only a player can unpack <white>here</white>: stand where the arena's lowest corner should be.");
                return;
            }
            org.bukkit.Location at = here ? ((Player) sender).getLocation() : null;
            String wanted = as;
            m.packs.find(args[1]).whenComplete((zip, error) -> plugin.sync(() -> {
                if (error != null || zip == null) {
                    say(sender, "error", "There is no arena pack called <white>" + esc(args[1]) + "</white> here"
                            + (error != null ? " (" + esc(String.valueOf(error.getMessage())) + ")" : "") + ". See <white>/minigames packs</white>.");
                    return;
                }
                try {
                    ArenaPacks.Pack p = ArenaPacks.unzip(zip);
                    String name = wanted != null ? wanted : p.name();
                    if (m.arenas.get(name) != null) {
                        say(sender, "error", "There is already an arena called <white>" + esc(name) + "</white>. Delete it first (/minigames deletearena "
                                + esc(name) + "), or unpack under another name: <white>/minigames unpack " + esc(args[1]) + " as <new name></white>");
                        return;
                    }
                    String world = at != null ? at.getWorld().getName() : p.world();
                    if (Bukkit.getWorld(world) == null) {
                        say(sender, "error", "The pack was made in the world <white>" + esc(world) + "</white>, which this server doesn't have. Stand where the arena's"
                                + " lowest corner should be and use <white>/minigames unpack " + esc(args[1]) + " here</white>.");
                        return;
                    }
                    int dx = at == null ? 0 : at.getBlockX() - p.minX(), dy = at == null ? 0 : at.getBlockY() - p.minY(), dz = at == null ? 0 : at.getBlockZ() - p.minZ();
                    m.packs.install(m, p, name, world, dx, dy, dz);
                    m.arenas.load();
                    Arena a = m.arenas.get(name);
                    if (a == null) {
                        say(sender, "error", "The pack was unpacked, but its arena could not be read (see the console).");
                        return;
                    }
                    say(sender, "info", "Building <white>" + esc(a.name()) + "</white> (" + esc(p.game()) + ") in <white>" + esc(world) + "</white>...");
                    m.runtime.reset(a, () -> say(sender, "success", "<white>" + esc(a.name()) + "</white> is here, with every point it had"
                            + (a.enabled() ? ", and ready to play." : ". Switch it on with /minigames enable " + esc(a.name()) + ".")));
                } catch (java.io.IOException e) {
                    say(sender, "error", "<white>" + esc(args[1]) + "</white> could not be unpacked: " + esc(String.valueOf(e.getMessage())));
                }
            }));
        }

        private Arena arena(CommandSender sender, String name) {
            Arena a = m.arenas.get(name);
            if (a == null) {
                say(sender, "error", "There is no arena called <white>" + esc(name) + "</white>. See <white>/minigames arenas</white>.");
            }
            return a;
        }

        private boolean save(CommandSender sender, Arena a) {
            try {
                m.arenas.save(a);
                return true;
            } catch (IOException e) {
                say(sender, "error", "Could not save the arena: " + esc(String.valueOf(e.getMessage())));
                return false;
            }
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0 && sender instanceof Player p && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(p, "minigames")) {
                return;
            }
            if (args.length == 0) {
                list(sender); // the console (and a player without menus): the games and their arenas
                return;
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "arenas" -> {
                    if (require(sender, MOD)) {
                        // A menu for an admin in the game; the list in chat for the console and for Mods.
                        if (sender instanceof Player viewer && sender.hasPermission(ADMIN) && !m.arenas.all().isEmpty()
                                && !(args.length > 1 && args[1].equalsIgnoreCase("list"))) {
                            m.tools.openArenas(viewer);
                        } else {
                            arenas(sender);
                        }
                    }
                }
                case "quickjoin", "queue" -> {
                    // quickjoin skips the arena menu; queue waits for an arena's next game rather than watching this one.
                    // Admins only (and the console): players join through /join and Nano Games.
                    if (!require(sender, ADMIN)) {
                        return;
                    }
                    if (args.length < 2 || sub.equals("queue") && args.length < 3) {
                        say(sender, "error", "Usage: <white>/minigames " + sub + " <game>" + (sub.equals("queue") ? " <arena>" : "") + "</white>");
                        return;
                    }
                    join(m, sender, java.util.Arrays.copyOfRange(args, 1, args.length), sub.equals("quickjoin"), sub.equals("queue"));
                }
                case "pick" -> {
                    // What a game's vote buttons and chat lines run: a theme, a rating...
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    com.phuwmc.core.minigames.framework.Match match = m.runtime.matchOf(p.getUniqueId());
                    int n;
                    try {
                        n = Integer.parseInt(args.length > 1 ? args[1] : "");
                    } catch (NumberFormatException e) {
                        n = Integer.MIN_VALUE;
                    }
                    if (match == null || !match.isAlive(p.getUniqueId()) || n == Integer.MIN_VALUE || !match.vote(p, n)) {
                        messages().send(p, "minigames.no-vote");
                    }
                }
                case "open" -> {
                    // A game's own page (menus.yml "game-<id>": its modes, leaderboard...); without one, join straight away.
                    Player p = requirePlayer(sender);
                    if (p == null || args.length < 2) {
                        return;
                    }
                    String id = args[1].toLowerCase(Locale.ROOT);
                    GameInfo info = m.settings.games().get(id);
                    if (info != null && m.registry.get(id) == null) {
                        messages().send(p, "minigames.coming-soon", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.parsed("game", info.name()));
                    } else if (plugin.menus() == null || !plugin.menus().isEnabled() || !plugin.menus().open(p, "game-" + id)) {
                        m.runtime.join(p, id);
                    }
                }
                case "status" -> {
                    if (require(sender, MOD)) {
                        status(sender);
                    }
                }
                case "player" -> {
                    if (require(sender, MOD)) {
                        playerState(sender, args);
                    }
                }
                case "top" -> {
                    // Admins only (and the console): players see the leaderboards in /menu.
                    if (require(sender, ADMIN)) {
                        top(sender, args);
                    }
                }
                case "sethub", "setwaiting", "setresults", "setpodium", "delresults", "createarena", "deletearena", "setarena", "setpoint", "setpillar", "setcage",
                     "setplot", "delpoint", "validate", "enable", "disable", "info", "world", "reload", "session", "save", "reset", "stop",
                     "forcestart", "debug", "previewpodium", "pack", "unpack", "packs", "setup", "ring", "edit", "done", "undo", "show" -> {
                    if (require(sender, ADMIN)) {
                        admin(sender, sub, args);
                    }
                }
                default -> say(sender, "info", "Usage: <white>/minigames [quickjoin <game> | queue <game> <arena> | top [wins|kills|played|winrate] [game]]</white>. To join a game: <white>/join <game></white>"
                        + (sender.hasPermission(MOD) ? " <white>| status</white>" : "")
                        + (sender.hasPermission(ADMIN) ? " <white>| setup <game> <name> (the arena guide) | edit <arena> | done | ring <arena> <kind> <count> <radius> | show <arena> | undo <arena> | arenas | save <arena> | reset <arena> | stop <arena> | forcestart <game> | sethub | setwaiting | setresults | setpodium <1|2|3> | previewpodium | delresults | createarena <game> <name> | deletearena <arena>"
                        + " | setarena <arena> <1|2> | setpillar <arena> <n> | setcage <arena> <n> | setpoint <arena> <group> <n> | setplot <arena> <n>"
                        + " | delpoint <arena> <group> <n> | validate <arena> | info <arena> | enable <arena> | disable <arena>"
                        + " | world <create|remove|tp|list> [name] | reload</white>" : ""));
            }
        }

        private void list(CommandSender sender) {
            say(sender, "plain", "<brand><bold>Minigames</bold></brand>");
            for (GameInfo g : m.settings.games().values()) {
                GameType type = m.registry.get(g.id());
                int ready = 0;
                for (Arena a : m.arenas.of(g.id())) {
                    if (m.runtime.ready(a)) {
                        ready++;
                    }
                }
                String state = type == null ? "<dark_gray>coming soon" : !g.enabled() ? "<red>switched off"
                        : ready == 0 ? "<yellow>no arena ready yet" : "<green>" + ready + " arena(s) ready";
                say(sender, "plain", "<gray> • <white>" + g.name() + "<reset> <dark_gray>(" + g.id() + ")</dark_gray> " + state);
            }
        }

        /** Live games: every lobby and every match. */
        private void status(CommandSender sender) {
            say(sender, "plain", "<brand><bold>Minigames now</bold></brand>");
            boolean any = false;
            for (GameInfo g : m.settings.games().values()) {
                for (Runtime.Lobby lobby : m.runtime.lobbies()) {
                    if (!lobby.game.equals(g.id())) {
                        continue;
                    }
                    any = true;
                    say(sender, "plain", "<gray> • <white>" + g.name() + "<reset><gray> lobby: <white>" + lobby.players.size() + "</white> waiting"
                            + (lobby.countdown >= 0 ? ", starts in <white>" + lobby.countdown + "s" : "")
                            + " <dark_gray>(" + esc(lobby.arena) + ")");
                }
            }
            for (com.phuwmc.core.minigames.framework.Match match : m.runtime.matches()) {
                any = true;
                say(sender, "plain", "<gray> • <white>" + match.arena().name() + "</white> <dark_gray>(" + match.game().id() + ")</dark_gray> <gray>"
                        + match.state().name().toLowerCase(Locale.ROOT) + ", <white>" + match.alive().size() + "</white> alive of <white>"
                        + match.names().size() + "</white>, " + match.playedMs() / 1000 + "s");
            }
            if (!any) {
                say(sender, "plain", "<gray>Nobody is waiting or playing.");
            }
        }

        /** /minigames player <name>: the match a player belongs to and how they stand in it (also after they left or went offline). */
        private void playerState(CommandSender sender, String[] args) {
            if (args.length < 2) {
                say(sender, "error", "Usage: <white>/minigames player <name></white>");
                return;
            }
            boolean found = false;
            for (com.phuwmc.core.minigames.framework.Match match : m.runtime.matches()) {
                for (Map.Entry<java.util.UUID, String> e : match.names().entrySet()) {
                    if (!e.getValue().equalsIgnoreCase(args[1])) {
                        continue;
                    }
                    found = true;
                    java.util.UUID id = e.getKey();
                    String role = match.roleOf(id);
                    say(sender, "plain", "<gray>" + esc(e.getValue()) + " in <white>" + esc(match.arena().name()) + "</white> <dark_gray>(" + match.game().id()
                            + ", " + match.state().name().toLowerCase(Locale.ROOT) + ")</dark_gray>: <white>" + match.statusOf(id) + "</white>"
                            + (role.isEmpty() ? "" : ", team <white>" + esc(role) + "</white>") + ", kills <white>" + match.kills(id) + "</white>"
                            + ", place " + match.places().get(id)
                            + (match.awayAt(id) == null ? "" : ", left at <white>" + match.awayAt(id) + "</white>"));
                }
            }
            if (!found) {
                say(sender, "plain", "<gray>" + esc(args[1]) + " isn't part of any match being played.");
            }
        }

        private void top(CommandSender sender, String[] args) {
            String by = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "wins";
            if (!com.phuwmc.core.minigames.framework.Results.BOARDS.contains(by)) {
                say(sender, "error", "Usage: <white>/minigames top [wins|kills|played|winrate|longest-hit|killstreak] [game]</white>");
                return;
            }
            String game = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : PillarsGame.ID;
            GameInfo info = m.settings.games().get(game);
            if (!m.hasPlaces(game)) {
                say(sender, "error", "<white>" + esc(game) + "</white> isn't a game. Games: " + gameIds() + ", party");
                return;
            }
            plugin.settle(sender, plugin.database().query(c -> com.phuwmc.core.minigames.framework.Results.top(c, game, by, 10)))
                    .whenComplete((rows, error) -> plugin.sync(() -> {
                        if (error != null || rows == null) {
                            say(sender, "error", "Could not read the leaderboard. See the console.");
                            return;
                        }
                        say(sender, "plain", "<brand><bold>Top " + (by.equals("winrate") ? "win rate" : by) + "</bold></brand> <gray>in <white>"
                                + (info != null ? info.name() : PartyGames.ID.equals(game) ? m.party.settings().name() : game) + "<reset>");
                        if (rows.isEmpty()) {
                            say(sender, "plain", "<gray>Nobody yet" + (by.equals("winrate") ? " (it takes 5 games to be listed)." : "."));
                        }
                        int place = 1;
                        for (var row : rows) {
                            say(sender, "plain", "<gray>" + place++ + ". <white>" + esc(row.name()) + "</white> <dark_gray>-</dark_gray> <highlight>"
                                    + row.value() + (by.equals("winrate") ? "%" : ""));
                        }
                    }));
        }

        /** /minigames ring | edit | done | undo | show: the map-building tools. */
        private void tools(CommandSender sender, String sub, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (sub.equals("done")) {
                String name = args.length > 1 ? args[1] : m.tools.editing(p.getUniqueId());
                Arena a = name == null ? null : m.arenas.get(name);
                if (a == null) {
                    say(sender, "error", "You aren't editing an arena. <white>/minigames edit <arena></white> starts; <white>/minigames done</white> saves it.");
                    return;
                }
                if (m.runtime.busy(a)) {
                    say(sender, "error", "<white>" + a.name() + "</white> has a match or is being restored.");
                    return;
                }
                if (capture(sender, a)) {
                    m.tools.stopEditing(p, true);
                    say(sender, "success", "<white>" + a.name() + "</white> is saved" + (m.runtime.ready(a) ? " and back in the games."
                            : a.enabled() ? ", but not ready: /minigames validate " + a.name() : ". It is switched off: /minigames enable " + a.name()));
                }
                return;
            }
            Arena a = args.length < 2 ? null : arena(sender, args[1]);
            if (args.length < 2) {
                say(sender, "error", switch (sub) {
                    case "ring" -> "Usage: <white>/minigames ring <arena> <kind> <count> <radius> [out]</white>, standing in the middle. For example: /minigames ring sumo1 spawn 8 6";
                    case "edit" -> "Usage: <white>/minigames edit <arena></white>: takes you there in Creative, out of the games until <white>/minigames done</white>.";
                    case "undo" -> "Usage: <white>/minigames undo <arena></white>: goes back to the save before the last one.";
                    default -> "Usage: <white>/minigames show <arena></white>: draws its box and points for five minutes.";
                });
                return;
            }
            if (a == null) {
                return;
            }
            switch (sub) {
                case "show" -> say(sender, "info", m.tools.toggleShow(p, a) ? "Showing the box and points of <white>" + a.name()
                        + "</white> for five minutes. The short lines are the way a player looks." : "No longer showing <white>" + a.name() + "</white>.");
                case "edit" -> {
                    if (m.runtime.busy(a)) {
                        say(sender, "error", "<white>" + a.name() + "</white> has a match or is being restored. Stop it first: /minigames stop " + a.name());
                        return;
                    }
                    m.tools.edit(p, a);
                    say(sender, "success", "Editing <white>" + a.name() + "</white>. It is out of the games while you build; its box is drawn for you."
                            + " <click:run_command:'/minigames done'><highlight>[Done: save it]</highlight></click>"
                            + " <click:run_command:'/minigames reset " + a.name() + "'><highlight>[Put it back as it was]</highlight></click>");
                }
                case "undo" -> {
                    if (m.runtime.busy(a)) {
                        say(sender, "error", "<white>" + a.name() + "</white> has a match or is being restored.");
                        return;
                    }
                    try {
                        long when = m.tools.stepBack(a);
                        if (when == 0) {
                            say(sender, "error", "There is no earlier save of <white>" + a.name() + "</white> to go back to.");
                            return;
                        }
                        long minutes = Math.max(0, (System.currentTimeMillis() - when) / 60_000);
                        say(sender, "info", "Going back to the save from " + (minutes < 90 ? minutes + " minute(s)" : (minutes / 60) + " hour(s)") + " ago...");
                        m.runtime.reset(a, () -> say(sender, "success", "<white>" + a.name() + "</white> is back to that save. "
                                + m.tools.earlier(a) + " earlier save(s) left."));
                    } catch (IOException e) {
                        say(sender, "error", "Could not go back: " + esc(String.valueOf(e.getMessage())));
                    }
                }
                default -> {
                    // ring <arena> <kind> <count> <radius> [out] | ring <arena> <kind> undo
                    GameType game = m.registry.get(a.game());
                    String kind = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                    boolean known = false;
                    List<String> kinds = new ArrayList<>();
                    if (game != null) {
                        for (var g : game.requirements().groups()) {
                            kinds.add(g.name());
                            known |= g.name().equals(kind);
                        }
                    }
                    if (!known) {
                        say(sender, "error", "Which kind of point? For " + a.game() + ": <white>" + String.join(", ", kinds) + "</white>."
                                + " Usage: /minigames ring " + a.name() + " <kind> <count> <radius> [out]");
                        return;
                    }
                    if (args.length == 4 && args[3].equalsIgnoreCase("undo")) {
                        if (m.tools.undoRing(a, kind) && save(sender, a)) {
                            say(sender, "success", "The " + kind + " points of <white>" + a.name() + "</white> are as they were before the ring.");
                        } else {
                            say(sender, "error", "There is no ring to undo for those points.");
                        }
                        return;
                    }
                    int count;
                    double radius;
                    try {
                        count = Integer.parseInt(args[3]);
                        radius = Double.parseDouble(args[4]);
                    } catch (RuntimeException e) {
                        say(sender, "error", "Usage: <white>/minigames ring " + a.name() + " " + kind + " <count> <radius> [out]</white>");
                        return;
                    }
                    boolean inward = args.length < 6 || !args[5].equalsIgnoreCase("out");
                    String problem = m.tools.placeRing(p, a, kind, count, radius, inward);
                    if (problem != null) {
                        say(sender, "error", esc(problem));
                        return;
                    }
                    if (save(sender, a)) {
                        m.tools.toggleShowOn(p, a);
                        say(sender, "success", count + " " + kind + " points placed in a ring of radius " + ArenaTools.trim(radius) + " round you, facing "
                                + (inward ? "you" : "away from you") + ". <gray>The short lines show which way each one looks. Wrong? <white>/minigames ring "
                                + a.name() + " " + kind + " undo</white>.");
                    }
                }
            }
        }

        private void arenas(CommandSender sender) {
            if (m.arenas.all().isEmpty()) {
                say(sender, "info", "No arenas yet. Make one with <white>/minigames createarena <game> <name></white>.");
                return;
            }
            say(sender, "plain", "<brand><bold>Arenas</bold></brand>");
            for (Arena a : m.arenas.all()) {
                List<String> problems = m.problemsOf(a);
                com.phuwmc.core.minigames.framework.Match running = m.runtime.matchIn(a);
                String state = running != null ? "<aqua>" + running.state().name().toLowerCase(Locale.ROOT) + "</aqua> <gray>(" + running.alive().size() + " alive)"
                        : !problems.isEmpty() ? "<red>" + problems.size() + " problem(s)</red> <gray>(/minigames validate " + a.name() + ")"
                        : m.tools.unsaved(a) ? "<yellow>changed, not saved: out of the games</yellow> <gray>(/minigames save " + a.name() + " or reset)"
                        : a.enabled() ? "<green>ready" : "<yellow>complete, switched off</yellow> <gray>(/minigames enable " + a.name() + ")";
                say(sender, "plain", "<gray> • <white>" + a.name() + "</white> <dark_gray>(" + a.game() + ", "
                        + (a.world() == null ? "no world yet" : esc(a.world())) + ")</dark_gray> " + state);
            }
        }

        private void admin(CommandSender sender, String sub, String[] args) {
            switch (sub) {
                case "reload" -> {
                    ReloadResult r = m.reload();
                    say(sender, r == ReloadResult.FAILED ? "error" : "success", r == ReloadResult.FAILED
                            ? "minigames.yml has an error, so the old settings are still used. See the console."
                            : "Reloaded minigames: " + m.settings.games().size() + " game(s), " + m.arenas.all().size() + " arena(s).");
                }
                case "sethub" -> {
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    m.hub = Pos.of(p.getLocation());
                    if (savePlaces(sender)) {
                        say(sender, "success", "The minigames hub is now here (" + esc(m.hub.describe()) + "). Players return here after a game.");
                    }
                }
                case "setwaiting" -> {
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    // Nano Games is what players join, so its lobby is the default. A single game's own
                    // lobby (only for /game test) can still be named: /minigames setwaiting sumo.
                    String which = args.length < 2 ? PartyGames.ID : args[1].toLowerCase(Locale.ROOT);
                    if (!m.hasPlaces(which)) {
                        say(sender, "error", "Usage: <white>/minigames setwaiting</white> (stand where players wait for Nano Games)");
                        return;
                    }
                    m.waiting.put(which, Pos.of(p.getLocation()));
                    if (savePlaces(sender)) {
                        say(sender, "success", which.equals(PartyGames.ID)
                                ? "The Nano Games waiting lobby is now here."
                                : "The waiting lobby for <white>" + which + "</white> (when it's tried on its own with /game test) is now here.");
                    }
                }
                case "setresults" -> {
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    // One results area for everything: the Nano Games one. A game's own (only for
                    // /game test) can still be named: /minigames setresults sumo.
                    String game = args.length < 2 ? PartyGames.ID : args[1].toLowerCase(Locale.ROOT);
                    if (!m.hasPlaces(game)) {
                        say(sender, "error", "Usage: <white>/minigames setresults</white> (stand where players arrive when Nano Games ends)");
                        return;
                    }
                    boolean party = game.equals(PartyGames.ID);
                    m.results.put(game, Pos.of(p.getLocation()));
                    if (savePlaces(sender)) {
                        String set = "/minigames setpodium " + (party ? "" : game + " ");
                        say(sender, "success", (party ? "When Nano Games ends, the players arrive here."
                                : "After a match of <white>" + game + "</white> tried on its own, the players arrive here.")
                                + " Now stand on each pedestal, facing the way the figure should face, and run <white>" + set
                                + "1</white> (first, the middle), <white>" + set + "2</white> (second, the left) and <white>" + set
                                + "3</white> (third, the right).");
                    }
                }
                case "previewpodium" -> {
                    String game = args.length < 2 ? PartyGames.ID : args[1].toLowerCase(Locale.ROOT);
                    List<String> took = m.podium.preview(game, sender instanceof Player pl ? pl.getPlayerProfile() : null);
                    if (took == null) {
                        say(sender, "error", "There is no results area yet. Set it with <white>/minigames setresults</white> and its pedestals"
                                + " with <white>/minigames setpodium <1|2|3></white>.");
                    } else if (took.isEmpty()) {
                        say(sender, "error", "No figure could stand: set the pedestals with <white>/minigames setpodium <1|2|3></white>.");
                    } else {
                        say(sender, "success", "Podium preview of <white>" + game + "</white>: " + took.size() + " figure(s)"
                                + ". They go after " + m.settings().results().staySeconds() + " seconds or at the next match.");
                    }
                }
                case "setpodium" -> {
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    // /minigames setpodium <1|2|3> is the Nano Games podium; a game's own is
                    // /minigames setpodium <game> <1|2|3>.
                    String game = args.length == 2 ? PartyGames.ID : args.length < 3 ? "" : args[1].toLowerCase(Locale.ROOT);
                    String which = args.length == 2 ? args[1] : args.length < 3 ? "" : args[2];
                    int place = switch (which.toLowerCase(Locale.ROOT)) {
                        case "1", "first" -> 1;
                        case "2", "second" -> 2;
                        case "3", "third" -> 3;
                        default -> 0;
                    };
                    if (!m.hasPlaces(game) || place == 0) {
                        say(sender, "error", "Usage: <white>/minigames setpodium <1|2|3></white>. Stand on the pedestal, facing the way"
                                + " the figure should face (1 = first, the middle; 2 = second; 3 = third).");
                        return;
                    }
                    m.pedestals.put(Podium.key(game, place), Pos.of(p.getLocation()));
                    if (savePlaces(sender)) {
                        List<String> missing = new ArrayList<>();
                        for (int i = 1; i <= 3; i++) {
                            if (m.pedestals.get(Podium.key(game, i)) == null) {
                                missing.add(String.valueOf(i));
                            }
                        }
                        boolean party = game.equals(PartyGames.ID);
                        say(sender, "success", "The " + Podium.placeName(place) + "-place figure" + (party ? "" : " of <white>" + game + "</white>")
                                + " will stand here, facing this way."
                                + (missing.isEmpty() ? "" : " Still to set: <white>" + String.join(", ", missing) + "</white>.")
                                + (m.results.get(game) == null ? " Players are only sent here once <white>/minigames setresults"
                                + (party ? "" : " " + game) + "</white> is set too." : ""));
                    }
                }
                case "delresults" -> {
                    String game = args.length < 2 ? PartyGames.ID : args[1].toLowerCase(Locale.ROOT);
                    if (!m.hasPlaces(game)) {
                        say(sender, "error", "Usage: <white>/minigames delresults</white>");
                        return;
                    }
                    m.podium.clear(game);
                    m.results.remove(game);
                    for (int i = 1; i <= 3; i++) {
                        m.pedestals.remove(Podium.key(game, i));
                    }
                    if (savePlaces(sender)) {
                        say(sender, "success", game.equals(PartyGames.ID) ? "Removed the results area. Players go to the hub when Nano Games ends."
                                : "Removed the results area of <white>" + game + "</white>.");
                    }
                }
                case "createarena" -> {
                    if (args.length < 3) {
                        say(sender, "error", "Usage: <white>/minigames createarena <game> <name></white>. Games: " + gameIds());
                        return;
                    }
                    if (m.registry.get(args[1]) == null) {
                        say(sender, "error", "<white>" + esc(args[1]) + "</white> isn't a game. Games: " + gameIds());
                        return;
                    }
                    if (!Arena.validName(args[2])) {
                        say(sender, "error", "An arena name is 1-32 letters, digits, _ or -.");
                        return;
                    }
                    if (m.arenas.get(args[2]) != null) {
                        say(sender, "error", "There is already an arena called <white>" + esc(args[2]) + "</white>.");
                        return;
                    }
                    try {
                        Arena a = m.arenas.create(args[2], args[1]);
                        say(sender, "success", "Created the arena <white>" + a.name() + "</white> for " + a.game()
                                + ". The guide takes you through the rest: <white>/minigames setup " + a.name() + "</white>. Or by hand: <white>/minigames setarena " + a.name() + " 1</white> and <white>2</white> at two opposite corners,"
                                + " then the points (<white>/minigames validate " + a.name() + "</white> lists what's missing).");
                    } catch (IOException e) {
                        say(sender, "error", "Could not save the arena: " + esc(String.valueOf(e.getMessage())));
                    }
                }
                case "deletearena" -> {
                    Arena a = args.length < 2 ? null : arena(sender, args[1]);
                    if (args.length < 2) {
                        say(sender, "error", "Usage: <white>/minigames deletearena <arena></white>");
                    } else if (a != null) {
                        if (args.length < 3 || !args[2].equalsIgnoreCase("confirm")) {
                            say(sender, "info", "This deletes the arena's settings (not its blocks). To go ahead: <white>/minigames deletearena "
                                    + a.name() + " confirm</white>");
                        } else {
                            m.arenas.delete(a.name());
                            say(sender, "success", "Deleted the arena <white>" + a.name() + "</white>.");
                        }
                    }
                }
                case "setarena" -> {
                    Player p = requirePlayer(sender);
                    if (p == null) {
                        return;
                    }
                    if (args.length < 3 || !(args[2].equals("1") || args[2].equals("2"))) {
                        say(sender, "error", "Usage: <white>/minigames setarena <arena> <1|2></white> (stand at a corner of the box)");
                        return;
                    }
                    Arena a = arena(sender, args[1]);
                    if (a == null) {
                        return;
                    }
                    Pos here = Pos.of(p.getLocation());
                    if (args[2].equals("1")) {
                        a.corner1(here);
                    } else {
                        a.corner2(here);
                    }
                    if (save(sender, a)) {
                        say(sender, "success", "Corner " + args[2] + " of <white>" + a.name() + "</white> is " + esc(here.describe()) + "."
                                + (a.hasBounds() ? " The box is " + (a.maxX() - a.minX() + 1) + " x " + (a.maxY() - a.minY() + 1) + " x "
                                + (a.maxZ() - a.minZ() + 1) + " blocks." : ""));
                        if (a.hasBounds() && m.runtime.snapshotFile(a).isFile() && !m.runtime.snapshotFits(a)) {
                            say(sender, "info", "<yellow>The saved blocks of <white>" + a.name() + "</white> are for the old box. Run <white>/minigames save "
                                    + a.name() + "</white> when both corners are set, or it can't be put back after a match.");
                        }
                    }
                }
                case "setup" -> {
                    Player p = requirePlayer(sender);
                    if (p != null) {
                        m.setup.command(p, args);
                    }
                }
                case "ring", "edit", "done", "undo", "show" -> tools(sender, sub, args);
                case "setpillar", "setcage", "setpoint", "delpoint" -> point(sender, sub, args);
                case "setplot" -> setPlot(sender, args);
                case "validate", "info" -> {
                    Arena a = args.length < 2 ? null : arena(sender, args[1]);
                    if (args.length < 2) {
                        say(sender, "error", "Usage: <white>/minigames " + sub + " <arena></white>");
                    } else if (a != null) {
                        info(sender, a);
                    }
                }
                case "enable", "disable" -> {
                    Arena a = args.length < 2 ? null : arena(sender, args[1]);
                    if (args.length < 2) {
                        say(sender, "error", "Usage: <white>/minigames " + sub + " <arena></white>");
                    } else if (a != null) {
                        List<String> problems = m.problemsOf(a);
                        if (sub.equals("enable") && !problems.isEmpty()) {
                            say(sender, "error", "<white>" + a.name() + "</white> isn't ready (" + problems.size()
                                    + " problem(s)): <white>/minigames validate " + a.name() + "</white>");
                            return;
                        }
                        if (m.runtime.busy(a)) {
                            say(sender, "error", "<white>" + a.name() + "</white> has a match or is being restored. Try again in a moment (or /minigames stop " + a.name() + ").");
                            return;
                        }
                        // No saved copy, or one that is for a different box (a corner was moved) or can't be read:
                        // save the blocks now, so the arena can be put back after its first match.
                        if (sub.equals("enable") && !m.runtime.snapshotFits(a) && !capture(sender, a)) {
                            return;
                        }
                        a.enabled(sub.equals("enable"));
                        if (save(sender, a)) {
                            say(sender, "success", "<white>" + a.name() + "</white> is now " + (a.enabled() ? "open for matches. It is put back to its saved blocks after every match;"
                                    + " after changing the build, run <white>/minigames save " + a.name() + "</white>." : "switched off."));
                        }
                    }
                }
                case "world" -> world(sender, args);
                case "debug" -> {
                    boolean on = m.hitDebug != null && m.hitDebug.toggle(sender instanceof Player dp ? dp.getUniqueId() : null);
                    say(sender, on ? "success" : "info", on
                            ? "Hit debug is ON: every hit on or by a player in a match is written to the console (and to you). Run it again to switch it off."
                            : "Hit debug is off.");
                }
                case "session" -> session(sender, args);
                case "pack" -> {
                    Arena a = args.length < 2 ? null : arena(sender, args[1]);
                    if (args.length < 2) {
                        say(sender, "error", "Usage: <white>/minigames pack <arena></white>");
                    } else if (a != null) {
                        try {
                            say(sender, "success", esc(m.packs.pack(m, a)));
                        } catch (java.io.IOException e) {
                            say(sender, "error", "<white>" + a.name() + "</white> was not packed. " + esc(String.valueOf(e.getMessage())));
                        }
                    }
                }
                case "packs" -> m.packs.list().whenComplete((names, error) -> plugin.sync(() -> say(sender, "info", error != null || names.isEmpty()
                        ? "No arena packs here. Make one with <white>/minigames pack <arena></white> on the server that has the arena."
                        : "Arena packs: <white>" + esc(String.join(", ", names)) + "</white>. <white>/minigames unpack <pack></white> puts one here.")));
                case "unpack" -> unpack(sender, args);
                case "save", "reset", "stop" -> {
                    Arena a = args.length < 2 ? null : arena(sender, args[1]);
                    if (args.length < 2) {
                        say(sender, "error", "Usage: <white>/minigames " + sub + " <arena></white>");
                        return;
                    }
                    if (a == null) {
                        return;
                    }
                    com.phuwmc.core.minigames.framework.Match running = m.runtime.matchIn(a);
                    if (sub.equals("stop")) {
                        if (running == null || running.state() == com.phuwmc.core.minigames.framework.MatchState.RESETTING) {
                            say(sender, "error", "There is no match in <white>" + a.name() + "</white>.");
                        } else {
                            m.runtime.stop(running);
                            say(sender, "success", "Stopped the match in <white>" + a.name() + "</white>. Nobody wins; players go back to the hub.");
                        }
                        return;
                    }
                    if (m.runtime.busy(a)) {
                        say(sender, "error", "<white>" + a.name() + "</white> has a match or is being restored. Stop it first: /minigames stop " + a.name());
                        return;
                    }
                    if (sub.equals("save")) {
                        capture(sender, a);
                    } else if (!m.runtime.snapshotFile(a).isFile()) {
                        say(sender, "error", "<white>" + a.name() + "</white> has no saved blocks yet: /minigames save " + a.name());
                    } else {
                        say(sender, "info", "Restoring <white>" + a.name() + "</white> to its saved blocks...");
                        m.runtime.reset(a, () -> say(sender, "success", "<white>" + a.name() + "</white> is back to its saved blocks."));
                    }
                }
                case "forcestart" -> {
                    Runtime.Lobby lobby = args.length < 2 ? null : m.runtime.lobby(args[1]);
                    if (lobby == null || lobby.players.isEmpty()) {
                        say(sender, "error", "Usage: <white>/minigames forcestart <game></white> (someone must be waiting in its lobby)");
                    } else {
                        m.runtime.start(lobby);
                        say(sender, "success", "Started " + lobby.game + " in " + esc(lobby.arena) + (lobby.waitingForArena ? " as soon as an arena is free." : "."));
                    }
                }
                default -> { }
            }
        }

        private boolean capture(CommandSender sender, Arena a) {
            List<String> problems = m.problemsOf(a);
            if (!a.hasBounds() || a.world() == null || Bukkit.getWorld(a.world()) == null) {
                say(sender, "error", "<white>" + a.name() + "</white> needs its box set in a loaded world first (/minigames validate " + a.name() + ").");
                return false;
            }
            long most = m.settings == null ? 4_000_000L : m.settings.maxArenaBlocks();
            if (a.volume() > most) {
                say(sender, "error", "<white>" + a.name() + "</white>'s box holds " + String.format(Locale.ROOT, "%,d", a.volume())
                        + " blocks; the most is " + String.format(Locale.ROOT, "%,d", most)
                        + " (max-arena-blocks in minigames.yml). Make the box smaller, or raise that. Nothing was saved.");
                return false;
            }
            try {
                long began = System.currentTimeMillis();
                m.tools.keep(a); // the save that is there now can be gone back to (/minigames undo)
                var snapshot = m.runtime.capture(a);
                m.tools.saved(a);
                say(sender, "success", "Saved the blocks of <white>" + a.name() + "</white> (" + snapshot.volume() + " blocks, "
                        + snapshot.palette().size() + " kinds, " + (System.currentTimeMillis() - began) + " ms). This is what it is put back to after every match."
                        + (problems.isEmpty() ? "" : " <yellow>It still has " + problems.size() + " problem(s): /minigames validate " + a.name()));
                // On a network the saved arena is offered to the other servers straight away (network: share-arenas).
                var net = plugin.network();
                if (net != null && net.active() && net.settings().shareArenas() && m.packs.isShared()) {
                    try {
                        m.packs.pack(m, a);
                        net.publish("arena-saved", null, a.name() + "|" + a.game());
                        say(sender, "info", "The other servers have been offered it: <white>/minigames unpack " + a.name() + "</white> there brings it over.");
                    } catch (IOException e) {
                        say(sender, "info", "It was not offered to the other servers: " + esc(String.valueOf(e.getMessage())));
                    }
                }
                return true;
            } catch (IOException | RuntimeException e) {
                say(sender, "error", "Could not save the arena's blocks: " + esc(String.valueOf(e.getMessage())));
                return false;
            }
        }

        private void point(CommandSender sender, String sub, String[] args) {
            boolean generic = sub.equals("setpoint") || sub.equals("delpoint");
            int need = generic ? 4 : 3;
            if (args.length < need) {
                say(sender, "error", "Usage: <white>/minigames " + sub + " <arena> " + (generic ? "<group> " : "") + "<number></white>");
                return;
            }
            Arena a = arena(sender, args[1]);
            if (a == null) {
                return;
            }
            String group = generic ? args[2].toLowerCase(Locale.ROOT) : sub.substring(3);
            GameType game = m.registry.get(a.game());
            ArenaRequirements.Group g = game == null ? null : game.requirements().group(group);
            if (g == null) {
                List<String> names = new ArrayList<>();
                if (game != null) {
                    for (ArenaRequirements.Group each : game.requirements().groups()) {
                        names.add(each.name());
                    }
                }
                say(sender, "error", "<white>" + esc(group) + "</white> isn't a kind of point for " + a.game() + ". It has: " + String.join(", ", names));
                return;
            }
            int number;
            try {
                number = Integer.parseInt(args[need - 1]);
            } catch (NumberFormatException e) {
                number = -1;
            }
            if (number < 1 || number > (g.perPlayer() ? game.maxPlayers() : 64)) {
                say(sender, "error", "The number is 1 to " + (g.perPlayer() ? game.maxPlayers() : 64) + ".");
                return;
            }
            if (sub.equals("delpoint")) {
                if (a.removePoint(group, number) && save(sender, a)) {
                    say(sender, "success", "Removed " + group + " " + number + " from <white>" + a.name() + "</white>.");
                } else {
                    say(sender, "error", "<white>" + a.name() + "</white> has no " + group + " " + number + ".");
                }
                return;
            }
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            // Centre of the block, facing the way the admin faces (rounded to 45 degrees).
            Location l = p.getLocation();
            Pos here = new Pos(l.getWorld().getName(), l.getBlockX() + 0.5, l.getBlockY(), l.getBlockZ() + 0.5,
                    Math.round(l.getYaw() / 45f) * 45f, 0f);
            a.point(group, number, here);
            if (save(sender, a)) {
                String warn = a.hasBounds() && !a.contains(here) ? " <yellow>It is outside the arena's box.</yellow>" : "";
                say(sender, "success", group + " " + number + " of <white>" + a.name() + "</white> is " + esc(here.describe()) + " ("
                        + a.points(group).size() + " set)." + warn);
            }
        }

        /**
         * /minigames setplot <arena> <n>: Build Battle plot n is the floor selected with the WorldEdit wand
         * (its bottom layer is the floor; any width and length). The builder starts in its exact middle.
         */
        private void setPlot(CommandSender sender, String[] args) {
            if (args.length < 3) {
                say(sender, "error", "Usage: <white>/minigames setplot <arena> <number></white> <gray>(select the plot's floor with the WorldEdit wand first)");
                return;
            }
            Arena a = arena(sender, args[1]);
            if (a == null) {
                return;
            }
            GameType game = m.registry.get(a.game());
            if (game == null || !game.id().equals("buildbattle")) {
                say(sender, "error", "setplot is for Build Battle arenas. For other games use <white>/minigames setpoint</white>.");
                return;
            }
            int n;
            try {
                n = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                n = -1;
            }
            if (n < 1 || n > game.maxPlayers()) {
                say(sender, "error", "The plot number is 1 to " + game.maxPlayers() + ".");
                return;
            }
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            int[][] box = com.phuwmc.core.particleareas.ParticleAreaCommand.worldEditSelection(p);
            if (box == null) {
                say(sender, "error", "Select plot " + n + "'s floor with the WorldEdit wand first: left-click one corner of the floor, "
                        + "right-click the opposite corner, then run this again. (Needs WorldEdit.)");
                return;
            }
            int minX = Math.min(box[0][0], box[1][0]), maxX = Math.max(box[0][0], box[1][0]);
            int minY = Math.min(box[0][1], box[1][1]);
            int minZ = Math.min(box[0][2], box[1][2]), maxZ = Math.max(box[0][2], box[1][2]);
            int width = maxX - minX + 1, length = maxZ - minZ + 1;
            if (width < 3 || length < 3 || width > 129 || length > 129) {
                say(sender, "error", "That selection is " + width + " x " + length + " blocks. A plot's floor is 3 to 129 blocks each way.");
                return;
            }
            String world = p.getWorld().getName();
            Pos middle = new Pos(world, (minX + maxX + 1) / 2.0, minY + 1, (minZ + maxZ + 1) / 2.0,
                    Math.round(p.getLocation().getYaw() / 45f) * 45f, 0f);
            a.point("plot", n, middle);
            a.point(com.phuwmc.core.minigames.buildbattle.BuildBattleGame.FLOOR_FROM, n, new Pos(world, minX + 0.5, minY, minZ + 0.5, 0f, 0f));
            a.point(com.phuwmc.core.minigames.buildbattle.BuildBattleGame.FLOOR_TO, n, new Pos(world, maxX + 0.5, minY, maxZ + 0.5, 0f, 0f));
            if (save(sender, a)) {
                String warn = a.hasBounds() && !a.contains(middle) ? " <yellow>It is outside the arena's box.</yellow>" : "";
                say(sender, "success", "Plot " + n + " of <white>" + a.name() + "</white> is the floor from " + minX + " " + minZ + " to " + maxX + " " + maxZ
                        + " (" + width + " x " + length + " blocks, floor at y " + minY + "). Its builder starts in the exact middle ("
                        + a.points("plot").size() + " plots set)." + warn);
            }
        }

        private void info(CommandSender sender, Arena a) {
            GameType game = m.registry.get(a.game());
            say(sender, "plain", "<brand><bold>Arena " + a.name() + "</bold></brand> <dark_gray>(" + a.game() + ")");
            say(sender, "plain", "<gray>World: <white>" + (a.world() == null ? "not set" : esc(a.world())) + "</white>  Box: <white>"
                    + (a.hasBounds() ? (a.maxX() - a.minX() + 1) + " x " + (a.maxY() - a.minY() + 1) + " x " + (a.maxZ() - a.minZ() + 1)
                    + " (" + a.volume() + " blocks)" : "not set"));
            if (game != null) {
                for (ArenaRequirements.Group g : game.requirements().groups()) {
                    say(sender, "plain", "<gray>" + g.name() + " points: <white>" + a.points(g.name()).size() + "</white> <dark_gray>"
                            + new TreeSet<>(a.points(g.name()).keySet()) + (g.optional() ? " (optional)" : " (at least " + g.minimum() + ")"));
                }
                say(sender, "plain", "<gray>Holds <white>" + a.capacity(game.requirements(), game.maxPlayers()) + "</white> player(s) of "
                        + game.maxPlayers() + ".");
            }
            boolean saved = m.runtime.snapshotFile(a).isFile(), fits = saved && m.runtime.snapshotFits(a);
            say(sender, "plain", "<gray>Saved blocks: " + (fits ? "<white>yes</white> <dark_gray>(/minigames save " + a.name() + " after changing the build)"
                    : saved ? "<red>for a different box</red> <dark_gray>(a corner was moved since: /minigames save " + a.name()
                    + " once the arena looks the way it should start)"
                    : "<yellow>not yet</yellow> <dark_gray>(saved when you enable it)"));
            List<String> problems = m.problemsOf(a);
            if (problems.isEmpty() && saved && !fits) {
                say(sender, "plain", "<red>✘ It can't be played in until its blocks are saved again: it couldn't be put back after a match.");
            } else if (problems.isEmpty()) {
                say(sender, "plain", a.enabled() ? "<green>✔ Ready, and open for matches." : "<green>✔ Complete.</green> <yellow>Switched off: /minigames enable " + a.name());
            } else {
                for (String p : problems) {
                    say(sender, "plain", "<red>✘ " + esc(p));
                }
            }
        }

        private void world(CommandSender sender, String[] args) {
            String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
            String name = args.length > 2 ? args[2] : null;
            switch (action) {
                case "create" -> {
                    if (name == null || !name.matches("[a-z0-9_-]{1,32}")) {
                        say(sender, "error", "Usage: <white>/minigames world create <name></white> (lower-case letters, digits, _ or -)");
                        return;
                    }
                    if (Bukkit.getWorld(name) != null && !m.worlds.contains(name)) {
                        say(sender, "error", "A world called <white>" + name + "</white> already exists and isn't a minigames world.");
                        return;
                    }
                    World w = m.world(name);
                    if (w == null) {
                        say(sender, "error", "Could not create the world. See the console.");
                        return;
                    }
                    if (!m.worlds.contains(name)) {
                        m.worlds.add(name);
                    }
                    try {
                        m.saveWorlds();
                    } catch (IOException e) {
                        say(sender, "error", "The world exists but minigames/worlds.yml could not be saved: " + esc(String.valueOf(e.getMessage())));
                        return;
                    }
                    say(sender, "success", "The empty world <white>" + name + "</white> is ready and loads at every start. Go there with <white>/minigames world tp "
                            + name + "</white> (you arrive in the air: be in Creative).");
                }
                case "remove" -> {
                    if (name == null || !m.worlds.remove(name)) {
                        say(sender, "error", "Usage: <white>/minigames world remove <name></white>. Minigames worlds: " + m.worlds);
                        return;
                    }
                    try {
                        m.saveWorlds();
                    } catch (IOException e) {
                        say(sender, "error", "Could not save minigames/worlds.yml: " + esc(String.valueOf(e.getMessage())));
                        return;
                    }
                    say(sender, "success", "<white>" + name + "</white> is no longer loaded at start. Its files are kept in the server folder.");
                }
                case "tp" -> {
                    Player p = requirePlayer(sender);
                    World w = name == null ? null : Bukkit.getWorld(name);
                    if (p == null) {
                        return;
                    }
                    if (w == null) {
                        say(sender, "error", "Usage: <white>/minigames world tp <name></white>. Minigames worlds: " + m.worlds);
                        return;
                    }
                    p.eject();
                    p.eject();
                    p.teleportAsync(new Location(w, 0.5, 65, 0.5), PlayerTeleportEvent.TeleportCause.COMMAND);
                }
                default -> say(sender, "info", "Minigames worlds: <white>" + (m.worlds.isEmpty() ? "none yet (/minigames world create <name>)" : String.join(", ", m.worlds)));
            }
        }

        /** /minigames session save|restore|list [player]: checks the inventory safety net by hand. */
        private void session(CommandSender sender, String[] args) {
            String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
            Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player p ? p : null;
            if (action.equals("list")) {
                say(sender, "info", "Saved inventories waiting to be given back: <white>" + m.sessions.saved().size());
                return;
            }
            if (target == null) {
                say(sender, "error", "Usage: <white>/minigames session <save|restore|list> [player]</white>");
                return;
            }
            if (action.equals("save")) {
                boolean had = m.sessions.has(target.getUniqueId());
                say(sender, m.sessions.begin(target) ? "success" : "error", had
                        ? target.getName() + " already had a saved inventory; it was kept and they were cleared again."
                        : "Saved what " + target.getName() + " had and gave them an empty game state.");
            } else if (action.equals("restore")) {
                Pos where = m.sessions.end(target);
                say(sender, where != null ? "success" : "error", where != null
                        ? "Gave " + target.getName() + " back what they had (saved at " + esc(where.describe()) + ")."
                        : target.getName() + " has nothing saved.");
            }
        }

        private boolean savePlaces(CommandSender sender) {
            try {
                m.savePlaces();
                return true;
            } catch (IOException e) {
                say(sender, "error", "Could not save minigames/locations.yml: " + esc(String.valueOf(e.getMessage())));
                return false;
            }
        }

        private String gameIds() {
            List<String> ids = new ArrayList<>();
            for (GameType g : m.registry.all()) {
                ids.add(g.id());
            }
            return String.join(", ", ids);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            boolean admin = sender.hasPermission(ADMIN);
            if (args.length == 1) {
                List<String> out = new ArrayList<>();
                if (sender.hasPermission(MOD)) {
                    out.add("arenas");
                    out.add("status");
                }
                if (admin) {
                    out.addAll(List.of("top", "quickjoin", "queue", "sethub", "setwaiting", "setresults", "setpodium", "previewpodium", "delresults", "createarena", "deletearena", "setarena", "setpillar", "setcage",
                            "setpoint", "delpoint", "validate", "info", "enable", "disable", "world", "reload", "save", "reset",
                            "stop", "forcestart", "debug", "pack", "unpack", "packs", "setup", "ring", "edit", "done", "undo", "show"));
                }
                return out;
            }
            if (args.length == 2 && (args[0].equalsIgnoreCase("quickjoin") || args[0].equalsIgnoreCase("queue"))) {
                List<String> ids = new ArrayList<>();
                for (GameInfo g : m.settings.games().values()) {
                    if (m.registry.joinable(g)) {
                        ids.add(g.id());
                    }
                }
                return ids;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("top")) {
                return com.phuwmc.core.minigames.framework.Results.BOARDS;
            }
            if (!admin) {
                return List.of();
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (args.length == 2) {
                switch (sub) {
                    case "setwaiting", "setresults", "delresults", "previewpodium" -> {
                        return List.of(PartyGames.ID);
                    }
                    case "setpodium" -> {
                        return List.of("1", "2", "3");
                    }
                    case "createarena", "forcestart" -> {
                        List<String> ids = new ArrayList<>();
                        for (GameType g : m.registry.all()) {
                            ids.add(g.id());
                        }
                        if (!sub.equals("createarena") && !sub.equals("forcestart")) {
                            ids.add(PartyGames.ID);
                        }
                        return ids;
                    }
                    case "world" -> {
                        return List.of("create", "remove", "tp", "list");
                    }
                    case "setup" -> {
                        List<String> out = new ArrayList<>();
                        if (sender instanceof Player sp && m.setup != null && m.setup.active(sp.getUniqueId())) {
                            out.addAll(ArenaSetup.WORDS);
                        }
                        for (GameType g : m.registry.all()) {
                            out.add(g.id());
                        }
                        for (Arena a : m.arenas.all()) {
                            out.add(a.name());
                        }
                        return out;
                    }
                    case "deletearena", "setarena", "setpillar", "setcage", "setpoint", "setplot", "delpoint", "validate", "info", "enable", "disable",
                         "save", "reset", "stop" -> {
                        List<String> names = new ArrayList<>();
                        for (Arena a : m.arenas.all()) {
                            names.add(a.name());
                        }
                        return names;
                    }
                    default -> {
                        return List.of();
                    }
                }
            }
            if (args.length == 3 && sub.equals("setarena")) {
                return List.of("1", "2");
            }
            if (args.length == 3 && sub.equals("world") && !args[1].equalsIgnoreCase("create")) {
                return new ArrayList<>(m.worlds);
            }
            if (args.length == 3 && (sub.equals("setpoint") || sub.equals("delpoint"))) {
                Arena a = m.arenas.get(args[1]);
                GameType g = a == null ? null : m.registry.get(a.game());
                List<String> groups = new ArrayList<>();
                if (g != null) {
                    for (ArenaRequirements.Group each : g.requirements().groups()) {
                        groups.add(each.name());
                    }
                }
                return groups;
            }
            return List.of();
        }
    }
}
