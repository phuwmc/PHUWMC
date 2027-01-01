package com.phuwmc.core.core;

import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * What a player sees and hears at each moment (moments.yml): a title with its timing, sounds and particles. The code only
 * says which moment it is ({@code Moments.play(p, "sumo.win")}); everything about it is a setting.
 */
public final class Moments {

    /** One sound of a moment. */
    public record Note(Key key, float volume, float pitch, int delayTicks) {
    }

    /**
     * @param titled         whether there is a title (or a small line) to show
     * @param message        the line of messages.yml that belongs to the moment ("" = none)
     * @param messageIsTitle when calm.yml shows that line as a title, it is the title instead of this one
     * @param lastPitch      for timers: the pitch at the last second (0 = it stays the same)
     * @param at             for timers: the seconds it plays at (empty = every one)
     * @param own            for timers: seconds with sounds of their own
     */
    public record Moment(String title, String small, Title.Times times, List<Note> notes, Particle particle, int particles,
                         String message, boolean messageIsTitle, double lastPitch, int rise, List<Integer> at, Map<Integer, List<Note>> own) {
        public boolean titled() {
            return !title.isBlank() || !small.isBlank();
        }
    }

    public static final String FILE = "moments.yml";
    static final double FADE_IN = 0.15, STAY = 2, FADE_OUT = 0.3;
    private static final Moment NOTHING = new Moment("", "", times(FADE_IN, STAY, FADE_OUT), List.of(), null, 0, "", false, 0, 5, List.of(), Map.of());

    private static volatile Map<String, Moment> moments = Map.of();
    private static volatile Plugin owner;

    private Moments() {
    }

    public static void update(Plugin plugin, Map<String, Moment> next) {
        owner = plugin;
        moments = next;
    }

    public static Moment of(String key) {
        return moments.getOrDefault(key, NOTHING);
    }

    /** A value in a title that is shown as it is (a name, a number). */
    public static TagResolver tag(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    /** A value in a title that brings its own colours. */
    public static TagResolver raw(String name, String value) {
        return Placeholder.parsed(name, value);
    }

    // ---- Playing ----------------------------------------------------------------------------

    /** The title, the sounds and the particles of a moment, for one player. */
    public static void play(Player p, String key, TagResolver... tags) {
        show(p, of(key), 0, 1, tags);
    }

    /** As above, with a title that is never on screen longer than {@code mostTicks} (something else comes after it). */
    public static void brief(Player p, String key, int mostTicks, TagResolver... tags) {
        show(p, of(key), mostTicks, 1, tags);
    }

    /** Only the sounds and particles, with the pitch changed by {@code factor}: for what goes up step by step. */
    public static void step(Player p, String key, double factor) {
        Moment m = of(key);
        notes(p, m.notes(), factor);
        sparkle(p, m);
    }

    /** The whole moment, with the pitch changed by {@code factor}. */
    public static void rising(Player p, String key, double factor, TagResolver... tags) {
        show(p, of(key), 0, factor, tags);
    }

    /** The sounds of a moment at a place, for everyone near it. */
    public static void at(Location where, String key, double factor) {
        if (where.getWorld() == null) {
            return;
        }
        for (Note n : of(key).notes()) {
            Runnable play = () -> where.getWorld().playSound(where, n.key().asString(), n.volume(), pitch(n.pitch() * factor));
            if (n.delayTicks() <= 0 || owner == null) {
                play.run();
            } else {
                Bukkit.getScheduler().runTaskLater(owner, play, n.delayTicks());
            }
        }
    }

    public static void at(Location where, String key) {
        at(where, key, 1);
    }

    /** One second of a timer: its number in the title and its sound, if it is one of the seconds the timer is heard at. */
    public static void timer(Player p, String key, int left, TagResolver... tags) {
        Moment m = of(key);
        if (left <= 0 || !m.at().isEmpty() && !m.at().contains(left)) {
            return;
        }
        List<Note> own = m.own().get(left);
        Moment now = own == null ? m : new Moment(m.title(), m.small(), m.times(), own, m.particle(), m.particles(), m.message(), m.messageIsTitle(), 0, m.rise(), m.at(), Map.of());
        show(p, now, 0, own == null ? climb(m, left) : 1, TagResolver.resolver(TagResolver.resolver(tags), tag("seconds", left)));
    }

    /** What the pitch is multiplied by with this many seconds left: it goes up to last-pitch over the last {@code rise} seconds. */
    static double climb(Moment m, int left) {
        if (m.lastPitch() <= 0 || m.notes().isEmpty()) {
            return 1;
        }
        double first = m.notes().get(0).pitch(), part = m.rise() <= 1 ? (left <= 1 ? 1 : 0) : Math.clamp(1 - (left - 1) / (double) (m.rise() - 1), 0, 1);
        return (first + (m.lastPitch() - first) * part) / first;
    }

    /** How long a title is shown whose words are somewhere else (levels.yml, quests.yml...). */
    public static Title.Times times(String key) {
        return of(key).times();
    }

    private static void show(Player p, Moment m, int mostTicks, double factor, TagResolver... tags) {
        if (m.titled() && !(m.messageIsTitle() && Calm.settings().how(m.message()) == Calm.How.TITLE)) {
            boolean pack = Messages.packLoaded(p);
            Title.Times t = m.times();
            if (mostTicks > 0 && t.stay().toMillis() > mostTicks * 50L) {
                t = Title.Times.times(t.fadeIn(), Duration.ofMillis(mostTicks * 50L), t.fadeOut());
            }
            p.showTitle(Title.title(words(m.title(), pack, tags), words(m.small(), pack, tags), t));
        }
        notes(p, m.notes(), factor);
        sparkle(p, m);
    }

    private static Component words(String text, boolean pack, TagResolver... tags) {
        return text.isBlank() ? Component.empty() : Text.parse(text, pack, tags);
    }

    static void notes(Player p, List<Note> notes, double factor) {
        for (Note n : notes) {
            Sound sound = Sound.sound(n.key(), Sound.Source.MASTER, n.volume(), pitch(n.pitch() * factor));
            if (n.delayTicks() <= 0 || owner == null) {
                p.playSound(sound, Sound.Emitter.self());
            } else {
                Bukkit.getScheduler().runTaskLater(owner, () -> {
                    if (p.isOnline()) {
                        p.playSound(sound, Sound.Emitter.self());
                    }
                }, n.delayTicks());
            }
        }
    }

    private static float pitch(double pitch) {
        return (float) Math.clamp(pitch, 0.5, 2);
    }

    private static void sparkle(Player p, Moment m) {
        if (m.particle() != null && m.particles() > 0) {
            p.spawnParticle(m.particle(), p.getLocation().add(0, 1.2, 0), m.particles(), 0.5, 0.6, 0.5, 0.05);
        }
    }

    /** "Show me in game": one moment as it is being written, for a timer all its last seconds after each other. */
    public static String preview(Plugin plugin, Player p, String yaml, int seconds) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(yaml);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            return "That can't be read.";
        }
        List<String> wrong = new ArrayList<>();
        Moment read = read(y, null, wrong::add);
        if (!wrong.isEmpty()) {
            return wrong.get(0);
        }
        // A preview shows this title, whatever calm.yml does with the message. A tag is filled with its own name.
        Moment m = new Moment(read.title(), read.small(), read.times(), read.notes(), read.particle(), read.particles(), "", false, read.lastPitch(), read.rise(), read.at(), read.own());
        TagResolver named = TagResolver.resolver(List.of("player", "winner", "team", "theme", "game", "rule", "reason", "code", "others", "block").stream().map(n -> tag(n, n)).toList());
        if (seconds <= 0) {
            show(p, m, 0, 1, named, tag("seconds", 5));
            return null;
        }
        for (int left = Math.min(seconds, 30), after = 0; left > 0; left--, after += 20) {
            int now = left;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && (m.at().isEmpty() || m.at().contains(now))) {
                    List<Note> own = m.own().get(now);
                    show(p, own == null ? m : new Moment(m.title(), m.small(), m.times(), own, m.particle(), m.particles(), "", false, 0, 5, List.of(), Map.of()), 0,
                            own == null ? climb(m, now) : 1, named, tag("seconds", now));
                }
            }, Math.max(1, after));
        }
        return null;
    }

    // ---- Reading ----------------------------------------------------------------------------

    public static Map<String, Moment> from(Cfg c) {
        Map<String, Moment> out = new HashMap<>();
        for (String area : c.bundled().getKeys(false)) {
            ConfigurationSection shipped = c.bundled().getConfigurationSection(area);
            if (shipped == null) {
                continue;
            }
            for (String name : shipped.getKeys(false)) {
                ConfigurationSection usual = shipped.getConfigurationSection(name);
                if (usual != null) {
                    String key = area + "." + name;
                    out.put(key, read(c.user().getConfigurationSection(key), usual, w -> c.warn(key + ": " + w)));
                }
            }
        }
        return Map.copyOf(out);
    }

    /** A moment of the owner's file; what it does not say is as shipped. */
    static Moment read(ConfigurationSection own, ConfigurationSection usual, Consumer<String> warn) {
        // The sound, its volume and its pitch belong together: an own sound does not get the shipped one's pitch.
        List<Note> notes = own != null && own.isSet("sound") ? notes(own, "sound", warn) : usual != null ? notes(usual, "sound", warn) : List.of();
        if (own != null && !own.isSet("sound") && !notes.isEmpty() && (own.isSet("volume") || own.isSet("pitch"))) {
            Note n = notes.get(0);
            notes = List.of(new Note(n.key(), (float) number(own, null, "volume", n.volume(), 0, 10, warn), (float) number(own, null, "pitch", n.pitch(), 0.5, 2, warn), n.delayTicks()));
        }
        Map<Integer, List<Note>> each = new TreeMap<>();
        ConfigurationSection by = own != null && own.isSet("by-second") ? own.getConfigurationSection("by-second") : usual != null ? usual.getConfigurationSection("by-second") : null;
        if (by != null) {
            for (String second : by.getKeys(false)) {
                try {
                    each.put(Integer.parseInt(second), notes(by, second, warn));
                } catch (NumberFormatException e) {
                    warn.accept("by-second has \"" + second + "\", which is not a number of seconds. Skipped.");
                }
            }
        }
        Particle particle = null;
        String named = text(own, usual, "particle").trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
        if (!named.isEmpty()) {
            try {
                particle = Particle.valueOf(named.toUpperCase(Locale.ROOT));
                if (particle.getDataType() != Void.class) {
                    warn.accept("the particle " + named + " needs more than a name, so it can't be used here. No particles.");
                    particle = null;
                }
            } catch (IllegalArgumentException e) {
                warn.accept("there is no particle called " + named + ". No particles.");
            }
        }
        ConfigurationSection times = own != null && own.isSet("at-seconds") ? own : usual;
        List<Integer> at = times == null ? List.of() : times.getIntegerList("at-seconds").stream().filter(s -> s > 0).toList();
        return new Moment(text(own, usual, "title"), text(own, usual, "small"),
                times(number(own, usual, "fade-in", FADE_IN, 0, 30, warn), number(own, usual, "stay", STAY, 0, 60, warn), number(own, usual, "fade-out", FADE_OUT, 0, 30, warn)),
                notes, particle, (int) number(own, usual, "particles", 20, 0, 500, warn),
                text(null, usual, "message"), yes(own, usual, "message-is-title"),
                number(own, usual, "last-pitch", 0, 0, 2, warn), (int) number(own, usual, "rise-seconds", 5, 1, 60, warn), at, Map.copyOf(each));
    }

    private static Title.Times times(double in, double stay, double out) {
        return Title.Times.times(Duration.ofMillis(Math.round(in * 1000)), Duration.ofMillis(Math.round(stay * 1000)), Duration.ofMillis(Math.round(out * 1000)));
    }

    private static String text(ConfigurationSection own, ConfigurationSection usual, String key) {
        String v = own != null && own.isSet(key) ? own.getString(key) : usual != null ? usual.getString(key) : null;
        return v == null ? "" : v;
    }

    private static boolean yes(ConfigurationSection own, ConfigurationSection usual, String key) {
        return own != null && own.isSet(key) ? own.getBoolean(key) : usual != null && usual.getBoolean(key);
    }

    private static double number(ConfigurationSection own, ConfigurationSection usual, String key, double otherwise, double min, double max, Consumer<String> warn) {
        double shipped = usual != null && usual.isSet(key) ? usual.getDouble(key) : otherwise;
        if (own == null || !own.isSet(key)) {
            return shipped;
        }
        if (own.get(key) instanceof Number n && n.doubleValue() >= min && n.doubleValue() <= max) {
            return n.doubleValue();
        }
        warn.accept(key + " should be a number from " + plain(min) + " to " + plain(max) + ". Using " + plain(shipped) + ".");
        return shipped;
    }

    private static String plain(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** One sound by name (with the volume and pitch beside it), or a list of sounds with their own. */
    private static List<Note> notes(ConfigurationSection in, String key, Consumer<String> warn) {
        List<Note> out = new ArrayList<>();
        List<?> many = in.getList(key);
        if (many == null) {
            String one = in.getString(key, "");
            if (one != null && !one.isBlank()) {
                add(out, one, number(in, null, "volume", 1, 0, 10, warn), number(in, null, "pitch", 1, 0.5, 2, warn), 0, warn);
            }
            return List.copyOf(out);
        }
        for (Object each : many) {
            if (each instanceof Map<?, ?> m) {
                add(out, String.valueOf(m.get("sound")), within(m.get("volume"), 1, 0, 10), within(m.get("pitch"), 1, 0.5, 2), (int) within(m.get("delay-ticks"), 0, 0, 1200), warn);
            } else if (each != null) {
                add(out, String.valueOf(each), 1, 1, 0, warn);
            }
        }
        return List.copyOf(out);
    }

    private static double within(Object value, double otherwise, double min, double max) {
        return value instanceof Number n ? Math.clamp(n.doubleValue(), min, max) : otherwise;
    }

    private static void add(List<Note> out, String name, double volume, double pitch, int delay, Consumer<String> warn) {
        String k = name.trim().toLowerCase(Locale.ROOT);
        try {
            if (!k.isEmpty()) {
                out.add(new Note(Key.key(k.contains(":") ? k : "minecraft:" + k), (float) volume, (float) pitch, delay));
            }
        } catch (InvalidKeyException e) {
            warn.accept("\"" + name + "\" is not the name of a sound. Skipped.");
        }
    }
}
