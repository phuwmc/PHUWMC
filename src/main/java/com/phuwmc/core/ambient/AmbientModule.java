package com.phuwmc.core.ambient;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.sound.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Ambient sounds (ambient-sounds.yml): birds near a forest spawn, water by a fountain,
 * wind across a whole world... Each player hears them on their own timer, only while near
 * (or in the world), and only they hear their copy, so it costs almost nothing.
 */
public final class AmbientModule extends Module implements Listener {

    public record Settings(int checkTicks, List<AmbientSound> sounds) {
        static Settings from(Cfg c) {
            return new Settings(c.integer("check-interval-ticks", 1, 200), AmbientSound.readAll(c));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** player -> sound id -> when it next plays for them (0 = not near it). */
    private final Map<UUID, Map<String, Long>> next = new HashMap<>();

    public AmbientModule(PHUWMCCore plugin) {
        super(plugin, "ambient");
        this.file = new ConfigFile(plugin, "ambient-sounds.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        repeat(this::tick, 20, settings.checkTicks());
        plugin.getLogger().info("[Ambient] " + settings.sounds().stream().filter(AmbientSound::enabled).count() + " ambient sound(s).");
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        next.clear();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        next.clear();
    }

    public Settings settings() {
        return settings;
    }

    private static boolean timeMatches(World w, String time) {
        if (time.equals("any")) {
            return true;
        }
        long t = w.getTime() % 24000;
        boolean day = t < 12300 || t > 23850;
        return time.equals("day") == day;
    }

    private void tick() {
        Settings s = settings;
        if (s.sounds().isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        var random = ThreadLocalRandom.current();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Map<String, Long> mine = next.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
            World w = p.getWorld();
            java.util.List<String> regions = null; // WorldGuard regions the player is in, looked up once if needed
            for (AmbientSound a : s.sounds()) {
                boolean near = a.enabled() && w.getName().equalsIgnoreCase(a.world()) && timeMatches(w, a.time());
                if (near && a.region() != null) {
                    if (regions == null) {
                        regions = com.phuwmc.core.integrations.WorldGuardBridge.regionsAt(p.getLocation());
                    }
                    near = regions.stream().anyMatch(a.region()::equalsIgnoreCase);
                } else if (near && !a.everywhere()) {
                    near = p.getLocation().distanceSquared(new org.bukkit.Location(w, a.x(), a.y(), a.z())) <= a.range() * a.range();
                }
                if (!near) {
                    mine.remove(a.id());
                    continue;
                }
                Long due = mine.get(a.id());
                if (due == null) {
                    // Just arrived: the first one comes soon, at a random moment.
                    mine.put(a.id(), now + (long) (random.nextDouble() * Math.min(a.minMs(), 3000)));
                    continue;
                }
                if (now < due) {
                    continue;
                }
                AmbientSound.Choice c = a.pick(random);
                float pitch = c.minPitch() == c.maxPitch() ? c.minPitch()
                        : c.minPitch() + (float) random.nextDouble() * (c.maxPitch() - c.minPitch());
                Sound sound = Sound.sound(c.key(), a.source(), c.volume(), pitch);
                if (a.everywhere()) {
                    p.playSound(sound, Sound.Emitter.self());
                } else {
                    p.playSound(sound, a.x(), a.y(), a.z());
                }
                mine.put(a.id(), now + a.nextDelay(random));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        next.remove(event.getPlayer().getUniqueId());
    }
}
