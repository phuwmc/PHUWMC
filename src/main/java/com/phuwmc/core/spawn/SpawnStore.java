package com.phuwmc.core.spawn;

import com.phuwmc.core.core.AsyncWriter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Named spawn points in data/spawns.yml. Main thread only. */
public final class SpawnStore {

    public static final String MAIN = "main";
    /** Where brand-new players arrive on their very first join (/setspawnfirsttime). */
    public static final String FIRST = "firsttime";

    /** Stored by world name, so a spawn in an unloaded world is kept rather than lost. */
    public record Point(String world, double x, double y, double z, float yaw, float pitch) {
        public Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        static Point of(Location l) {
            return new Point(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        }
    }

    private final Path file;
    private final AsyncWriter writer;
    private final Map<String, Point> points = new TreeMap<>();

    public SpawnStore(Path file, AsyncWriter writer) {
        this.file = file;
        this.writer = writer;
    }

    public void load() throws IOException, InvalidConfigurationException {
        points.clear();
        if (Files.notExists(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        ConfigurationSection spawns = yaml.getConfigurationSection("spawns");
        if (spawns == null) {
            return;
        }
        for (String name : spawns.getKeys(false)) {
            ConfigurationSection s = spawns.getConfigurationSection(name);
            if (s == null || s.getString("world") == null) {
                throw new InvalidConfigurationException("Spawn '" + name + "' needs a world.");
            }
            points.put(name.toLowerCase(Locale.ROOT), new Point(s.getString("world"), s.getDouble("x"), s.getDouble("y"),
                    s.getDouble("z"), (float) s.getDouble("yaw"), (float) s.getDouble("pitch")));
        }
    }

    public Point get(String name) {
        return points.get(name.toLowerCase(Locale.ROOT));
    }

    public List<String> names() {
        return List.copyOf(points.keySet());
    }

    public void set(String name, Location location) {
        points.put(name.toLowerCase(Locale.ROOT), Point.of(location));
        save();
    }

    public boolean remove(String name) {
        if (points.remove(name.toLowerCase(Locale.ROOT)) == null) {
            return false;
        }
        save();
        return true;
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("PHUWMC spawn points. Set them in game with /setspawn [name]."));
        yaml.createSection("spawns");
        points.forEach((name, p) -> {
            String path = "spawns." + name + ".";
            yaml.set(path + "world", p.world());
            yaml.set(path + "x", round(p.x()));
            yaml.set(path + "y", round(p.y()));
            yaml.set(path + "z", round(p.z()));
            yaml.set(path + "yaw", round(p.yaw()));
            yaml.set(path + "pitch", round(p.pitch()));
        });
        writer.write(file, yaml.saveToString());
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
