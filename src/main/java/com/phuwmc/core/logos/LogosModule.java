package com.phuwmc.core.logos;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Floating logos (logos.yml, /logo): PNG pictures from plugins/PHUWMC/logos/ go into the
 * server's resource pack, and each placed logo is one item display that shows its picture as a
 * big flat sign in the world.
 *
 * Like holograms, the entities are never saved with the world: they are made from logos.yml when
 * their chunk loads and removed when it unloads, so a logo can't be left behind or doubled.
 */
public final class LogosModule extends Module implements Listener {

    /** The pictures PHUWMC puts in the folder the first time, so there is something to place. */
    static final List<String> BUNDLED = List.of("pillars", "sumo", "buildbattle");

    public record Settings(double defaultSize, int thickness, boolean fullBright, double viewRange) {
        static Settings from(Cfg c) {
            return new Settings(c.decimal("default-size", 0.5, 64.0), c.integer("thickness", 1, LogoImages.MAX_THICKNESS),
                    c.bool("full-bright"), c.decimal("view-range", 0.1, 10.0));
        }
    }

    /** A logo placed in the world. x, y, z is the middle of its bottom edge. */
    public static final class Placed {
        public final String name;
        public String image;
        public String world;
        public double x, y, z;
        public float yaw;
        public double size;
        ItemDisplay entity;

        Placed(String name) {
            this.name = name;
        }

        int chunkX() {
            return (int) Math.floor(x) >> 4;
        }

        int chunkZ() {
            return (int) Math.floor(z) >> 4;
        }
    }

    private final ConfigFile file;
    private final NamespacedKey key;
    private volatile Settings settings;
    private YamlConfiguration yaml;
    private volatile Map<String, LogoImages.Image> images = Map.of();
    private final Map<String, Placed> placed = new TreeMap<>();
    private final Set<UUID> tracked = new HashSet<>();
    private boolean registered;
    /** Off again after a disable, so a later pack build leaves the pictures out. */
    private volatile boolean active;

    public LogosModule(PHUWMCCore plugin) {
        super(plugin, "logos");
        this.file = new ConfigFile(plugin, "logos.yml");
        this.key = new NamespacedKey(plugin, "logo");
    }

    public Path folder() {
        return plugin.getDataFolder().toPath().resolve("logos");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult result = load(false);
        if (result == ReloadResult.FAILED) {
            plugin.getLogger().severe("The logos module is OFF until logos.yml is fixed (so your placed logos are not"
                    + " overwritten). Then run /phuwmc reload logos.");
            return result;
        }
        listen(this);
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        return load(true);
    }

    @Override
    protected void onDisable() {
        despawnAll();
        placed.clear();
        active = false;
    }

    /** Reads logos.yml and the pictures again. Used by /logo reload too. */
    public ReloadResult reload() {
        return isEnabled() ? load(true) : ReloadResult.FAILED;
    }

    private ReloadResult load(boolean resend) {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("logos.yml has a YAML error, so it was not loaded: " + e.getMessage());
            return ReloadResult.FAILED;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read logos.yml: " + e.getMessage());
            return ReloadResult.FAILED;
        }
        boolean[] warned = {false};
        Cfg cfg = new Cfg("logos.yml", user, file.bundled(), message -> {
            warned[0] = true;
            plugin.getLogger().warning("logos.yml: " + message);
        });
        settings = Settings.from(cfg);
        active = true;
        int problems = readImages();
        despawnAll();
        placed.clear();
        yaml = user;
        ConfigurationSection section = user.getConfigurationSection("placed");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(name);
                if (s == null || !LogoImages.NAME.matcher(name).matches()) {
                    cfg.warn("placed." + name + " is not a logo (names use a-z, 0-9, - and _). Skipped.");
                    continue;
                }
                Placed p = new Placed(name);
                p.image = s.getString("image", name);
                p.world = s.getString("world", "");
                p.x = s.getDouble("x");
                p.y = s.getDouble("y");
                p.z = s.getDouble("z");
                p.yaw = (float) s.getDouble("yaw");
                p.size = Math.max(0.5, Math.min(64.0, s.getDouble("size", settings.defaultSize())));
                placed.put(name, p);
                if (!images.containsKey(p.image)) {
                    cfg.warn("placed." + name + " uses the picture \"" + p.image + "\", but logos/" + p.image
                            + ".png is not there. It shows nothing until the picture is back.");
                }
            }
        }
        var pack = plugin.resourcePack();
        if (pack != null) {
            if (!registered) {
                pack.registerFiles("logos", this::packFiles);
                registered = true;
            }
            // New or changed pictures go into the pack now; players online get it only on /logo reload.
            pack.rebuild(resend);
        }
        placed.values().forEach(this::spawnIfLoaded);
        plugin.getLogger().info("[Logos] " + images.size() + " pictures in logos/, " + placed.size() + " placed.");
        return warned[0] || problems > 0 ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    /** Reads every PNG in the folder. Returns how many could not be used. */
    private int readImages() {
        Path dir = folder();
        int problems = 0;
        try {
            if (!Files.isDirectory(dir)) {
                Files.createDirectories(dir);
                for (String name : BUNDLED) {
                    try (InputStream in = plugin.getResource("logos/" + name + ".png")) {
                        if (in != null) {
                            Files.copy(in, dir.resolve(name + ".png"));
                        }
                    }
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[Logos] Could not create the logos folder: " + e.getMessage());
        }
        Map<String, LogoImages.Image> found = new TreeMap<>();
        try (Stream<Path> list = Files.list(dir)) {
            for (Path p : (Iterable<Path>) list.sorted()::iterator) {
                String fileName = p.getFileName().toString();
                if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".png") || !Files.isRegularFile(p)) {
                    continue;
                }
                String name = LogoImages.nameOf(fileName);
                if (name == null) {
                    problems++;
                    plugin.getLogger().warning("[Logos] logos/" + fileName + " was skipped: file names can use a-z, 0-9, - and _ (up to 32 characters).");
                    continue;
                }
                try {
                    found.put(name, LogoImages.read(name, Files.readAllBytes(p)));
                } catch (IOException | RuntimeException e) {
                    problems++;
                    plugin.getLogger().warning("[Logos] logos/" + fileName + " was skipped: " + e.getMessage() + ".");
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[Logos] Could not read the logos folder: " + e.getMessage());
        }
        images = Map.copyOf(found);
        return problems;
    }

    private Map<String, byte[]> packFiles() {
        if (!active || settings == null) {
            return Map.of();
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        int thickness = settings.thickness();
        new TreeMap<>(images).values().forEach(image -> files.putAll(LogoImages.files(image, thickness)));
        return files;
    }

    // ---- Entities ---------------------------------------------------------------------

    private void spawnIfLoaded(Placed p) {
        LogoImages.Image image = images.get(p.image);
        World world = plugin.getServer().getWorld(p.world);
        if (image == null || world == null || p.entity != null || !world.isChunkLoaded(p.chunkX(), p.chunkZ())) {
            return;
        }
        Settings s = settings;
        Location at = new Location(world, p.x, p.y + image.heightFor(p.size) / 2.0, p.z, p.yaw, 0f);
        ItemStack item = new ItemStack(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("phuwmc", LogoImages.itemModel(image.name())));
        float scale = image.scaleFor(p.size);
        p.entity = world.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(key, PersistentDataType.STRING, p.name);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBillboard(Display.Billboard.FIXED);
            d.setViewRange((float) s.viewRange());
            if (s.fullBright()) {
                d.setBrightness(new Display.Brightness(15, 15));
            }
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale), new AxisAngle4f()));
            // Big pictures would vanish when their middle is just off screen without a wider culling box.
            d.setDisplayWidth(scale * 1.5f);
            d.setDisplayHeight(scale * 1.5f);
        });
        tracked.add(p.entity.getUniqueId());
    }

    private void despawn(Placed p) {
        if (p.entity != null) {
            tracked.remove(p.entity.getUniqueId());
            if (p.entity.isValid()) {
                p.entity.remove();
            }
            p.entity = null;
        }
    }

    private void despawnAll() {
        placed.values().forEach(this::despawn);
        tracked.clear();
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        for (Placed p : placed.values()) {
            if (inChunk(p, chunk)) {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (isEnabled() && placed.get(p.name) == p) {
                        spawnIfLoaded(p);
                    }
                });
            }
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        for (Placed p : placed.values()) {
            if (inChunk(p, chunk)) {
                despawn(p);
            }
        }
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        String name = event.getWorld().getName();
        placed.values().stream().filter(p -> p.world.equals(name)).forEach(this::despawn);
    }

    /** Removes logo entities left over from a crash. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof ItemDisplay && entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)
                    && !tracked.contains(entity.getUniqueId())) {
                entity.remove();
            }
        }
    }

    private static boolean inChunk(Placed p, Chunk chunk) {
        return p.chunkX() == chunk.getX() && p.chunkZ() == chunk.getZ() && p.world.equals(chunk.getWorld().getName());
    }

    // ---- Editing (used by /logo) ------------------------------------------------------

    public Settings settings() {
        return settings;
    }

    public Map<String, LogoImages.Image> images() {
        return images;
    }

    public Collection<Placed> all() {
        return List.copyOf(placed.values());
    }

    public Placed get(String name) {
        return placed.get(name);
    }

    /** Whether players are getting this picture in the pack right now. */
    public boolean inPack(String image) {
        var pack = plugin.resourcePack();
        return pack != null && pack.served("assets/phuwmc/items/logo/" + image + ".json");
    }

    /** A free name for a new logo of this picture: "sumo", then "sumo-2", "sumo-3"... */
    public String freeName(String image) {
        if (!placed.containsKey(image)) {
            return image;
        }
        for (int i = 2; ; i++) {
            String name = image.length() > 28 ? image.substring(0, 28) + "-" + i : image + "-" + i;
            if (!placed.containsKey(name)) {
                return name;
            }
        }
    }

    public Placed place(String name, String image, Location at, float yaw, double size) {
        Placed p = new Placed(name);
        p.image = image;
        p.size = size;
        p.yaw = yaw;
        placed.put(name, p);
        moveTo(p, at);
        return p;
    }

    public void moveTo(Placed p, Location at) {
        p.world = at.getWorld().getName();
        p.x = at.getX();
        p.y = at.getY();
        p.z = at.getZ();
        changed(p);
    }

    /** Saves a logo and shows it again with its new settings. */
    public void changed(Placed p) {
        despawn(p);
        save(p);
        spawnIfLoaded(p);
    }

    public void remove(Placed p) {
        despawn(p);
        placed.remove(p.name);
        yaml.set("placed." + p.name, null);
        write();
    }

    /** Where a player would stand to look at it, or null if its world is not loaded. */
    public Location locationOf(Placed p) {
        World world = plugin.getServer().getWorld(p.world);
        return world == null ? null : new Location(world, p.x, p.y, p.z, p.yaw, 0f);
    }

    private void save(Placed p) {
        String path = "placed." + p.name;
        yaml.set(path, null);
        yaml.set(path + ".image", p.image);
        yaml.set(path + ".world", p.world);
        yaml.set(path + ".x", round(p.x));
        yaml.set(path + ".y", round(p.y));
        yaml.set(path + ".z", round(p.z));
        yaml.set(path + ".yaw", (double) Math.round(p.yaw * 10) / 10.0);
        yaml.set(path + ".size", round(p.size));
        write();
    }

    private void write() {
        plugin.writer().write(file.file().toPath(), yaml.saveToString());
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
