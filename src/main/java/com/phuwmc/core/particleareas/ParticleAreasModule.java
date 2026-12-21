package com.phuwmc.core.particleareas;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Boxes of blocks that glow with particles (particle-areas.yml, /particlearea).
 * Particles appear at random points all through each box, every few ticks, while a player is near.
 */
public final class ParticleAreasModule extends Module {

    /** One particle look: the particle and the data it needs (dust options or a colour), or null. */
    public record Look(Particle particle, Object data) {
    }

    /** A box, corners inclusive (block coordinates), with its own look and density. */
    public record Area(String name, String world, int x1, int y1, int z1, int x2, int y2, int z2,
                       String particleName, String color, double density, Look look) {

        public int volume() {
            return (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
        }
    }

    public record Settings(Look look, String color, double density, float dustSize, int everyTicks, int range, int maxPerArea) {
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private volatile Map<String, Area> areas = Map.of();
    private BukkitTask task;

    public ParticleAreasModule(PHUWMCCore plugin) {
        super(plugin, "particleareas");
        this.file = new ConfigFile(plugin, "particle-areas.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        return load(true);
    }

    @Override
    protected ReloadResult onReload() {
        return load(false);
    }

    @Override
    protected void onDisable() {
        task = null;
    }

    private ReloadResult load(boolean first) {
        file.saveDefault();
        boolean[] warned = {false};
        ConfigFile.Loaded<Map.Entry<Settings, Map<String, Area>>> loaded = file.load(c -> {
            Settings s = settingsFrom(c);
            return Map.entry(s, areasFrom(c, s));
        });
        if (loaded.value() == null) {
            if (settings == null) {
                Settings s = file.loadBundled(ParticleAreasModule::settingsFrom);
                settings = s;
                areas = Map.of();
            } else if (!first) {
                return ReloadResult.FAILED;
            }
        } else {
            settings = loaded.value().getKey();
            areas = Map.copyOf(loaded.value().getValue());
        }
        if (task != null) {
            cancelTask(task);
        }
        task = repeat(this::tick, 20, settings.everyTicks());
        plugin.getLogger().info("[Particle areas] " + areas.size() + " area(s).");
        return loaded.value() == null ? ReloadResult.WARNINGS : loaded.result();
    }

    static Settings settingsFrom(Cfg c) {
        float size = (float) c.decimal("dust-size", 0.5, 4.0);
        String color = c.string("color");
        Look look = look(c, "particle", c.string("particle"), color, size, new Look(Particle.DUST, new Particle.DustOptions(Color.fromRGB(0xFFAA00), size)));
        return new Settings(look, color, c.decimal("density", 0.01, 5.0), size, c.integer("every-ticks", 1, 100),
                c.integer("range", 4, 256), c.integer("max-per-area", 1, 5000));
    }

    private static Map<String, Area> areasFrom(Cfg c, Settings s) {
        Map<String, Area> out = new LinkedHashMap<>();
        ConfigurationSection sec = c.user().getConfigurationSection("areas");
        if (sec == null) {
            return out;
        }
        for (String name : sec.getKeys(false)) {
            ConfigurationSection a = sec.getConfigurationSection(name);
            if (a == null) {
                continue;
            }
            int[] from = corner(a.getString("from", ""));
            int[] to = corner(a.getString("to", ""));
            String world = a.getString("world", "");
            if (from == null || to == null || world.isBlank()) {
                c.warn("areas." + name + " needs world, from and to (\"x y z\"). Skipped.");
                continue;
            }
            String pname = a.getString("particle", "");
            String color = a.getString("color", "");
            double density = a.contains("density") ? Math.max(0.01, Math.min(5.0, a.getDouble("density"))) : s.density();
            Look look = pname.isBlank() && color.isBlank() ? s.look()
                    : look(c, "areas." + name + ".particle", pname.isBlank() ? c.string("particle") : pname,
                    color.isBlank() ? s.color() : color, s.dustSize(), s.look());
            out.put(name.toLowerCase(Locale.ROOT), new Area(name, world,
                    Math.min(from[0], to[0]), Math.min(from[1], to[1]), Math.min(from[2], to[2]),
                    Math.max(from[0], to[0]), Math.max(from[1], to[1]), Math.max(from[2], to[2]),
                    pname, color, a.contains("density") ? density : -1, look));
        }
        return out;
    }

    static int[] corner(String text) {
        String[] p = text.trim().split("[\\s,]+");
        if (p.length != 3) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** A particle by name with its data; warns and gives the fallback when it can't be used. */
    static Look look(Cfg c, String path, String name, String color, float dustSize, Look fallback) {
        String pname = name.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
        Particle found = pname.isEmpty() ? null : Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(pname));
        Color col = parseColor(color);
        if (found == null) {
            c.warn(path + ": \"" + pname + "\" is not a particle. Using the default.");
            return fallback;
        }
        if (found.getDataType() == Void.class) {
            return new Look(found, null);
        }
        if (found.getDataType() == Particle.DustOptions.class) {
            return new Look(found, new Particle.DustOptions(col, dustSize));
        }
        if (found.getDataType() == Color.class) {
            return new Look(found, col);
        }
        c.warn(path + ": \"" + pname + "\" needs extra data Nano Games can't give it. Using the default.");
        return fallback;
    }

    /** Text form of a particle check, for the command: null when fine, else why not. */
    public static String particleProblem(String name) {
        String pname = name.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
        Particle found = Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(pname));
        if (found == null) {
            return "\"" + pname + "\" is not a particle.";
        }
        Class<?> t = found.getDataType();
        if (t != Void.class && t != Particle.DustOptions.class && t != Color.class) {
            return "\"" + pname + "\" needs extra data, so it can't be used here.";
        }
        return null;
    }

    static Color parseColor(String hex) {
        try {
            return Color.fromRGB(Integer.parseInt(hex.trim().replace("#", ""), 16));
        } catch (Exception e) {
            return Color.fromRGB(0xFFAA00);
        }
    }

    // ---- Showing ----------------------------------------------------------------------------

    private void tick() {
        Settings s = settings;
        for (Area a : areas.values()) {
            World w = Bukkit.getWorld(a.world());
            if (w == null || !anyoneNear(w, a, s.range())) {
                continue;
            }
            double density = a.density() >= 0 ? a.density() : s.density();
            double exact = a.volume() * density;
            int count = (int) exact;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            if (r.nextDouble() < exact - count) {
                count++;
            }
            count = Math.min(count, s.maxPerArea());
            double w1 = a.x2() - a.x1() + 1, h1 = a.y2() - a.y1() + 1, d1 = a.z2() - a.z1() + 1;
            for (int i = 0; i < count; i++) {
                w.spawnParticle(a.look().particle(), a.x1() + r.nextDouble() * w1, a.y1() + r.nextDouble() * h1,
                        a.z1() + r.nextDouble() * d1, 1, 0, 0, 0, 0, a.look().data());
            }
        }
    }

    private static boolean anyoneNear(World w, Area a, int range) {
        double cx = (a.x1() + a.x2() + 1) / 2.0, cy = (a.y1() + a.y2() + 1) / 2.0, cz = (a.z1() + a.z2() + 1) / 2.0;
        double reach = range + Math.max(a.x2() - a.x1(), Math.max(a.y2() - a.y1(), a.z2() - a.z1())) / 2.0;
        for (Player p : w.getPlayers()) {
            var l = p.getLocation();
            if (Math.abs(l.getX() - cx) <= reach && Math.abs(l.getY() - cy) <= reach && Math.abs(l.getZ() - cz) <= reach) {
                return true;
            }
        }
        return false;
    }

    // ---- Changes from /particlearea -----------------------------------------------------------

    public Map<String, Area> areas() {
        return areas;
    }

    /** Writes the change into particle-areas.yml (keeping its comments) and loads it again. */
    private String edit(java.util.function.Consumer<YamlConfiguration> change) {
        try {
            file.saveDefault();
            YamlConfiguration y = file.loadUser();
            change.accept(y);
            com.phuwmc.core.core.AsyncWriter.atomicWrite(file.file().toPath(), y.saveToString());
        } catch (IOException | InvalidConfigurationException e) {
            return "particle-areas.yml could not be changed: " + e.getMessage();
        }
        load(false);
        return null;
    }

    public String create(String name, World world, int[] a, int[] b) {
        return edit(y -> {
            String path = "areas." + name;
            y.set(path + ".world", world.getName());
            y.set(path + ".from", a[0] + " " + a[1] + " " + a[2]);
            y.set(path + ".to", b[0] + " " + b[1] + " " + b[2]);
        });
    }

    /** The name as written in the file (any case), or null. */
    public String fileName(String name) {
        Area a = areas.get(name.toLowerCase(Locale.ROOT));
        return a == null ? null : a.name();
    }

    public String delete(String name) {
        return edit(y -> y.set("areas." + name, null));
    }

    public String set(String name, String particle, String color, Double density) {
        return edit(y -> {
            String path = "areas." + name;
            y.set(path + ".particle", particle);
            if (color != null) {
                y.set(path + ".color", color);
            }
            if (density != null) {
                y.set(path + ".density", density);
            }
        });
    }
}
