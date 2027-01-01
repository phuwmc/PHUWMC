package com.phuwmc.core.parkour;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The lobby parkour (parkour.yml, /parkour): pressure plates run in order against the clock. The clock starts when the player
 * leaves the start plate, every checkpoint shows its time, and everyone's fastest run is kept for the leaderboard
 * (/board create &lt;name&gt; parkour). An admin clicks the plates in order with a stick (/parkour setup); there can be as many
 * checkpoints as they like. The course belongs to the server it was made on (data/parkour.yml); the times are shared.
 */
public final class ParkourModule extends Module implements Listener {

    static final String USE = "phuwmc.parkour", ADMIN = "phuwmc.parkour.admin";
    private static final String TAG = "phuwmc-parkour", STICK = "stick", BACK = "back", AGAIN = "again", STOP = "stop", LEAVE = "leave";
    /** Whoever walked back this close to spawn has left the parkour by themselves. */
    private static final int AT_SPAWN = 8;
    private static final int MOST_PLATES = 100;

    record Settings(int fallBlocks, int giveUpMinutes, boolean items, boolean signs, String signStart, String signCheckpoint, String signFinish,
                    long coins, long xp, boolean announceRecord) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("fall-blocks", 0, 100), c.integer("give-up-minutes", 1, 120), c.bool("run-items"),
                    c.bool("signs.enabled"), c.string("signs.start"), c.string("signs.checkpoint"), c.string("signs.finish"),
                    c.integer("first-finish.coins", 0, 1_000_000), c.integer("first-finish.xp", 0, 1_000_000), c.bool("announce-record"));
        }
    }

    /** Someone on the course. next: the plate they have to reach. */
    private static final class Run {
        final Course course;
        /** Their best run, to compare with; null until it is read, or when there is none. */
        ParkourStore.Best best;
        boolean onStart = true;
        long started;
        int next = 1;
        final List<Long> splits = new ArrayList<>();
        /** Where they go back to: the last plate, facing the way they came onto it. */
        Location back;

        Run(Course course, Location back) {
            this.course = course;
            this.back = back;
        }

        long time() {
            return onStart ? 0 : (System.nanoTime() - started) / 1_000_000;
        }
    }

    /** An admin choosing the plates. */
    private static final class Draft {
        String world;
        final List<Course.Plate> plates = new ArrayList<>();
        long lastClick;
    }

    private final ConfigFile file;
    private final NamespacedKey key;
    private volatile Settings settings;
    private Course course;
    private final Map<UUID, Run> runs = new HashMap<>();
    /** Who has the bed to leave with: from arriving at the start, through any number of runs, until they go. */
    private final java.util.Set<UUID> here = new java.util.HashSet<>();
    private final Map<UUID, Draft> drafts = new HashMap<>();
    /** Hints that would come with every step are given once in a while. */
    private final Map<UUID, Long> hinted = new HashMap<>();
    private final List<TextDisplay> signs = new ArrayList<>();
    private boolean moving;

    public ParkourModule(PHUWMCCore plugin) {
        super(plugin, "parkour");
        this.file = new ConfigFile(plugin, "parkour.yml");
        this.key = new NamespacedKey(plugin, "parkour");
    }

    /** A time as the leaderboard shows it. */
    public static String time(long ms) {
        return Course.time(ms);
    }

    // ---- Lifecycle ----------------------------------------------------------------------

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("The parkour needs the database, which isn't available (" + plugin.databaseProblem() + "). The parkour module is OFF.");
            return ReloadResult.FAILED;
        }
        ReloadResult r = load();
        course = place().isFile() ? Course.read(YamlConfiguration.loadConfiguration(place())) : null;
        listen(this);
        repeat(this::tick, 2, 2);
        repeat(this::gone, 20, 20);
        for (World w : Bukkit.getWorlds()) { // left by a crash
            w.getEntitiesByClass(TextDisplay.class).stream().filter(d -> d.getScoreboardTags().contains(TAG)).forEach(Entity::remove);
        }
        repeat(this::keepSigns, 100, 100);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        drawSigns();
        return r;
    }

    @Override
    protected void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            strip(p);
        }
        runs.clear();
        here.clear();
        drafts.clear();
        clearSigns();
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : settings != null ? settings : file.loadBundled(Settings::from);
        return loaded.value() == null ? ReloadResult.FAILED : loaded.result();
    }

    private File place() {
        return new File(plugin.getDataFolder(), "data/parkour.yml");
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("The plates of the lobby parkour, in order. Chosen in the game with /parkour setup."));
        if (course != null) {
            course.write(y);
        }
        try {
            place().getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(place().toPath(), y.saveToString());
        } catch (IOException e) {
            plugin.getLogger().warning("[Parkour] Could not save data/parkour.yml: " + e.getMessage());
        }
    }

    // ---- The words above the plates -----------------------------------------------------

    /** The plates being chosen, while someone is choosing; or else the course. */
    private Course shown() {
        return drafts.values().stream().filter(d -> !d.plates.isEmpty()).findFirst().map(d -> new Course(d.world, d.plates)).orElse(course);
    }

    private void drawSigns() {
        clearSigns();
        Course c = shown();
        World w = c == null ? null : Bukkit.getWorld(c.world());
        if (w == null || !settings.signs() && drafts.isEmpty()) {
            return;
        }
        for (int i = 0; i < c.plates().size(); i++) {
            Course.Plate at = c.plates().get(i);
            if (!w.isChunkLoaded(at.x() >> 4, at.z() >> 4)) {
                continue;
            }
            boolean finish = i == c.last() && i > 0;
            String text = (i == 0 ? settings.signStart() : finish ? settings.signFinish() : settings.signCheckpoint()).replace("<number>", String.valueOf(i));
            if (text.isBlank()) {
                continue;
            }
            signs.add(w.spawn(new Location(w, at.x() + 0.5, at.y() + 1.2, at.z() + 0.5), TextDisplay.class, d -> {
                d.setPersistent(false);
                d.addScoreboardTag(TAG);
                d.setBillboard(Display.Billboard.CENTER);
                d.setShadowed(true);
                d.text(Text.parse(text));
            }));
        }
    }

    private void clearSigns() {
        signs.forEach(Entity::remove);
        signs.clear();
    }

    /** They go with their chunk, and come back with it. */
    private void keepSigns() {
        Course c = shown();
        World w = c == null ? null : Bukkit.getWorld(c.world());
        long want = w == null || !settings.signs() && drafts.isEmpty() ? 0 : c.plates().stream().filter(p -> w.isChunkLoaded(p.x() >> 4, p.z() >> 4)).count();
        if (signs.size() != want || signs.stream().anyMatch(s -> !s.isValid())) {
            drawSigns();
        }
    }

    // ---- Running ------------------------------------------------------------------------

    private void say(Player p, String key, TagResolver... tags) {
        plugin.messages().send(p, "parkour." + key, tags);
    }

    private void hint(Player p, String key, TagResolver... tags) {
        long now = System.currentTimeMillis();
        if (now - hinted.getOrDefault(p.getUniqueId(), 0L) > 5000) {
            hinted.put(p.getUniqueId(), now);
            say(p, key, tags);
        }
    }

    private static TagResolver tag(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    /** Only on foot, like everyone else. */
    private boolean fair(Player p) {
        return (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) && !p.isFlying() && !p.isGliding() && !p.isInsideVehicle()
                && !com.phuwmc.core.minigames.framework.Ghosts.is(p);
    }

    private boolean busy(Player p) {
        return plugin.minigames() != null && plugin.minigames().inSession(p.getUniqueId())
                || plugin.cosmetics() != null && plugin.cosmetics().inWardrobe(p.getUniqueId());
    }

    /** Pressed plates: also when only the edge of the player is on them. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlate(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL && event.getClickedBlock() != null) {
            step(event.getPlayer(), event.getClickedBlock(), event.getPlayer().getLocation());
        }
    }

    /** And plates that someone else is already standing on, which Minecraft doesn't report again. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || course == null || !event.hasChangedPosition()) {
            return;
        }
        Location to = event.getTo();
        Player p = event.getPlayer();
        if (!to.getWorld().getName().equals(course.world())) {
            return;
        }
        Block b = to.getBlock();
        if (to.getY() - b.getY() < 0.25) {
            step(p, b, to);
        }
        // The clock starts when they leave the start plate, not while they get ready on it.
        Run r = runs.get(p.getUniqueId());
        if (r != null && r.onStart && !near(r.course.plates().get(0), to)) {
            r.onStart = false;
            r.started = System.nanoTime();
        }
    }

    /** Still on a plate: any part of the player, who is 0.6 wide. */
    private static boolean near(Course.Plate at, Location l) {
        return l.getX() > at.x() - 0.3 && l.getX() < at.x() + 1.3 && l.getZ() > at.z() - 0.3 && l.getZ() < at.z() + 1.3 && Math.abs(l.getY() - at.y()) < 0.25;
    }

    private void step(Player p, Block b, Location from) {
        int i = course == null ? -1 : course.at(b);
        if (i < 0 || drafts.containsKey(p.getUniqueId()) || p.isDead() || busy(p)) {
            return;
        }
        UUID id = p.getUniqueId();
        Run r = runs.get(id);
        Location here = new Location(b.getWorld(), b.getX() + 0.5, b.getY(), b.getZ() + 0.5, from.getYaw(), from.getPitch());
        if (i == 0) {
            if (r != null && r.onStart) {
                return;
            }
            if (!fair(p)) {
                hint(p, "not-fair");
                return;
            }
            begin(p, here);
            return;
        }
        if (r == null) {
            if (i != course.last()) { // (who just finished still stands on it)
                hint(p, "start-first");
            }
            return;
        }
        if (i < r.next || r.onStart) {
            return;
        }
        if (i > r.next) {
            hint(p, "missed", tag("plate", course.name(r.next)));
            return;
        }
        long time = r.time();
        long part = time - (r.splits.isEmpty() ? 0 : r.splits.get(r.splits.size() - 1));
        r.splits.add(time);
        r.next++;
        r.back = here;
        if (i == course.last()) {
            finish(p, r);
            return;
        }
        boolean compare = r.best != null && r.best.splits().size() == course.last();
        long diff = compare ? time - r.best.splits().get(i - 1) : 0;
        say(p, "checkpoint", tag("number", i), tag("of", course.last() - 1), tag("time", Course.time(time)), tag("part", Course.time(part)),
                Placeholder.component("difference", !compare ? Component.empty() : Text.parse((diff <= 0 ? "<green>" : "<red>") + Course.difference(diff))));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, Math.min(2f, 1f + i * 0.1f));
    }

    private void begin(Player p, Location start) {
        UUID id = p.getUniqueId();
        Run r = new Run(course, start);
        boolean first = runs.put(id, r) == null;
        if (first) {
            give(p);
            arrive(p);
            say(p, "start", tag("checkpoints", course.last() - 1));
        }
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.7f, 1.2f);
        plugin.database().query(c -> ParkourStore.best(c, id)).whenComplete((best, e) -> plugin.sync(() -> r.best = best));
    }

    private void finish(Player p, Run r) {
        UUID id = p.getUniqueId();
        String name = p.getName();
        end(p);
        long time = r.splits.get(r.splits.size() - 1), now = System.currentTimeMillis();
        Settings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        List<Long> splits = List.copyOf(r.splits);
        plugin.database().transaction(c -> ParkourStore.finish(c, id, name, splits, now, s.coins(), s.xp(), ctx)).whenComplete((f, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Parkour] Could not save the run of " + name + ": " + e.getMessage());
                plugin.messages().send(p, "storage-error");
                return;
            }
            EconomyModule eco = plugin.economy();
            if (f.first() != null) {
                if (eco != null && f.first().balance() >= 0) {
                    eco.cached(id, f.first().balance());
                }
                plugin.deliverLevels(id, f.first().levels());
            }
            if (f.best() && plugin.boards() != null) {
                plugin.boards().changed();
            }
            if (p.isOnline()) {
                say(p, !f.best() ? "finish" : f.before() == null ? "finish-first" : "finish-best", tag("time", Course.time(time)), tag("place", f.place()),
                        tag("best", f.before() == null ? "" : Course.time(f.before().time())), tag("difference", f.before() == null ? "" : Course.difference(time - f.before().time())));
                if (f.first() != null) {
                    say(p, "reward", EconomyModule.amountTag("coins", f.first().coins()), tag("xp", f.first().xp()));
                }
                p.playSound(p.getLocation(), f.best() ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
            }
            if (f.record() && s.announceRecord()) {
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (!o.getUniqueId().equals(id)) {
                        say(o, "record", tag("player", name), tag("time", Course.time(time)));
                    }
                }
            }
        }));
    }

    /** Takes someone off the course. False when they were not on it. */
    private boolean end(Player p) {
        Run r = runs.remove(p.getUniqueId());
        if (r != null) { // (not the stick of someone who is choosing the plates and teleports to the next one)
            strip(p, true);
        }
        return r != null;
    }

    // ---- Leaving ------------------------------------------------------------------------

    /** From now on they have the bed, until they are out. */
    private void arrive(Player p) {
        if (settings.items() && here.add(p.getUniqueId())) {
            bed(p);
        }
    }

    /** The bed in the last slot, or else in any free one. Nobody may be stuck on the course, so it comes back when it is gone. */
    private void bed(Player p) {
        PlayerInventory inv = p.getInventory();
        for (ItemStack i : inv.getContents()) {
            if (LEAVE.equals(idOf(i))) {
                return;
            }
        }
        ItemStack bed = item(LEAVE, Material.RED_BED, "<red><bold>Leave the parkour", List.of("<gray>Back to spawn."));
        for (int slot : new int[]{8, 6, 5, 7, 3, 2, 4, 1, 0}) {
            if (put(p, slot, bed)) {
                return;
            }
        }
        hint(p, "no-room");
    }

    private void leave(Player p) {
        end(p);
        here.remove(p.getUniqueId());
        strip(p);
        Location to = plugin.spawn() == null ? null : plugin.spawn().arrivalFor(p);
        if (to == null) {
            to = p.getWorld().getSpawnLocation(); // no /setspawn yet: nobody is left behind on the course
        }
        p.setFallDistance(0);
        move(p, to);
        say(p, "left");
        if (plugin.spawn() != null) {
            com.phuwmc.core.core.Sounds.play(p, plugin.spawn().teleportSound());
        }
    }

    /** Every second: the bed is there for everyone on the course, and goes only from who is out of it. */
    private void gone() {
        for (UUID id : new ArrayList<>(here)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                here.remove(id);
            } else if (course == null || !p.getWorld().getName().equals(course.world()) || busy(p) || atSpawn(p)) {
                here.remove(id);
                end(p);
                strip(p);
            } else if (!p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)) {
                bed(p);
            }
        }
    }

    /** Back at spawn on foot, and not on a course that is right beside it. */
    private boolean atSpawn(Player p) {
        Location l = p.getLocation(), spawn = runs.containsKey(p.getUniqueId()) || plugin.spawn() == null ? null : plugin.spawn().spawnFor(p);
        return spawn != null && l.getWorld().equals(spawn.getWorld()) && l.distanceSquared(spawn) < AT_SPAWN * AT_SPAWN
                && !course.near(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), AT_SPAWN);
    }

    private void stop(Player p, String why) {
        if (end(p)) {
            say(p, why);
        }
    }

    private void tick() {
        for (UUID id : new ArrayList<>(runs.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Run r = runs.get(id);
            if (p == null) {
                runs.remove(id);
                continue;
            }
            if (r.course != course) {
                stop(p, "stopped");
            } else if (!fair(p)) {
                stop(p, "not-fair");
            } else if (busy(p) || !p.getWorld().getName().equals(course.world())) {
                end(p);
            } else if (r.time() > settings.giveUpMinutes() * 60_000L) {
                stop(p, "too-long");
            } else if (settings.fallBlocks() > 0 && p.getLocation().getY() < course.floor(r.next, settings.fallBlocks())) {
                if (r.next == 1) { // walked away, or fell at once: the start is easy to find
                    stop(p, "stopped");
                } else {
                    back(p, r);
                }
            } else {
                p.sendActionBar(plugin.messages().get("parkour.bar", tag("time", Course.time(r.time())), tag("done", r.next - 1), tag("of", Math.max(0, course.last() - 1))));
            }
        }
    }

    /** To the last plate they reached. The clock goes on. */
    private void back(Player p, Run r) {
        p.setFallDistance(0);
        move(p, r.back);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.4f, 1.6f);
    }

    private void again(Player p, Run r) {
        World w = Bukkit.getWorld(course.world());
        if (w == null) {
            return;
        }
        Location start = start(w);
        p.setFallDistance(0);
        runs.remove(p.getUniqueId()); // so that standing on the start begins a new run
        move(p, start);
        Run now = runs.computeIfAbsent(p.getUniqueId(), id -> new Run(course, start));
        now.best = r.best;
        now.back = start;
    }

    /** On the start plate, looking at the second one. */
    private Location start(World w) {
        Course.Plate a = course.plates().get(0), b = course.plates().get(1);
        Location l = new Location(w, a.x() + 0.5, a.y(), a.z() + 0.5);
        if (a.x() != b.x() || a.z() != b.z()) {
            l.setDirection(new org.bukkit.util.Vector(b.x() - a.x(), 0, b.z() - a.z()));
        }
        return l;
    }

    private void move(Player p, Location to) {
        moving = true;
        try {
            p.teleport(to);
            p.setVelocity(new org.bukkit.util.Vector());
        } finally {
            moving = false;
        }
    }

    /** /spawn, a portal, an ender pearl: that is no way to the finish. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!moving) {
            stop(event.getPlayer(), "stopped");
            if (here.remove(event.getPlayer().getUniqueId())) { // the bed has done its work
                strip(event.getPlayer());
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(i -> idOf(i) != null);
        end(event.getPlayer());
        if (here.remove(event.getPlayer().getUniqueId())) {
            strip(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer());
        here.remove(event.getPlayer().getUniqueId());
        strip(event.getPlayer());
        hinted.remove(event.getPlayer().getUniqueId());
        if (drafts.remove(event.getPlayer().getUniqueId()) != null) {
            drawSigns();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        strip(event.getPlayer()); // left by a crash
    }

    // ---- What they hold -----------------------------------------------------------------

    private String idOf(ItemStack item) {
        return item == null || item.getType().isAir() || !item.hasItemMeta() ? null : item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private ItemStack item(String id, Material m, String name, List<String> lore) {
        ItemStack item = Items.item(m, name, lore, TagResolver.empty());
        item.editMeta(meta -> meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id));
        return item;
    }

    /** Beside the lobby's own items (1, 2 and 5) and the bed (9). A slot that is taken stays as it is: the commands do the same. */
    private void give(Player p) {
        if (!settings.items()) {
            return;
        }
        put(p, 2, item(BACK, Material.STONE_PRESSURE_PLATE, "<primary><bold>Back to the checkpoint", List.of("<gray>The clock goes on.")));
        put(p, 3, item(AGAIN, Material.CLOCK, "<yellow><bold>Start again", List.of()));
    }

    private static boolean put(Player p, int slot, ItemStack item) {
        ItemStack there = p.getInventory().getItem(slot);
        if (there == null || there.getType().isAir()) {
            p.getInventory().setItem(slot, item);
            return true;
        }
        return false;
    }

    private void strip(Player p) {
        strip(p, false);
    }

    private void strip(Player p, boolean keepBed) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            String id = idOf(inv.getItem(i));
            if (id != null && !(keepBed && id.equals(LEAVE))) {
                inv.setItem(i, null);
            }
        }
        if (idOf(p.getItemOnCursor()) != null) {
            p.setItemOnCursor(null);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        String id = event.getAction() == Action.PHYSICAL ? null : idOf(event.getItem());
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player p = event.getPlayer();
        if (id.equals(STICK)) {
            click(p, event);
            return;
        }
        // Not while the click is still being handled: it moves the player and changes what they hold.
        plugin.getServer().getScheduler().runTask(plugin, () -> action(p, id));
    }

    private void action(Player p, String id) {
        if (id.equals(LEAVE)) {
            leave(p);
            return;
        }
        Run r = runs.get(p.getUniqueId());
        if (r == null) {
            strip(p, here.contains(p.getUniqueId()));
            say(p, "not-running");
        } else if (id.equals(BACK)) {
            back(p, r);
        } else if (id.equals(AGAIN)) {
            again(p, r);
        } else {
            stop(p, "stopped");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        boolean ours = idOf(event.getCurrentItem()) != null || idOf(event.getCursor()) != null;
        if (!ours && event.getWhoClicked() instanceof Player p && event.getHotbarButton() >= 0) {
            ours = idOf(p.getInventory().getItem(event.getHotbarButton())) != null;
        }
        if (ours) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (idOf(event.getItemDrop().getItemStack()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (idOf(event.getMainHandItem()) != null || idOf(event.getOffHandItem()) != null) {
            event.setCancelled(true);
        }
    }

    // ---- Choosing the plates ------------------------------------------------------------

    private void setup(Player p) {
        end(p);
        here.remove(p.getUniqueId());
        drafts.put(p.getUniqueId(), new Draft());
        drawSigns();
        ItemStack stick = item(STICK, Material.BLAZE_ROD, "<gold><bold>Parkour stick",
                List.of("<gray>Right-click the plates in order:", "<gray>start, checkpoints, finish.", "<gray>Left-click one to take it out."));
        strip(p);
        PlayerInventory inv = p.getInventory();
        for (int i : new int[]{inv.getHeldItemSlot(), 1, 2, 3, 5, 6, 7, 0, 4, 8}) {
            ItemStack there = inv.getItem(i);
            if (there == null || there.getType().isAir()) {
                inv.setItem(i, stick);
                inv.setHeldItemSlot(i);
                say(p, "setup");
                return;
            }
        }
        drafts.remove(p.getUniqueId());
        drawSigns();
        say(p, "setup-no-room");
    }

    private void click(Player p, PlayerInteractEvent event) {
        Draft d = drafts.get(p.getUniqueId());
        Block b = event.getClickedBlock();
        if (d == null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> strip(p));
            return;
        }
        long now = System.currentTimeMillis();
        if (b == null || now - d.lastClick < 250) { // one click can arrive twice
            return;
        }
        d.lastClick = now;
        // The block under the plate counts as the plate: it is easy to miss something that flat.
        Block plate = Tag.PRESSURE_PLATES.isTagged(b.getType()) ? b : b.getRelative(0, 1, 0);
        if (!Tag.PRESSURE_PLATES.isTagged(plate.getType())) {
            say(p, "setup-no-plate");
            return;
        }
        if (plate.getType() == Material.LIGHT_WEIGHTED_PRESSURE_PLATE) {
            say(p, "setup-gold");
            return;
        }
        Course.Plate at = new Course.Plate(plate.getX(), plate.getY(), plate.getZ());
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (d.plates.remove(at)) {
                say(p, "setup-removed", tag("count", d.plates.size()));
                drawSigns();
            }
            return;
        }
        if (d.plates.contains(at)) {
            say(p, "setup-twice");
            return;
        }
        if (!d.plates.isEmpty() && !plate.getWorld().getName().equals(d.world)) {
            say(p, "setup-world");
            return;
        }
        if (d.plates.size() >= MOST_PLATES) {
            return;
        }
        d.world = plate.getWorld().getName();
        d.plates.add(at);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
        drawSigns();
        if (d.plates.size() == 1) {
            say(p, "setup-start");
        } else {
            say(p, "setup-plate", tag("number", d.plates.size()), tag("checkpoints", d.plates.size() - 2));
        }
    }

    private void setupDone(Player p) {
        Draft d = drafts.get(p.getUniqueId());
        if (d == null) {
            say(p, "setup-none");
            return;
        }
        if (d.plates.size() < 2) {
            say(p, "setup-too-few");
            return;
        }
        Course before = course;
        course = new Course(d.world, d.plates);
        drafts.remove(p.getUniqueId());
        strip(p);
        save();
        drawSigns();
        say(p, "setup-done", tag("checkpoints", course.last() - 1));
        if (before != null && !before.equals(course)) {
            say(p, "setup-old-times");
        }
        plugin.getLogger().info("[Parkour] " + p.getName() + " set the course: " + (course.last() - 1) + " checkpoint(s) in " + course.world() + ".");
    }

    private void setupCancel(Player p) {
        if (drafts.remove(p.getUniqueId()) == null) {
            say(p, "setup-none");
            return;
        }
        strip(p);
        drawSigns();
        say(p, "setup-cancelled");
    }

    // ---- /parkour -----------------------------------------------------------------------

    private void top(CommandSender to) {
        UUID id = to instanceof Player p ? p.getUniqueId() : null;
        plugin.settle(to, plugin.database().query(c -> new Object[]{ParkourStore.top(c, 10), id == null ? null : ParkourStore.best(c, id), id == null ? 0 : ParkourStore.place(c, id)}))
                .whenComplete((r, e) -> plugin.sync(() -> {
                    if (e != null) {
                        plugin.messages().send(to, "storage-error");
                        return;
                    }
                    @SuppressWarnings("unchecked") List<ParkourStore.Best> top = (List<ParkourStore.Best>) r[0];
                    plugin.messages().send(to, top.isEmpty() ? "parkour.top-none" : "parkour.top");
                    for (int i = 0; i < top.size(); i++) {
                        plugin.messages().send(to, "parkour.top-row", tag("place", i + 1), tag("player", top.get(i).name()), tag("time", Course.time(top.get(i).time())));
                    }
                    if (r[1] instanceof ParkourStore.Best mine) {
                        List<String> parts = new ArrayList<>();
                        for (int i = 0; i < mine.splits().size() - 1; i++) {
                            parts.add((i + 1) + ": " + Course.time(mine.splits().get(i)));
                        }
                        plugin.messages().send(to, "parkour.yours", tag("time", Course.time(mine.time())), tag("place", r[2]), tag("finished", mine.finished()));
                        if (!parts.isEmpty()) {
                            plugin.messages().send(to, "parkour.yours-checkpoints", tag("times", String.join("  ", parts)));
                        }
                    }
                    if (to instanceof Player && course != null) {
                        plugin.messages().send(to, "parkour.go");
                    }
                }));
    }

    private void reset(CommandSender to, String who) {
        RankModule.Target target = who.equalsIgnoreCase("all") ? null : plugin.resolveKnown(who);
        if (target == null && !who.equalsIgnoreCase("all")) {
            plugin.messages().send(to, "player-not-found", tag("input", who));
            return;
        }
        plugin.settle(to, plugin.database().transaction(c -> ParkourStore.clear(c, target == null ? null : target.uuid()))).whenComplete((n, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(to, "storage-error");
                return;
            }
            runs.values().forEach(r -> r.best = null);
            if (plugin.boards() != null) {
                plugin.boards().changed();
            }
            plugin.messages().send(to, "parkour.reset", tag("count", n));
        }));
    }

    public static CoreCommand command(PHUWMCCore plugin, ParkourModule m) {
        return new CoreCommand(plugin, "parkour", "The lobby parkour: the fastest times, and to the start", List.of("pk"), "parkour", USE) {
            @Override
            protected void run(CommandSender sender, String[] args) {
                String sub = args.length == 0 ? "top" : args[0].toLowerCase(java.util.Locale.ROOT);
                switch (sub) {
                    case "top" -> m.top(sender);
                    case "start" -> {
                        Player p = requirePlayer(sender);
                        World w = m.course == null ? null : Bukkit.getWorld(m.course.world());
                        if (p == null) {
                            return;
                        }
                        if (w == null) {
                            m.say(p, "no-course");
                        } else if (!m.busy(p)) {
                            m.end(p);
                            m.move(p, m.start(w));
                            if (m.fair(p)) {
                                m.arrive(p);
                            }
                        }
                    }
                    case "leave" -> {
                        Player p = requirePlayer(sender);
                        if (p != null) {
                            if (m.here.contains(p.getUniqueId()) || m.runs.containsKey(p.getUniqueId())) {
                                m.leave(p);
                            } else {
                                m.say(p, "not-running");
                            }
                        }
                    }
                    case "checkpoint", "again", "stop" -> {
                        Player p = requirePlayer(sender);
                        if (p != null) {
                            m.action(p, sub.equals("checkpoint") ? BACK : sub);
                        }
                    }
                    case "setup" -> {
                        Player p = require(sender, ADMIN) ? requirePlayer(sender) : null;
                        if (p == null) {
                            return;
                        }
                        switch (args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "") {
                            case "done" -> m.setupDone(p);
                            case "cancel" -> m.setupCancel(p);
                            default -> m.setup(p);
                        }
                    }
                    case "remove" -> {
                        if (require(sender, ADMIN)) {
                            m.course = null;
                            m.save();
                            m.drawSigns();
                            plugin.messages().send(sender, "parkour.removed");
                        }
                    }
                    case "reset" -> {
                        if (!require(sender, ADMIN)) {
                            return;
                        }
                        if (args.length < 2) {
                            messages().send(sender, "usage", tag("usage", "/parkour reset <player|all>"));
                            return;
                        }
                        m.reset(sender, args[1]);
                    }
                    default -> messages().send(sender, "usage", tag("usage", "/parkour [top|start|checkpoint|again|stop|leave]" + (sender.hasPermission(ADMIN) ? " | setup | remove | reset <player|all>" : "")));
                }
            }

            @Override
            protected List<String> complete(CommandSender sender, String[] args) {
                boolean admin = sender.hasPermission(ADMIN);
                if (args.length == 1) {
                    return admin ? List.of("top", "start", "checkpoint", "again", "stop", "leave", "setup", "remove", "reset") : List.of("top", "start", "checkpoint", "again", "stop", "leave");
                }
                if (args.length == 2 && admin && args[0].equalsIgnoreCase("setup")) {
                    return List.of("done", "cancel");
                }
                if (args.length == 2 && admin && args[0].equalsIgnoreCase("reset")) {
                    List<String> out = new ArrayList<>(visiblePlayers(sender));
                    out.add("all");
                    return out;
                }
                return List.of();
            }
        };
    }
}
