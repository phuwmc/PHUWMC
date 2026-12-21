package com.phuwmc.core.graves;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Menu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Skull;
import org.bukkit.block.data.Rotatable;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Graves (graves.yml). When a player dies, everything they would drop goes into a grave at the
 * spot (a block with their head on it, and their name above). Only they can open it, by
 * right-clicking; the items come back exactly as they were. Graves are kept in data/phuwmc.db,
 * so they survive restarts, and expire after a while (then anyone may open them, or the items
 * drop, as configured). Admins can list, inspect, recover and visit graves with /graves.
 *
 * <p>Items are never lost or doubled: a grave is saved before the block is placed (if saving
 * fails, the items drop normally), and opening one marks it collected in the database first,
 * in a single statement that only one click can win.
 */
public final class GravesModule extends Module implements Listener {

    public static final String USE = "phuwmc.graves";
    public static final String ADMIN = "phuwmc.graves.admin";

    public record Settings(long expireMs, String onExpire, boolean keepXp, Material block, int searchRadius,
                           List<String> disabledWorlds, List<String> hologram, double hologramHeight) {
        static Settings from(Cfg c) {
            Long expire = Durations.parse(c.string("expire-after"));
            if (expire == null || expire <= 0) {
                c.warn("expire-after '" + c.string("expire-after") + "' should be a time like 2h or 1d. Using 2h.");
                expire = 2 * 3600_000L;
            }
            Material block = Material.matchMaterial(c.string("block"));
            if (block == null || !block.isBlock() || block.isAir()) {
                c.warn("block '" + c.string("block") + "' isn't a block. Using PLAYER_HEAD.");
                block = Material.PLAYER_HEAD;
            }
            return new Settings(expire, c.choice("on-expire", "unlock", "drop", "delete"), c.bool("keep-xp"), block,
                    c.integer("search-radius", 0, 16), c.user().getStringList("disabled-worlds"), c.lines("hologram"),
                    c.user().getDouble("hologram-height", 1.4));
        }
    }

    /** One grave (in memory while not collected). */
    static final class Grave {
        volatile long id;            // -1 while it is being saved
        final UUID owner;
        final String ownerName;
        final String world;
        final int x, y, z;
        final int itemCount;
        final int xp;
        final long created, expires;
        final boolean placed;        // false: no block could be placed (collect with /graves claim)
        volatile boolean busy;       // someone is collecting it right now
        volatile UUID display;

        Grave(long id, UUID owner, String ownerName, String world, int x, int y, int z, int itemCount, int xp,
              long created, long expires, boolean placed) {
            this.id = id;
            this.owner = owner;
            this.ownerName = ownerName;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.itemCount = itemCount;
            this.xp = xp;
            this.created = created;
            this.expires = expires;
            this.placed = placed;
        }

        String key() {
            return key(world, x, y, z);
        }

        static String key(String world, int x, int y, int z) {
            return world + ";" + x + ";" + y + ";" + z;
        }

        boolean expired() {
            return System.currentTimeMillis() >= expires;
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final NamespacedKey displayKey;
    /** Open graves by id. */
    private final Map<Long, Grave> byId = new ConcurrentHashMap<>();
    /** Placed graves by block position (including ones still being saved). */
    private final Map<String, Grave> byBlock = new ConcurrentHashMap<>();

    public GravesModule(PHUWMCCore plugin) {
        super(plugin, "graves");
        this.file = new ConfigFile(plugin, "graves.yml");
        this.displayKey = new NamespacedKey(plugin, "grave_display");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Graves need the database, which isn't available (" + plugin.databaseProblem() + "). The graves module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        try {
            List<Grave> open = plugin.database().query(GravesModule::loadOpen).get();
            for (Grave g : open) {
                byId.put(g.id, g);
                if (g.placed) {
                    byBlock.put(g.key(), g);
                }
            }
            plugin.getLogger().info("[Graves] " + open.size() + " grave(s) waiting to be collected.");
        } catch (Exception e) {
            plugin.getLogger().severe("[Graves] Could not load graves: " + e.getMessage() + ". The graves module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        // Leftover name displays (a crash) go; the ones for loaded graves come back.
        for (World w : plugin.getServer().getWorlds()) {
            for (TextDisplay d : w.getEntitiesByClass(TextDisplay.class)) {
                if (d.getPersistentDataContainer().has(displayKey, PersistentDataType.LONG)) {
                    d.remove();
                }
            }
        }
        byBlock.values().forEach(this::showIfLoaded);
        repeat(this::tick, 100, 200);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        byBlock.values().forEach(g -> {
            hide(g);
            showIfLoaded(g);
        });
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        byBlock.values().forEach(this::hide);
        byId.clear();
        byBlock.clear();
    }

    public Settings settings() {
        return settings;
    }

    // ---- Storage --------------------------------------------------------------------------

    static List<Grave> loadOpen(Connection c) throws SQLException {
        List<Grave> out = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT id, owner, owner_name, world, x, y, z, item_count, xp, created, expires, placed FROM graves WHERE claimed IS NULL")) {
            while (rs.next()) {
                out.add(new Grave(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getInt(5),
                        rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9), rs.getLong(10), rs.getLong(11), rs.getInt(12) == 1));
            }
        }
        return out;
    }

    static long insert(Connection c, Grave g, byte[] items) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO graves (owner, owner_name, world, x, y, z, items, item_count, xp,"
                + " created, expires, placed) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, g.owner.toString());
            s.setString(2, g.ownerName);
            s.setString(3, g.world);
            s.setInt(4, g.x);
            s.setInt(5, g.y);
            s.setInt(6, g.z);
            s.setBytes(7, items);
            s.setInt(8, g.itemCount);
            s.setInt(9, g.xp);
            s.setLong(10, g.created);
            s.setLong(11, g.expires);
            s.setInt(12, g.placed ? 1 : 0);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    /** Marks a grave collected and returns its items, or null if it was already collected (only one caller can win). */
    static byte[] claim(Connection c, long id, String by, String note) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE graves SET claimed=?, claimed_by=?, claim_note=? WHERE id=? AND claimed IS NULL")) {
            s.setLong(1, System.currentTimeMillis());
            s.setString(2, by);
            s.setString(3, note);
            s.setLong(4, id);
            if (s.executeUpdate() == 0) {
                return null;
            }
        }
        try (PreparedStatement s = c.prepareStatement("SELECT items FROM graves WHERE id=?")) {
            s.setLong(1, id);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    /** Puts a grave back as not collected (the player left before getting the items). */
    static void unclaim(Connection c, long id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE graves SET claimed=NULL, claimed_by=NULL, claim_note=NULL WHERE id=?")) {
            s.setLong(1, id);
            s.executeUpdate();
        }
    }

    static byte[] items(Connection c, long id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT items FROM graves WHERE id=?")) {
            s.setLong(1, id);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    // ---- Dying -------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        Settings s = settings;
        // Minigames have no graves: a death there is an elimination, handled by the game.
        if (plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().owns(p)) {
            return;
        }
        if (event.getKeepInventory() || s.disabledWorlds().stream().anyMatch(w -> w.equalsIgnoreCase(p.getWorld().getName()))) {
            return;
        }
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack item : event.getDrops()) {
            if (item != null && !item.isEmpty()) {
                items.add(item.clone());
            }
        }
        int xp = s.keepXp() ? event.getDroppedExp() : 0;
        if (items.isEmpty() && xp <= 0) {
            return;
        }
        byte[] bytes;
        try {
            bytes = GraveItems.write(items);
        } catch (Exception e) {
            plugin.getLogger().severe("[Graves] Could not store " + p.getName() + "'s items (" + e + "); they drop as normal.");
            return;
        }
        // From here the items are the grave's: they don't drop.
        event.getDrops().clear();
        if (s.keepXp()) {
            event.setDroppedExp(0);
        }
        Block spot = findSpot(p.getLocation());
        Location at = spot != null ? spot.getLocation() : p.getLocation();
        long now = System.currentTimeMillis();
        int count = items.stream().mapToInt(ItemStack::getAmount).sum();
        Grave g = new Grave(-1, p.getUniqueId(), p.getName(), at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                count, xp, now, now + s.expireMs(), spot != null);
        if (g.placed) {
            placeBlock(spot, p);
            byBlock.put(g.key(), g);
        }
        Location dropAt = p.getLocation();
        plugin.database().transaction(c -> insert(c, g, bytes)).whenComplete((id, e) -> plugin.sync(() -> {
            if (e != null) {
                // Never lose items: put them on the ground where the grave would have been.
                plugin.getLogger().severe("[Graves] Could not save " + g.ownerName + "'s grave (" + e.getMessage() + "); dropping the items.");
                byBlock.remove(g.key());
                if (g.placed) {
                    removeBlock(g);
                }
                items.forEach(i -> dropAt.getWorld().dropItemNaturally(dropAt, i));
                if (xp > 0) {
                    dropAt.getWorld().spawn(dropAt, org.bukkit.entity.ExperienceOrb.class, o -> o.setExperience(xp));
                }
                return;
            }
            g.id = id;
            byId.put(id, g);
            showIfLoaded(g);
            plugin.getLogger().info("[Graves] " + g.ownerName + "'s grave #" + id + " at " + g.world + " " + g.x + " " + g.y + " " + g.z
                    + " holds " + count + " item(s)" + (xp > 0 ? " and " + xp + " XP" : "") + (g.placed ? "." : " (no room for a block)."));
            Player owner = plugin.getServer().getPlayer(g.owner);
            if (owner != null) {
                tell(owner, g);
            }
        }));
    }

    private void tell(Player owner, Grave g) {
        plugin.messages().send(owner, g.placed ? "graves.created" : "graves.created-no-block", tags(g));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        // Remind them where their newest grave is, once they can read chat again.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            byId.values().stream().filter(g -> g.owner.equals(p.getUniqueId()) && System.currentTimeMillis() - g.created < 120_000)
                    .max((a, b) -> Long.compare(a.created, b.created)).ifPresent(g -> tell(p, g));
        }, 20L);
    }

    /**
     * Where the grave goes: the death spot if it's free, otherwise the nearest free block within
     * search-radius (up first). Deaths below the world (the void) use the highest block of that
     * column. Null if there is nowhere (then the grave has no block and is collected with /graves claim).
     */
    Block findSpot(Location death) {
        World w = death.getWorld();
        int min = w.getMinHeight(), max = w.getMaxHeight() - 1;
        int x = death.getBlockX(), z = death.getBlockZ();
        int y = death.getBlockY();
        if (y < min) {
            int top = w.getHighestBlockYAt(x, z);
            if (top < min || w.getBlockAt(x, top, z).isEmpty()) {
                return null; // nothing to stand a grave on (the End's void)
            }
            y = top + 1;
        }
        y = Math.max(min, Math.min(max, y));
        int r = settings.searchRadius();
        for (int dy = 0; dy <= r; dy++) {
            for (int sign : dy == 0 ? new int[]{1} : new int[]{1, -1}) {
                int yy = y + dy * sign;
                if (yy < min || yy > max) {
                    continue;
                }
                for (int ring = 0; ring <= r; ring++) {
                    for (int dx = -ring; dx <= ring; dx++) {
                        for (int dz = -ring; dz <= ring; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                                continue;
                            }
                            Block b = w.getBlockAt(x + dx, yy, z + dz);
                            if (free(b)) {
                                return b;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private boolean free(Block b) {
        if (byBlock.containsKey(Grave.key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()))) {
            return false;
        }
        return b.isEmpty() || b.isLiquid() || b.isReplaceable();
    }

    private void placeBlock(Block b, Player owner) {
        b.setType(settings.block(), false);
        if (b.getState() instanceof Skull skull) {
            skull.setPlayerProfile(owner.getPlayerProfile());
            skull.update(true, false);
        }
        if (b.getBlockData() instanceof Rotatable rot) {
            rot.setRotation(facing(owner.getLocation().getYaw()));
            b.setBlockData(rot, false);
        }
    }

    private static BlockFace facing(float yaw) {
        BlockFace[] faces = {BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST};
        return faces[Math.floorMod(Math.round(yaw / 90f), 4)].getOppositeFace();
    }

    private void removeBlock(Grave g) {
        World w = plugin.getServer().getWorld(g.world);
        if (w == null) {
            return;
        }
        Block b = w.getBlockAt(g.x, g.y, g.z);
        if (b.getType() == settings.block()) {
            b.setType(Material.AIR, false);
        }
    }

    // ---- The name above it --------------------------------------------------------------

    private TagResolver tags(Grave g) {
        long left = Math.max(0, g.expires - System.currentTimeMillis());
        return TagResolver.resolver(Placeholder.unparsed("player", g.ownerName), Placeholder.unparsed("id", String.valueOf(g.id)),
                Placeholder.unparsed("world", g.world), Placeholder.unparsed("x", String.valueOf(g.x)),
                Placeholder.unparsed("y", String.valueOf(g.y)), Placeholder.unparsed("z", String.valueOf(g.z)),
                Placeholder.unparsed("items", String.valueOf(g.itemCount)), Placeholder.unparsed("xp", String.valueOf(g.xp)),
                Placeholder.unparsed("time", g.expired() ? "expired" : Durations.formatShort(left)),
                Placeholder.unparsed("expire_action", settings.onExpire()));
    }

    private void showIfLoaded(Grave g) {
        if (!g.placed || g.id < 0) {
            return;
        }
        World w = plugin.getServer().getWorld(g.world);
        if (w == null || !w.isChunkLoaded(g.x >> 4, g.z >> 4)) {
            return;
        }
        hide(g);
        Settings s = settings;
        Component text = Text.parse(String.join("\n", s.hologram()), tags(g));
        Location at = new Location(w, g.x + 0.5, g.y + s.hologramHeight(), g.z + 0.5);
        TextDisplay d = w.spawn(at, TextDisplay.class, t -> {
            t.setPersistent(false);
            t.text(text);
            t.setBillboard(Display.Billboard.CENTER);
            t.setAlignment(TextDisplay.TextAlignment.CENTER);
            t.getPersistentDataContainer().set(displayKey, PersistentDataType.LONG, g.id);
        });
        g.display = d.getUniqueId();
    }

    private void hide(Grave g) {
        UUID id = g.display;
        if (id != null) {
            Entity e = plugin.getServer().getEntity(id);
            if (e != null) {
                e.remove();
            }
            g.display = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk c = event.getChunk();
        String world = c.getWorld().getName();
        for (Grave g : byBlock.values()) {
            if (g.world.equals(world) && g.x >> 4 == c.getX() && g.z >> 4 == c.getZ()) {
                showIfLoaded(g);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk c = event.getChunk();
        String world = c.getWorld().getName();
        for (Grave g : byBlock.values()) {
            if (g.world.equals(world) && g.x >> 4 == c.getX() && g.z >> 4 == c.getZ()) {
                hide(g);
            }
        }
    }

    /** Every 10 seconds: refresh the time on the names, and deal with expired graves. */
    private void tick() {
        for (Grave g : new ArrayList<>(byId.values())) {
            if (g.expired() && !g.busy && !settings.onExpire().equals("unlock")) {
                expire(g);
            } else if (g.display != null) {
                Entity e = plugin.getServer().getEntity(g.display);
                if (e instanceof TextDisplay d) {
                    d.text(Text.parse(String.join("\n", settings.hologram()), tags(g)));
                }
            }
        }
    }

    /** on-expire drop or delete: once the grave's chunk is loaded (so the items have somewhere to go). */
    private void expire(Grave g) {
        World w = plugin.getServer().getWorld(g.world);
        boolean drop = settings.onExpire().equals("drop");
        if (drop && (w == null || !w.isChunkLoaded(g.x >> 4, g.z >> 4))) {
            return;
        }
        g.busy = true;
        plugin.database().transaction(c -> claim(c, g.id, "expired", settings.onExpire())).whenComplete((bytes, e) -> plugin.sync(() -> {
            g.busy = false;
            if (e != null || bytes == null) {
                return;
            }
            forget(g);
            if (drop && w != null) {
                Location at = new Location(w, g.x + 0.5, g.y + 0.5, g.z + 0.5);
                try {
                    GraveItems.read(bytes).forEach(i -> w.dropItemNaturally(at, i));
                } catch (Exception ex) {
                    plugin.getLogger().severe("[Graves] Could not read grave #" + g.id + "'s items: " + ex);
                }
            }
            plugin.getLogger().info("[Graves] Grave #" + g.id + " (" + g.ownerName + ") expired: items " + (drop ? "dropped." : "removed."));
        }));
    }

    private void forget(Grave g) {
        byId.remove(g.id);
        byBlock.remove(g.key(), g);
        hide(g);
        if (g.placed) {
            removeBlock(g);
        }
    }

    // ---- Opening it ---------------------------------------------------------------------

    private Grave graveAt(Block b) {
        return b == null ? null : byBlock.get(Grave.key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        Grave g = graveAt(event.getClickedBlock());
        if (g == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
                plugin.messages().send(event.getPlayer(), "graves.how", tags(g));
            }
            return;
        }
        Player p = event.getPlayer();
        if (g.id < 0) {
            plugin.messages().send(p, "graves.saving");
            return;
        }
        boolean mine = g.owner.equals(p.getUniqueId());
        boolean open = settings.onExpire().equals("unlock") && g.expired();
        if (!mine && !open) {
            plugin.messages().send(p, "graves.not-yours", tags(g));
            return;
        }
        collect(p, g, mine ? "owner" : "expired, opened by " + p.getName(), p);
    }

    /** Marks the grave collected, then gives the items (and XP) to {@code to}; puts it back if they left in between. */
    void collect(CommandSender by, Grave g, String note, Player to) {
        if (g.busy) {
            return; // a click a moment ago is already collecting it
        }
        g.busy = true;
        String byName = by.getName();
        plugin.database().transaction(c -> claim(c, g.id, byName, note)).whenComplete((bytes, e) -> plugin.sync(() -> {
            if (e != null) {
                g.busy = false;
                plugin.getLogger().warning("[Graves] Could not open grave #" + g.id + ": " + e.getMessage());
                plugin.messages().send(by, "storage-error");
                return;
            }
            if (bytes == null) {
                g.busy = false;
                forget(g);
                plugin.messages().send(by, "graves.already", tags(g));
                return;
            }
            List<ItemStack> items;
            try {
                items = GraveItems.read(bytes);
            } catch (Exception ex) {
                g.busy = false;
                plugin.getLogger().severe("[Graves] Could not read grave #" + g.id + "'s items: " + ex + ". It stays as it is.");
                plugin.database().transaction(c -> {
                    unclaim(c, g.id);
                    return null;
                });
                plugin.messages().send(by, "command-error");
                return;
            }
            if (!to.isOnline()) {
                // They left before the items arrived: keep the grave.
                g.busy = false;
                plugin.database().transaction(c -> {
                    unclaim(c, g.id);
                    return null;
                });
                return;
            }
            forget(g);
            int dropped = 0;
            for (ItemStack item : items) {
                for (ItemStack left : to.getInventory().addItem(item).values()) {
                    to.getWorld().dropItemNaturally(to.getLocation(), left);
                    dropped++;
                }
            }
            if (g.xp > 0) {
                to.giveExp(g.xp);
            }
            plugin.getLogger().info("[Graves] Grave #" + g.id + " (" + g.ownerName + ") collected by " + byName
                    + " for " + to.getName() + ": " + g.itemCount + " item(s)" + (g.xp > 0 ? ", " + g.xp + " XP" : "") + ".");
            plugin.messages().send(to, dropped > 0 ? "graves.collected-full" : "graves.collected", tags(g),
                    Placeholder.unparsed("dropped", String.valueOf(dropped)));
            if (!by.equals(to)) {
                plugin.messages().send(by, "graves.recovered", tags(g), Placeholder.unparsed("to", to.getName()));
            }
        }));
    }

    // ---- Keeping it safe -------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Grave g = graveAt(event.getBlock());
        if (g != null) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "graves.how", tags(g));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> graveAt(b) != null);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> graveAt(b) != null);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonPush(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> graveAt(b) != null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPistonPull(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> graveAt(b) != null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (graveAt(event.getToBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (graveAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    // ---- /graves --------------------------------------------------------------------------

    List<Grave> of(UUID owner) {
        return byId.values().stream().filter(g -> owner == null || g.owner.equals(owner))
                .sorted((a, b) -> Long.compare(b.created, a.created)).toList();
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, GravesModule module) {
        return List.of(new GravesCommand(plugin, module));
    }

    static final class GravesCommand extends CoreCommand {
        private final GravesModule m;

        GravesCommand(PHUWMCCore plugin, GravesModule module) {
            super(plugin, "graves", "Your graves (staff: inspect and recover any)", List.of("grave"), "graves", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "" -> {
                    Player p = requirePlayer(sender);
                    if (p != null) {
                        list(sender, m.of(p.getUniqueId()), p.getName());
                    }
                }
                case "claim" -> claim(sender, args);
                case "list" -> {
                    if (!require(sender, ADMIN)) {
                        return;
                    }
                    if (args.length >= 2) {
                        var t = plugin.resolveKnown(args[1]);
                        if (t == null) {
                            messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[1]));
                            return;
                        }
                        list(sender, m.of(t.uuid()), args[1]);
                    } else {
                        list(sender, m.of(null), "everyone");
                    }
                }
                case "inspect" -> inspect(sender, args);
                case "recover" -> recover(sender, args);
                case "tp" -> tp(sender, args);
                default -> messages().sendList(sender, sender.hasPermission(ADMIN) ? "graves.help-admin" : "graves.help");
            }
        }

        private void list(CommandSender sender, List<Grave> graves, String whose) {
            if (graves.isEmpty()) {
                messages().send(sender, "graves.none", Placeholder.unparsed("player", whose));
                return;
            }
            messages().send(sender, "graves.list-header", Placeholder.unparsed("player", whose),
                    Placeholder.unparsed("count", String.valueOf(graves.size())));
            for (Grave g : graves) {
                messages().send(sender, g.placed ? "graves.list-entry" : "graves.list-entry-no-block", m.tags(g));
            }
        }

        private Grave find(CommandSender sender, String[] args, String usage) {
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
                return null;
            }
            Grave g = null;
            try {
                g = m.byId.get(Long.parseLong(args[1].replace("#", "")));
            } catch (NumberFormatException ignored) {
                // falls through
            }
            if (g == null) {
                messages().send(sender, "graves.not-found", Placeholder.unparsed("id", args[1]));
            }
            return g;
        }

        /** A grave that has no block (no room where they died) is collected with /graves claim <id>. */
        private void claim(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            Grave g = p == null ? null : find(sender, args, "/graves claim <id>");
            if (g == null) {
                return;
            }
            if (!g.owner.equals(p.getUniqueId())) {
                messages().send(p, "graves.not-yours", m.tags(g));
                return;
            }
            if (g.placed) {
                messages().send(p, "graves.go-there", m.tags(g));
                return;
            }
            m.collect(p, g, "owner (/graves claim)", p);
        }

        /** Shows the items without taking them (a menu nobody can take from). */
        private void inspect(CommandSender sender, String[] args) {
            if (!require(sender, ADMIN)) {
                return;
            }
            Player p = requirePlayer(sender);
            Grave g = p == null ? null : find(sender, args, "/graves inspect <id>");
            if (g == null) {
                return;
            }
            plugin.database().query(c -> items(c, g.id)).whenComplete((bytes, e) -> plugin.sync(() -> {
                List<ItemStack> items;
                try {
                    items = bytes == null ? List.of() : GraveItems.read(bytes);
                } catch (Exception ex) {
                    messages().send(p, "command-error");
                    return;
                }
                int rows = Math.max(1, Math.min(6, (items.size() + 8) / 9));
                Menu menu = new Menu(p, rows, Text.parse("<dark_gray>Grave #" + g.id + " - " + Text.escape(g.ownerName)));
                for (int i = 0; i < Math.min(items.size(), rows * 9); i++) {
                    menu.set(i, items.get(i), null);
                }
                menu.open(p);
                messages().send(p, "graves.inspecting", m.tags(g));
            }));
        }

        /** Gives a grave's items to the admin, or to a player online. */
        private void recover(CommandSender sender, String[] args) {
            if (!require(sender, ADMIN)) {
                return;
            }
            Grave g = find(sender, args, "/graves recover <id> [player]");
            if (g == null) {
                return;
            }
            Player to;
            if (args.length >= 3) {
                to = plugin.getServer().getPlayerExact(args[2]);
                if (to == null) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[2]));
                    return;
                }
            } else if (sender instanceof Player p) {
                to = p;
            } else {
                to = plugin.getServer().getPlayer(g.owner);
                if (to == null) {
                    messages().send(sender, "graves.owner-offline", m.tags(g));
                    return;
                }
            }
            m.collect(sender, g, "recovered by " + sender.getName(), to);
        }

        private void tp(CommandSender sender, String[] args) {
            if (!require(sender, ADMIN)) {
                return;
            }
            Player p = requirePlayer(sender);
            Grave g = p == null ? null : find(sender, args, "/graves tp <id>");
            if (g == null) {
                return;
            }
            World w = plugin.getServer().getWorld(g.world);
            if (w == null) {
                messages().send(p, "graves.world-missing", m.tags(g));
                return;
            }
            p.teleportAsync(new Location(w, g.x + 0.5, g.y + 1, g.z + 0.5), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.COMMAND);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            boolean admin = sender.hasPermission(ADMIN);
            if (args.length == 1) {
                return admin ? List.of("claim", "list", "inspect", "recover", "tp", "help") : List.of("claim", "help");
            }
            if (args.length == 2) {
                String sub = args[0].toLowerCase(Locale.ROOT);
                if (sub.equals("list") && admin) {
                    return visiblePlayers(sender);
                }
                if (Set.of("inspect", "recover", "tp").contains(sub) && admin) {
                    return m.of(null).stream().map(g -> String.valueOf(g.id)).toList();
                }
                if (sub.equals("claim") && sender instanceof Player p) {
                    return m.of(p.getUniqueId()).stream().filter(g -> !g.placed).map(g -> String.valueOf(g.id)).toList();
                }
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("recover") && admin) {
                return visiblePlayers(sender);
            }
            return List.of();
        }
    }

    /** For tests: how many graves are open. */
    int open() {
        return byId.size();
    }

    static Map<String, Object> describe(Grave g) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", g.id);
        return m;
    }
}
