package com.phuwmc.core.commands;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Blocks that run a command, like crates: right-clicking a block runs its command as the player
 * (or from the console), left-clicking can run a second one (a "preview"), a title can float over
 * it and it can sparkle. A block with a command can't be broken, blown up, burnt or pushed, and
 * its own use (opening a chest, a door) is replaced by the command. Saved in data/block-commands.yml.
 */
public final class BlockCommands implements Listener {

    /** One block and what it does. */
    public record Bound(String world, int x, int y, int z, String right, String left, List<String> title, String particles) {

        String key() {
            return BlockCommands.key(world, x, y, z);
        }

        Bound withRight(String c) {
            return new Bound(world, x, y, z, c, left, title, particles);
        }

        Bound withLeft(String c) {
            return new Bound(world, x, y, z, right, c, title, particles);
        }

        Bound withTitle(List<String> t) {
            return new Bound(world, x, y, z, right, left, List.copyOf(t), particles);
        }

        /** The sparkle style (see BlockSparkles), "" = none. */
        Bound withParticles(String style) {
            return new Bound(world, x, y, z, right, left, title, style);
        }
    }

    private final PHUWMCCore plugin;
    private final File file;
    private final Map<String, Bound> blocks = new LinkedHashMap<>();
    private final Map<String, UUID> titles = new HashMap<>();
    /** Titles with a placeholder (%casino_cooldown%): each nearby player has their own copy, by block and viewer. */
    private final Map<String, Map<UUID, UUID>> personal = new HashMap<>();
    /** How far away a player still gets their own copy of a title. */
    private static final double PERSONAL_RANGE = 32;
    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final NamespacedKey titleKey;
    private BukkitTask task;
    private long tick;

    public BlockCommands(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.file = new File(new File(plugin.getDataFolder(), "data"), "block-commands.yml");
        this.titleKey = new NamespacedKey(plugin, "block_command_title");
    }

    static String key(String world, int x, int y, int z) {
        return world + "," + x + "," + y + "," + z;
    }

    private static String key(Block b) {
        return key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    // ---- Loading and saving -------------------------------------------------------------------

    void start() {
        load();
        // Titles left behind by a crash or a reload.
        for (World w : Bukkit.getWorlds()) {
            for (TextDisplay d : w.getEntitiesByClass(TextDisplay.class)) {
                if (d.getPersistentDataContainer().has(titleKey, PersistentDataType.BYTE)) {
                    d.remove();
                }
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (UUID id : titles.values()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.remove();
            }
        }
        titles.clear();
        for (String key : new ArrayList<>(personal.keySet())) {
            removePersonal(key);
        }
    }

    private void removePersonal(String key) {
        Map<UUID, UUID> mine = personal.remove(key);
        if (mine != null) {
            for (UUID id : mine.values()) {
                Entity e = Bukkit.getEntity(id);
                if (e != null) {
                    e.remove();
                }
            }
        }
    }

    /** A title with a placeholder in it is drawn for each viewer (their own cooldown, coins, name...). */
    static boolean personalTitle(List<String> title) {
        for (String line : title) {
            int first = line.indexOf('%');
            if (first >= 0 && line.indexOf('%', first + 1) > first + 1) {
                return true;
            }
        }
        return false;
    }

    private net.kyori.adventure.text.Component render(Bound b, Player viewer) {
        List<String> lines = new ArrayList<>();
        for (String line : b.title()) {
            // The placeholders first, then small capitals (ᴄᴀꜱɪɴᴏ), which suits Minecraft's font; tags are kept.
            lines.add(com.phuwmc.core.core.SmallCaps.convert(plugin.placeholders().apply(line, viewer)));
        }
        return Text.parseLines(lines);
    }

    private void syncPersonal(World w, Bound b) {
        Location c = new Location(w, b.x() + 0.5, b.y() + 0.5, b.z() + 0.5);
        Map<UUID, UUID> mine = personal.computeIfAbsent(b.key(), k -> new HashMap<>());
        java.util.Set<UUID> near = new java.util.HashSet<>();
        for (Player p : w.getNearbyPlayers(c, PERSONAL_RANGE)) {
            near.add(p.getUniqueId());
            UUID id = mine.get(p.getUniqueId());
            Entity e = id == null ? null : Bukkit.getEntity(id);
            TextDisplay d;
            if (e instanceof TextDisplay t && t.isValid()) {
                d = t;
            } else {
                d = spawnTitle(w, b, false);
                p.showEntity(plugin, d);
                mine.put(p.getUniqueId(), d.getUniqueId());
            }
            d.text(render(b, p));
        }
        mine.entrySet().removeIf(en -> {
            if (near.contains(en.getKey())) {
                return false;
            }
            Entity e = Bukkit.getEntity(en.getValue());
            if (e != null) {
                e.remove();
            }
            return true;
        });
    }

    private void load() {
        blocks.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("blocks");
        if (s == null) {
            return;
        }
        for (String k : s.getKeys(false)) {
            ConfigurationSection b = s.getConfigurationSection(k);
            if (b == null) {
                continue;
            }
            Bound bound = new Bound(b.getString("world", ""), b.getInt("x"), b.getInt("y"), b.getInt("z"),
                    b.getString("right", ""), b.getString("left", ""), b.getStringList("title"), sparkles(b));
            if (!bound.world().isEmpty()) {
                blocks.put(bound.key(), bound);
            }
        }
    }

    /** The saved sparkle style: a style name, or true/false from before there were styles. */
    private static String sparkles(ConfigurationSection b) {
        Object v = b.get("particles");
        if (v instanceof Boolean on) {
            return on ? "sparkles" : "";
        }
        String s = BlockSparkles.parse(v == null ? "off" : String.valueOf(v));
        return s == null ? "sparkles" : s;
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Blocks that run a command (/blockcmd). Changed by the command; edit by hand only while the server is off."));
        int i = 0;
        for (Bound b : blocks.values()) {
            String p = "blocks." + (++i);
            y.set(p + ".world", b.world());
            y.set(p + ".x", b.x());
            y.set(p + ".y", b.y());
            y.set(p + ".z", b.z());
            y.set(p + ".right", b.right());
            y.set(p + ".left", b.left());
            y.set(p + ".title", b.title());
            y.set(p + ".particles", b.particles());
        }
        try {
            file.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), y.saveToString());
        } catch (Exception e) {
            plugin.getLogger().warning("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }

    // ---- Changing -----------------------------------------------------------------------------

    public Bound at(Block b) {
        return b == null ? null : blocks.get(key(b));
    }

    public List<Bound> all() {
        return new ArrayList<>(blocks.values());
    }

    /** Creates or changes the block's entry. */
    Bound put(Block b, java.util.function.UnaryOperator<Bound> change) {
        Bound now = blocks.getOrDefault(key(b), new Bound(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), "", "", List.of(), ""));
        Bound next = change.apply(now);
        blocks.put(next.key(), next);
        removeTitle(next.key());
        save();
        return next;
    }

    boolean remove(Block b) {
        Bound gone = blocks.remove(key(b));
        if (gone == null) {
            return false;
        }
        removeTitle(gone.key());
        save();
        return true;
    }

    private void removeTitle(String key) {
        UUID id = titles.remove(key);
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e != null) {
            e.remove();
        }
        removePersonal(key);
    }

    // ---- Titles and sparkles ------------------------------------------------------------------

    private void tick() {
        tick++;
        for (Bound b : blocks.values()) {
            World w = Bukkit.getWorld(b.world());
            if (w == null || !w.isChunkLoaded(b.x() >> 4, b.z() >> 4)) {
                titles.remove(b.key()); // not saved with the chunk; made again when it loads
                removePersonal(b.key());
                continue;
            }
            if (!b.title().isEmpty() && personalTitle(b.title())) {
                syncPersonal(w, b);
            } else if (!b.title().isEmpty()) {
                UUID id = titles.get(b.key());
                Entity e = id == null ? null : Bukkit.getEntity(id);
                if (e == null || !e.isValid()) {
                    titles.put(b.key(), spawnTitle(w, b, true).getUniqueId());
                }
            }
            if (!b.particles().isEmpty()) {
                Location c = new Location(w, b.x() + 0.5, b.y() + 0.5, b.z() + 0.5);
                if (!w.getNearbyPlayers(c, 24).isEmpty()) {
                    try {
                        BlockSparkles.draw(b.particles(), w, c, tick);
                    } catch (RuntimeException e) {
                        // A particle this Minecraft version won't draw: nothing, rather than a broken task.
                    }
                }
            }
        }
    }

    private TextDisplay spawnTitle(World w, Bound b, boolean forEveryone) {
        double height = 1.1 + 0.27 * b.title().size();
        Location at = new Location(w, b.x() + 0.5, b.y() + height, b.z() + 0.5);
        return w.spawn(at, TextDisplay.class, t -> {
            t.setPersistent(false);
            t.getPersistentDataContainer().set(titleKey, PersistentDataType.BYTE, (byte) 1);
            t.setVisibleByDefault(forEveryone);
            t.text(render(b, null));
            t.setBillboard(Display.Billboard.CENTER);
            t.setShadowed(true);
            t.setDefaultBackground(false);
            t.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            t.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1f, 1f, 1f), new AxisAngle4f()));
        });
    }

    // ---- Using --------------------------------------------------------------------------------

    /** Runs a block's command for a player: "console:..." from the console, otherwise as the player. {player} is their name. */
    void run(Player p, String command) {
        if (command == null || command.isBlank()) {
            return;
        }
        String c = command.strip();
        if (c.startsWith("/")) {
            c = c.substring(1);
        }
        c = c.replace("{player}", p.getName()).replace("%player%", p.getName());
        if (c.regionMatches(true, 0, "console:", 0, 8)) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.substring(8).strip());
        } else {
            p.performCommand(c);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null || e.getHand() != EquipmentSlot.HAND) {
            if (e.getClickedBlock() != null && e.getHand() == EquipmentSlot.OFF_HAND && at(e.getClickedBlock()) != null) {
                e.setCancelled(true); // the off hand doesn't open the chest either
            }
            return;
        }
        Bound b = at(e.getClickedBlock());
        if (b == null) {
            return;
        }
        Player p = e.getPlayer();
        boolean right = e.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (!right && e.getAction() != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        // Staff hitting it while sneaking, to look after it: nothing runs.
        if (!right && p.isSneaking() && p.hasPermission(BlockCmdCommand.PERMISSION)) {
            e.setCancelled(true);
            return;
        }
        e.setCancelled(true);
        String command = right ? b.right() : b.left();
        if (command.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastUse.get(p.getUniqueId());
        if (last != null && now - last < 500) {
            return;
        }
        lastUse.put(p.getUniqueId(), now);
        // A tick later, so the click (and the cancelled block use) is over before a menu opens.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                run(p, command);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (at(e.getBlock()) != null) {
            e.setCancelled(true);
            if (e.getPlayer().hasPermission(BlockCmdCommand.PERMISSION)) {
                plugin.messages().send(e.getPlayer(), "blockcmd.protected");
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (at(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent e) {
        if (at(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> at(b) != null)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> at(b) != null)) {
            e.setCancelled(true);
        }
    }

    /** Hoppers don't fill or empty a chest (or shulker box) that runs a command. */
    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent e) {
        if (blocks.isEmpty()) {
            return;
        }
        for (var inv : List.of(e.getSource(), e.getDestination())) {
            Location l = inv.getLocation();
            if (l != null && l.getWorld() != null && blocks.containsKey(key(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ()))) {
                e.setCancelled(true);
                return;
            }
        }
    }
}
