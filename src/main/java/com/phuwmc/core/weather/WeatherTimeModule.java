package com.phuwmc.core.weather;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.event.world.WorldLoadEvent;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Weather and time (weather-time.yml, /setweather, /settime): by default the weather stays clear and
 * the time stays at noon on every world; only an admin changes them. "cycle" gives Minecraft's own back.
 */
public final class WeatherTimeModule extends Module implements Listener {

    public static final String ADMIN = "phuwmc.weathertime.admin";
    public static final java.util.List<String> WEATHERS = java.util.List.of("clear", "rain", "thunder", "cycle");

    /** -1 = cycle. worldTimes: weather-time.yml world-times, a world's own fixed time (full time, so it can be above 23999). */
    record Settings(String weather, long time, Map<String, Long> worldTimes) {

        Settings(String weather, long time) {
            this(weather, time, Map.of());
        }
    }

    private final ConfigFile file;
    private Settings settings;
    /** True while PHUWMC itself changes the weather, so its own change isn't cancelled. */
    private boolean changing;
    private final Map<UUID, Boolean[]> before = new HashMap<>();

    public WeatherTimeModule(PHUWMCCore plugin) {
        super(plugin, "weathertime");
        this.file = new ConfigFile(plugin, "weather-time.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        applyAll();
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        applyAll();
        return r;
    }

    @Override
    protected void onDisable() {
        // Give the worlds their own day/night and weather rules back.
        for (var e : before.entrySet()) {
            World w = plugin.getServer().getWorld(e.getKey());
            if (w != null) {
                setRule(w, timeRule(), e.getValue()[0]);
                setRule(w, weatherRule(), e.getValue()[1]);
            }
        }
        before.clear();
    }

    private ReloadResult load() {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("weather-time.yml could not be read: " + e.getMessage());
            if (settings == null) {
                settings = new Settings("clear", 6000);
            }
            return ReloadResult.WARNINGS;
        }
        ReloadResult result = ReloadResult.SUCCESS;
        String weather = user.getString("weather", "clear").trim().toLowerCase(Locale.ROOT);
        if (!WEATHERS.contains(weather)) {
            plugin.getLogger().warning("weather-time.yml: weather should be clear, rain, thunder or cycle. Using clear.");
            weather = "clear";
            result = ReloadResult.WARNINGS;
        }
        Long time = parseTime(user.getString("time", "6000"));
        if (time == null) {
            plugin.getLogger().warning("weather-time.yml: time should be 0 to 23999, or cycle. Using 6000 (noon).");
            time = 6000L;
            result = ReloadResult.WARNINGS;
        }
        Map<String, Long> worldTimes = new HashMap<>();
        var section = user.isConfigurationSection("world-times") ? user.getConfigurationSection("world-times")
                : file.bundled().getConfigurationSection("world-times");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                Long t = parseWorldTime(section.getString(name, ""));
                if (t == null) {
                    plugin.getLogger().warning("weather-time.yml: world-times." + name + " should be a time in ticks (e.g. 179900), a name like noon, or cycle. Skipped.");
                    result = ReloadResult.WARNINGS;
                } else {
                    worldTimes.put(name, t);
                }
            }
        }
        settings = new Settings(weather, time, Map.copyOf(worldTimes));
        plugin.getLogger().info("[Weather and time] Weather: " + weather + ", time: " + (time < 0 ? "cycle" : time) + "."
                + (worldTimes.isEmpty() ? "" : " Own times: " + worldTimes + "."));
        return result;
    }

    /** 0..23999, a name (day, noon, night, midnight, sunrise, sunset), cycle (-1), or null when it's none of those. */
    public static Long parseTime(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "cycle" -> -1L;
            case "day", "morning" -> 1000L;
            case "noon" -> 6000L;
            case "sunset", "evening" -> 12000L;
            case "night" -> 13000L;
            case "midnight" -> 18000L;
            case "sunrise", "dawn" -> 23000L;
            default -> {
                try {
                    long t = Long.parseLong(s);
                    yield t >= 0 && t < 24000 ? t : null;
                } catch (NumberFormatException e) {
                    yield null;
                }
            }
        };
    }

    /** A world-times value: any tick count 0 and up (like /time set, so 179900 also sets the moon phase), a name, or cycle. */
    public static Long parseWorldTime(String raw) {
        String s = raw == null ? "" : raw.trim();
        try {
            long t = Long.parseLong(s);
            return t >= 0 ? t : null;
        } catch (NumberFormatException e) {
            return parseTime(s);
        }
    }

    public String weather() {
        return settings.weather();
    }

    public long time() {
        return settings.time();
    }

    /** Sets and saves the weather (clear, rain, thunder or cycle). */
    public void setWeather(String weather) throws IOException {
        settings = new Settings(weather, settings.time(), settings.worldTimes());
        save();
        applyAll();
    }

    /** Sets and saves the time (0..23999, or -1 for cycle). */
    public void setTime(long time) throws IOException {
        settings = new Settings(settings.weather(), time, settings.worldTimes());
        save();
        applyAll();
    }

    private void save() throws IOException {
        YamlConfiguration y;
        try {
            y = file.loadUser();
        } catch (InvalidConfigurationException e) {
            throw new IOException("weather-time.yml has a YAML error: " + e.getMessage());
        }
        y.set("weather", settings.weather());
        y.set("time", settings.time() < 0 ? "cycle" : (Object) settings.time());
        com.phuwmc.core.core.AsyncWriter.atomicWrite(file.file().toPath(), y.saveToString());
    }

    private void applyAll() {
        for (World w : plugin.getServer().getWorlds()) {
            apply(w);
        }
    }

    /** The Nether and the End have no clock (and no weather): those just keep their own. */
    private void apply(World w) {
        try {
            applyTo(w);
        } catch (RuntimeException e) {
            plugin.getLogger().fine("[Weather and time] " + w.getName() + " keeps its own weather and time: " + e.getMessage());
        }
    }

    private void applyTo(World w) {
        Settings s = settings;
        GameRule<Boolean> timeRule = timeRule(), weatherRule = weatherRule();
        before.computeIfAbsent(w.getUID(), id -> new Boolean[]{timeRule == null ? null : w.getGameRuleValue(timeRule),
                weatherRule == null ? null : w.getGameRuleValue(weatherRule)});
        Long own = s.worldTimes().get(w.getName());
        long time = own != null ? own : s.time();
        boolean cycleTime = time < 0, cycleWeather = s.weather().equals("cycle");
        // A world whose time or weather was set in /worlds keeps it (world-times here still wins for time).
        boolean timeFromWorlds = own == null && setInWorlds(w, "time"), weatherFromWorlds = setInWorlds(w, "weather");
        if (!timeFromWorlds) {
            setRule(w, timeRule, cycleTime);
        }
        if (!weatherFromWorlds) {
            setRule(w, weatherRule, cycleWeather);
        }
        if (!cycleTime && !timeFromWorlds) {
            if (own != null) {
                // Like /time set: the full time, so the day number (and the moon phase) is kept too.
                w.setFullTime(time);
            } else {
                w.setTime(time);
            }
        }
        if (!cycleWeather && !weatherFromWorlds) {
            changing = true;
            try {
                boolean wet = !s.weather().equals("clear");
                w.setStorm(wet);
                w.setThundering(s.weather().equals("thunder"));
                if (wet) {
                    w.setWeatherDuration(Integer.MAX_VALUE / 2);
                    w.setThunderDuration(Integer.MAX_VALUE / 2);
                } else {
                    w.setClearWeatherDuration(Integer.MAX_VALUE / 2);
                }
            } finally {
                changing = false;
            }
        }
    }

    /** Whether /worlds (worlds.yml) has its own time or weather for this world. */
    private boolean setInWorlds(World w, String what) {
        var worlds = plugin.worlds();
        if (worlds == null || !worlds.isEnabled()) {
            return false;
        }
        var e = worlds.entry(w.getName());
        return e != null && !(what.equals("time") ? e.time() : e.weather()).isEmpty();
    }

    /** Whether weather-time.yml world-times gives this world its own time (then /worlds can't change it). */
    public boolean hasOwnTime(String world) {
        return settings != null && settings.worldTimes().containsKey(world);
    }

    private static void setRule(World w, GameRule<Boolean> rule, Boolean value) {
        if (rule != null && value != null) {
            w.setGameRule(rule, value);
        }
    }

    /** Day/night's game rule: advance_time since Minecraft renamed its rules (do_daylight_cycle before). */
    private static GameRule<Boolean> timeRule() {
        return rule("ADVANCE_TIME", "DO_DAYLIGHT_CYCLE");
    }

    private static GameRule<Boolean> weatherRule() {
        return rule("ADVANCE_WEATHER", "DO_WEATHER_CYCLE");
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

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        apply(event.getWorld());
    }

    @EventHandler(ignoreCancelled = true)
    public void onWeather(WeatherChangeEvent event) {
        if (!changing && !settings.weather().equals("cycle") && !setInWorlds(event.getWorld(), "weather")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onThunder(ThunderChangeEvent event) {
        if (!changing && !settings.weather().equals("cycle") && !setInWorlds(event.getWorld(), "weather")) {
            event.setCancelled(true);
        }
    }
}
