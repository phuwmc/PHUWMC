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

    /** spawn.yml teleport.sound: played to a player /spawn has just taken to spawn. */
    private volatile java.util.List<com.phuwmc.core.core.Sounds.Entry> teleportSound = java.util.List.of();

    private void loadTeleportSound() {
        ConfigFile.Loaded<java.util.List<com.phuwmc.core.core.Sounds.Entry>> loaded = file.load(c -> com.phuwmc.core.core.Sounds.parse(c, "teleport.sound"));
        teleportSound = loaded.value() == null ? java.util.List.of() : loaded.value();
    }

    public java.util.List<com.phuwmc.core.core.Sounds.Entry> teleportSound() {
        return teleportSound;
    }

    public static final String BYPASS = "phuwmc.spawn.bypass";
    /** Players with this stay where they logged out instead of arriving at spawn (Admins; operators by default). */
    public static final String KEEP_PLACE = "phuwmc.spawn.keep-place";

    public record Settings(
            boolean teleportOnFirstJoin, boolean teleportOnEveryJoin, int joinDelayTicks,
            boolean teleportOnRespawn, boolean perWorld, int pad, int spread,
            String joinMode, String joinMessage, String firstJoinMessage, String quitMode, String quitMessage,
            boolean welcomeEnabled, int welcomeDelayTicks, List<String> welcomeLines, List<String> firstJoinLines,
            boolean titleEnabled, String title, String subtitle, int fadeIn, int stay, int fadeOut,
            boolean protection, int radius, boolean preventBreak, boolean preventPlace, boolean preventInteract,
            boolean preventPvp, boolean preventFall, boolean preventAllDamage, boolean preventHunger,
            boolean preventExplosions, boolean voidTeleport, boolean worldGuardDecides,
            boolean infoEnabled, List<String> info,
            boolean joinSoundsEnabled, List<Sounds.Entry> joinSounds, List<Sounds.Entry> firstJoinSounds,
            List<Sounds.Entry> othersHear, Map<String, List<Sounds.Entry>> rankSounds
    ) {
        static Settings from(Cfg c) {
            return new Settings(
                    c.bool("teleport.on-first-join"), c.bool("teleport.on-every-join"),
                    c.integer("teleport.join-delay-ticks", 0, 1200), c.bool("teleport.on-respawn"),
                    c.bool("teleport.per-world-spawns"), c.integer("teleport.pad-size", 0, 11), c.integer("teleport.spread-radius", 0, 5),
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
    private final SpawnEffects effects = new SpawnEffects(plugin, this);

    public SpawnModule(PHUWMCCore plugin) {
        super(plugin, "spawn");
        this.file = new ConfigFile(plugin, "spawn.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadTeleportSound();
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
        loadEffects();
        repeat(effects::tick, 20, 20);
        return loaded.result();
    }

    private void loadEffects() {
        ConfigFile.Loaded<SpawnEffects.Settings> fx = file.load(SpawnEffects.Settings::from);
        effects.settings(fx.value() != null ? fx.value() : file.loadBundled(SpawnEffects.Settings::from));
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        loadTeleportSound();
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        loadEffects();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        effects.removeAll();
    }

    public Settings settings() {
        return settings;
    }

    public SpawnStore store() {
        return store;
    }

    /**
     * Where a player arriving at spawn is put: a random standable block of the pad around the spawn
     * (teleport.pad-size, 2 = 2x2, or teleport.spread-radius), so players arriving together don't
     * stand inside each other. Facing is kept. Falls back to the exact spawn when no nearby block is safe.
     */
    public Location arrivalFor(Player player) {
        Location spawn = spawnFor(player);
        return spawn == null ? null : land(spawn);
    }

    private Location land(Location spot) {
        return settings.pad() > 0 ? pad(spot, settings.pad()) : spread(spot, settings.spread());
    }

    /**
     * The first block, along one axis, of a pad of this many blocks around where someone stood. An even pad has its middle
     * where blocks meet, so the nearest such line is taken: standing in the middle of a 2x2 gives exactly those four.
     */
    static int firstOfPad(double at, int size) {
        return size % 2 == 0 ? (int) Math.floor(at + 0.5) - size / 2 : (int) Math.floor(at) - size / 2;
    }

    /** The middle of a random safe block of the pad (same height, or one up or down), else the spot itself. */
    public static Location pad(Location spot, int size) {
        if (spot.getWorld() == null || !spot.getWorld().isChunkLoaded(spot.getBlockX() >> 4, spot.getBlockZ() >> 4)) {
            return spot;
        }
        int x = firstOfPad(spot.getX(), size), z = firstOfPad(spot.getZ(), size);
        List<Location> blocks = new java.util.ArrayList<>();
        for (int i = 0; i < size * size; i++) {
            Location at = spot.clone();
            at.setX(x + i % size + 0.5);
            at.setZ(z + i / size + 0.5);
            blocks.add(at);
        }
        java.util.Collections.shuffle(blocks);
        for (Location at : blocks) {
            for (int dy : new int[]{0, 1, -1}) {
                Location candidate = at.clone().add(0, dy, 0);
                if (standable(candidate)) {
                    return candidate;
                }
            }
        }
        return spot;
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

    /**
     * When someone online is in a game (calm.yml quiet-in-games), a join or leave line is sent by hand
     * to everyone who isn't, in place of Minecraft's own broadcast to all.
     */
    private void quietly(Component line, Runnable drop) {
        if (line == null) {
            return;
        }
        boolean anyQuiet = false;
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            anyQuiet |= com.phuwmc.core.core.Calm.quiet(online);
        }
        if (!anyQuiet) {
            return;
        }
        drop.run();
        plugin.getServer().getConsoleSender().sendMessage(line);
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!com.phuwmc.core.core.Calm.quiet(online)) {
                online.sendMessage(line);
            }
        }
    }

    /** Players who are joining now and have been on another server of the network before. */
    private final java.util.Set<java.util.UUID> knownOnNetwork = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        var net = plugin.network();
        if (net == null || !net.active()
                || event.getLoginResult() != org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        java.util.UUID id = event.getUniqueId();
        try {
            boolean known = plugin.database().query(c -> {
                try (var st = c.prepareStatement("SELECT 1 FROM players WHERE uuid = ?")) {
                    st.setString(1, id.toString());
                    try (var rs = st.executeQuery()) {
                        return rs.next();
                    }
                }
            }).get(3, java.util.concurrent.TimeUnit.SECONDS);
            if (known) {
                knownOnNetwork.add(id);
            } else {
                knownOnNetwork.remove(id);
            }
        } catch (Exception e) {
            // not known: this server's own "played before" decides
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // /hideplayers was removed: forget the choice it used to remember (nobody is hidden any more).
        player.getPersistentDataContainer().remove(new org.bukkit.NamespacedKey(plugin, "hide_players"));
        // On a network "first join" means new to the network, not new to this server.
        boolean firstJoin = !player.hasPlayedBefore() && !knownOnNetwork.remove(player.getUniqueId());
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
        // A network: "joined" once, when someone comes to the lobby; not when they move between servers.
        // The same for the welcome and the join sounds.
        var net = plugin.network();
        boolean moving = net != null && net.active() && net.comesFromElsewhere(player);
        if (net != null && net.active()) {
            if (moving) {
                event.joinMessage(null);
            } else if (event.joinMessage() != null && !plugin.isVanished(player)) {
                net.say(event.joinMessage()); // the other servers show it too
            }
        }
        // calm.yml quiet-in-games: players in a game aren't sent the join line.
        quietly(event.joinMessage(), () -> event.joinMessage(null));

        // The first-time spawn (/setspawnfirsttime) is where a brand-new player arrives, once.
        SpawnStore.Point intro = firstJoin ? store.get(SpawnStore.FIRST) : null;
        boolean keepPlace = !firstJoin && player.hasPermission(KEEP_PLACE);
        if ((firstJoin && s.teleportOnFirstJoin()) || (s.teleportOnEveryJoin() && !keepPlace)) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                Location introAt = intro == null ? null : intro.toLocation();
                Location spawn = introAt != null ? land(introAt) : arrivalFor(player);
                if (player.isOnline() && spawn != null) {
                    plugin.teleports().notForBack(player);
                    player.teleportAsync(spawn);
                }
            }, Math.max(1, s.joinDelayTicks()));
        }

        if (s.joinSoundsEnabled() && !moving && !plugin.isVanished(player)) {
            playJoinSounds(player, firstJoin, s);
        }

        // New players get first-join.yml's welcome instead (when that module is on).
        if (s.welcomeEnabled() && !moving && !(firstJoin && plugin.isModuleEnabled("firstjoin"))) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && isEnabled()) {
                    welcome(player, firstJoin);
                }
            }, Math.max(1, s.welcomeDelayTicks()));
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
        knownOnNetwork.remove(event.getPlayer().getUniqueId());
        Player player = event.getPlayer();
        effects.remove(player);
        switch (settings.quitMode()) {
            case "none" -> event.quitMessage(null);
            case "custom" -> event.quitMessage(settings.quitMessage().isBlank() || plugin.isVanished(player) ? null
                    : Text.parse(plugin.placeholders().apply(settings.quitMessage(), player)));
            default -> {
            }
        }
        // A network: no "left" when they're only moving to another server (or leaving the game server).
        var net = plugin.network();
        if (net == null || !net.active()) {
            quietly(event.quitMessage(), () -> event.quitMessage(null));
        }
        if (net != null && net.active()) {
            // "left" once, on every server, when they leave the network; nothing when they only change server.
            // Whether they turned up on another server is known a moment later, so the line is shown then.
            Component line = event.quitMessage();
            UUID id = player.getUniqueId();
            event.quitMessage(null);
            if (line == null || plugin.isVanished(player) || net.leavingForNetwork(id) || !plugin.isEnabled()) {
                return;
            }
            var network = net;
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (network.arrivedElsewhere(id, 20_000) || plugin.getServer().getPlayer(id) != null) {
                    return;
                }
                plugin.getServer().getConsoleSender().sendMessage(line);
                for (Player online : plugin.getServer().getOnlinePlayers()) {
                    if (!com.phuwmc.core.core.Calm.quiet(online)) {
                        online.sendMessage(line);
                    }
                }
                network.say(line);
                network.leftNetwork(id, player.getName());
            }, 120L); // six seconds: joining the other server and its word getting here can take a few (it was 2.5, and a "left" line slipped out)
        }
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

    /** Sends configured lines (server info) with placeholders. */
    public void sendLines(org.bukkit.command.CommandSender to, List<String> lines) {
        Player player = to instanceof Player p ? p : null;
        for (String line : lines) {
            to.sendMessage(Text.parse(plugin.placeholders().apply(line, player)));
        }
    }
}
