package com.phuwmc.core.holograms;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import com.phuwmc.core.holograms.animated.AnimatedHolograms;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Holograms built from text display entities, one per line.
 *
 * The entities are never saved with the world: they are created from
 * holograms.yml when their chunk loads and discarded when it unloads,
 * so holograms can never duplicate or leave stray entities behind.
 * Only holograms with placeholders or animations are updated on a timer.
 */
public final class HologramModule extends Module implements Listener {

    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    public record Defaults(double spacing, int updateIntervalTicks, String billboard, String background,
                           boolean shadow, boolean seeThrough, double scale, double viewRange) {
        static Defaults from(Cfg cfg) {
            return new Defaults(
                    cfg.decimal("defaults.line-spacing", 0.05, 5.0),
                    cfg.integer("defaults.update-interval-ticks", 0, 72000),
                    HologramModule.billboard(cfg, cfg.string("defaults.billboard"), "defaults.billboard"),
                    cfg.string("defaults.background"),
                    cfg.bool("defaults.shadow"),
                    cfg.bool("defaults.see-through"),
                    cfg.decimal("defaults.scale", 0.1, 10.0),
                    cfg.decimal("defaults.view-range", 0.1, 10.0));
        }
    }

    private record Loaded(YamlConfiguration yaml, Defaults defaults, Map<String, Hologram> holograms) {
    }

    private final ConfigFile file;
    private final NamespacedKey key;
    private YamlConfiguration yaml;
    private Defaults defaults;
    private final Map<String, Hologram> holograms = new TreeMap<>();
    private final Set<UUID> tracked = new HashSet<>();
    private BukkitTask timer;
    private AnimatedHolograms animated;

    public HologramModule(PHUWMCCore plugin) {
        super(plugin, "holograms");
        this.file = new ConfigFile(plugin, "holograms.yml");
        this.key = new NamespacedKey(plugin, "hologram");
    }

    @Override
    protected ReloadResult onEnable() {
        Loaded loaded = load();
        if (loaded == null) {
            plugin.getLogger().severe("The holograms module is OFF until holograms.yml is fixed"
                    + " (so your holograms are not overwritten). Then run /phuwmc reload holograms.");
            return ReloadResult.FAILED;
        }
        apply(loaded);
        listen(this);
        animated = new AnimatedHolograms(plugin);
        listen(animated);
        animated.loadAll();
        repeat(animated::tick, 1, 1);
        return animated.problems().isEmpty() ? lastResult : ReloadResult.WARNINGS;
    }

    @Override
    protected ReloadResult onReload() {
        Loaded loaded = load();
        if (loaded == null) {
            return ReloadResult.FAILED;
        }
        despawnAll();
        cancelTask(timer);
        apply(loaded);
        animated.loadAll();
        return animated.problems().isEmpty() ? lastResult : ReloadResult.WARNINGS;
    }

    @Override
    protected void onDisable() {
        despawnAll();
        if (animated != null) {
            animated.despawnAll();
        }
        holograms.clear();
    }

    private ReloadResult lastResult = ReloadResult.SUCCESS;

    private Loaded load() {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("holograms.yml has a YAML error, so it was not loaded: " + e.getMessage());
            return null;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read holograms.yml: " + e.getMessage());
            return null;
        }
        List<String> warnings = new java.util.ArrayList<>();
        Cfg cfg = new Cfg("holograms.yml", user, file.bundled(), warnings::add);
        Defaults defaults = Defaults.from(cfg);
        Map<String, Hologram> parsed = new TreeMap<>();
        ConfigurationSection section = user.getConfigurationSection("holograms");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                Hologram hologram = parse(cfg, name, section.getConfigurationSection(name));
                if (hologram != null) {
                    parsed.put(hologram.name, hologram);
                }
            }
        }
        warnings.forEach(w -> plugin.getLogger().warning("[holograms.yml] " + w));
        lastResult = warnings.isEmpty() ? ReloadResult.SUCCESS : ReloadResult.WARNINGS;
        return new Loaded(user, defaults, parsed);
    }

    private Hologram parse(Cfg cfg, String rawName, ConfigurationSection s) {
        String where = "holograms." + rawName;
        String name = rawName.toLowerCase(Locale.ROOT);
        if (s == null || !NAME.matcher(name).matches()) {
            cfg.warn(where + " is not a valid hologram (names use letters, numbers, - and _). It is left in the file but not shown.");
            return null;
        }
        String world = s.getString("world");
        if (world == null || !s.isSet("x") || !s.isSet("y") || !s.isSet("z")) {
            cfg.warn(where + " needs world, x, y and z. It is left in the file but not shown.");
            return null;
        }
        Hologram h = new Hologram(name, world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"));
        List<String> lines = Cfg.linesFrom(s, "lines");
        if (lines != null) {
            h.lines.addAll(lines);
        }
        if (s.isSet("line-spacing")) {
            h.spacing = s.getDouble("line-spacing");
        }
        if (s.isSet("billboard")) {
            h.billboard = billboard(cfg, s.getString("billboard"), where + ".billboard");
        }
        if (s.isSet("background")) {
            h.background = s.getString("background");
        }
        if (s.isSet("shadow")) {
            h.shadow = s.getBoolean("shadow");
        }
        if (s.isSet("see-through")) {
            h.seeThrough = s.getBoolean("see-through");
        }
        if (s.isSet("scale")) {
            h.scale = s.getDouble("scale");
        }
        return h;
    }

    private static String billboard(Cfg cfg, String value, String where) {
        String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        try {
            Display.Billboard.valueOf(v);
            return v;
        } catch (IllegalArgumentException e) {
            cfg.warn(where + " must be center, fixed, vertical or horizontal. Using center.");
            return "CENTER";
        }
    }

    private void apply(Loaded loaded) {
        yaml = loaded.yaml();
        defaults = loaded.defaults();
        holograms.clear();
        holograms.putAll(loaded.holograms());
        holograms.values().forEach(this::spawnIfLoaded);
        if (defaults.updateIntervalTicks() > 0) {
            timer = repeat(this::updateDynamic, defaults.updateIntervalTicks(), defaults.updateIntervalTicks());
        }
        plugin.getLogger().info("Loaded " + holograms.size() + " holograms.");
    }

    // ---- Entities ---------------------------------------------------------------------

    private void spawnIfLoaded(Hologram h) {
        Location base = h.location();
        if (base == null || h.isSpawned() || !base.getWorld().isChunkLoaded(h.chunkX(), h.chunkZ())) {
            return;
        }
        double spacing = h.spacing != null ? h.spacing : defaults.spacing();
        for (int i = 0; i < h.lines.size(); i++) {
            String line = h.lines.get(i);
            if (line.isBlank()) {
                h.entities.add(null);
                continue;
            }
            Location at = base.clone().subtract(0, i * spacing, 0);
            TextDisplay display = base.getWorld().spawn(at, TextDisplay.class, d -> configure(d, h, line));
            tracked.add(display.getUniqueId());
            h.entities.add(display);
        }
        if (h.entities.stream().allMatch(java.util.Objects::isNull)) {
            // Only blank lines: nothing to show, but keep isSpawned() false so a later edit spawns it.
            h.entities.clear();
        }
    }

    private void configure(TextDisplay d, Hologram h, String line) {
        d.setPersistent(false);
        d.getPersistentDataContainer().set(key, PersistentDataType.STRING, h.name);
        d.text(render(line));
        d.setBillboard(Display.Billboard.valueOf(h.billboard != null ? h.billboard : defaults.billboard()));
        d.setAlignment(TextDisplay.TextAlignment.CENTER);
        d.setLineWidth(1000);
        d.setShadowed(h.shadow != null ? h.shadow : defaults.shadow());
        d.setSeeThrough(h.seeThrough != null ? h.seeThrough : defaults.seeThrough());
        d.setViewRange((float) defaults.viewRange());
        applyBackground(d, h.background != null ? h.background : defaults.background());
        float scale = (float) (h.scale != null ? h.scale : defaults.scale());
        if (scale != 1.0f) {
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(scale, scale, scale), new AxisAngle4f()));
        }
    }

    /** "default", "none", "#RRGGBB" (half transparent) or "#AARRGGBB". */
    private void applyBackground(TextDisplay d, String value) {
        String v = value == null ? "default" : value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("default") || v.isEmpty()) {
            d.setDefaultBackground(true);
            return;
        }
        d.setDefaultBackground(false);
        if (v.equals("none") || v.equals("transparent")) {
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            return;
        }
        try {
            String hex = v.startsWith("#") ? v.substring(1) : v;
            if (hex.length() == 6) {
                d.setBackgroundColor(Color.fromARGB((int) (0x40000000L | Long.parseLong(hex, 16))));
            } else if (hex.length() == 8) {
                d.setBackgroundColor(Color.fromARGB((int) Long.parseLong(hex, 16)));
            } else {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            plugin.getLogger().warning("[holograms.yml] Invalid background '" + value + "'. Use default, none, #RRGGBB or #AARRGGBB.");
            d.setDefaultBackground(true);
        }
    }

    private Component render(String line) {
        // Holograms are shared by everyone, so only server-wide placeholders apply.
        return Text.parse(plugin.placeholders().apply(line, null));
    }

    private void despawn(Hologram h) {
        for (TextDisplay entity : h.entities) {
            if (entity != null) {
                tracked.remove(entity.getUniqueId());
                if (entity.isValid()) {
                    entity.remove();
                }
            }
        }
        h.entities.clear();
    }

    private void despawnAll() {
        holograms.values().forEach(this::despawn);
        tracked.clear();
    }

    private void respawn(Hologram h) {
        despawn(h);
        spawnIfLoaded(h);
    }

    private void updateDynamic() {
        for (Hologram h : holograms.values()) {
            if (!h.isSpawned() || !h.isDynamic()) {
                continue;
            }
            for (int i = 0; i < h.entities.size() && i < h.lines.size(); i++) {
                TextDisplay entity = h.entities.get(i);
                if (entity == null || !entity.isValid()) {
                    continue;
                }
                Component text = render(h.lines.get(i));
                if (!text.equals(entity.text())) {
                    entity.text(text);
                }
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        for (Hologram h : holograms.values()) {
            if (inChunk(h, chunk)) {
                // Spawn on the next tick rather than in the middle of the chunk loading.
                // spawnIfLoaded checks the chunk is still loaded and the hologram not already shown.
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (isEnabled() && holograms.get(h.name) == h) {
                        spawnIfLoaded(h);
                    }
                });
            }
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        for (Hologram h : holograms.values()) {
            if (inChunk(h, chunk)) {
                despawn(h);
            }
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        String name = event.getWorld().getName();
        holograms.values().stream().filter(h -> h.world.equals(name)).forEach(this::despawn);
    }

    /** Removes hologram entities left over from a crash or an older copy of a hologram. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof TextDisplay
                    && entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)
                    && !tracked.contains(entity.getUniqueId())) {
                entity.remove();
            }
        }
    }

    private static boolean inChunk(Hologram h, Chunk chunk) {
        return h.chunkX() == chunk.getX() && h.chunkZ() == chunk.getZ() && h.world.equals(chunk.getWorld().getName());
    }

    // ---- Editing (used by /hologram) ---------------------------------------------------

    public Hologram get(String name) {
        return holograms.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Hologram> all() {
        return holograms.values();
    }

    public Hologram create(String name, Location location, String firstLine) {
        Hologram h = new Hologram(name.toLowerCase(Locale.ROOT), location);
        h.lines.add(firstLine);
        holograms.put(h.name, h);
        spawnIfLoaded(h);
        save(h);
        return h;
    }

    public void delete(Hologram h) {
        despawn(h);
        holograms.remove(h.name);
        yaml.set("holograms." + h.name, null);
        write();
    }

    /** Call after changing a hologram's lines, position or style. */
    public void changed(Hologram h) {
        respawn(h);
        save(h);
    }

    public void moveTo(Hologram h, Location location) {
        h.setLocation(location);
        changed(h);
    }

    public Location locationOf(Hologram h) {
        return h.location();
    }

    public double spacingOf(Hologram h) {
        return h.spacing != null ? h.spacing : defaults.spacing();
    }

    public void setSpacing(Hologram h, double spacing) {
        h.spacing = spacing;
        changed(h);
    }

    public boolean isSpawned(Hologram h) {
        return h.isSpawned();
    }

    /** Only this hologram's section is rewritten, so other entries (even invalid ones) are kept. */
    private void save(Hologram h) {
        String path = "holograms." + h.name;
        yaml.set(path, null);
        yaml.set(path + ".world", h.world);
        yaml.set(path + ".x", round(h.x));
        yaml.set(path + ".y", round(h.y));
        yaml.set(path + ".z", round(h.z));
        yaml.set(path + ".lines", List.copyOf(h.lines));
        if (h.spacing != null) {
            yaml.set(path + ".line-spacing", h.spacing);
        }
        if (h.billboard != null) {
            yaml.set(path + ".billboard", h.billboard.toLowerCase(Locale.ROOT));
        }
        if (h.background != null) {
            yaml.set(path + ".background", h.background);
        }
        if (h.shadow != null) {
            yaml.set(path + ".shadow", h.shadow);
        }
        if (h.seeThrough != null) {
            yaml.set(path + ".see-through", h.seeThrough);
        }
        if (h.scale != null) {
            yaml.set(path + ".scale", h.scale);
        }
        write();
    }

    private void write() {
        plugin.writer().write(file.file().toPath(), yaml.saveToString());
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    /** Holograms made in the Creator Studio (plugins/PHUWMC/holograms/*.json). */
    public AnimatedHolograms animated() {
        return animated;
    }

    /** Writes holograms/export/<name>.json so the hologram can be opened in the Hologram Animator. */
    public java.nio.file.Path export(Hologram h) throws IOException {
        return animated.writeExport(h.name, AnimatedHolograms.fromLines(h.name,
                new com.phuwmc.core.holograms.animated.HoloModel.Location(h.world, h.x, h.y, h.z), h.lines, spacingOf(h)));
    }

    World worldOf(Hologram h) {
        Location location = h.location();
        return location == null ? null : location.getWorld();
    }
}
