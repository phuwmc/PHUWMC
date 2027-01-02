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
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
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
 * from the landing. Players in a match are left alone (a plate in an arena is just a plate);
 * who waits for a game, or only stands in a world with arenas, is launched.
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

        static Material material(Cfg c, String path, Material fallback) {
            String name = c.string(path).trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isBlock()) {
                c.warn(path + ": \"" + name + "\" is not a block." + (fallback == null ? " Ignored." : " Using " + fallback.name().toLowerCase(Locale.ROOT) + "."));
                return fallback;
            }
            return m;
        }

        static Color parseColor(String hex) {
            try {
                String h = hex.trim().replace("#", "");
                return Color.fromRGB(Integer.parseInt(h, 16));
            } catch (Exception e) {
                return Color.WHITE;
            }
        }
    }

    /**
     * Slime blocks that launch straight up (launchpads.yml, slime). up: upward speed; particles rise
     * from every slime block PHUWMC knows of (placed by a player, or stepped on once).
     */
    public record Slime(boolean enabled, Material block, double up, boolean sneakStands, int cooldownTicks,
                        boolean particles, Particle particle, Object particleData, int count, double spread, int everyTicks, int range) {

        static Slime from(Cfg c) {
            Material block = Settings.material(c, "slime.block", Material.SLIME_BLOCK);
            Particle particle = Particle.HAPPY_VILLAGER;
            Object data = null;
            String pname = c.string("slime.particles.particle").trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
            Particle found = pname.isEmpty() ? null : Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(pname));
            Color color = Settings.parseColor(c.string("slime.particles.color"));
            if (found == null) {
                c.warn("slime.particles.particle: \"" + pname + "\" is not a particle. Using happy_villager.");
            } else if (found.getDataType() == Void.class) {
                particle = found;
            } else if (found.getDataType() == Particle.DustOptions.class) {
                particle = found;
                data = new Particle.DustOptions(color, 1.2f);
            } else if (found.getDataType() == Color.class) {
                particle = found;
                data = color;
            } else {
                c.warn("slime.particles.particle: \"" + pname + "\" needs extra data PHUWMC can't give it. Using happy_villager.");
            }
            return new Slime(c.bool("slime.enabled"), block, c.decimal("slime.up", 0.1, 10.0), c.bool("slime.sneak-to-stand"),
                    c.integer("slime.cooldown-ticks", 0, 200), c.bool("slime.particles.enabled"), particle, data,
                    c.integer("slime.particles.count", 1, 50), c.decimal("slime.particles.spread", 0.0, 2.0),
                    c.integer("slime.particles.every-ticks", 1, 200), c.integer("slime.particles.range", 4, 128));
        }

        /** About how many blocks high a launch at this speed goes (Minecraft's gravity and drag). */
        public static double height(double up) {
            double y = 0, v = up;
            while (v > 0) {
                y += v;
                v = (v - 0.08) * 0.98;
            }
            return y;
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private volatile Slime slime;
    /** Slime blocks that show particles: "world,x,y,z". Kept in data/slime-pads.yml. */
    private final Set<String> pads = new HashSet<>();
    private boolean padsDirty;
    private int padTicks;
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
        SlimeSectionUpgrade.addSlimeSection(plugin, file);
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        ConfigFile.Loaded<Slime> slimeLoaded = file.load(Slime::from);
        slime = slimeLoaded.value() != null ? slimeLoaded.value() : file.loadBundled(Slime::from);
        loadPads();
        listen(this);
        repeat(this::padTick, 20, 1);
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
        ConfigFile.Loaded<Slime> slimeLoaded = file.load(Slime::from);
        if (slimeLoaded.value() != null) {
            slime = slimeLoaded.value();
        }
        told();
        return loaded.result();
    }

    private void told() {
        Settings s = settings;
        plugin.getLogger().info("[Launch pads] " + s.plate().name().toLowerCase(Locale.ROOT) + (s.below() == null ? "" : " on " + s.below().name().toLowerCase(Locale.ROOT))
                + " launches players (forward " + s.forward() + ", up " + s.up() + ", trail " + (s.trail() ? s.particle().getKey().getKey() : "off") + ").");
        Slime sl = slime;
        if (sl != null && sl.enabled()) {
            plugin.getLogger().info("[Launch pads] " + sl.block().name().toLowerCase(Locale.ROOT) + " launches players straight up (up " + sl.up()
                    + ", about " + Math.round(Slime.height(sl.up())) + " blocks), " + pads.size() + " with particles.");
        }
    }

    // ---- Slime blocks ---------------------------------------------------------------------------

    private java.io.File padsFile() {
        return new java.io.File(plugin.getDataFolder(), "data/slime-pads.yml");
    }

    private void loadPads() {
        pads.clear();
        java.io.File f = padsFile();
        if (f.isFile()) {
            pads.addAll(org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(f).getStringList("pads"));
        }
    }

    private void savePads() {
        padsDirty = false;
        org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
        y.options().setHeader(List.of("Slime blocks that launch players and show particles (launchpads.yml, slime).",
                "Kept by PHUWMC: a block is added when it is placed or first stepped on, and removed when it is gone."));
        y.set("pads", new java.util.ArrayList<>(new java.util.TreeSet<>(pads)));
        try {
            padsFile().getParentFile().mkdirs();
            y.save(padsFile());
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("[Launch pads] Could not save data/slime-pads.yml: " + e.getMessage());
        }
    }

    private static String padKey(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean allowed(Player p) {
        Settings s = settings;
        if (!s.worlds().isEmpty() && !s.worlds().contains(p.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        return !(s.skipMinigames() && plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().inMatch(p));
    }

    /** Standing on (or landing on) a slime block launches straight up. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlime(PlayerMoveEvent event) {
        Slime sl = slime;
        if (sl == null || !sl.enabled()) {
            return;
        }
        Location to = event.getTo();
        Location from = event.getFrom();
        // Only when something about the place changed, and never on the way up.
        if (to.getY() > from.getY() + 1.0E-3 || to.getX() == from.getX() && to.getY() == from.getY() && to.getZ() == from.getZ()) {
            return;
        }
        Player p = event.getPlayer();
        Block below = to.clone().subtract(0, 0.15, 0).getBlock();
        if (below.getType() != sl.block() || p.getGameMode() == GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p) || p.isFlying() || p.isGliding() || p.isInsideVehicle()
                || sl.sneakStands() && p.isSneaking()) {
            return;
        }
        Settings s = settings;
        if (!s.permission().isEmpty() && !p.hasPermission(s.permission()) || !allowed(p)) {
            return;
        }
        // A launch plate sitting on the slime block: the plate launches (forward and up), not the slime under it.
        if (to.getBlock().getType() == s.plate() || below.getRelative(0, 1, 0).getType() == s.plate()) {
            return;
        }
        // The server's own tick count: a world's time stands still with the daylight cycle off (a lobby), and a
        // cooldown counted in it never ends.
        long now = org.bukkit.Bukkit.getCurrentTick();
        Long last = lastLaunch.get(p.getUniqueId());
        // Never in the same moment as a plate launch either (2 ticks), whatever the cooldown.
        if (last != null && now - last >= 0 && now - last < Math.max(2, sl.cooldownTicks())) {
            return;
        }
        lastLaunch.put(p.getUniqueId(), now);
        // A slime block someone uses shows particles from now on (one built with WorldEdit, say).
        if (pads.add(padKey(below))) {
            padsDirty = true;
        }
        launch(p, s, 0, sl.up());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlimePlace(BlockPlaceEvent event) {
        Slime sl = slime;
        if (sl != null && sl.enabled() && event.getBlockPlaced().getType() == sl.block() && allowed(event.getPlayer())
                && pads.add(padKey(event.getBlockPlaced()))) {
            padsDirty = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlimeBreak(BlockBreakEvent event) {
        if (pads.remove(padKey(event.getBlock()))) {
            padsDirty = true;
        }
    }

    /** Every tick: particles over the slime blocks near players (every-ticks), and the list saved when it changed. */
    private void padTick() {
        padTicks++;
        Slime sl = slime;
        if (padsDirty && padTicks % 100 == 0) {
            savePads();
        }
        if (sl == null || !sl.enabled() || !sl.particles() || pads.isEmpty() || padTicks % sl.everyTicks() != 0) {
            return;
        }
        double range = (double) sl.range() * sl.range();
        java.util.List<String> gone = null;
        for (String key : pads) {
            String[] k = key.split(",");
            org.bukkit.World w = k.length == 4 ? plugin.getServer().getWorld(k[0]) : null;
            if (w == null) {
                continue;
            }
            int x, y, z;
            try {
                x = Integer.parseInt(k[1]);
                y = Integer.parseInt(k[2]);
                z = Integer.parseInt(k[3]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Location at = new Location(w, x + 0.5, y + 1.15, z + 0.5);
            boolean seen = false;
            for (Player p : w.getPlayers()) {
                if (p.getLocation().distanceSquared(at) <= range) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                continue;
            }
            if (w.getBlockAt(x, y, z).getType() != sl.block()) {
                if (gone == null) {
                    gone = new java.util.ArrayList<>();
                }
                gone.add(key);
                continue;
            }
            w.spawnParticle(sl.particle(), at, sl.count(), Math.max(0.3, sl.spread()), sl.spread(), Math.max(0.3, sl.spread()), 0.0, sl.particleData());
        }
        if (gone != null) {
            pads.removeAll(gone);
            padsDirty = true;
        }
    }

    @Override
    protected void onDisable() {
        if (padsDirty) {
            savePads();
        }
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
        if (p.getGameMode() == GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p) || !s.permission().isEmpty() && !p.hasPermission(s.permission())) {
            return;
        }
        if (s.skipMinigames() && plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().inMatch(p)) {
            return;
        }
        // The server's own tick count: a world's time stands still with the daylight cycle off (a lobby), and a
        // cooldown counted in it never ends.
        long now = org.bukkit.Bukkit.getCurrentTick();
        Long last = lastLaunch.get(p.getUniqueId());
        if (last != null && now - last < s.cooldownTicks()) {
            return;
        }
        lastLaunch.put(p.getUniqueId(), now);
        launch(p, s);
    }

    /** Throws the player: forward the way they look (flat), and up. */
    public void launch(Player p, Settings s) {
        launch(p, s, s.forward(), s.up());
    }

    /** Throws the player with this much speed forward (0 = straight up) and up; sound, trail and landing as in the settings. */
    public void launch(Player p, Settings s, double forward, double up) {
        Vector look = p.getLocation().getDirection().setY(0);
        if (look.lengthSquared() < 1.0E-4 || forward <= 0) {
            look = new Vector(0, 0, 0);
        } else {
            look.normalize().multiply(forward);
        }
        p.setVelocity(look.setY(up));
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
