package com.phuwmc.core.spawn;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.io.IOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Spawn points, join/quit messages, welcome messages, spawn protection,
 * server info and the player visibility toggle (/rules is in the verification module).
 */
public final class SpawnModule extends Module implements Listener {

    public static final String BYPASS = "phuwmc.spawn.bypass";
    public static final String VISIBILITY_EXEMPT = "phuwmc.hideplayers.exempt";

    public record Settings(
            boolean teleportOnFirstJoin, boolean teleportOnEveryJoin, int joinDelayTicks,
            boolean teleportOnRespawn, boolean perWorld, int spread,
            String joinMode, String joinMessage, String firstJoinMessage, String quitMode, String quitMessage,
            boolean welcomeEnabled, int welcomeDelayTicks, List<String> welcomeLines, List<String> firstJoinLines,
            boolean titleEnabled, String title, String subtitle, int fadeIn, int stay, int fadeOut,
            boolean protection, int radius, boolean preventBreak, boolean preventPlace, boolean preventInteract,
            boolean preventPvp, boolean preventFall, boolean preventAllDamage, boolean preventHunger,
            boolean preventExplosions, boolean voidTeleport, boolean worldGuardDecides,
            boolean visibilityEnabled,
            boolean infoEnabled, List<String> info,
            boolean joinSoundsEnabled, List<Sounds.Entry> joinSounds, List<Sounds.Entry> firstJoinSounds,
            List<Sounds.Entry> othersHear, Map<String, List<Sounds.Entry>> rankSounds
    ) {
        static Settings from(Cfg c) {
            return new Settings(
                    c.bool("teleport.on-first-join"), c.bool("teleport.on-every-join"),
                    c.integer("teleport.join-delay-ticks", 0, 1200), c.bool("teleport.on-respawn"),
                    c.bool("teleport.per-world-spawns"), c.integer("teleport.spread-radius", 0, 5),
                    c.choice("join-messages.mode", "custom", "vanilla", "none"),
                    c.string("join-messages.join"), c.string("join-messages.first-join"),
                    c.choice("quit-messages.mode", "custom", "vanilla", "none"),
                    c.string("quit-messages.quit"),
                    c.bool("welcome.enabled"), c.integer("welcome.delay-ticks", 0, 1200),
                    c.lines("welcome.lines"), c.lines("welcome.first-join-lines"),
                    c.bool("welcome.title.enabled"), c.string("welcome.title.title"), c.string("welcome.title.subtitle"),
                    c.integer("welcome.title.fade-in-ticks", 0, 200), c.integer("welcome.title.stay-ticks", 0, 600),
                    c.integer("welcome.title.fade-out-ticks", 0, 200),
                    c.bool("protection.enabled"), c.integer("protection.radius", 1, 10000),
                    c.bool("protection.prevent-block-break"), c.bool("protection.prevent-block-place"),
                    c.bool("protection.prevent-interaction"), c.bool("protection.prevent-pvp"),
                    c.bool("protection.prevent-fall-damage"), c.bool("protection.prevent-all-damage"),
                    c.bool("protection.prevent-hunger"), c.bool("protection.prevent-explosions"),
                    c.bool("protection.void-teleport"), c.bool("protection.worldguard-regions-decide"),
                    c.bool("player-visibility.enabled"),
                    c.bool("server-info.enabled"), c.lines("server-info.lines"),
                    c.bool("join-sounds.enabled"), Sounds.parse(c, "join-sounds.joining-player"),
                    Sounds.parse(c, "join-sounds.first-join"), Sounds.parse(c, "join-sounds.everyone-else"),
                    rankSounds(c));
        }

        /** join-sounds.by-rank.<rank>: what everyone else hears when a player of that rank joins. */
        private static Map<String, List<Sounds.Entry>> rankSounds(Cfg c) {
            Map<String, List<Sounds.Entry>> out = new java.util.HashMap<>();
            var section = c.user().getConfigurationSection("join-sounds.by-rank");
            if (section != null) {
                for (String rank : section.getKeys(false)) {
                    out.put(rank.toLowerCase(java.util.Locale.ROOT), Sounds.parse(c, "join-sounds.by-rank." + rank));
                }
            }
            return Map.copyOf(out);
        }
    }

    private final ConfigFile file;
    private Settings settings;
    private SpawnStore store;
    /** Players who have hidden everyone else with /hideplayers. Reset when they leave or join. */
    private final HidePlayersState hidingOthers = new HidePlayersState();

    public SpawnModule(PHUWMCCore plugin) {
        super(plugin, "spawn");
        this.file = new ConfigFile(plugin, "spawn.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        store = new SpawnStore(plugin.getDataFolder().toPath().resolve("data").resolve("spawns.yml"), plugin.writer());
        try {
            store.load();
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not load data/spawns.yml. The file has NOT been changed."
                    + " The spawn module is OFF until you fix it and run /phuwmc reload spawn.", e);
            return ReloadResult.FAILED;
        }
        if (store.get(SpawnStore.MAIN) == null) {
            plugin.getLogger().info("No spawn set yet. Stand where you want it and run /setspawn.");
        }
        listen(this);
        plugin.toggles().register("hideplayers", this::hidingOthers, (p, on) -> {
            if (hidingOthers(p) != on) {
                toggleVisibility(p);
            }
        });
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        if (!settings.visibilityEnabled()) {
            showEveryoneAgain();
        }
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        plugin.toggles().unregister("hideplayers");
        showEveryoneAgain();
    }

    public Settings settings() {
        return settings;
    }

    public SpawnStore store() {
        return store;
    }

    /**
     * Where a player arriving at spawn is put: a random standable block within teleport.spread-radius
     * of the spawn (1 = the 3x3 pad around it), so players arriving together don't stand inside
     * each other. Facing is kept. Falls back to the exact spawn when no nearby block is safe.
     */
    public Location arrivalFor(Player player) {
        Location spawn = spawnFor(player);
        return spawn == null ? null : spread(spawn, settings.spread());
    }

    /** A random safe block within radius of the spot (same height, or one up or down), else the spot itself. */
    public static Location spread(Location spot, int radius) {
        if (radius <= 0 || spot.getWorld() == null || !spot.getWorld().isChunkLoaded(spot.getBlockX() >> 4, spot.getBlockZ() >> 4)) {
            return spot;
        }
        List<int[]> offsets = new java.util.ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                offsets.add(new int[]{dx, dz});
            }
        }
        java.util.Collections.shuffle(offsets);
        for (int[] o : offsets) {
            for (int dy : new int[]{0, 1, -1}) {
                Location candidate = spot.clone().add(o[0], dy, o[1]);
                if (standable(candidate)) {
                    return candidate;
                }
            }
        }
        return spot;
    }

    private static boolean standable(Location at) {
        var world = at.getWorld();
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        if (!world.isChunkLoaded(x >> 4, z >> 4) || y <= world.getMinHeight() || y + 1 >= world.getMaxHeight()) {
            return false;
        }
        org.bukkit.block.Block feet = world.getBlockAt(x, y, z);
        org.bukkit.block.Block head = world.getBlockAt(x, y + 1, z);
        org.bukkit.block.Block below = world.getBlockAt(x, y - 1, z);
        return feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()
                && below.getType().isSolid() && !isHarmful(below.getType()) && !isHarmful(feet.getType());
    }

    private static boolean isHarmful(org.bukkit.Material m) {
        return switch (m) {
            case LAVA, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE, MAGMA_BLOCK, CACTUS, SWEET_BERRY_BUSH, WITHER_ROSE,
                 POWDER_SNOW, POINTED_DRIPSTONE -> true;
            default -> false;
        };
    }

    /** The spawn a player should use: their world's own spawn if per-world spawns are on, otherwise main. */
    public Location spawnFor(Player player) {
        if (settings.perWorld()) {
            SpawnStore.Point own = store.get(player.getWorld().getName());
            if (own != null && own.toLocation() != null) {
                return own.toLocation();
            }
        }
        SpawnStore.Point main = store.get(SpawnStore.MAIN);
        return main == null ? null : main.toLocation();
    }

    // ---- Join and quit ----------------------------------------------------------------

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        hidingOthers.joined(player.getUniqueId());
        // The choice is remembered: someone who hid the others (and may still do so) hides them again.
        if (player.getPersistentDataContainer().has(hideKey(), org.bukkit.persistence.PersistentDataType.BYTE)) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && player.hasPermission(SpawnCommands.HIDE) && !hidingOthers.isHiding(player.getUniqueId())) {
                    toggleVisibility(player);
                }
            }, 10L);
        }
        boolean firstJoin = !player.hasPlayedBefore();
        Settings s = settings;

        switch (s.joinMode()) {
            case "none" -> event.joinMessage(null);
            case "custom" -> {
                if (plugin.isVanished(player)) {
                    event.joinMessage(null);
                    break;
                }
                // With first-join.yml on, a new player gets the normal join message here and the
                // first-join broadcast from that module right after it.
                boolean ownFirstJoin = firstJoin && !plugin.isModuleEnabled("firstjoin");
                String format = ownFirstJoin && !s.firstJoinMessage().isBlank() ? s.firstJoinMessage() : s.joinMessage();
                event.joinMessage(format.isBlank() ? null : Text.parse(plugin.placeholders().apply(format, player)));
            }
            default -> {
            }
        }

        if ((firstJoin && s.teleportOnFirstJoin()) || s.teleportOnEveryJoin()) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                Location spawn = arrivalFor(player);
                if (player.isOnline() && spawn != null) {
                    plugin.teleports().notForBack(player);
                    player.teleportAsync(spawn);
                }
            }, Math.max(1, s.joinDelayTicks()));
        }

        if (s.joinSoundsEnabled() && !plugin.isVanished(player)) {
            playJoinSounds(player, firstJoin, s);
        }

        // New players get first-join.yml's welcome instead (when that module is on).
        if (s.welcomeEnabled() && !(firstJoin && plugin.isModuleEnabled("firstjoin"))) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && isEnabled()) {
                    welcome(player, firstJoin);
                }
            }, Math.max(1, s.welcomeDelayTicks()));
        }

        if (s.visibilityEnabled() && !player.hasPermission(VISIBILITY_EXEMPT)) {
            for (UUID viewerId : hidingOthers.viewers()) {
                Player viewer = plugin.getServer().getPlayer(viewerId);
                if (viewer != null) {
                    viewer.hidePlayer(plugin, player);
                }
            }
        }
    }

    /**
     * Join sounds: the joining player hears theirs, and everyone else hears a sound for the
     * new arrival. Each sound is played only to that one player (nobody nearby hears it).
     */
    private void playJoinSounds(Player player, boolean firstJoin, Settings s) {
        List<Sounds.Entry> own = firstJoin && !s.firstJoinSounds().isEmpty() ? s.firstJoinSounds() : s.joinSounds();
        // A short delay so the client has finished loading the world and actually plays it.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline() || !isEnabled()) {
                return;
            }
            Sounds.play(player, own);
            var rank = plugin.rankOf(player.getUniqueId());
            List<Sounds.Entry> others = rank != null && s.rankSounds().containsKey(rank.id())
                    ? s.rankSounds().get(rank.id()) : s.othersHear();
            if (others.isEmpty()) {
                return;
            }
            for (Player other : plugin.getServer().getOnlinePlayers()) {
                if (other != player && other.canSee(player)) {
                    Sounds.play(other, others);
                }
            }
        }, 10);
    }

    private void welcome(Player player, boolean firstJoin) {
        Settings s = settings;
        List<String> lines = firstJoin && !s.firstJoinLines().isEmpty() ? s.firstJoinLines() : s.welcomeLines();
        boolean pack = plugin.packLoaded(player);
        TagResolver prefix = plugin.messages().prefixTag();
        for (String line : lines) {
            player.sendMessage(renderSpawnText(plugin.placeholders().apply(line, player), pack, prefix));
        }
        if (s.titleEnabled()) {
            player.showTitle(Title.title(
                    renderSpawnText(plugin.placeholders().apply(s.title(), player), pack, prefix),
                    renderSpawnText(plugin.placeholders().apply(s.subtitle(), player), pack, prefix),
                    Title.Times.times(ticks(s.fadeIn()), ticks(s.stay()), ticks(s.fadeOut()))));
        }
    }

    /** Welcome lines and the join title. {@code <prefix>} uses this player's pack state. */
    static Component renderSpawnText(String text, boolean packLoaded, TagResolver prefix) {
        return Text.parse(text, packLoaded, prefix == null ? TagResolver.empty() : prefix);
    }

    private static Duration ticks(int ticks) {
        return Duration.ofMillis(ticks * 50L);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        switch (settings.quitMode()) {
            case "none" -> event.quitMessage(null);
            case "custom" -> event.quitMessage(settings.quitMessage().isBlank() || plugin.isVanished(player) ? null
                    : Text.parse(plugin.placeholders().apply(settings.quitMessage(), player)));
            default -> {
            }
        }
        hidingOthers.left(player.getUniqueId());
    }

    /** A kick ends the visit too (Paper fires the quit event as well; this makes it explicit). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKick(org.bukkit.event.player.PlayerKickEvent event) {
        hidingOthers.left(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (settings.teleportOnRespawn() && !event.isBedSpawn() && !event.isAnchorSpawn()) {
            Location spawn = arrivalFor(event.getPlayer());
            if (spawn != null) {
                event.setRespawnLocation(spawn);
            }
        }
    }

    // ---- Protection -------------------------------------------------------------------

    /** True if the location is within the protection radius of the main spawn. */
    public boolean isProtected(Location location) {
        Settings s = settings;
        if (!s.protection() || location == null) {
            return false;
        }
        SpawnStore.Point main = store.get(SpawnStore.MAIN);
        if (main == null || !main.world().equals(location.getWorld().getName())) {
            return false;
        }
        double dx = location.getX() - main.x();
        double dz = location.getZ() - main.z();
        return dx * dx + dz * dz <= (double) s.radius() * s.radius();
    }

    /**
     * True if PHUWMC guards building, interacting, PvP and explosions here: inside the spawn
     * radius, except inside a WorldGuard region when protection.worldguard-regions-decide is on
     * (then WorldGuard's flags for that region decide).
     */
    private boolean guarded(Location location) {
        return isProtected(location)
                && !(settings.worldGuardDecides() && com.phuwmc.core.integrations.WorldGuardBridge.inAnyRegion(location));
    }

    private boolean blocked(Player player, Location location) {
        if (player.hasPermission(BYPASS) || !guarded(location)) {
            return false;
        }
        com.phuwmc.core.core.ActionBars.send(player, plugin.messages().get("spawn.protected"));
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (settings.preventBreak() && blocked(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (settings.preventPlace() && blocked(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (!settings.preventInteract() || block == null
                || (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.PHYSICAL)) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            // Trampling farmland and pressure plates: no message, it would spam.
            if (!event.getPlayer().hasPermission(BYPASS) && guarded(block.getLocation())) {
                event.setUseInteractedBlock(Event.Result.DENY);
            }
            return;
        }
        if (blocked(event.getPlayer(), block.getLocation())) {
            event.setUseInteractedBlock(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Settings s = settings;
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID && s.voidTeleport()) {
            Location spawn = arrivalFor(player);
            if (spawn != null && spawn.getWorld().equals(player.getWorld())) {
                event.setCancelled(true);
                player.setFallDistance(0);
                plugin.teleports().notForBack(player);
                player.teleportAsync(spawn);
                return;
            }
        }
        if (!isProtected(player.getLocation())) {
            return;
        }
        if (s.preventAllDamage() || (s.preventFall() && event.getCause() == EntityDamageEvent.DamageCause.FALL)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent event) {
        if (!settings.preventPvp() || !(event.getEntity() instanceof Player victim)) {
            return;
        }
        Entity damager = event.getDamager();
        boolean byPlayer = damager instanceof Player
                || (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player);
        if (byPlayer && guarded(victim.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (settings.preventHunger() && event.getEntity() instanceof Player player
                && event.getFoodLevel() < player.getFoodLevel() && isProtected(player.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (settings.preventExplosions()) {
            event.blockList().removeIf(block -> guarded(block.getLocation()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (settings.preventExplosions()) {
            event.blockList().removeIf(block -> guarded(block.getLocation()));
        }
    }

    // ---- Player visibility ------------------------------------------------------------

    private org.bukkit.NamespacedKey hideKey() {
        return new org.bukkit.NamespacedKey(plugin, "hide_players");
    }

    public boolean hidingOthers(Player viewer) {
        return hidingOthers.isHiding(viewer.getUniqueId());
    }

    /** @return true if the player now hides others */
    public boolean toggleVisibility(Player viewer) {
        boolean hide = hidingOthers.toggle(viewer.getUniqueId());
        if (hide) {
            viewer.getPersistentDataContainer().set(hideKey(), org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        } else {
            viewer.getPersistentDataContainer().remove(hideKey());
        }
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (other.equals(viewer)) {
                continue;
            }
            if (hide && !other.hasPermission(VISIBILITY_EXEMPT)) {
                viewer.hidePlayer(plugin, other);
            } else {
                viewer.showPlayer(plugin, other);
            }
        }
        return hide;
    }

    private void showEveryoneAgain() {
        for (UUID id : hidingOthers.viewers()) {
            Player viewer = plugin.getServer().getPlayer(id);
            if (viewer != null) {
                plugin.getServer().getOnlinePlayers().forEach(other -> viewer.showPlayer(plugin, other));
            }
        }
        hidingOthers.clear();
    }

    /** Sends configured lines (server info) with placeholders. */
    public void sendLines(org.bukkit.command.CommandSender to, List<String> lines) {
        Player player = to instanceof Player p ? p : null;
        for (String line : lines) {
            to.sendMessage(Text.parse(plugin.placeholders().apply(line, player)));
        }
    }
}
