package com.phuwmc.core;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.afk.AfkModule;
import com.phuwmc.core.chat.ChatModule;
import com.phuwmc.core.commands.UtilityModule;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.core.PlayerDirectory;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.messaging.MessagingModule;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.playtime.PlaytimeModule;
import com.phuwmc.core.moderation.ModerationCommands;
import com.phuwmc.core.moderation.ModerationModule;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.BundledConfigs;
import com.phuwmc.core.core.ColorSpec;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.CoreSettings;
import com.phuwmc.core.core.Messages;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Placeholders;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.holograms.HologramCommand;
import com.phuwmc.core.holograms.HologramModule;
import com.phuwmc.core.motd.MotdCommand;
import com.phuwmc.core.motd.MotdModule;
import com.phuwmc.core.nametags.NametagModule;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankCommand;
import com.phuwmc.core.ranks.RankModule;
import com.phuwmc.core.spawn.SpawnCommands;
import com.phuwmc.core.spawn.SpawnModule;
import com.phuwmc.core.tab.TabCommand;
import com.phuwmc.core.tab.TabModule;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PHUWMCCore extends JavaPlugin {

    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    private AsyncWriter writer;
    private final ConfigFile coreFile = new ConfigFile(this, "config.yml");
    private final ConfigFile messagesFile = new ConfigFile(this, "messages.yml");
    private volatile CoreSettings coreSettings;
    private volatile Messages messages;
    private Placeholders placeholders;

    /**
     * In start-up order. Ranks come first because chat, tab and nametags read them.
     */
    private final Map<String, Module> modules = new LinkedHashMap<>();
    private com.phuwmc.core.cosmetics.CosmeticsModule cosmetics;
    private com.phuwmc.core.casino.CasinoModule casino;
    private com.phuwmc.core.weather.WeatherTimeModule weatherTime;

    /** weather-time.yml (null before the plugin has started). */
    public com.phuwmc.core.weather.WeatherTimeModule weatherTime() {
        return weatherTime;
    }
    private RankModule ranks;
    private AfkModule afk;
    private NametagModule nametags;
    private ChatModule chat;
    private TabModule tab;
    private MotdModule motd;
    private HologramModule holograms;
    private SpawnModule spawn;
    private UtilityModule utility;
    private MessagingModule messaging;
    private EconomyModule economy;
    private PlaytimeModule playtime;
    private ModerationModule moderation;
    private com.phuwmc.core.levels.LevelsModule levels;
    private com.phuwmc.core.verify.VerificationModule verification;
    private com.phuwmc.core.announcements.AnnouncementsModule announcements;
    private com.phuwmc.core.challenges.ChallengesModule challenges;
    private com.phuwmc.core.quests.QuestsModule quests;
    private com.phuwmc.core.mastery.MasteryModule mastery;
    private com.phuwmc.core.friends.FriendsModule friends;
    private com.phuwmc.core.showcase.ShowcaseModule showcase;
    private com.phuwmc.core.teams.TeamsModule teams;
    private com.phuwmc.core.hud.HudModule hud;

    public com.phuwmc.core.hud.HudModule hud() {
        return hud;
    }
    private Database database;

    /**
     * PHUWMC's empty arena world, for anything that asks for a world generator by name: Multiverse
     * ("-g PHUWMC:void") and bukkit.yml ("generator: PHUWMC:void").
     */
    @Override
    public org.bukkit.generator.ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return id == null || id.isBlank() || id.equalsIgnoreCase("void") ? new com.phuwmc.core.minigames.framework.VoidGenerator() : null;
    }

    @Override
    public void onLoad() {
        // WorldGuard only accepts new flags before it enables, so the AFK Pool flag is registered here.
        com.phuwmc.core.integrations.WorldGuardBridge.registerPoolFlag(this);
    }

    /** Other PHUWMC jars found in plugins/ next to the one that is running (file names); empty when there is only one. */
    private java.util.List<String> otherJars = java.util.List.of();

    /**
     * The jar's name carries the version, so an update leaves the old jar behind unless it is deleted,
     * and the server then starts only one of the two (often the old one). Said loudly in the console,
     * and to operators when they join.
     */
    private void warnAboutOtherJars() {
        try {
            java.io.File self = getFile();
            java.io.File[] found = self.getParentFile().listFiles((dir, name) -> {
                String n = name.toLowerCase(java.util.Locale.ROOT);
                return n.startsWith("phuwmc-core") && n.endsWith(".jar") && !name.equals(self.getName());
            });
            if (found == null || found.length == 0) {
                return;
            }
            otherJars = java.util.Arrays.stream(found).map(java.io.File::getName).sorted().toList();
            getLogger().severe("================================================================");
            getLogger().severe("There is more than one PHUWMC jar in plugins/: " + self.getName() + " (running, version "
                    + getPluginMeta().getVersion() + ") and " + String.join(", ", otherJars) + ".");
            getLogger().severe("The server starts only one of them, and it may be the old one. Delete the old jar(s) and restart.");
            getLogger().severe("================================================================");
            getServer().getPluginManager().registerEvents(new org.bukkit.event.Listener() {
                @org.bukkit.event.EventHandler
                public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
                    org.bukkit.entity.Player p = event.getPlayer();
                    if (p.isOp()) {
                        getServer().getScheduler().runTaskLater(PHUWMCCore.this, () -> p.sendRichMessage("<red><bold>PHUWMC:</bold> more than one PHUWMC jar is in plugins/. Running <white>"
                                + self.getName() + "</white> (version " + getPluginMeta().getVersion() + "); also there: <white>" + String.join(", ", otherJars)
                                + "</white>. Delete the old one(s) and restart."), 100L);
                    }
                }
            }, this);
        } catch (RuntimeException e) {
            getLogger().warning("Could not look for other PHUWMC jars: " + e);
        }
    }

    @Override
    public void onEnable() {
        warnAboutOtherJars();
        writer = new AsyncWriter(getLogger());
        com.phuwmc.core.core.Messages.packProbe(this::packLoaded);
        placeholders = new Placeholders(this);
        toggles = new com.phuwmc.core.core.PlayerToggles(placeholders);
        Sounds.init(this);
        // rules.yml may copy custom rules out of an old spawn.yml the first time it is created.
        // That has to happen before saveDefault, which would otherwise write the bundled file and skip the copy.
        com.phuwmc.core.verify.VerificationModule.migrateRules(this);
        // Game files (sumo.yml...) live in games/ since 3.24: ones still in the plugin folder move there first.
        com.phuwmc.core.core.GameFiles.adoptAll(getDataFolder(), getLogger());
        for (String name : BundledConfigs.FILES) {
            new ConfigFile(this, name).saveDefault();
        }
        com.phuwmc.core.core.DefaultsUpgrade.apply(this);
        com.phuwmc.core.menus.MenusUpgrade.apply(this);
        com.phuwmc.core.core.ConfigCleanup.run(getDataFolder().toPath(), getLogger());
        loadCoreFiles();
        hookPlaceholderApi();
        hookWorldGuard();
        java.nio.file.Path localDb = getDataFolder().toPath().resolve("data").resolve("phuwmc.db");
        CoreSettings.Storage storage = coreSettings.storage();
        database = storage.mysql()
                ? Database.mysql(getLogger(), localDb, storage.host(), storage.port(), storage.database(), storage.user(), storage.password())
                : new Database(getLogger(), localDb);
        if (coreSettings.testServer()) {
            getLogger().warning("This is a TEST server (config.yml test-server: true): coins, levels, ranks and stats stay in its own data/phuwmc.db"
                    + " and never reach the network; it does not join the network. Arena packs can still be sent to it.");
        }
        placeholders.register("test_server", p -> coreSettings.testServer() ? "TEST" : "");
        if (database.open()) {
            getLogger().info("Storage: " + storage + " ready (schema " + database.schemaVersion() + ").");
            if (storage.mysql() && coreSettings.network().isLobby()) {
                try {
                    String moved = com.phuwmc.core.core.StorageImport.run(getLogger(), database, getDataFolder().toPath().resolve("data"));
                    if (moved != null) {
                        getLogger().info("[Storage] " + moved);
                    }
                } catch (Exception e) {
                    getLogger().log(java.util.logging.Level.SEVERE, "[Storage] This server's data could not be brought into the MySQL"
                            + " database: " + e.getMessage() + ". Nothing was deleted; fix the problem and restart to try again.", e);
                }
            }
        } else {
            getLogger().severe("Storage: " + databaseProblem() + ". Fix it and restart; /phuwmc check shows the setup at any time.");
        }
        network = new com.phuwmc.core.network.Network(this, coreSettings.network());
        proxyName = new com.phuwmc.core.network.ProxyName(this);
        new com.phuwmc.core.network.Clipboards(this, network);
        // An arena saved on another server is offered to this one's staff (network: share-arenas).
        network.on("arena-saved", e -> {
            String[] parts = (e.data() == null ? "" : e.data()).split("\\|", 2);
            if (!network.settings().shareArenas() || parts[0].isBlank()) {
                return;
            }
            var tags = new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[]{
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("server", network.settings().display(e.origin())),
                    Messages.literal("arena", parts[0]),
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("game", parts.length > 1 ? parts[1] : "")};
            messages().send(getServer().getConsoleSender(), "network.arena-offered", tags);
            for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
                if (p.hasPermission(com.phuwmc.core.minigames.MinigamesModule.ADMIN)) {
                    messages().send(p, "network.arena-offered", tags);
                }
            }
        });
        // /phuwmc reload on one server reloads the others too (network: reload-everywhere).
        network.on("reload", e -> {
            if (!network.settings().reloadEverywhere()) {
                return;
            }
            String module = e.data() == null ? "" : e.data();
            String result = module.isEmpty() ? reloadAll().values().stream().anyMatch(r -> r.startsWith("FAILED")) ? "with problems (see /phuwmc reload here)" : "ok"
                    : reloadModule(module);
            getLogger().info("[Network] Reloaded " + (module.isEmpty() ? "everything" : module) + " because " + e.origin() + " was reloaded: " + result);
        });
        // Settings files changed on another server while this one was off: taken now, before any module reads them.
        sharedSettings = new com.phuwmc.core.network.SharedSettings(this);
        sharedSettings.startup();
        if (sharedSettings.on()) {
            // config.yml is never shared, but messages.yml and branding.yml are, and they were read above.
            loadCoreFiles();
        }
        startBackups();
        // A reset of player data set up with /phuwmc resetdata: done now, before any module reads the data.
        com.phuwmc.core.core.DataReset.applyPending(getLogger(), database, getDataFolder().toPath().resolve("data"),
                network == null ? coreSettings().network().thisServer() : network.settings().thisServer());
        // Keeps every inventory menu (/moderation, editors) safe from item taking.
        getServer().getPluginManager().registerEvents(new com.phuwmc.core.core.gui.MenuListener(this), this);
        getServer().getPluginManager().registerEvents(new com.phuwmc.core.core.LocatorCleanup(this), this);
        getServer().getPluginManager().registerEvents(placementWand, this);
        PlayerDirectory directory = new PlayerDirectory(this);
        getServer().getPluginManager().registerEvents(directory, this);
        getServer().getOnlinePlayers().forEach(directory::seen);
        teleports = new com.phuwmc.core.teleport.Teleports(this);
        com.phuwmc.core.core.Skins.start(this);
        teleports.start();

        ranks = add(new RankModule(this));
        chat = add(new ChatModule(this));
        afk = add(new AfkModule(this));
        tab = add(new TabModule(this));
        nametags = add(new NametagModule(this));
        motd = add(new MotdModule(this));
        holograms = add(new HologramModule(this));
        spawn = add(new SpawnModule(this));
        // Private messages are switched off for now (the module is kept for when they come back).
        utility = add(new UtilityModule(this));
        economy = add(new EconomyModule(this));
        playtime = add(new PlaytimeModule(this));
        moderation = add(new ModerationModule(this));
        levels = add(new com.phuwmc.core.levels.LevelsModule(this));
        verification = add(new com.phuwmc.core.verify.VerificationModule(this));
        add(new com.phuwmc.core.antispam.AntiSpamModule(this));
        add(new com.phuwmc.core.community.CommunityModule(this));
        add(new com.phuwmc.core.firstjoin.FirstJoinModule(this));
        announcements = add(new com.phuwmc.core.announcements.AnnouncementsModule(this));
        teams = add(new com.phuwmc.core.teams.TeamsModule(this));
        add(new com.phuwmc.core.ambient.AmbientModule(this));
        hud = add(new com.phuwmc.core.hud.HudModule(this));
        add(new com.phuwmc.core.sleep.SleepModule(this));
        homes = add(new com.phuwmc.core.homes.HomesModule(this));
        back = add(new com.phuwmc.core.teleport.BackModule(this));
        graves = add(new com.phuwmc.core.graves.GravesModule(this));
        tpa = add(new com.phuwmc.core.teleport.TpaModule(this));
        add(new com.phuwmc.core.portals.PortalsModule(this));
        challenges = add(new com.phuwmc.core.challenges.ChallengesModule(this));
        deathMessages = add(new com.phuwmc.core.deathmessages.DeathMessagesModule(this));
        minigames = add(new com.phuwmc.core.minigames.MinigamesModule(this));
        quests = add(new com.phuwmc.core.quests.QuestsModule(this));
        mastery = add(new com.phuwmc.core.mastery.MasteryModule(this));
        friends = add(new com.phuwmc.core.friends.FriendsModule(this));
        showcase = add(new com.phuwmc.core.showcase.ShowcaseModule(this));
        inventories = add(new com.phuwmc.core.inventories.InventoriesModule(this));
        menus = add(new com.phuwmc.core.menus.MenusModule(this));
        add(new com.phuwmc.core.launchpads.LaunchPadsModule(this));
        transitions = add(new com.phuwmc.core.transitions.TransitionsModule(this));
        cosmetics = add(new com.phuwmc.core.cosmetics.CosmeticsModule(this));
        casino = add(new com.phuwmc.core.casino.CasinoModule(this));
        weatherTime = add(new com.phuwmc.core.weather.WeatherTimeModule(this));
        add(new com.phuwmc.core.arrows.ArrowsModule(this));
        hubItems = new com.phuwmc.core.hubitems.HubItemsModule(this);
        add(hubItems);
        coinParty = new com.phuwmc.core.coinparty.CoinPartyModule(this);
        add(coinParty);
        boards = add(new com.phuwmc.core.boards.BoardsModule(this));
        parkour = add(new com.phuwmc.core.parkour.ParkourModule(this));
        particleAreas = add(new com.phuwmc.core.particleareas.ParticleAreasModule(this));
        music = add(new com.phuwmc.core.music.MusicModule(this));
        worlds = add(new com.phuwmc.core.worlds.WorldsModule(this));

        registerCommands();

        for (Module module : modules.values()) {
            if (coreSettings.moduleEnabled(module.id())) {
                ReloadResult result = module.enable();
                getLogger().info("Module " + module.id() + ": " + describe(module, result));
            } else {
                getLogger().info("Module " + module.id() + ": disabled in config.yml");
            }
        }
        // Settings that are new in this version are written into the server's own files, with their defaults.
        // After every module started: each one first brings its own old file up to date (ranks.yml, afk.yml...).
        com.phuwmc.core.core.SettingsUpdater.run(getDataFolder().toPath(), path -> {
            try (java.io.InputStream in = getResource(path)) {
                return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                return null;
            }
        }, getLogger());
        // Servers sharing one database talk to each other (config.yml network).
        network.start();
        if (network.active()) {
            networkTeleport = new com.phuwmc.core.network.NetworkTeleport(this, network);
            getServer().getPluginManager().registerEvents(networkTeleport, this);
        }
        // What /phuwmc status on another server shows about this one.
        network.statusPart("server", () -> java.util.Map.of(
                "tps", String.format(java.util.Locale.ROOT, "%.1f", Math.min(20.0, getServer().getTPS()[0])),
                "mspt", String.format(java.util.Locale.ROOT, "%.0f", getServer().getAverageTickTime()),
                "max", String.valueOf(getServer().getMaxPlayers()),
                "version", getPluginMeta().getVersion()));
        new com.phuwmc.core.core.Updates(this).start(network);
        new com.phuwmc.core.core.PluginShelf(this).start(network);
        restarts.listen(network);
        boosts.start(network);
        gameWeek.start(network);
        madeCosmetics.start(network);
        networkBackup.start(network);
        new com.phuwmc.core.core.PackSender(this).start(network);
        studioDesk = new com.phuwmc.core.network.StudioDesk(this, network);
        studioDesk.start();
        sharedSettings.listen(network);
        sharedSettings.started();
        maintenance.start();
        restarts.start();
        startAlerts();
        // Next to Multiverse-Core: its game mode and flight enforcement is switched off, once.
        com.phuwmc.core.integrations.MultiverseBridge.settle(this);
        // Top-10 placeholders (with player heads) for leaderboard holograms.
        new com.phuwmc.core.core.Leaderboards(this).start();
        matchTops = new com.phuwmc.core.core.MatchTops(this);
        matchTops.start();
    }

    private com.phuwmc.core.core.MatchTops matchTops;
    private com.phuwmc.core.network.Network network;
    private com.phuwmc.core.network.NetworkTeleport networkTeleport;

    /** /tp across the servers of a network (null without one). */
    public com.phuwmc.core.network.NetworkTeleport networkTeleport() {
        return networkTeleport;
    }

    private com.phuwmc.core.network.ProxyName proxyName;
    private com.phuwmc.core.hubitems.HubItemsModule hubItems;
    private com.phuwmc.core.transitions.TransitionsModule transitions;

    /** The teleport fade (teleport-fade.yml); it does nothing while its module is off. Null before the modules are made. */
    public com.phuwmc.core.transitions.TransitionsModule transitions() {
        return transitions;
    }

    /** The hub items module (check what it says, it may be off), or null before start. */
    public com.phuwmc.core.hubitems.HubItemsModule hubItems() {
        return hubItems;
    }


    /** True when this server is known not to be the network's lobby (so "back to the lobby" means another server). */
    public boolean awayFromLobby() {
        return proxyName != null && proxyName.awayFromLobby();
    }

    /** Servers sharing one database (never null after start; check {@code active()}). */
    public com.phuwmc.core.network.Network network() {
        return network;
    }

    /** Why the database isn't open, in words the owner can act on (for the "module is OFF" lines). */
    public String databaseProblem() {
        return com.phuwmc.core.core.Checkup.explain(database == null ? null : database.failure(), coreSettings.storage().mysql());
    }

    private final com.phuwmc.core.core.Maintenance maintenance = new com.phuwmc.core.core.Maintenance(this);
    private final com.phuwmc.core.tools.PlacementWand placementWand = new com.phuwmc.core.tools.PlacementWand(this);

    /** Maintenance mode: only staff can join (/maintenance). */
    public com.phuwmc.core.core.Maintenance maintenance() {
        return maintenance;
    }

    private final com.phuwmc.core.core.DiscordAlerts discord = new com.phuwmc.core.core.DiscordAlerts(this);
    private final com.phuwmc.core.core.Restarts restarts = new com.phuwmc.core.core.Restarts(this);

    /** Alerts to a Discord channel (config.yml discord: webhook). */
    public com.phuwmc.core.core.DiscordAlerts discord() {
        return discord;
    }

    /** Scheduled restarts (config.yml restarts). */
    public com.phuwmc.core.core.Restarts restarts() {
        return restarts;
    }

    private Database networkDatabase;

    /**
     * The network's database, for the one thing a test server shares: arena packs. On an ordinary network
     * server it is the database itself; on a test server a second connection, opened when first needed;
     * null when there is no MySQL database to reach.
     */
    public synchronized Database networkDatabase() {
        if (database != null && database.isOpen() && database.kind() == Database.Kind.MYSQL) {
            return database;
        }
        CoreSettings.Storage s = coreSettings.networkStorage();
        if (!coreSettings.testServer() || s == null || !s.mysql()) {
            return null;
        }
        if (networkDatabase == null || !networkDatabase.isOpen()) {
            networkDatabase = Database.mysql(getLogger(), getDataFolder().toPath().resolve("data").resolve("phuwmc.db"),
                    s.host(), s.port(), s.database(), s.user(), s.password());
            if (!networkDatabase.open()) {
                networkDatabase = null;
            }
        }
        return networkDatabase;
    }

    /** Discord: that the server is up, what is wrong with its setup, and when another server of the network stops answering. */
    private void startAlerts() {
        getServer().getScheduler().runTaskLater(this, () -> {
            var d = coreSettings.discord();
            if (!d.on()) {
                return;
            }
            if (d.startStop()) {
                discord.post(":white_check_mark: is up (PHUWMC Core " + getPluginMeta().getVersion() + ")" + (coreSettings.testServer() ? " as a **test server**." : "."));
            }
            if (d.problems()) {
                List<String> problems = new ArrayList<>();
                for (var f : com.phuwmc.core.core.Checkup.run(this)) {
                    if (f.level() == com.phuwmc.core.core.Checkup.Level.PROBLEM) {
                        problems.add("- " + f.what() + (f.fix().isEmpty() ? "" : "\n  " + f.fix()));
                    }
                }
                if (!problems.isEmpty()) {
                    discord.post(":warning: started with " + problems.size() + " problem(s). `/phuwmc check` shows them in game.\n" + String.join("\n", problems));
                }
            }
        }, 100L);
        java.util.Set<String> down = new java.util.HashSet<>();
        getServer().getScheduler().runTaskTimer(this, () -> {
            var d = coreSettings.discord();
            var ns = network == null ? coreSettings.network() : network.settings();
            if (!d.on() || !d.serverOffline() || network == null || !network.active()) {
                return;
            }
            for (String other : new java.util.LinkedHashSet<>(List.of(ns.lobby(), ns.games()))) {
                if (other.equals(ns.thisServer())) {
                    continue;
                }
                var st = network.status(other);
                boolean online = st != null && st.online();
                // Only a server that was seen before can go missing; one that never started is not news.
                if (!online && st != null && down.add(other)) {
                    discord.post(":red_circle: **" + ns.display(other) + "** stopped answering.");
                } else if (online && down.remove(other)) {
                    discord.post(":green_circle: **" + ns.display(other) + "** is answering again.");
                }
            }
        }, 20L * 60, 20L * 30);
    }

    private com.phuwmc.core.network.StudioDesk studioDesk;

    /** What the Network Studio needs a server for; null before the plugin has started. */
    public com.phuwmc.core.network.StudioDesk studioDesk() {
        return studioDesk;
    }

    private com.phuwmc.core.network.SharedSettings sharedSettings;

    /** The settings files kept the same on every server of a network (config.yml network.shared-settings). */
    public com.phuwmc.core.network.SharedSettings sharedSettings() {
        return sharedSettings;
    }
    private com.phuwmc.core.coinparty.CoinPartyModule coinParty;
    private com.phuwmc.core.boards.BoardsModule boards;
    private com.phuwmc.core.parkour.ParkourModule parkour;

    /** The leaderboards of /board; null when the module is off. */
    public com.phuwmc.core.boards.BoardsModule boards() {
        return boards != null && boards.isEnabled() ? boards : null;
    }
    private com.phuwmc.core.particleareas.ParticleAreasModule particleAreas;
    private com.phuwmc.core.music.MusicModule music;
    private com.phuwmc.core.worlds.WorldsModule worlds;

    /** /worlds (null before the plugin has started). */
    public com.phuwmc.core.worlds.WorldsModule worlds() {
        return worlds;
    }

    /** Coin parties (null before the plugin has started). */
    public com.phuwmc.core.coinparty.CoinPartyModule coinParty() {
        return coinParty;
    }

    /** The last Nano Games session's top lists (null before the plugin has started). */
    public com.phuwmc.core.core.MatchTops matchTops() {
        return matchTops;
    }

    private com.phuwmc.core.core.PapiHook papiHook;

    /** Optional: only when WorldGuard is installed (soft-depend). Adds %region%: the region a player is in. */
    private void hookWorldGuard() {
        com.phuwmc.core.integrations.WorldGuardBridge.start(this);
        if (com.phuwmc.core.integrations.WorldGuardBridge.active()) {
            placeholders.register("region", p -> {
                if (p == null) {
                    return "";
                }
                List<String> here = com.phuwmc.core.integrations.WorldGuardBridge.regionsAt(p.getLocation());
                return here.isEmpty() ? "" : here.getFirst();
            });
        }
    }

    /** Optional: only when PlaceholderAPI is installed (plugin.yml soft-depends on it, so it is enabled first). */
    private void hookPlaceholderApi() {
        if (papiHook != null || !getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return;
        }
        try {
            com.phuwmc.core.core.PapiHook hook = new com.phuwmc.core.core.PapiHook(this);
            hook.register();
            papiHook = hook;
            placeholders.setPapi(hook);
            getLogger().info("PlaceholderAPI found: its placeholders work in PHUWMC text, and %phuwmc_...% placeholders are available to other plugins.");
        } catch (RuntimeException | LinkageError e) {
            getLogger().warning("PlaceholderAPI is installed but could not be hooked: " + e);
        }
    }

    @Override
    public void onDisable() {
        com.phuwmc.core.core.Skins.stop();
        com.phuwmc.core.integrations.WorldGuardBridge.stop();
        if (papiHook != null) {
            papiHook.unregister();
            papiHook = null;
        }
        if (coreSettings != null && coreSettings.discord().on() && coreSettings.discord().startStop()) {
            discord.postNow(":octagonal_sign: is stopping.");
        }
        List<Module> reversed = new ArrayList<>(modules.values());
        java.util.Collections.reverse(reversed);
        reversed.forEach(Module::disable);
        if (network != null) {
            network.stop();
        }
        if (networkDatabase != null) {
            networkDatabase.close();
        }
        if (database != null) {
            database.close();
        }
        if (writer != null) {
            writer.shutdown();
        }
    }

    private <T extends Module> T add(T module) {
        modules.put(module.id(), module);
        return module;
    }

    private void registerCommands() {
        List<CoreCommand> commands = new ArrayList<>();
        commands.add(new PhuwmcCommand(this));
        commands.add(new com.phuwmc.core.network.LobbyCommand(this));
        commands.add(new com.phuwmc.core.core.Maintenance.Command(this));
        commands.add(new com.phuwmc.core.tools.PlacementWand.Command(this, placementWand));
        commands.add(new RankCommand(this, ranks));
        commands.add(new TabCommand(this, tab));
        commands.add(new MotdCommand(this, motd));
        commands.add(new HologramCommand(this, holograms));
        commands.add(new com.phuwmc.core.cosmetics.CosmeticsCommand(this, cosmetics));
        commands.add(com.phuwmc.core.cosmetics.CosmeticsCommand.tags(this, cosmetics));
        commands.add(com.phuwmc.core.cosmetics.CosmeticsCommand.collection(this, cosmetics));
        commands.add(new com.phuwmc.core.cosmetics.WardrobeCommand(this, cosmetics));
        commands.add(new com.phuwmc.core.casino.CasinoCommand(this, casino));
        commands.add(new com.phuwmc.core.casino.ClawCommand(this, casino));
        commands.add(new com.phuwmc.core.casino.StarCommand(this));
        commands.add(new com.phuwmc.core.coinparty.CoinPartyCommand(this, coinParty));
        commands.add(new com.phuwmc.core.boards.BoardCommand(this, boards));
        commands.add(com.phuwmc.core.parkour.ParkourModule.command(this, parkour));
        commands.add(new com.phuwmc.core.particleareas.ParticleAreaCommand(this, particleAreas));
        commands.add(new com.phuwmc.core.music.MusicCommand(this, music));
        commands.add(new com.phuwmc.core.worlds.WorldsCommand(this, worlds));
        commands.addAll(com.phuwmc.core.weather.WeatherTimeCommands.all(this, weatherTime));
        commands.addAll(SpawnCommands.all(this, spawn));
        commands.addAll(AfkModule.commands(this, afk));
        commands.addAll(UtilityModule.commands(this, utility));
        commands.addAll(EconomyModule.commands(this, economy));
        commands.addAll(PlaytimeModule.commands(this, playtime));
        commands.addAll(ModerationCommands.all(this, moderation));
        commands.addAll(com.phuwmc.core.levels.LevelCommands.all(this, levels));
        commands.addAll(com.phuwmc.core.verify.VerificationModule.commands(this, verification));
        commands.addAll(com.phuwmc.core.announcements.AnnouncementsModule.commands(this, announcements));
        commands.addAll(com.phuwmc.core.challenges.ChallengesModule.commands(this, challenges));
        commands.addAll(com.phuwmc.core.quests.QuestsModule.commands(this, quests));
        commands.addAll(com.phuwmc.core.mastery.MasteryModule.commands(this, mastery));
        commands.addAll(com.phuwmc.core.friends.FriendsModule.commands(this, friends));
        commands.addAll(com.phuwmc.core.showcase.ShowcaseModule.commands(this, showcase));
        commands.addAll(com.phuwmc.core.teams.TeamsModule.commands(this, teams));
        commands.addAll(com.phuwmc.core.hud.HudModule.commands(this, hud));
        commands.addAll(com.phuwmc.core.homes.HomesModule.commands(this, homes));
        commands.addAll(com.phuwmc.core.teleport.BackModule.commands(this, back));
        commands.addAll(com.phuwmc.core.graves.GravesModule.commands(this, graves));
        commands.addAll(com.phuwmc.core.teleport.TpaModule.commands(this, tpa));
        commands.addAll(com.phuwmc.core.deathmessages.DeathMessagesModule.commands(this, deathMessages));
        commands.addAll(com.phuwmc.core.minigames.MinigamesModule.commands(this, minigames));
        // The inventories module has no command of its own: /phuwmc reload inventories re-reads inventories.yml.
        commands.addAll(com.phuwmc.core.menus.MenusModule.commands(this, menus));
        // Commands that no longer have a name of their own. What staff still need of them is a
        // tool under /phuwmc (/phuwmc level ..., /phuwmc challenge ...); the rest is in the menus.
        for (var it = commands.iterator(); it.hasNext(); ) {
            CoreCommand command = it.next();
            if (RETIRED_COMMANDS.contains(command.name())) {
                it.remove();
                if (STAFF_TOOLS.contains(command.name())) {
                    tools.put(command.name(), command);
                }
            }
        }
        for (CoreCommand command : commands) {
            byName.put(command.name(), command);
            commandNames.put(command.name(), command.name());
            command.aliases().forEach(a -> commandNames.put(a.toLowerCase(java.util.Locale.ROOT), command.name()));
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            for (CoreCommand command : commands) {
                event.registrar().register(command.name(), command.description(), command.aliases(), command);
            }
        });
    }

    private final Map<String, String> commandNames = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, CoreCommand> byName = new java.util.concurrent.ConcurrentHashMap<>();
    /** Names the owner made (commands.yml, manage): the name, and the PHUWMC command it stands for (or itself). */
    private volatile Map<String, String> ownLabels = Map.of();

    /** A PHUWMC command by its main name, or null. */
    public CoreCommand command(String name) {
        return name == null ? null : byName.get(name);
    }

    public java.util.Collection<CoreCommand> allCommands() {
        return java.util.Collections.unmodifiableCollection(byName.values());
    }

    public void ownLabels(Map<String, String> labels) {
        ownLabels = Map.copyOf(labels);
    }
    private static final java.util.Set<String> RETIRED_COMMANDS = java.util.Set.of("serverinfo", "challenge", "hud", "level", "leveltop");
    private static final java.util.Set<String> STAFF_TOOLS = java.util.Set.of("challenge", "level", "hud");
    private final Map<String, CoreCommand> tools = new java.util.TreeMap<>();

    /** Staff tools under /phuwmc: commands that were retired as names but are still needed (level, challenge). */
    public Map<String, CoreCommand> tools() {
        return java.util.Collections.unmodifiableMap(tools);
    }

    /**
     * Switches a module on or off in config.yml (the line under "modules:", everything else in
     * the file as it was) and starts or stops it.
     *
     * @return what happened, as /phuwmc reload reports it, or null when the file could not be changed
     */
    public String setModuleEnabled(String id, boolean on) {
        java.nio.file.Path file = getDataFolder().toPath().resolve("config.yml");
        try {
            String text = java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
            String updated = com.phuwmc.core.core.CoreSettings.withModule(text, id, on);
            if (updated == null) {
                return null;
            }
            if (!updated.equals(text)) {
                com.phuwmc.core.core.AsyncWriter.atomicWrite(file, updated);
            }
        } catch (Exception e) {
            getLogger().warning("Could not change modules." + id + " in config.yml: " + e.getMessage());
            return null;
        }
        return reloadModule(id);
    }

    /** True for any PHUWMC command name or alias. */
    public boolean isPhuwmcCommand(String label) {
        String l = label.toLowerCase(java.util.Locale.ROOT);
        return commandNames.containsKey(l) || ownLabels.containsKey(l);
    }

    /** The main name of a PHUWMC command for a label or alias ("bal" -> "coins"); the label itself otherwise. */
    public String commandName(String label) {
        String l = label.toLowerCase(java.util.Locale.ROOT), own = ownLabels.get(l);
        return own != null ? own : commandNames.getOrDefault(l, label);
    }

    /** Loads config.yml and messages.yml, keeping the previous versions if either is broken. */
    private ReloadResult loadCoreFiles() {
        // The palette first: messages and every module's text use its tags.
        ConfigFile.Loaded<com.phuwmc.core.core.Branding.Settings> brand =
                new ConfigFile(this, "branding.yml").load(com.phuwmc.core.core.Branding::load);
        if (brand.value() != null) {
            com.phuwmc.core.core.Branding.update(brand.value().colors(), brand.value().gradients());
        }
        ConfigFile.Loaded<com.phuwmc.core.core.Calm.Settings> calm = new ConfigFile(this, "calm.yml").load(com.phuwmc.core.core.Calm.Settings::from);
        if (calm.value() != null) {
            com.phuwmc.core.core.Calm.update(this, calm.value(), p -> {
                var games = minigames();
                return games != null && games.inSession(p.getUniqueId());
            });
        }
        ConfigFile.Loaded<java.util.Map<String, com.phuwmc.core.core.Moments.Moment>> moments =
                new ConfigFile(this, com.phuwmc.core.core.Moments.FILE).load(com.phuwmc.core.core.Moments::from);
        if (moments.value() != null) {
            com.phuwmc.core.core.Moments.update(this, moments.value());
        }
        ConfigFile.Loaded<CoreSettings> core = coreFile.load(CoreSettings::from);
        if (core.value() != null) {
            coreSettings = core.value();
            if (network != null) {
                // The one network setting that changes without a restart: where players go after a session.
                network.returnAfterSession(coreSettings.network().returnAfterSession());
            }
        } else if (coreSettings == null) {
            getLogger().warning("Using built-in config.yml settings until the file is fixed.");
            coreSettings = coreFile.loadBundled(CoreSettings::from);
        }
        ConfigFile.Loaded<Messages> msgs = messagesFile.load(cfg -> Messages.from(cfg, messagesFile.bundled()));
        if (msgs.value() != null) {
            messages = msgs.value();
        } else if (messages == null) {
            getLogger().warning("Using built-in messages until messages.yml is fixed.");
            messages = messagesFile.loadBundled(cfg -> Messages.from(cfg, messagesFile.bundled()));
        }
        return core.result().and(msgs.result()).and(brand.result());
    }

    /**
     * Reloads config.yml, messages.yml and then every module: modules switched on
     * are started, modules switched off are stopped, and the rest reload.
     *
     * @return one line per module, describing what happened
     */
    public Map<String, String> reloadAll() {
        Map<String, String> report = new LinkedHashMap<>();
        report.put("config", describe(null, loadCoreFiles()));
        if (papiHook != null && !placeholders.hasPapi()) {
            placeholders.setPapi(papiHook);
        }
        hookPlaceholderApi();
        for (Module module : modules.values()) {
            report.put(module.id(), applyModuleState(module));
        }
        return report;
    }

    /** Reloads a single module (also starting or stopping it to match config.yml). */
    public String reloadModule(String id) {
        loadCoreFiles();
        return applyModuleState(modules.get(id));
    }

    private String applyModuleState(Module module) {
        boolean wanted = coreSettings.moduleEnabled(module.id());
        if (!wanted) {
            if (module.isEnabled()) {
                module.disable();
                return "stopped";
            }
            return "disabled";
        }
        boolean wasEnabled = module.isEnabled();
        ReloadResult result = module.enable();
        if (!wasEnabled && result != ReloadResult.FAILED) {
            return "started" + (result == ReloadResult.WARNINGS ? " (with warnings)" : "");
        }
        return describe(module, result);
    }

    private static String describe(Module module, ReloadResult result) {
        return switch (result) {
            case SUCCESS -> module == null || module.isEnabled() ? "ok" : "failed";
            case WARNINGS -> "ok, with warnings (see console)";
            case FAILED -> "FAILED (see console)";
        };
    }

    // ---- Shared access for modules ----------------------------------------------------

    public CoreSettings coreSettings() {
        return coreSettings;
    }

    public Messages messages() {
        return messages;
    }

    /** The personal on/off settings of the settings menu. */
    public com.phuwmc.core.core.PlayerToggles toggles() {
        return toggles;
    }

    private com.phuwmc.core.core.PlayerToggles toggles;

    public Placeholders placeholders() {
        return placeholders;
    }

    public AsyncWriter writer() {
        return writer;
    }

    public Map<String, Module> modules() {
        return modules;
    }

    public boolean isModuleEnabled(String id) {
        Module module = modules.get(id);
        return module != null && module.isEnabled();
    }

    public ModerationModule moderation() {
        return moderation;
    }

    public RankModule ranks() {
        return ranks;
    }

    public ChatModule chat() {
        return chat;
    }

    public TabModule tab() {
        return tab;
    }

    public SpawnModule spawn() {
        return spawn;
    }

    public HologramModule holograms() {
        return holograms;
    }

    /** Timed announcements, including the once-a-second clock other features can ride. */
    public com.phuwmc.core.announcements.AnnouncementsModule announcements() {
        return announcements;
    }

    /** The economy module, or null when it is off. */
    public EconomyModule economy() {
        return economy != null && economy.isEnabled() ? economy : null;
    }

    public Database database() {
        return database;
    }

    /** The levels module, or null when it is off. */
    public com.phuwmc.core.levels.LevelsModule levels() {
        return levels != null && levels.isEnabled() ? levels : null;
    }

    /** Settings for a transaction that gives XP or rewards, or null when levels are off. Main thread. */
    public com.phuwmc.core.levels.Progression.Context levelsContext() {
        com.phuwmc.core.levels.LevelsModule m = levels();
        return m == null ? null : m.context();
    }

    /**
     * Settings for a reward transaction: coins if the economy is on, XP if levels are on.
     * Never null. Main thread.
     */
    public com.phuwmc.core.levels.Progression.Context rewardContext() {
        com.phuwmc.core.levels.Progression.Context ctx = levelsContext();
        if (ctx != null) {
            return ctx;
        }
        EconomyModule eco = economy();
        return new com.phuwmc.core.levels.Progression.Context(eco != null, eco != null ? eco.settings().maxBalance() : Long.MAX_VALUE,
                false, com.phuwmc.core.levels.LevelCurve.defaults(), 0, 0, false, Map.of(), earnBoost());
    }

    private final com.phuwmc.core.core.NetworkBackup networkBackup = new com.phuwmc.core.core.NetworkBackup(this);

    public com.phuwmc.core.core.NetworkBackup networkBackup() {
        return networkBackup;
    }

    private final com.phuwmc.core.core.Boosts boosts = new com.phuwmc.core.core.Boosts(this);
    private final com.phuwmc.core.core.GameWeek gameWeek = new com.phuwmc.core.core.GameWeek(this);

    private final com.phuwmc.core.cosmetics.MadeCosmetics madeCosmetics = new com.phuwmc.core.cosmetics.MadeCosmetics(this);

    /** The latest Build Battle winner in the lobby. */
    public com.phuwmc.core.showcase.ShowcaseModule showcase() {
        return showcase;
    }

    /** Levels for each game, and the tags for mastering one. */
    public PlaytimeModule playtime() {
        return playtime;
    }

    public com.phuwmc.core.mastery.MasteryModule mastery() {
        return mastery;
    }

    public com.phuwmc.core.friends.FriendsModule friends() {
        return friends;
    }

    /** Daily quests, streaks and achievements. */
    public com.phuwmc.core.quests.QuestsModule quests() {
        return quests;
    }

    /** The cosmetics made in the Network Studio. */
    public com.phuwmc.core.cosmetics.MadeCosmetics madeCosmetics() {
        return madeCosmetics;
    }

    /** The game of the week, chosen in the Network Studio. */
    public com.phuwmc.core.core.GameWeek gameWeek() {
        return gameWeek;
    }

    /** Each player's rank coin-multiplier and xp-multiplier (ranks.yml), times an event that is on. Any thread. */
    public com.phuwmc.core.levels.Progression.Boost earnBoost() {
        return new com.phuwmc.core.levels.Progression.Boost() {
            public double coins(UUID id) {
                Rank rank = rankOf(id);
                return (rank == null ? 1.0 : rank.coinMultiplier()) * boosts.coins(System.currentTimeMillis());
            }

            public double xp(UUID id) {
                Rank rank = rankOf(id);
                return (rank == null ? 1.0 : rank.xpMultiplier()) * boosts.xp(System.currentTimeMillis());
            }
        };
    }

    /** Hands the result of an XP change to the levels module (messages, milestones). Main thread. */
    public void deliverLevels(UUID id, com.phuwmc.core.levels.Progression.Outcome outcome) {
        com.phuwmc.core.levels.LevelsModule m = levels();
        if (m != null) {
            m.deliver(id, outcome);
        }
    }

    /** Saves a player's unsaved playtime (so XP and playtime are current). Completes at once if playtime is off. */
    public java.util.concurrent.CompletableFuture<Void> flushPlaytime(UUID id) {
        return playtime != null && playtime.isEnabled() ? playtime.flush(id) : java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    public java.util.concurrent.CompletableFuture<Void> flushAllPlaytime() {
        return playtime != null && playtime.isEnabled() ? playtime.flushAll() : java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    /** The resource pack module, or null when it is off. */
    private com.phuwmc.core.teleport.Teleports teleports;
    private com.phuwmc.core.homes.HomesModule homes;
    private com.phuwmc.core.teleport.BackModule back;
    private com.phuwmc.core.graves.GravesModule graves;
    private com.phuwmc.core.teleport.TpaModule tpa;
    private com.phuwmc.core.deathmessages.DeathMessagesModule deathMessages;
    private com.phuwmc.core.minigames.MinigamesModule minigames;
    private com.phuwmc.core.inventories.InventoriesModule inventories;

    public com.phuwmc.core.inventories.InventoriesModule inventories() {
        return inventories;
    }

    public com.phuwmc.core.minigames.MinigamesModule minigames() {
        return minigames;
    }

    /** Win effects and cages (check isEnabled before using what it holds). */
    public com.phuwmc.core.cosmetics.CosmeticsModule cosmetics() {
        return cosmetics;
    }

    /** Shared teleporting: countdowns, paid teleports and /back locations. */
    public com.phuwmc.core.teleport.Teleports teleports() {
        return teleports;
    }

    /**
     * Since 3.0 PHUWMC uses no resource pack, so this is always false: every text is drawn with
     * Minecraft's own font. Kept so the many places that pass it on don't all have to change.
     */
    public boolean packLoaded(org.bukkit.entity.Player player) {
        return false;
    }

    /** The homes module, or null when it is off. */
    public com.phuwmc.core.homes.HomesModule homesModule() {
        return homes != null && homes.isEnabled() ? homes : null;
    }

    /** The menus module, or null when it is off. */
    public com.phuwmc.core.menus.MenusModule menus() {
        return menus != null && menus.isEnabled() ? menus : null;
    }

    private com.phuwmc.core.menus.MenusModule menus;

    /** The teams module, or null when it is off. */
    public com.phuwmc.core.teams.TeamsModule teams() {
        return teams != null && teams.isEnabled() ? teams : null;
    }

    /** The verification module, or null when it is off. */
    public com.phuwmc.core.verify.VerificationModule verification() {
        return verification != null && verification.isEnabled() ? verification : null;
    }

    /** A player's name for logs and messages: online name, else the last known one, else the UUID. */
    public String resolveName(UUID id) {
        org.bukkit.entity.Player p = getServer().getPlayer(id);
        if (p != null) {
            return p.getName();
        }
        if (ranks != null && ranks.isEnabled()) {
            String stored = ranks.storedName(id);
            if (stored != null) {
                return stored;
            }
        }
        String name = getServer().getOfflinePlayer(id).getName();
        return name != null ? name : id.toString();
    }

    /** Redraws a player's nametag (after a level or rank change). */
    public void refreshNametag(org.bukkit.entity.Player player) {
        if (nametags != null && nametags.isEnabled()) {
            nametags.refresh(player);
        }
    }

    /**
     * For the console and RCON, waits (briefly) for a database result, so the reply arrives
     * while the command is still running (RCON only shows replies sent before it returns).
     * Players get the reply when it is ready, without the server waiting.
     */
    public <T> java.util.concurrent.CompletableFuture<T> settle(org.bukkit.command.CommandSender sender,
                                                                java.util.concurrent.CompletableFuture<T> future) {
        if (!(sender instanceof org.bukkit.entity.Player) && getServer().isPrimaryThread()) {
            try {
                future.get(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // the callbacks report it
            }
        }
        return future;
    }

    /** Runs on the main thread (now if already there). Ignored once the plugin is shutting down. */
    public void sync(Runnable task) {
        if (getServer().isPrimaryThread()) {
            task.run();
        } else if (isEnabled()) {
            try {
                getServer().getScheduler().runTask(this, task);
            } catch (IllegalStateException | org.bukkit.plugin.IllegalPluginAccessException ignored) {
                // shutting down
            }
        }
    }

    /** Online players minus vanished staff: what players are told the count is. */
    public int visibleOnlineCount() {
        int n = 0;
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
            if (!isVanished(p)) {
                n++;
            }
        }
        return n;
    }

    /** A player who is online or has joined before, found by name, or null. Never contacts Mojang. */
    public RankModule.Target resolveKnown(String name) {
        org.bukkit.entity.Player online = getServer().getPlayerExact(name);
        if (online != null) {
            return new RankModule.Target(online.getUniqueId(), online.getName());
        }
        if (ranks != null && ranks.isEnabled()) {
            var found = ranks.resolve(name);
            if (found.isPresent()) {
                return found.get();
            }
        }
        org.bukkit.OfflinePlayer cached = getServer().getOfflinePlayerIfCached(name);
        if (cached != null && cached.hasPlayedBefore()) {
            return new RankModule.Target(cached.getUniqueId(), cached.getName() == null ? name : cached.getName());
        }
        return sharedPlayer(name);
    }

    /** Removes a player with this screen: from the whole network when there is one, not just from this server. */
    public void kick(org.bukkit.entity.Player p, net.kyori.adventure.text.Component reason) {
        if (network != null && network.active()) {
            network.kick(p, reason);
        } else {
            p.kick(reason);
        }
    }

    /** On a network the player may only ever have played on another server: the shared database knows them (or null). */
    public RankModule.Target sharedPlayer(String name) {
        if (database != null && database.kind() == com.phuwmc.core.core.Database.Kind.MYSQL) {
            try {
                return database.query(c -> {
                    try (var st = c.prepareStatement("SELECT uuid, name FROM players WHERE name_lower = ? LIMIT 1")) {
                        st.setString(1, name.toLowerCase(java.util.Locale.ROOT));
                        try (var rs = st.executeQuery()) {
                            return rs.next() ? new RankModule.Target(java.util.UUID.fromString(rs.getString(1)), rs.getString(2)) : null;
                        }
                    }
                }).get(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    /** Names for tab completion: online players the sender may see, then known offline players. */
    public List<String> knownNames(org.bukkit.command.CommandSender sender, boolean includeOffline) {
        List<String> names = new ArrayList<>();
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
            if (canFind(sender, p)) {
                names.add(p.getName());
            }
        }
        if (includeOffline && ranks != null && ranks.isEnabled()) {
            for (String n : ranks.knownNames()) {
                if (names.stream().noneMatch(n::equalsIgnoreCase)) {
                    names.add(n);
                }
            }
        }
        return names;
    }

    /** True when the player is vanished (moderation module). */
    public boolean isVanished(org.bukkit.entity.Player player) {
        return vanishCheck != null && vanishCheck.test(player);
    }

    /** True if the sender may see/find this player: not vanished, or the sender may see vanished staff. */
    public boolean canFind(org.bukkit.command.CommandSender sender, org.bukkit.entity.Player target) {
        if (!isVanished(target)) {
            return true;
        }
        return !(sender instanceof org.bukkit.entity.Player) || sender.hasPermission("phuwmc.vanish.see")
                || sender == target;
    }

    /** An online player by exact name (or unique prefix) that the sender is allowed to find. */
    public org.bukkit.entity.Player findVisiblePlayer(org.bukkit.command.CommandSender sender, String name) {
        org.bukkit.entity.Player exact = getServer().getPlayerExact(name);
        if (exact != null) {
            return canFind(sender, exact) ? exact : null;
        }
        org.bukkit.entity.Player match = null;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
            if (p.getName().toLowerCase(java.util.Locale.ROOT).startsWith(lower) && canFind(sender, p)) {
                if (match != null) {
                    return null; // ambiguous
                }
                match = p;
            }
        }
        return match;
    }

    /** The message to show a muted player trying to talk, or null if they may talk. */
    public String muteMessage(org.bukkit.entity.Player player) {
        return muteCheck == null ? null : muteCheck.apply(player);
    }

    private volatile java.util.function.Predicate<org.bukkit.entity.Player> vanishCheck;
    private volatile java.util.function.Function<org.bukkit.entity.Player, String> muteCheck;

    /** Set by the moderation module. */
    public void setModerationHooks(java.util.function.Predicate<org.bukkit.entity.Player> vanish,
                                   java.util.function.Function<org.bukkit.entity.Player, String> mute) {
        this.vanishCheck = vanish;
        this.muteCheck = mute;
    }

    /** %afk%: the AFK tag while the player is AFK, otherwise empty. */
    public String afkTag(org.bukkit.entity.Player player) {
        AfkModule module = afk;
        return module != null && module.isEnabled() ? module.tagFor(player) : "";
    }

    /** The tab name format to use while the player is AFK, or null. */
    public String afkTabFormat(org.bukkit.entity.Player player) {
        AfkModule module = afk;
        return module != null && module.isEnabled() ? module.tabFormatFor(player) : null;
    }

    public boolean isAfk(UUID id) {
        AfkModule module = afk;
        return module != null && module.isEnabled() && module.isAfk(id);
    }

    /** True while the player stands in the AFK Pool (the pool is on and they are inside it). Main thread. */
    public boolean inAfkPool(org.bukkit.entity.Player p) {
        AfkModule module = afk;
        return p != null && module != null && module.isEnabled() && module.pool().isInside(p);
    }

    /** True while the player earns AFK Pool rewards with afk.yml pool.reward-mode: replace (main thread). */
    public boolean afkPoolReplacesPlaytime(UUID id) {
        AfkModule module = afk;
        return module != null && module.isEnabled() && module.pool().replacesPlaytime(id);
    }

    /** The player's rank, or null when the ranks module is off. Safe from any thread. */
    public Rank rankOf(UUID uuid) {
        RankModule module = ranks;
        return module != null && module.isEnabled() ? module.rankOf(uuid) : null;
    }

    /** Where a row of tags is shown: chat, the tab list (only icons), or over a head and in %rank_prefix%. */
    public enum Tags { CHAT, TAB, TEXT }

    /**
     * What stands in front of a name, as MiniMessage: the tags they show (/tags, at most two), then their
     * rank. "" for nothing. space: with one after it. Any thread.
     */
    public String tagRow(UUID uuid, Tags where, boolean space) {
        java.util.List<com.phuwmc.core.core.Pictures.Part> parts = new java.util.ArrayList<>();
        boolean choosing = cosmetics != null && cosmetics.isEnabled() && cosmetics.settings() != null;
        if (choosing) {
            parts.addAll(cosmetics.tags().parts(uuid, where));
        }
        RankModule module = ranks;
        if (module != null && module.isEnabled()) {
            if (!choosing) {
                parts.addAll(module.tagParts(uuid));
            }
            Rank rank = module.rankOf(uuid);
            var own = rank == null ? null : rank.part(where == Tags.TAB);
            if (own != null) {
                parts.add(own);
            }
        }
        return com.phuwmc.core.core.Pictures.row(parts, space);
    }

    /** A player's extra tags (e.g. Build Team) as MiniMessage, "" for none. Any thread. */
    public String rankTags(UUID uuid) {
        RankModule module = ranks;
        return module != null && module.isEnabled() ? com.phuwmc.core.core.Pictures.row(module.tagParts(uuid), false) : "";
    }

    /** Username colour or gradient for a rank, respecting chat.yml's color-usernames setting. */
    public ColorSpec nameColor(Rank rank) {
        ChatModule chatModule = chat;
        if (chatModule != null && chatModule.isEnabled() && !chatModule.settings().colorUsernames()) {
            return chatModule.settings().plainNameColor();
        }
        return rank == null ? ColorSpec.of(WHITE) : rank.nameColor();
    }

    /** Where /phuwmc backup and the timed backups put their copies of the database. */
    public java.nio.file.Path backupsFolder() {
        return getDataFolder().toPath().resolve("data").resolve("backups");
    }

    /** How many database copies to keep (config.yml backups.keep). */
    public int backupsToKeep() {
        return coreSettings == null ? 7 : Math.max(1, coreSettings.backupKeep());
    }

    /** Every hour: a new copy of the database once the newest is backups.every-hours old. */
    private void startBackups() {
        getServer().getScheduler().runTaskTimer(this, () -> {
            double every = coreSettings == null ? 24 : coreSettings.backupEveryHours();
            if (every <= 0 || database == null || !database.isOpen() || database.kind() != Database.Kind.SQLITE) {
                return;
            }
            double age = com.phuwmc.core.core.Backups.hoursSinceLast(backupsFolder());
            if (age >= 0 && age < every) {
                return;
            }
            com.phuwmc.core.core.Backups.make(database, backupsFolder(), backupsToKeep()).whenComplete((file, error) -> {
                if (error != null) {
                    getLogger().warning("[Backups] The database could not be copied: " + error.getMessage());
                } else {
                    getLogger().info("[Backups] Saved a copy of the database: data/backups/" + file.getFileName());
                }
            });
        }, 20L * 60 * 5, 20L * 60 * 60);
    }
}
