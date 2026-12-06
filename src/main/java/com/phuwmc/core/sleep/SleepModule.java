package com.phuwmc.core.sleep;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.TimeSkipEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Multiplayer sleep (sleep.yml). Minecraft already has the rule for this
 * (playersSleepingPercentage), so beds, the sleep timer and waking up stay exactly vanilla:
 * PHUWMC sets the percentage in the Overworld worlds, leaves AFK and vanished players out of the
 * count, clears rain and thunder when the night is skipped, and tells players how many more
 * need to sleep. Players in other dimensions never count (Minecraft counts each world apart).
 */
public final class SleepModule extends Module implements Listener {

    public record Settings(List<String> worlds, int percentage, boolean ignoreAfk, boolean ignoreVanished, boolean clearWeather) {
        static Settings from(Cfg c) {
            return new Settings(c.user().getStringList("worlds").stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).toList(),
                    c.integer("percentage", 0, 100), c.bool("ignore-afk"), c.bool("ignore-vanished"), c.bool("clear-weather"));
        }
    }

    /** How many players count in a world, how many sleep, how many must. */
    public record Count(int eligible, int sleeping, int needed) {
        public int more() {
            return Math.max(0, needed - sleeping);
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** The percentage each world had before PHUWMC changed it, to put back when switched off. */
    private final Map<UUID, Integer> before = new HashMap<>();
    /** Players PHUWMC marked "not counted" (so it only ever clears its own marks). */
    private final Set<UUID> ignoredByUs = new HashSet<>();

    public SleepModule(PHUWMCCore plugin) {
        super(plugin, "sleep");
        this.file = new ConfigFile(plugin, "sleep.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        applyRule();
        listen(this);
        repeat(this::updateIgnored, 20, 20);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        restoreRule();
        applyRule();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        restoreRule();
        for (UUID id : ignoredByUs) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                p.setSleepingIgnored(false);
            }
        }
        ignoredByUs.clear();
    }

    public Settings settings() {
        return settings;
    }

    /** The worlds multiplayer sleep applies to: those listed, or every Overworld-type world. */
    public boolean applies(World w) {
        Settings s = settings;
        return s.worlds().isEmpty() ? w.getEnvironment() == World.Environment.NORMAL : s.worlds().contains(w.getName().toLowerCase(Locale.ROOT));
    }

    private void applyRule() {
        for (World w : plugin.getServer().getWorlds()) {
            if (!applies(w)) {
                continue;
            }
            Integer old = w.getGameRuleValue(org.bukkit.GameRules.PLAYERS_SLEEPING_PERCENTAGE);
            before.putIfAbsent(w.getUID(), old == null ? 100 : old);
            w.setGameRule(org.bukkit.GameRules.PLAYERS_SLEEPING_PERCENTAGE, settings.percentage());
        }
        plugin.getLogger().info("[Sleep] " + settings.percentage() + "% of players in the Overworld need to sleep to skip the night.");
    }

    private void restoreRule() {
        for (var e : before.entrySet()) {
            World w = plugin.getServer().getWorld(e.getKey());
            if (w != null) {
                w.setGameRule(org.bukkit.GameRules.PLAYERS_SLEEPING_PERCENTAGE, e.getValue());
            }
        }
        before.clear();
    }

    /** AFK and vanished players don't count towards (or against) skipping the night. */
    private void updateIgnored() {
        Settings s = settings;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boolean ignore = (s.ignoreAfk() && plugin.isAfk(p.getUniqueId())) || (s.ignoreVanished() && plugin.isVanished(p));
            UUID id = p.getUniqueId();
            if (ignore && !p.isSleepingIgnored()) {
                p.setSleepingIgnored(true);
                ignoredByUs.add(id);
            } else if (!ignore && ignoredByUs.remove(id)) {
                p.setSleepingIgnored(false);
            }
        }
    }

    /** Counts the way Minecraft does: everyone in the world except spectators and players not counted. */
    public Count count(World w) {
        int eligible = 0, sleeping = 0;
        for (Player p : w.getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR || p.isSleepingIgnored()) {
                continue;
            }
            eligible++;
            if (p.isSleeping()) {
                sleeping++;
            }
        }
        int needed = Math.max(1, (int) Math.ceil(eligible * settings.percentage() / 100.0));
        return new Count(eligible, sleeping, needed);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent event) {
        if (event.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK || !applies(event.getPlayer().getWorld())) {
            return;
        }
        Player sleeper = event.getPlayer();
        // A tick later the player is asleep and counted.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!sleeper.isOnline() || !sleeper.isSleeping()) {
                return;
            }
            World w = sleeper.getWorld();
            Count c = count(w);
            String key = c.more() == 0 ? "sleep.enough" : "sleep.progress";
            for (Player p : w.getPlayers()) {
                plugin.messages().send(p, key, Placeholder.unparsed("player", sleeper.getName()),
                        Placeholder.unparsed("sleeping", String.valueOf(c.sleeping())),
                        Placeholder.unparsed("needed", String.valueOf(c.needed())),
                        Placeholder.unparsed("more", String.valueOf(c.more())),
                        Placeholder.unparsed("percentage", String.valueOf(settings.percentage())));
            }
            plugin.getLogger().info("[Sleep] " + sleeper.getName() + " is sleeping in " + w.getName() + ": " + c.sleeping() + " of "
                    + c.needed() + " needed (" + c.eligible() + " counted).");
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSkip(TimeSkipEvent event) {
        World w = event.getWorld();
        if (event.getSkipReason() != TimeSkipEvent.SkipReason.NIGHT_SKIP || !applies(w)) {
            return;
        }
        boolean weather = w.hasStorm() || w.isThundering();
        if (settings.clearWeather() && weather) {
            w.setStorm(false);
            w.setThundering(false);
        }
        Count c = count(w);
        plugin.getLogger().info("[Sleep] The night was skipped in " + w.getName() + " (" + c.sleeping() + " of " + c.eligible()
                + " sleeping)" + (settings.clearWeather() && weather ? "; rain and thunder cleared." : "."));
        for (Player p : w.getPlayers()) {
            plugin.messages().send(p, settings.clearWeather() && weather ? "sleep.skipped-weather" : "sleep.skipped");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        if (ignoredByUs.remove(event.getPlayer().getUniqueId())) {
            event.getPlayer().setSleepingIgnored(false);
        }
    }
}
