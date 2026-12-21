package com.phuwmc.core.worlds;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * World flags (worlds.yml flags): what a world's blocks may do by themselves. Every flag is on in a
 * world unless that world has it switched off, so nothing changes for worlds nobody set a flag for.
 * A world made from the /worlds menu starts with the flags of {@code flags.new-worlds} off (falling
 * blocks and leaf decay), so a map placed there doesn't fall apart.
 */
public final class WorldFlags implements Listener {

    /** One thing a world can be told not to do. */
    public enum Flag {
        FALLING_BLOCKS("falling-blocks", Material.SAND, "Falling blocks", "Sand, gravel, anvils and concrete", "powder fall when nothing holds them."),
        LEAF_DECAY("leaf-decay", Material.OAK_LEAVES, "Leaf decay", "Leaves away from a log", "wither and disappear."),
        BLOCK_UPDATES("block-updates", Material.TORCH, "Block updates", "Torches, plants, doors and rails", "pop off when their support goes."),
        LIQUID_FLOW("liquid-flow", Material.WATER_BUCKET, "Water and lava flow", "Water and lava spread", "from where they are."),
        FIRE("fire", Material.FLINT_AND_STEEL, "Fire spread", "Fire spreads and burns blocks", "(lava and lightning start fires)."),
        PLANT_GROWTH("plant-growth", Material.WHEAT_SEEDS, "Plant growth", "Crops, saplings, vines and bamboo", "grow; grass and mushrooms spread."),
        NATURAL_CHANGES("natural-changes", Material.ICE, "Natural changes", "Ice and snow form and melt, coral dies,", "concrete powder hardens, farmland dries."),
        EXPLOSIONS("explosions", Material.TNT, "Explosion damage", "TNT, creepers and beds", "break blocks."),
        MOB_GRIEFING("mob-griefing", Material.ENDER_PEARL, "Mob griefing", "Endermen take blocks, zombies break", "doors, sheep eat grass."),
        TRAMPLING("trampling", Material.FARMLAND, "Trampling", "Jumping on farmland and", "turtle eggs breaks them."),
        ADVANCEMENT_MESSAGES("advancement-messages", Material.KNOWLEDGE_BOOK, "Advancement messages", "The \"has made the advancement\"", "lines in chat.");

        public final String id;
        public final Material icon;
        public final String title;
        public final List<String> about;

        Flag(String id, Material icon, String title, String... about) {
            this.id = id;
            this.icon = icon;
            this.title = title;
            this.about = List.of(about);
        }

        public static Flag of(String id) {
            String wanted = id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
            for (Flag f : values()) {
                if (f.id.equals(wanted)) {
                    return f;
                }
            }
            return null;
        }
    }

    /** What worlds.yml says: the flags switched off per world (lower-case names), and for new worlds. */
    public record Loaded(Map<String, Set<Flag>> off, Set<Flag> newWorlds, List<String> unknown) {
    }

    public static Loaded read(YamlConfiguration y) {
        List<String> unknown = new ArrayList<>();
        Map<String, Set<Flag>> off = new HashMap<>();
        ConfigurationSection worlds = y.getConfigurationSection("flags.worlds");
        if (worlds != null) {
            for (String world : worlds.getKeys(false)) {
                Set<Flag> flags = flags(worlds.getStringList(world), unknown);
                if (!flags.isEmpty()) {
                    off.put(world.toLowerCase(Locale.ROOT), flags);
                }
            }
        }
        // A file from before flags existed: new worlds still start safe for maps.
        Set<Flag> fresh = y.isSet("flags.new-worlds") ? flags(y.getStringList("flags.new-worlds"), unknown)
                : EnumSet.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY);
        return new Loaded(Map.copyOf(off), fresh, unknown);
    }

    private static Set<Flag> flags(List<String> ids, List<String> unknown) {
        Set<Flag> out = EnumSet.noneOf(Flag.class);
        for (String id : ids) {
            Flag f = Flag.of(id);
            if (f == null) {
                unknown.add(id);
            } else {
                out.add(f);
            }
        }
        return out;
    }

    private volatile Map<String, Set<Flag>> off = Map.of();
    private volatile Set<Flag> newWorlds = EnumSet.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY);
    private volatile boolean anyUpdates;

    public void use(Loaded loaded) {
        off = loaded.off();
        newWorlds = loaded.newWorlds();
        anyUpdates = off.values().stream().anyMatch(s -> s.contains(Flag.BLOCK_UPDATES));
    }

    /** The flags switched off in a world. */
    public Set<Flag> off(String world) {
        Set<Flag> s = off.get(world.toLowerCase(Locale.ROOT));
        return s == null ? Set.of() : s;
    }

    public Set<Flag> newWorlds() {
        return newWorlds;
    }

    private boolean stopped(World w, Flag f) {
        Map<String, Set<Flag>> all = off;
        if (all.isEmpty()) {
            return false;
        }
        Set<Flag> s = all.get(w.getName().toLowerCase(Locale.ROOT));
        return s != null && s.contains(f);
    }

    // ---- What each flag stops -----------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent e) {
        World w = e.getBlock().getWorld();
        if (e.getEntity() instanceof FallingBlock) {
            if (stopped(w, Flag.FALLING_BLOCKS)) {
                e.setCancelled(true);
            }
        } else if (!(e.getEntity() instanceof Player)) {
            Material type = e.getBlock().getType();
            if (stopped(w, type == Material.FARMLAND || type == Material.TURTLE_EGG ? Flag.TRAMPLING : Flag.MOB_GRIEFING)) {
                e.setCancelled(true);
            }
        }
    }

    /** No "has made the advancement" line from a world with the flag off, or from anyone in a minigame. */
    @EventHandler(priority = EventPriority.LOW)
    public void onAdvancement(org.bukkit.event.player.PlayerAdvancementDoneEvent e) {
        if (e.message() != null && (stopped(e.getPlayer().getWorld(), Flag.ADVANCEMENT_MESSAGES)
                || com.phuwmc.core.core.Calm.playing(e.getPlayer()))) {
            e.message(null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLeaves(LeavesDecayEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.LEAF_DECAY)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent e) {
        // Called very often: nothing is looked up unless some world has the flag off.
        if (anyUpdates && stopped(e.getBlock().getWorld(), Flag.BLOCK_UPDATES)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.LIQUID_FLOW)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.FIRE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        // A player lighting a fire by hand is their own doing; the flag is about fire that starts or moves by itself.
        if (e.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL && stopped(e.getBlock().getWorld(), Flag.FIRE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        Material source = e.getSource().getType();
        boolean fire = source == Material.FIRE || source == Material.SOUL_FIRE;
        if (stopped(e.getBlock().getWorld(), fire ? Flag.FIRE : Flag.PLANT_GROWTH)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.PLANT_GROWTH)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTree(StructureGrowEvent e) {
        if (stopped(e.getWorld(), Flag.PLANT_GROWTH)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.NATURAL_CHANGES)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        Material type = e.getBlock().getType();
        // Fire going out is not a map breaking.
        if (type != Material.FIRE && type != Material.SOUL_FIRE && stopped(e.getBlock().getWorld(), Flag.NATURAL_CHANGES)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (stopped(e.getLocation().getWorld(), Flag.EXPLOSIONS)) {
            e.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (stopped(e.getBlock().getWorld(), Flag.EXPLOSIONS)) {
            e.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onStep(PlayerInteractEvent e) {
        if (e.getAction() != Action.PHYSICAL || e.getClickedBlock() == null) {
            return;
        }
        Material type = e.getClickedBlock().getType();
        if ((type == Material.FARMLAND || type == Material.TURTLE_EGG) && stopped(e.getClickedBlock().getWorld(), Flag.TRAMPLING)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMobStep(EntityInteractEvent e) {
        Material type = e.getBlock().getType();
        if ((type == Material.FARMLAND || type == Material.TURTLE_EGG) && stopped(e.getBlock().getWorld(), Flag.TRAMPLING)) {
            e.setCancelled(true);
        }
    }
}
