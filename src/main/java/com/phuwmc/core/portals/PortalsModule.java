package com.phuwmc.core.portals;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.Axis;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Nether portals of any shape and size (portals.yml). Minecraft only lights rectangles of
 * obsidian; PHUWMC lets a player light any closed frame: when vanilla doesn't make a portal from
 * the fire a player just lit, PHUWMC looks at the space the fire is in, and if it is completely
 * enclosed by frame blocks (obsidian, and crying obsidian if enabled) in one flat plane, fills it
 * with ordinary portal blocks. Travelling and linking stay entirely vanilla (those blocks are real
 * portal blocks), and breaking the frame breaks the portal as usual.
 *
 * <p>Only fire lit by a player counts, the frame must be closed all the way round, and the size
 * is limited, so obsidian builds don't turn into portals by accident.
 */
public final class PortalsModule extends Module implements Listener {

    public record Settings(boolean cryingObsidian, int maxWidth, int maxHeight, int maxBlocks, int minBlocks,
                           List<String> worlds) {
        static Settings from(Cfg c) {
            return new Settings(c.bool("crying-obsidian"), c.integer("max-width", 1, 64), c.integer("max-height", 1, 64),
                    c.integer("max-blocks", 1, 4096), c.integer("min-blocks", 1, 64),
                    c.user().getStringList("worlds").stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).toList());
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;

    public PortalsModule(PHUWMCCore plugin) {
        super(plugin, "portals");
        this.file = new ConfigFile(plugin, "portals.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    boolean applies(World w) {
        Settings s = settings;
        if (!s.worlds().isEmpty()) {
            return s.worlds().contains(w.getName().toLowerCase(Locale.ROOT));
        }
        return w.getEnvironment() == World.Environment.NORMAL || w.getEnvironment() == World.Environment.NETHER;
    }

    boolean isFrame(Material m) {
        return m == Material.OBSIDIAN || (settings.cryingObsidian() && m == Material.CRYING_OBSIDIAN);
    }

    private static boolean isOpen(Material m) {
        return m == Material.AIR || m == Material.CAVE_AIR || m == Material.FIRE || m == Material.SOUL_FIRE;
    }

    /** A player lit fire: once Minecraft has had its turn, light a custom-shaped portal if it didn't. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        BlockIgniteEvent.IgniteCause cause = event.getCause();
        if (!(event.getPlayer() instanceof Player p)
                || (cause != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL && cause != BlockIgniteEvent.IgniteCause.FIREBALL)) {
            return;
        }
        Block fire = event.getBlock();
        if (!applies(fire.getWorld())) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Material now = fire.getType();
            if (now == Material.NETHER_PORTAL || (!isOpen(now))) {
                return; // vanilla made a normal portal, or something else happened there
            }
            for (Axis axis : new Axis[]{Axis.X, Axis.Z}) {
                Set<Block> inside = interior(fire, axis);
                if (inside != null) {
                    light(inside, axis);
                    plugin.getLogger().info("[Portals] " + p.getName() + " lit a " + inside.size() + "-block custom Nether portal at "
                            + fire.getWorld().getName() + " " + fire.getX() + " " + fire.getY() + " " + fire.getZ() + ".");
                    return;
                }
            }
        });
    }

    /**
     * The open blocks enclosed by frame blocks around {@code start}, in the vertical plane along
     * {@code axis} (X: the portal runs east-west), or null if the space isn't closed, is too big,
     * or too small. Every neighbour of every inside block (in that plane) must be inside or frame.
     */
    Set<Block> interior(Block start, Axis axis) {
        Settings s = settings;
        Set<Block> inside = new HashSet<>();
        ArrayDeque<Block> todo = new ArrayDeque<>();
        todo.add(start);
        inside.add(start);
        int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        while (!todo.isEmpty()) {
            Block b = todo.poll();
            int a = axis == Axis.X ? b.getX() : b.getZ();
            minA = Math.min(minA, a);
            maxA = Math.max(maxA, a);
            minY = Math.min(minY, b.getY());
            maxY = Math.max(maxY, b.getY());
            if (inside.size() > s.maxBlocks() || maxA - minA + 1 > s.maxWidth() || maxY - minY + 1 > s.maxHeight()) {
                return null;
            }
            List<Block> next = new ArrayList<>(4);
            next.add(b.getRelative(0, 1, 0));
            next.add(b.getRelative(0, -1, 0));
            next.add(axis == Axis.X ? b.getRelative(1, 0, 0) : b.getRelative(0, 0, 1));
            next.add(axis == Axis.X ? b.getRelative(-1, 0, 0) : b.getRelative(0, 0, -1));
            for (Block n : next) {
                if (inside.contains(n)) {
                    continue;
                }
                Material m = n.getType();
                if (isFrame(m)) {
                    continue;
                }
                if (!isOpen(m)) {
                    return null; // the frame has a gap or a wrong block: not a portal
                }
                if (n.getY() < n.getWorld().getMinHeight() || n.getY() >= n.getWorld().getMaxHeight()) {
                    return null;
                }
                inside.add(n);
                todo.add(n);
            }
        }
        return inside.size() >= s.minBlocks() ? inside : null;
    }

    /** Fills the space with portal blocks, without the block updates that would make vanilla check the shape. */
    void light(Set<Block> inside, Axis axis) {
        Orientable data = (Orientable) Material.NETHER_PORTAL.createBlockData();
        data.setAxis(axis);
        for (Block b : inside) {
            b.setBlockData(data, false);
        }
    }
}
