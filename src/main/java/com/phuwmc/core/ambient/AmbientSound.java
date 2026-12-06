package com.phuwmc.core.ambient;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Durations;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * One ambient sound from ambient-sounds.yml: a random pool of sounds that plays now and then
 * to players near a spot (or anywhere in a world). Plain data; checked when read.
 *
 * @param x,y,z      the spot, or null for "anywhere in the world" (then it plays around the player)
 * @param region     a WorldGuard region id: heard by players inside it (instead of within range), or null
 * @param minMs,maxMs time between plays for one player (random in between)
 * @param time       any, day or night
 */
public record AmbientSound(String id, boolean enabled, String world, Double x, Double y, Double z, double range, String region,
                           List<Choice> pool, long minMs, long maxMs, Sound.Source source, String time) {

    /** One sound in the pool. */
    public record Choice(Key key, float volume, float minPitch, float maxPitch, int weight) {
    }

    public boolean everywhere() {
        return x == null;
    }

    /** Picks a sound from the pool by weight. */
    Choice pick(RandomGenerator random) {
        int total = 0;
        for (Choice c : pool) {
            total += c.weight();
        }
        int r = random.nextInt(Math.max(1, total));
        for (Choice c : pool) {
            r -= c.weight();
            if (r < 0) {
                return c;
            }
        }
        return pool.getFirst();
    }

    long nextDelay(RandomGenerator random) {
        return maxMs <= minMs ? minMs : minMs + (long) (random.nextDouble() * (maxMs - minMs));
    }

    static List<AmbientSound> readAll(Cfg c) {
        List<AmbientSound> out = new ArrayList<>();
        ConfigurationSection all = c.user().getConfigurationSection("sounds");
        if (all == null) {
            return out;
        }
        for (String id : all.getKeys(false)) {
            String where = "sounds." + id;
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null) {
                c.warn(where + " should be a section. Skipped.");
                continue;
            }
            String world = s.getString("world", "").trim();
            if (world.isEmpty()) {
                c.warn(where + " needs a world. Skipped.");
                continue;
            }
            Double x = null, y = null, z = null;
            if (s.isSet("location")) {
                List<Double> loc = s.getDoubleList("location");
                if (loc.size() != 3) {
                    c.warn(where + ".location should be [x, y, z]. Skipped.");
                    continue;
                }
                x = loc.get(0);
                y = loc.get(1);
                z = loc.get(2);
            }
            String region = s.getString("region", "").trim();
            if (region.isEmpty()) {
                region = null;
            } else if (!com.phuwmc.core.integrations.WorldGuardBridge.active()) {
                if (!s.isBoolean("enabled") || s.getBoolean("enabled")) {
                    c.warn(where + ".region needs WorldGuard, which isn't installed (or couldn't be read). Skipped.");
                }
                continue;
            }
            double range = s.getDouble("range", 16);
            if (range < 1 || range > 512) {
                c.warn(where + ".range should be 1 to 512. Using 16.");
                range = 16;
            }
            List<Choice> pool = new ArrayList<>();
            List<Map<?, ?>> list = s.getMapList("pool");
            if (list.isEmpty() && s.isString("sound")) {
                list = List.of(Map.of("sound", s.getString("sound")));
            }
            int n = 0;
            for (Map<?, ?> m : list) {
                n++;
                String w = where + ".pool (sound " + n + ")";
                Object sound = m.get("sound");
                if (sound == null) {
                    c.warn(w + " needs a 'sound:'. Skipped.");
                    continue;
                }
                Key key;
                try {
                    String k = String.valueOf(sound).trim().toLowerCase(Locale.ROOT);
                    key = Key.key(k.contains(":") ? k : "minecraft:" + k);
                } catch (RuntimeException e) {
                    c.warn(w + ": '" + sound + "' isn't a sound name (like minecraft:block.water.ambient). Skipped.");
                    continue;
                }
                float volume = number(m.get("volume"), 1f, 0f, 10f);
                float[] pitch = pitch(m.get("pitch"));
                int weight = (int) number(m.get("weight"), 1f, 1f, 1000f);
                pool.add(new Choice(key, volume, pitch[0], pitch[1], weight));
            }
            if (pool.isEmpty()) {
                c.warn(where + " has no sounds in its pool. Skipped.");
                continue;
            }
            long[] interval = interval(s.getString("interval", "10s"));
            if (interval == null) {
                c.warn(where + ".interval '" + s.getString("interval") + "' should be like 10s or 5s-15s. Using 10s.");
                interval = new long[]{10 * Durations.SECOND, 10 * Durations.SECOND};
            }
            Sound.Source source;
            try {
                source = Sound.Source.valueOf(s.getString("category", "ambient").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                c.warn(where + ".category should be ambient, music, weather, block, neutral, record or master. Using ambient.");
                source = Sound.Source.AMBIENT;
            }
            String time = s.getString("time", "any").trim().toLowerCase(Locale.ROOT);
            if (!time.equals("any") && !time.equals("day") && !time.equals("night")) {
                c.warn(where + ".time should be any, day or night. Using any.");
                time = "any";
            }
            out.add(new AmbientSound(id, !s.isBoolean("enabled") || s.getBoolean("enabled"), world, x, y, z, range, region,
                    List.copyOf(pool), interval[0], interval[1], source, time));
        }
        return out;
    }

    /** "10s" or "5s-15s" (also "5s to 15s"); at least half a second. */
    static long[] interval(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.toLowerCase(Locale.ROOT).replace(" to ", "-").split("-");
        if (parts.length > 2) {
            return null;
        }
        Long a = Durations.parseInterval(parts[0].trim());
        Long b = parts.length == 2 ? Durations.parseInterval(parts[1].trim()) : a;
        if (a == null || b == null) {
            return null;
        }
        long min = Math.max(500, Math.min(a, b)), max = Math.max(500, Math.max(a, b));
        return new long[]{min, max};
    }

    private static float number(Object o, float def, float min, float max) {
        return o instanceof Number n ? Math.max(min, Math.min(max, n.floatValue())) : def;
    }

    /** 1.0, or [0.9, 1.1] for a random pitch in between. */
    private static float[] pitch(Object o) {
        if (o instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number a && l.get(1) instanceof Number b) {
            float lo = Math.max(0.5f, Math.min(2f, Math.min(a.floatValue(), b.floatValue())));
            float hi = Math.max(0.5f, Math.min(2f, Math.max(a.floatValue(), b.floatValue())));
            return new float[]{lo, hi};
        }
        float p = number(o, 1f, 0.5f, 2f);
        return new float[]{p, p};
    }
}
