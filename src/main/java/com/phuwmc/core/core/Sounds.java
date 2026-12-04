package com.phuwmc.core.core;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sounds from config files, played to one player only ("client-side": nobody else
 * hears them, and they don't come from a place in the world).
 *
 * In YAML a sound list looks like:
 * <pre>
 * - sound: minecraft:entity.player.levelup
 *   volume: 0.6
 *   pitch: 1.2
 *   delay-ticks: 0
 * </pre>
 * A plain string ("minecraft:block.note_block.pling") is also accepted. Custom sounds
 * from a resource pack work too (any namespace).
 */
public final class Sounds {

    public record Entry(Key key, float volume, float pitch, int delayTicks) {
    }

    private static Plugin owner;

    private Sounds() {
    }

    public static void init(Plugin plugin) {
        owner = plugin;
    }

    /** Reads a list of sounds; bad entries are skipped with a warning. Missing = no sounds. */
    public static List<Entry> parse(Cfg cfg, String path) {
        // Settings added in an update use the built-in default until the user adds them.
        var source = cfg.user().isSet(path) ? cfg.user() : cfg.bundled();
        if (source == null || !source.isSet(path)) {
            return List.of();
        }
        List<?> raw = source.getList(path);
        if (raw == null) {
            if (source.isString(path) && !source.getString(path, "").isBlank()) {
                raw = List.of(source.getString(path));
            } else {
                if (!source.isString(path)) {
                    cfg.warn(path + " should be a list of sounds. No sound will play.");
                }
                return List.of();
            }
        }
        List<Entry> out = new ArrayList<>();
        int i = 0;
        for (Object item : raw) {
            i++;
            String where = path + " (sound " + i + ")";
            try {
                if (item instanceof String s) {
                    out.add(new Entry(key(s), 1f, 1f, 0));
                } else if (item instanceof Map<?, ?> m) {
                    Object sound = m.get("sound");
                    if (sound == null) {
                        cfg.warn(where + " needs a 'sound:' key. Skipped.");
                        continue;
                    }
                    out.add(new Entry(key(String.valueOf(sound)), number(m.get("volume"), 1, 0, 10, cfg, where),
                            number(m.get("pitch"), 1, 0.5f, 2, cfg, where),
                            (int) number(m.get("delay-ticks"), 0, 0, 1200, cfg, where)));
                } else if (item instanceof ConfigurationSection sec) {
                    out.add(new Entry(key(sec.getString("sound", "")), (float) sec.getDouble("volume", 1),
                            (float) sec.getDouble("pitch", 1), sec.getInt("delay-ticks", 0)));
                } else {
                    cfg.warn(where + " is not a sound. Skipped.");
                }
            } catch (InvalidKeyException | IllegalArgumentException e) {
                cfg.warn(where + ": '" + item + "' is not a valid sound name (like minecraft:entity.player.levelup). Skipped.");
            }
        }
        return List.copyOf(out);
    }

    private static Key key(String s) {
        String k = s.trim().toLowerCase(Locale.ROOT);
        if (k.isEmpty()) {
            throw new IllegalArgumentException("empty");
        }
        return Key.key(k.contains(":") ? k : "minecraft:" + k);
    }

    private static float number(Object o, float def, float min, float max, Cfg cfg, String where) {
        if (o == null) {
            return def;
        }
        if (o instanceof Number n && n.floatValue() >= min && n.floatValue() <= max) {
            return n.floatValue();
        }
        cfg.warn(where + ": '" + o + "' should be a number from " + min + " to " + max + ". Using " + def + ".");
        return def;
    }

    /** Plays every sound to this player only. Must be called on the main thread. */
    public static void play(Player player, List<Entry> sounds) {
        for (Entry e : sounds) {
            Sound sound = Sound.sound(e.key(), Sound.Source.MASTER, e.volume(), e.pitch());
            if (e.delayTicks() <= 0 || owner == null) {
                player.playSound(sound, Sound.Emitter.self());
            } else {
                Bukkit.getScheduler().runTaskLater(owner, () -> {
                    if (player.isOnline()) {
                        player.playSound(sound, Sound.Emitter.self());
                    }
                }, e.delayTicks());
            }
        }
    }
}
