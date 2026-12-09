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

    public record Settings(Map<String, GameInfo> games) {
        static Settings from(Cfg c) {
            Map<String, GameInfo> games = new LinkedHashMap<>();
            ConfigurationSection user = c.user().getConfigurationSection("games");
            ConfigurationSection bundled = c.bundled() == null ? null : c.bundled().getConfigurationSection("games");
            ConfigurationSection section = user != null ? user : bundled;
            if (section != null) {
                int next = 0;
                for (String id : section.getKeys(false)) {
                    ConfigurationSection g = section.getConfigurationSection(id);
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
                    games.put(key, new GameInfo(key, g.getString("name", id), g.getString("icon", ""), material,
                            description == null ? List.of() : List.copyOf(description), g.getBoolean("enabled", false),
                            g.getInt("slot", next), Math.max(1, g.getInt("min-players", 2))));
                    next++;
                }
            }
            return new Settings(Collections.unmodifiableMap(games));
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

    public MinigamesModule(PHUWMCCore plugin) {
        super(plugin, "minigames");
        this.file = new ConfigFile(plugin, "minigames.yml");
        this.folder = new File(plugin.getDataFolder(), "minigames");
        this.arenas = new ArenaStore(new File(folder, "arenas"));
        this.sessions = new Sessions(new File(plugin.getDataFolder(), "data/minigames/sessions"), plugin.getLogger());
        registry.register(new PillarsGame());
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadPlaces();
        boolean ok = loadWorlds();
        ok &= loadArenas();
        listen(this);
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
        loadPlaces();
        boolean ok = loadWorlds();
        ok &= loadArenas();
        return ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    public Settings settings() {
        return settings;
    }

    public GameRegistry registry() {
        return registry;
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
        y.save(worldsFile());
    }

    /** Creates or loads an empty world for arenas: no terrain, no mobs, always day, no weather. */
    private World world(String name) {
        try {
            World w = new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false).createWorld();
            if (w != null) {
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
        File f = placesFile();
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        hub = Pos.read(y.getConfigurationSection("hub"));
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
        y.options().setHeader(List.of("The minigames hub and each game's waiting lobby. Set with /minigames sethub and /minigames setwaiting <game>."));
        if (hub != null) {
            hub.write(y.createSection("hub"));
        }
        for (Map.Entry<String, Pos> e : waiting.entrySet()) {
            e.getValue().write(y.createSection("waiting." + e.getKey()));
        }
        folder.mkdirs();
        y.save(placesFile());
    }

    /** Where players go after a game: the hub from /minigames sethub, else the server's spawn. */
    public Location hubFor(Player p) {
        Location l = hub == null ? null : hub.location();
        if (l == null && plugin.spawn() != null && plugin.isModuleEnabled("spawn")) {
            l = plugin.spawn().arrivalFor(p);
        }
        return l != null ? l : plugin.getServer().getWorlds().get(0).getSpawnLocation();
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
            if (a.enabled() && problemsOf(a).isEmpty()) {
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
        String world = a.world();
        if (world != null && Bukkit.getWorld(world) == null) {
            out.add("Its world '" + world + "' isn't loaded. Arena worlds made with /minigames world create load by themselves.");
        }
        if (a.hasBounds() && a.volume() > 4_000_000L) {
            out.add("Its box holds " + a.volume() + " blocks; keep it under 4,000,000 so it can be reset quickly.");
        }
        return out;
    }

    // ---- Saved player state ---------------------------------------------------------------------

    /** A player with a saved state who isn't in a game (crash, restart, kick): give it back, send them to the hub. */
    private void recover(Player p) {
        if (!sessions.has(p.getUniqueId())) {
            return;
        }
        if (sessions.end(p) != null) {
            // Then the hub; if that is in another inventory group, the inventories module swaps on arrival.
            p.teleportAsync(hubFor(p), PlayerTeleportEvent.TeleportCause.PLUGIN).thenRun(() -> {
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
        recover(event.getPlayer());
    }

    // ---- /minigames -----------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, MinigamesModule module) {
        return List.of(new Command(plugin, module));
    }

    static final class Command extends CoreCommand {
        private final MinigamesModule m;

        Command(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "minigames", "Minigames: games, arenas and setup", List.of("mg", "games"), "minigames", USE);
            this.m = m;
        }

        private void say(CommandSender to, String style, String text) {
            messages().sendText(to, style, text);
        }

        private static String esc(String s) {
            return s.replace("\\", "\\\\").replace("<", "\\<");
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
            String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "list", "games" -> list(sender);
                case "arenas" -> {
                    if (require(sender, MOD)) {
                        arenas(sender);
                    }
                }
                case "hub" -> {
                    Player p = requirePlayer(sender);
                    if (p != null) {
                        p.teleportAsync(m.hubFor(p), PlayerTeleportEvent.TeleportCause.COMMAND);
                    }
                }
                case "sethub", "setwaiting", "createarena", "deletearena", "setarena", "setpoint", "setpillar", "setcage",
                     "delpoint", "validate", "enable", "disable", "info", "world", "reload", "session" -> {
                    if (require(sender, ADMIN)) {
                        admin(sender, sub, args);
                    }
                }
                default -> say(sender, "info", "Usage: <white>/minigames</white>"
                        + (sender.hasPermission(ADMIN) ? " <white>arenas | sethub | setwaiting <game> | createarena <game> <name> | deletearena <arena>"
                        + " | setarena <arena> <1|2> | setpillar <arena> <n> | setcage <arena> <n> | setpoint <arena> <group> <n>"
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
                    if (a.enabled() && m.problemsOf(a).isEmpty()) {
                        ready++;
                    }
                }
                String state = type == null ? "<dark_gray>coming soon" : !g.enabled() ? "<red>switched off"
                        : ready == 0 ? "<yellow>no arena ready yet" : "<green>" + ready + " arena(s) ready";
                say(sender, "plain", "<gray> • <white>" + g.name() + "<reset> <dark_gray>(" + g.id() + ")</dark_gray> " + state);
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
                String state = !problems.isEmpty() ? "<red>" + problems.size() + " problem(s)</red> <gray>(/minigames validate " + a.name() + ")"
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
                    if (args.length < 2 || m.registry.get(args[1]) == null) {
                        say(sender, "error", "Usage: <white>/minigames setwaiting <game></white>. Games: " + gameIds());
                        return;
                    }
                    m.waiting.put(args[1].toLowerCase(Locale.ROOT), Pos.of(p.getLocation()));
                    if (savePlaces(sender)) {
                        say(sender, "success", "The waiting lobby for <white>" + args[1].toLowerCase(Locale.ROOT) + "</white> is now here.");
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
                                + ". Next: <white>/minigames setarena " + a.name() + " 1</white> and <white>2</white> at two opposite corners,"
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
                    }
                }
                case "setpillar", "setcage", "setpoint", "delpoint" -> point(sender, sub, args);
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
                        a.enabled(sub.equals("enable"));
                        if (save(sender, a)) {
                            say(sender, "success", "<white>" + a.name() + "</white> is now " + (a.enabled() ? "open for matches." : "switched off."));
                        }
                    }
                }
                case "world" -> world(sender, args);
                case "session" -> session(sender, args);
                default -> { }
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
            List<String> problems = m.problemsOf(a);
            if (problems.isEmpty()) {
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
                List<String> out = new ArrayList<>(List.of("list", "hub"));
                if (sender.hasPermission(MOD)) {
                    out.add("arenas");
                }
                if (admin) {
                    out.addAll(List.of("sethub", "setwaiting", "createarena", "deletearena", "setarena", "setpillar", "setcage",
                            "setpoint", "delpoint", "validate", "info", "enable", "disable", "world", "reload"));
                }
                return out;
            }
            if (!admin) {
                return List.of();
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (args.length == 2) {
                switch (sub) {
                    case "setwaiting", "createarena" -> {
                        List<String> ids = new ArrayList<>();
                        for (GameType g : m.registry.all()) {
                            ids.add(g.id());
                        }
                        return ids;
                    }
                    case "world" -> {
                        return List.of("create", "remove", "tp", "list");
                    }
                    case "deletearena", "setarena", "setpillar", "setcage", "setpoint", "delpoint", "validate", "info", "enable", "disable" -> {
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
