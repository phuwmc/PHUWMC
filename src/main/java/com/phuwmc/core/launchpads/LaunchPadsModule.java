package com.phuwmc.core.launchpads;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Launch pads (launchpads.yml): stepping on a gold pressure plate (or the plate set in the file)
 * throws the player forward, the way they are looking, and up. A sound plays where they took off
 * and a small trail of particles follows them through the air until they land. No fall damage
 * from the landing. Players in a minigame are left alone (a plate in an arena is just a plate).
 */
public final class LaunchPadsModule extends Module implements Listener {

    public record Settings(Material plate, Material below, List<String> worlds, double forward, double up, int cooldownTicks,
                           boolean noFallDamage, boolean skipMinigames, String permission,
                           String sound, float volume, float pitch,
                           boolean trail, Particle particle, Object particleData, int count, double spread, int everyTicks,
                           int maxTicks) {

        static Settings from(Cfg c) {
            Material plate = material(c, "plate", Material.LIGHT_WEIGHTED_PRESSURE_PLATE);
            String belowName = c.string("block-below").trim();
            Material below = belowName.isEmpty() ? null : material(c, "block-below", null);
            Particle particle = Particle.CLOUD;
            Object data = null;
            String pname = c.string("trail.particle").trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
            Particle found = Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(pname));
            Color color = parseColor(c.string("trail.color"));
            if (found == null) {
                c.warn("trail.particle: \"" + pname + "\" is not a particle. Using cloud.");
            } else if (found.getDataType() == Void.class) {
                particle = found;
            } else if (found.getDataType() == Particle.DustOptions.class) {
                particle = found;
                data = new Particle.DustOptions(color, 1.2f);
            } else if (found.getDataType() == Color.class) {
                particle = found;
                data = color;
            } else {
                c.warn("trail.particle: \"" + pname + "\" needs extra data PHUWMC can't give it. Using cloud.");
            }
            return new Settings(plate, below,
                    c.user().getStringList("worlds").stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).toList(),
                    c.decimal("power.forward", 0.0, 10.0), c.decimal("power.up", 0.0, 10.0),
                    c.integer("cooldown-ticks", 0, 200), c.bool("no-fall-damage"), c.bool("skip-in-minigames"),
                    c.string("permission").trim(),
                    c.string("sound.sound").trim(), (float) c.decimal("sound.volume", 0.0, 10.0), (float) c.decimal("sound.pitch", 0.5, 2.0),
                    c.bool("trail.enabled"), particle, data, c.integer("trail.count", 1, 50), c.decimal("trail.spread", 0.0, 2.0),
                    c.integer("trail.every-ticks", 1, 20), c.integer("trail.max-seconds", 1, 30) * 20);
        }

        private static Material material(Cfg c, String path, Material fallback) {
            String name = c.string(path).trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isBlock()) {
                c.warn(path + ": \"" + name + "\" is not a block." + (fallback == null ? " Ignored." : " Using " + fallback.name().toLowerCase(Locale.ROOT) + "."));
                return fallback;
            }
            return m;
        }

        private static Color parseColor(String hex) {
            try {
                String h = hex.trim().replace("#", "");
                return Color.fromRGB(Integer.parseInt(h, 16));
            } catch (Exception e) {
                return Color.WHITE;
            }
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** Players in the air from a pad: their trail, and whether the landing is forgiven. */
    private final Map<UUID, BukkitTask> flying = new HashMap<>();
    private final Set<UUID> safeLanding = new HashSet<>();
    private final Map<UUID, Long> lastLaunch = new HashMap<>();

    public LaunchPadsModule(PHUWMCCore plugin) {
        super(plugin, "launchpads");
        this.file = new ConfigFile(plugin, "launchpads.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        told();
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        told();
        return loaded.result();
    }

    private void told() {
        Settings s = settings;
        plugin.getLogger().info("[Launch pads] " + s.plate().name().toLowerCase(Locale.ROOT) + (s.below() == null ? "" : " on " + s.below().name().toLowerCase(Locale.ROOT))
                + " launches players (forward " + s.forward() + ", up " + s.up() + ", trail " + (s.trail() ? s.particle().getKey().getKey() : "off") + ").");
    }

    @Override
    protected void onDisable() {
        flying.values().forEach(BukkitTask::cancel);
        flying.clear();
        safeLanding.clear();
        lastLaunch.clear();
    }

    public Settings settings() {
        return settings;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStep(PlayerInteractEvent event) {
        if (event.getAction() != Action.PHYSICAL || event.getClickedBlock() == null) {
            return;
        }
        Settings s = settings;
        Block plate = event.getClickedBlock();
        if (plate.getType() != s.plate()) {
            return;
        }
        if (s.below() != null && plate.getRelative(0, -1, 0).getType() != s.below()) {
            return;
        }
        Player p = event.getPlayer();
        if (!s.worlds().isEmpty() && !s.worlds().contains(p.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return;
        }
        if (p.getGameMode() == GameMode.SPECTATOR || !s.permission().isEmpty() && !p.hasPermission(s.permission())) {
            return;
        }
        if (s.skipMinigames() && plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().owns(p)) {
            return;
        }
        long now = p.getWorld().getFullTime();
        Long last = lastLaunch.get(p.getUniqueId());
        if (last != null && now - last < s.cooldownTicks()) {
            return;
        }
        lastLaunch.put(p.getUniqueId(), now);
        launch(p, s);
    }

    /** Throws the player: forward the way they look (flat), and up. */
    public void launch(Player p, Settings s) {
        Vector look = p.getLocation().getDirection().setY(0);
        if (look.lengthSquared() < 1.0E-4) {
            look = new Vector(0, 0, 0);
        } else {
            look.normalize().multiply(s.forward());
        }
        p.setVelocity(look.setY(s.up()));
        p.setFallDistance(0f);
        if (!s.sound().isEmpty()) {
            // Heard by everyone nearby, from the pad.
            p.getWorld().playSound(p.getLocation(), s.sound().toLowerCase(Locale.ROOT), SoundCategory.PLAYERS, s.volume(), s.pitch());
        }
        if (s.noFallDamage()) {
            safeLanding.add(p.getUniqueId());
        }
        BukkitTask old = flying.remove(p.getUniqueId());
        if (old != null) {
            old.cancel();
        }
        UUID id = p.getUniqueId();
        int[] ticks = {0};
        BukkitTask task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Player q = plugin.getServer().getPlayer(id);
            ticks[0]++;
            // Landed (after leaving the plate), gone, or flying too long: stop.
            boolean landed = q != null && ticks[0] > 4 && (q.isOnGround() || q.isInWater() || q.isGliding() || q.isFlying());
            if (q == null || !q.isOnline() || landed || ticks[0] > s.maxTicks()) {
                BukkitTask t = flying.remove(id);
                if (t != null) {
                    t.cancel();
                }
                if (q != null && landed && !q.isGliding()) {
                    // keep the landing safe a moment longer: the fall damage comes the same tick
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> safeLanding.remove(id), 2);
                } else if (q == null || ticks[0] > s.maxTicks()) {
                    safeLanding.remove(id);
                }
                return;
            }
            if (s.trail() && ticks[0] % s.everyTicks() == 0) {
                Location at = q.getLocation().add(0, 0.2, 0);
                q.getWorld().spawnParticle(s.particle(), at, s.count(), s.spread(), s.spread(), s.spread(), 0.0, s.particleData());
            }
        }, 1, 1);
        flying.put(id, task);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && event.getEntity() instanceof Player p
                && safeLanding.remove(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        BukkitTask t = flying.remove(id);
        if (t != null) {
            t.cancel();
        }
        safeLanding.remove(id);
        lastLaunch.remove(id);
    }
}
