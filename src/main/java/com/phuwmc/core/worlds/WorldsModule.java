package com.phuwmc.core.worlds;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.integrations.MultiverseBridge;
import com.phuwmc.core.ranks.PlayerRankChangeEvent;
import com.phuwmc.core.ranks.Rank;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * /worlds (worlds.yml): a menu of the server's worlds. Players go to the worlds their rank may enter;
 * staff make new worlds (Multiverse-Core; plot worlds with PlotSquared), and change each world's
 * name, icon, spawn, game mode, PvP, difficulty, time, weather, mobs and who may enter.
 *
 * Multiverse and PlotSquared are optional and reached without their code at build time: Multiverse
 * through its console commands (as {@link MultiverseBridge} does), PlotSquared's world settings by
 * reflection on its own configuration.
 */
public final class WorldsModule extends Module implements Listener {

    public static final String ADMIN = "phuwmc.worlds.admin", BYPASS = "phuwmc.worlds.bypass";

    /** A world worlds.yml lists. */
    public record Entry(String id, String name, String icon, List<String> access, boolean show, String type, String mode, String time, String weather) {
    }

    /** What a rank may do in plot worlds. plots -1 = no limit. */
    public record PlotRule(int plots, boolean claim, boolean merge) {
    }

    public record Settings(String noAccess, String title, Set<String> protectedWorlds, Map<String, Entry> worlds,
                           Map<String, PlotRule> plotRules) {
    }

    private final ConfigFile file;
    private final WorldFlags flags = new WorldFlags();
    private volatile Settings settings;
    private final Map<UUID, PermissionAttachment> plotPerms = new HashMap<>();

    public WorldsModule(PHUWMCCore plugin) {
        super(plugin, "worlds");
        this.file = new ConfigFile(plugin, "worlds.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        file.saveDefault();
        ReloadResult r = load();
        listen(this);
        listen(flags);
        Bukkit.getOnlinePlayers().forEach(this::applyPlotPerms);
        // After every module has started (weather-time.yml sets every world's time and weather when it starts).
        plugin.getServer().getScheduler().runTask(plugin, () -> Bukkit.getWorlds().forEach(this::reapply));
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        Bukkit.getOnlinePlayers().forEach(this::applyPlotPerms);
        return r;
    }

    @Override
    protected void onDisable() {
        for (Map.Entry<UUID, PermissionAttachment> e : plotPerms.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                p.removeAttachment(e.getValue());
            }
        }
        plotPerms.clear();
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(WorldsModule::from);
        settings = loaded.value() != null ? loaded.value() : settings != null ? settings : file.loadBundled(WorldsModule::from);
        if (loaded.value() != null) {
            WorldFlags.Loaded f = WorldFlags.read(YamlConfiguration.loadConfiguration(file.file()));
            flags.use(f);
            if (!f.unknown().isEmpty()) {
                plugin.getLogger().warning("[Worlds] worlds.yml flags: not a flag: " + String.join(", ", f.unknown()) + ". The flags are: "
                        + String.join(", ", java.util.Arrays.stream(WorldFlags.Flag.values()).map(x -> x.id).toList()) + ".");
            }
        }
        return loaded.result();
    }

    static Settings from(Cfg c) {
        Map<String, Entry> worlds = new LinkedHashMap<>();
        ConfigurationSection s = c.section("worlds");
        if (s != null) {
            for (String id : s.getKeys(false)) {
                ConfigurationSection w = s.getConfigurationSection(id);
                if (w == null) {
                    continue;
                }
                worlds.put(id.toLowerCase(Locale.ROOT), new Entry(id, w.getString("name", id), w.getString("icon", "GRASS_BLOCK"),
                        List.copyOf(Cfg.linesFrom(w, "access")), w.getBoolean("show", true), w.getString("type", "normal"),
                        w.getString("mode", ""), w.getString("time", ""), w.getString("weather", "")));
            }
        }
        Map<String, PlotRule> rules = new LinkedHashMap<>();
        ConfigurationSection pr = c.section("plot-rules");
        if (pr != null) {
            for (String rank : pr.getKeys(false)) {
                ConfigurationSection r = pr.getConfigurationSection(rank);
                if (r != null) {
                    rules.put(rank.toLowerCase(Locale.ROOT), new PlotRule(Math.max(-1, r.getInt("plots", 1)), r.getBoolean("claim", true),
                            r.getBoolean("merge", false)));
                }
            }
        }
        Set<String> prot = new LinkedHashSet<>();
        for (String p : c.lines("protected")) {
            prot.add(p.toLowerCase(Locale.ROOT));
        }
        return new Settings(c.string("no-access"), c.string("title"), Set.copyOf(prot), Map.copyOf(worlds), Map.copyOf(rules));
    }

    public Settings settings() {
        return settings;
    }

    public Entry entry(String world) {
        return world == null ? null : settings.worlds().get(world.toLowerCase(Locale.ROOT));
    }

    // ---- Who may enter -------------------------------------------------------------------------

    /** The operator rank (Manager) and phuwmc.worlds.bypass go everywhere. */
    public boolean bypass(Player p) {
        if (p.hasPermission(BYPASS)) {
            return true;
        }
        Rank op = plugin.ranks() == null ? null : plugin.ranks().opRank();
        return op != null && op.id().equalsIgnoreCase(rankId(p));
    }

    private String rankId(Player p) {
        Rank r = plugin.ranks() == null ? null : plugin.ranks().rankOf(p.getUniqueId());
        return r == null ? "" : r.id();
    }

    public boolean mayEnter(Player p, String world) {
        Entry e = entry(world);
        List<String> tags = plugin.ranks() == null ? List.of() : plugin.ranks().tagsOf(p.getUniqueId());
        return WorldAccess.allowed(e != null, e == null ? List.of() : e.access(), rankId(p), tags, e != null && bypass(p));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || to.getWorld() == null || to.getWorld().equals(event.getFrom().getWorld())) {
            return;
        }
        Player p = event.getPlayer();
        if (!mayEnter(p, to.getWorld().getName())) {
            event.setCancelled(true);
            tellNoAccess(p, to.getWorld().getName());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        applyPlotPerms(p);
        // Logged out in a world they may no longer enter: back to spawn.
        if (!mayEnter(p, p.getWorld().getName()) && plugin.spawn() != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                Location home = p.isOnline() ? plugin.spawn().spawnFor(p) : null;
                if (home != null && home.getWorld() != null && !home.getWorld().equals(p.getWorld())) {
                    String from = p.getWorld().getName(); // the world they can't be in, not the one they go to
                    p.teleport(home, PlayerTeleportEvent.TeleportCause.PLUGIN);
                    tellNoAccess(p, from);
                }
            });
        }
    }

    /** A world's game mode (set in /worlds) for players arriving there; staff with phuwmc.worlds.keepmode keep theirs. */
    @EventHandler
    public void onChangedWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        applyMode(event.getPlayer());
    }

    void applyMode(Player p) {
        Entry e = entry(p.getWorld().getName());
        if (e == null || e.mode().isEmpty() || p.hasPermission("phuwmc.worlds.keepmode")) {
            return;
        }
        try {
            org.bukkit.GameMode mode = org.bukkit.GameMode.valueOf(e.mode().toUpperCase(Locale.ROOT));
            if (p.getGameMode() != mode && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
                p.setGameMode(mode);
            }
        } catch (IllegalArgumentException ignored) {
            // an unknown mode in worlds.yml: left alone
        }
    }

    @EventHandler
    public void onWorldLoad(org.bukkit.event.world.WorldLoadEvent event) {
        reapply(event.getWorld());
    }

    /** Puts back the time and weather /worlds saved for this world (without writing worlds.yml again). */
    void reapply(World w) {
        Entry e = entry(w.getName());
        if (e == null) {
            return;
        }
        boolean ownTime = plugin.weatherTime() != null && plugin.weatherTime().isEnabled() && plugin.weatherTime().hasOwnTime(w.getName());
        if (!e.time().isEmpty() && !ownTime) {
            GameRule<Boolean> rule = rule("ADVANCE_TIME", "DO_DAYLIGHT_CYCLE");
            if (rule != null) {
                w.setGameRule(rule, e.time().equals("cycle"));
            }
            if (e.time().equals("day")) {
                w.setTime(6000);
            } else if (e.time().equals("night")) {
                w.setTime(18000);
            }
        }
        if (!e.weather().isEmpty()) {
            boolean on = e.weather().equals("on");
            GameRule<Boolean> rule = rule("ADVANCE_WEATHER", "DO_WEATHER_CYCLE");
            if (rule != null) {
                w.setGameRule(rule, on);
            }
            if (!on) {
                w.setStorm(false);
                w.setThundering(false);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PermissionAttachment a = plotPerms.remove(event.getPlayer().getUniqueId());
        if (a != null) {
            event.getPlayer().removeAttachment(a);
        }
    }

    @EventHandler
    public void onRankChange(PlayerRankChangeEvent event) {
        Player p = Bukkit.getPlayer(event.getPlayerId());
        if (p != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> applyPlotPerms(p));
        }
    }

    void tellNoAccess(Player p, String world) {
        Entry e = entry(world);
        p.sendMessage(Text.parse(settings.noAccess(), Placeholder.parsed("world", e == null ? Text.escape(world) : e.name())));
    }

    /** PlotSquared permissions for this player's rank (worlds.yml plot-rules), as their own attachment. */
    void applyPlotPerms(Player p) {
        PermissionAttachment old = plotPerms.remove(p.getUniqueId());
        if (old != null) {
            p.removeAttachment(old);
        }
        PlotRule rule = settings.plotRules().get(rankId(p).toLowerCase(Locale.ROOT));
        if (rule == null || Bukkit.getPluginManager().getPlugin("PlotSquared") == null) {
            return;
        }
        PermissionAttachment a = p.addAttachment(plugin);
        if (rule.claim()) {
            a.setPermission("plots.permpack.basic", true);
            a.setPermission("plots.use", true);
            a.setPermission("plots.claim", true);
            a.setPermission("plots.auto", true);
            a.setPermission("plots.home", true);
        } else {
            a.setPermission("plots.claim", false);
            a.setPermission("plots.auto", false);
        }
        a.setPermission("plots.merge", rule.merge());
        a.setPermission("plots.plot." + (rule.plots() < 0 ? 9999 : rule.plots()), true);
        plotPerms.put(p.getUniqueId(), a);
    }

    // ---- Saving changes to worlds.yml ----------------------------------------------------------

    /** Sets keys of one world's entry in worlds.yml (null removes a key) and reloads. */
    boolean saveWorld(String world, Map<String, Object> values) {
        return edit(y -> {
            String base = "worlds." + key(y, world) + ".";
            for (Map.Entry<String, Object> v : values.entrySet()) {
                y.set(base + v.getKey(), v.getValue());
            }
        });
    }

    boolean removeWorld(String world) {
        return edit(y -> y.set("worlds." + key(y, world), null));
    }

    boolean savePlotRule(String rank, PlotRule rule) {
        return edit(y -> {
            String base = "plot-rules." + rank.toLowerCase(Locale.ROOT) + ".";
            y.set(base + "plots", rule.plots());
            y.set(base + "claim", rule.claim());
            y.set(base + "merge", rule.merge());
        });
    }

    /** The key worlds.yml already uses for this world (any letter case), else the world's own name. */
    private static String key(YamlConfiguration y, String world) {
        ConfigurationSection s = y.getConfigurationSection("worlds");
        if (s != null) {
            for (String k : s.getKeys(false)) {
                if (k.equalsIgnoreCase(world)) {
                    return k;
                }
            }
        }
        return world;
    }

    private boolean edit(java.util.function.Consumer<YamlConfiguration> change) {
        File f = file.file();
        try {
            file.saveDefault();
            YamlConfiguration y = new YamlConfiguration();
            y.options().parseComments(true);
            y.load(f);
            change.accept(y);
            com.phuwmc.core.core.AsyncWriter.atomicWrite(f.toPath(), y.saveToString());
        } catch (Exception e) {
            plugin.getLogger().warning("[Worlds] Couldn't save worlds.yml: " + e.getMessage());
            return false;
        }
        load();
        Bukkit.getOnlinePlayers().forEach(this::applyPlotPerms);
        return true;
    }

    // ---- Flags --------------------------------------------------------------------------------

    public WorldFlags flags() {
        return flags;
    }

    /**
     * Switches flags on (allowed, as in normal Minecraft) or off for a world, and saves worlds.yml.
     * A world with every flag on has no line there.
     */
    boolean setFlags(String world, java.util.Collection<WorldFlags.Flag> which, boolean allowed) {
        String key = world.toLowerCase(Locale.ROOT);
        if (key.contains(".")) {
            return false;
        }
        Set<WorldFlags.Flag> off = java.util.EnumSet.noneOf(WorldFlags.Flag.class);
        off.addAll(flags.off(key));
        if (allowed) {
            off.removeAll(which);
        } else {
            off.addAll(which);
        }
        return edit(y -> {
            // One spelling of the world's name in the file.
            var section = y.getConfigurationSection("flags.worlds");
            if (section != null) {
                for (String k : section.getKeys(false)) {
                    if (k.equalsIgnoreCase(key)) {
                        section.set(k, null);
                    }
                }
            }
            y.set("flags.worlds." + key, off.isEmpty() ? null : off.stream().map(f -> f.id).toList());
            if (!y.isSet("flags.new-worlds")) {
                y.set("flags.new-worlds", flags.newWorlds().stream().map(f -> f.id).toList());
            }
        });
    }

    /** A world just made from the menu starts with the new-world flags off. */
    void applyNewWorldFlags(String world) {
        if (!flags.newWorlds().isEmpty()) {
            setFlags(world, flags.newWorlds(), false);
        }
    }

    // ---- Multiverse and the worlds themselves --------------------------------------------------

    public boolean multiverse() {
        return MultiverseBridge.present();
    }

    private boolean legacyMultiverse() {
        Plugin mv = Bukkit.getPluginManager().getPlugin("Multiverse-Core");
        return mv != null && mv.getPluginMeta().getVersion().startsWith("4");
    }

    public boolean plotSquared() {
        Plugin ps = Bukkit.getPluginManager().getPlugin("PlotSquared");
        return ps != null && ps.isEnabled();
    }

    void console(String command) {
        plugin.getLogger().info("[Worlds] " + command);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    /** A world being made from the menu. */
    static final class Draft {
        String name = "";
        String type = "normal"; // normal, flat, void, nether, end, plots
        String seed = "";
        boolean structures = true;
        String mode = "survival";
        boolean pvp = false;
        String difficulty = "normal";
        String time = "cycle"; // cycle, day, night
        boolean weather = true;
        boolean mobs = true;
        List<String> access = new ArrayList<>();
        // Plot worlds
        int plotSize = 42, roadWidth = 7, height = 64;
        String floor = "grass_block", filling = "dirt", wall = "stone_slab", wallClaimed = "sandstone_slab", road = "quartz_block";
    }

    /** Makes the world. Returns null when it was made, else why not (in words for the player). */
    String create(Draft d) {
        if (!WorldAccess.validName(d.name)) {
            return "The name can only have letters, numbers, _ and - (up to 32).";
        }
        if (Bukkit.getWorld(d.name) != null || new File(Bukkit.getWorldContainer(), d.name).exists()) {
            return "There is already a world or folder called " + d.name + ".";
        }
        if (d.type.equals("void")) {
            // Nano Games' own empty-world maker (lower-case names): it loads the world at every start and tells Multiverse.
            d.name = d.name.toLowerCase(Locale.ROOT);
            console("minigames world create " + d.name);
        } else {
            if (!multiverse()) {
                return "Making worlds needs Multiverse-Core.";
            }
            String env = switch (d.type) {
                case "nether" -> "nether";
                case "end" -> "the_end";
                default -> "normal";
            };
            boolean legacy = legacyMultiverse();
            StringBuilder cmd = new StringBuilder("mv create ").append(d.name).append(' ').append(env);
            if (d.type.equals("plots")) {
                if (!plotSquared()) {
                    return "Plot worlds need PlotSquared.";
                }
                String why = writePlotWorld(d);
                if (why != null) {
                    return why;
                }
                cmd.append(legacy ? " -g PlotSquared" : " --generator PlotSquared");
            } else if (d.type.equals("flat")) {
                cmd.append(legacy ? " -t FLAT" : " --world-type FLAT");
            }
            if (!d.seed.isBlank() && !d.type.equals("plots")) {
                cmd.append(legacy ? " -s " : " --seed ").append(d.seed.replaceAll("[^A-Za-z0-9_-]", ""));
            }
            if (!d.structures && !d.type.equals("plots")) {
                cmd.append(legacy ? " -a false" : " --no-structures");
            }
            console(cmd.toString());
        }
        World w = Bukkit.getWorld(d.name);
        if (w == null) {
            return "Multiverse didn't make the world: the console says why.";
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", d.name);
        entry.put("icon", switch (d.type) {
            case "nether" -> "NETHERRACK";
            case "end" -> "END_STONE";
            case "void" -> "GLASS";
            case "flat" -> "MOSS_BLOCK";
            case "plots" -> "OAK_SIGN";
            default -> "GRASS_BLOCK";
        });
        entry.put("access", new ArrayList<>(d.access));
        entry.put("show", true);
        entry.put("type", d.type);
        entry.put("mode", d.mode);
        saveWorld(d.name, entry);
        setMode(w, d.mode);
        setPvp(w, d.pvp);
        setDifficulty(w, d.difficulty);
        setTime(w, d.time);
        setWeather(w, d.weather);
        setMobs(w, d.mobs);
        return null;
    }

    /**
     * Gives PlotSquared the new world's settings (its worlds.yml, "worlds.&lt;name&gt;") before
     * Multiverse makes the world with PlotSquared's generator, which then reads them.
     */
    private String writePlotWorld(Draft d) {
        try {
            Class<?> ps = Class.forName("com.plotsquared.core.PlotSquared");
            Object api = ps.getMethod("get").invoke(null);
            Object yaml = ps.getMethod("getWorldConfiguration").invoke(api);
            File worldsFile = (File) ps.getMethod("getWorldsFile").invoke(api);
            Method set = yaml.getClass().getMethod("set", String.class, Object.class);
            String b = "worlds." + d.name + ".";
            set.invoke(yaml, b + "plot.size", d.plotSize);
            set.invoke(yaml, b + "plot.height", d.height);
            set.invoke(yaml, b + "plot.floor", d.floor);
            set.invoke(yaml, b + "plot.filling", d.filling);
            set.invoke(yaml, b + "wall.block", d.wall);
            set.invoke(yaml, b + "wall.block_claimed", d.wallClaimed);
            set.invoke(yaml, b + "wall.height", d.height);
            set.invoke(yaml, b + "road.width", d.roadWidth);
            set.invoke(yaml, b + "road.height", d.height);
            set.invoke(yaml, b + "road.block", d.road);
            set.invoke(yaml, b + "world.gamemode", d.mode);
            yaml.getClass().getMethod("save", File.class).invoke(yaml, worldsFile);
            return null;
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            plugin.getLogger().warning("[Worlds] Couldn't give PlotSquared the plot settings: " + e);
            return "PlotSquared couldn't take the plot settings (see the console).";
        }
    }

    void setMode(World w, String mode) {
        if (multiverse()) {
            console("mv modify " + w.getName() + " set gamemode " + mode.toLowerCase(Locale.ROOT));
        }
        saveWorld(w.getName(), Map.of("mode", mode.toLowerCase(Locale.ROOT)));
        w.getPlayers().forEach(this::applyMode);
    }

    void setPvp(World w, boolean on) {
        w.setPVP(on);
        if (multiverse()) {
            console("mv modify " + w.getName() + " set pvp " + on);
        }
    }

    void setDifficulty(World w, String difficulty) {
        try {
            w.setDifficulty(Difficulty.valueOf(difficulty.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) {
            return;
        }
        if (multiverse()) {
            console("mv modify " + w.getName() + " set difficulty " + difficulty.toLowerCase(Locale.ROOT));
        }
    }

    /** cycle: day and night as normal; day / night: stopped at noon / midnight. */
    void setTime(World w, String time) {
        GameRule<Boolean> rule = rule("ADVANCE_TIME", "DO_DAYLIGHT_CYCLE");
        boolean cycle = time.equals("cycle");
        if (rule != null) {
            w.setGameRule(rule, cycle);
        }
        if (time.equals("day")) {
            w.setTime(6000);
        } else if (time.equals("night")) {
            w.setTime(18000);
        }
        saveWorld(w.getName(), Map.of("time", time));
    }

    void setWeather(World w, boolean on) {
        GameRule<Boolean> rule = rule("ADVANCE_WEATHER", "DO_WEATHER_CYCLE");
        if (rule != null) {
            w.setGameRule(rule, on);
        }
        if (!on) {
            w.setStorm(false);
            w.setThundering(false);
        }
        if (multiverse()) {
            console("mv modify " + w.getName() + " set allow-weather " + on);
        }
        saveWorld(w.getName(), Map.of("weather", on ? "on" : "off"));
    }

    void setMobs(World w, boolean on) {
        GameRule<Boolean> rule = rule("SPAWN_MOBS", "DO_MOB_SPAWNING");
        if (rule != null) {
            w.setGameRule(rule, on);
        }
    }

    String time(World w) {
        GameRule<Boolean> rule = rule("ADVANCE_TIME", "DO_DAYLIGHT_CYCLE");
        Boolean cycle = rule == null ? Boolean.TRUE : w.getGameRuleValue(rule);
        if (cycle == null || cycle) {
            return "cycle";
        }
        long t = w.getTime() % 24000;
        return t >= 13000 && t < 23000 ? "night" : "day";
    }

    boolean weather(World w) {
        GameRule<Boolean> rule = rule("ADVANCE_WEATHER", "DO_WEATHER_CYCLE");
        Boolean v = rule == null ? Boolean.TRUE : w.getGameRuleValue(rule);
        return v == null || v;
    }

    boolean mobs(World w) {
        GameRule<Boolean> rule = rule("SPAWN_MOBS", "DO_MOB_SPAWNING");
        Boolean v = rule == null ? Boolean.TRUE : w.getGameRuleValue(rule);
        return v == null || v;
    }

    void setSpawn(Player p) {
        Location l = p.getLocation();
        World w = l.getWorld();
        w.setSpawnLocation(l);
        if (multiverse() && !legacyMultiverse()) {
            console(String.format(Locale.ROOT, "mv setspawn %s:%.2f,%.2f,%.2f,%.1f,%.1f", w.getName(), l.getX(), l.getY(), l.getZ(),
                    l.getYaw(), l.getPitch()));
        } else if (multiverse()) {
            p.performCommand("mv setspawn");
        }
    }

    /** Unloads (or loads) a world through Multiverse. */
    void setLoaded(String world, boolean load) {
        if (multiverse()) {
            console("mv " + (load ? "load " : "unload ") + world);
        }
    }

    boolean deletable(String world) {
        World main = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        return !settings.protectedWorlds().contains(world.toLowerCase(Locale.ROOT)) && (main == null || !main.getName().equalsIgnoreCase(world));
    }

    /** Deletes a world with Multiverse (players in it are moved out first). */
    String delete(String world) {
        if (!deletable(world)) {
            return world + " can't be deleted from the menu.";
        }
        if (!multiverse()) {
            return "Deleting worlds needs Multiverse-Core.";
        }
        World w = Bukkit.getWorld(world);
        if (w != null) {
            for (Player p : w.getPlayers()) {
                Location home = plugin.spawn() == null ? null : plugin.spawn().spawnFor(p);
                p.teleport(home != null && !w.equals(home.getWorld()) ? home : Bukkit.getWorlds().get(0).getSpawnLocation());
            }
        }
        console(legacyMultiverse() ? "mv delete " + world : "mv delete " + world + " --remove-players");
        console("mv confirm");
        removeWorld(world);
        return null;
    }

    @SuppressWarnings("unchecked")
    private static GameRule<Boolean> rule(String... names) {
        for (String holder : new String[]{"org.bukkit.GameRules", "org.bukkit.GameRule"}) {
            for (String name : names) {
                try {
                    Object v = Class.forName(holder).getField(name).get(null);
                    if (v instanceof GameRule<?> r) {
                        return (GameRule<Boolean>) r;
                    }
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    // not in this version
                }
            }
        }
        return null;
    }

    /** Every rank, highest first, for the access and plot rules menus. */
    List<Rank> ranks() {
        List<Rank> out = new ArrayList<>(plugin.ranks() == null ? List.of() : plugin.ranks().registry().all());
        out.sort((a, b) -> Integer.compare(b.weight(), a.weight()));
        return out;
    }

    /** Worlds shown to this player in /worlds: listed and shown ones they may enter; staff see every loaded world too. */
    List<String> visible(Player p, boolean admin) {
        List<String> out = new ArrayList<>();
        for (Entry e : settings.worlds().values()) {
            if ((admin || e.show() && mayEnter(p, e.id())) && (admin || Bukkit.getWorld(e.id()) != null)) {
                out.add(e.id());
            }
        }
        if (admin) {
            for (World w : Bukkit.getWorlds()) {
                if (entry(w.getName()) == null) {
                    out.add(w.getName());
                }
            }
        }
        return out;
    }
}
