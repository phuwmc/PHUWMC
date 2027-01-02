package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The facility's lights. Every redstone lamp and copper bulb in the arena is on during a match, with or without power, and is
 * put back as it was after it. Now and then the light near a player flickers; that is only shown to the players, so nothing in
 * the world changes for it. In a power failure they are all off, and every redstone torch flickers.
 */
final class Lights {

    /** Ticks a flicker is off, on, off... It is never quicker than {@link #CYCLE} ticks from one "off" to the next: a fast strobe can make people ill. */
    static final int CYCLE = 8;
    /** Lamps this close together are one light. */
    private static final double TOGETHER = 2.9;
    /** How far away a flicker is still shown. */
    private static final double SEEN = 64;

    /** One light that is flickering: its blocks, the steps still to come, and when the next one is. */
    private static final class Flicker {
        private final List<Block> blocks;
        private final int[] steps;
        private int step;
        private long next;

        private Flicker(List<Block> blocks, int[] steps) {
            this.blocks = blocks;
            this.steps = steps;
        }
    }

    /** A redstone torch: in a power failure each one flickers in its own time. Only shown, so it goes on powering what it powers. */
    private static final class Torch {
        private final Block block;
        private boolean out;
        private long next;

        private Torch(Block block) {
            this.block = block;
        }
    }

    private final SabotageMatch match;
    private final MinigamesModule minigames;
    private final SabotageGame.Lighting cfg;
    private final Random random = new Random();
    /** Every light, and for a lamp or a bulb whether it was on before the match (null: a light that is always on). */
    private final Map<Block, Boolean> lights = new HashMap<>();
    private final List<Block> all = new ArrayList<>();
    private final List<Flicker> flickers = new ArrayList<>();
    private final Set<Block> busy = new HashSet<>();
    private final List<Torch> torches = new ArrayList<>();
    private final Map<UUID, Long> nextFor = new HashMap<>();
    private BukkitTask task;
    private long tick;
    private boolean dark;

    Lights(SabotageMatch match, MinigamesModule minigames, SabotageGame.Lighting cfg) {
        this.match = match;
        this.minigames = minigames;
        this.cfg = cfg;
    }

    /** A redstone lamp or a copper bulb: it can be switched on and off. */
    static boolean switched(Material m) {
        return m == Material.REDSTONE_LAMP || m.name().endsWith("COPPER_BULB");
    }

    static boolean torch(Material m) {
        return m == Material.REDSTONE_TORCH || m == Material.REDSTONE_WALL_TORCH;
    }

    /** How long a torch stays out, or on, in a power failure: together never under {@link #CYCLE} ticks. */
    static int torchTicks(Random r, boolean out) {
        return out ? 3 + r.nextInt(6) : CYCLE + r.nextInt(20);
    }

    /** What a light looks like when it is out; null = it is no light. */
    private static BlockData out(Block b) {
        BlockData d = b.getBlockData();
        if (d instanceof Lightable l && (switched(d.getMaterial()) || torch(d.getMaterial()))) {
            l.setLit(false);
            return l;
        }
        if (d.getMaterial() == Material.LIGHT && d instanceof Levelled l) {
            l.setLevel(0);
            return l;
        }
        return switch (d.getMaterial()) {
            case GLOWSTONE -> Material.REDSTONE_LAMP.createBlockData();
            case SEA_LANTERN -> Material.LIGHT_GRAY_CONCRETE.createBlockData();
            default -> null;
        };
    }

    /** Off, on, off, on...: one to three times off, in ticks. */
    static int[] steps(Random r) {
        int times = 1 + r.nextInt(3);
        int[] out = new int[times * 2 - 1];
        for (int i = 0; i < out.length; i += 2) {
            out[i] = 2 + r.nextInt(4);
            if (i + 1 < out.length) {
                out[i + 1] = Math.max(CYCLE - out[i], 3 + r.nextInt(7));
            }
        }
        return out;
    }

    void load(Arena arena, World w) {
        if (w == null || !arena.hasBounds() || !(cfg.on() || cfg.flicker() || cfg.outInPowerFailure() || cfg.torches())) {
            return;
        }
        int minY = Math.max(arena.minY(), w.getMinHeight()), maxY = Math.min(arena.maxY(), w.getMaxHeight() - 1);
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                ChunkSnapshot chunk = w.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                for (int y = minY; y <= maxY; y++) {
                    if (chunk.isSectionEmpty((y - w.getMinHeight()) >> 4)) {
                        y = w.getMinHeight() + (((y - w.getMinHeight()) >> 4) << 4) + 15; // nothing in these sixteen layers
                        continue;
                    }
                    for (int x = Math.max(arena.minX(), cx << 4); x <= Math.min(arena.maxX(), (cx << 4) + 15); x++) {
                        for (int z = Math.max(arena.minZ(), cz << 4); z <= Math.min(arena.maxZ(), (cz << 4) + 15); z++) {
                            Material m = chunk.getBlockType(x & 15, y, z & 15);
                            if (m == Material.LIGHT || m == Material.SEA_LANTERN || m == Material.GLOWSTONE) {
                                lights.put(w.getBlockAt(x, y, z), null);
                            } else if (torch(m)) {
                                torches.add(new Torch(w.getBlockAt(x, y, z)));
                            } else if (switched(m)) {
                                Block b = w.getBlockAt(x, y, z);
                                lights.put(b, b.getBlockData() instanceof Lightable l && l.isLit());
                            }
                        }
                    }
                }
            }
        }
        all.addAll(lights.keySet());
        if (all.isEmpty() && torches.isEmpty()) {
            return;
        }
        power(true);
        task = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::everyTick, 1L, 1L);
    }

    /** The lamps and bulbs on, or off for a power failure. Without power from redstone, so no neighbour is told. */
    private void power(boolean on) {
        lights.forEach((b, was) -> {
            if (was != null) {
                lit(b, on && (cfg.on() || was));
            }
        });
    }

    private static void lit(Block b, boolean on) {
        if (switched(b.getType()) && b.getBlockData() instanceof Lightable l && l.isLit() != on) {
            l.setLit(on);
            b.setBlockData(l, false);
        }
    }

    private void everyTick() {
        tick++;
        boolean out = match.state() == MatchState.RUNNING && match.powerOut();
        if (out != dark) {
            dark = out;
            stopFlickers();
            if (cfg.outInPowerFailure()) {
                power(!dark);
            }
            for (Torch t : torches) {
                t.next = tick + random.nextInt(20);
            }
        }
        if (dark && cfg.torches()) {
            for (Torch t : torches) {
                if (tick >= t.next) {
                    t.out = !t.out;
                    show(List.of(t.block), t.out);
                    t.next = tick + torchTicks(random, t.out);
                }
            }
        }
        for (Iterator<Flicker> it = flickers.iterator(); it.hasNext(); ) {
            Flicker f = it.next();
            if (tick < f.next) {
                continue;
            }
            boolean nowOut = f.step < f.steps.length && f.step % 2 == 0;
            show(f.blocks, nowOut);
            if (nowOut) {
                match.soundAt(f.blocks.getFirst().getLocation().add(0.5, 0.5, 0.5), "light-flicker", 0.25f, 0.8f + random.nextFloat() * 0.5f);
            }
            if (f.step >= f.steps.length) {
                f.blocks.forEach(busy::remove);
                it.remove();
                continue;
            }
            f.next = tick + f.steps[f.step++];
        }
        if (!cfg.flicker() || dark || match.state() != MatchState.RUNNING || match.inMeeting()) {
            return;
        }
        for (Player p : match.alivePlayers()) {
            Long at = nextFor.get(p.getUniqueId());
            if (at == null) {
                nextFor.put(p.getUniqueId(), tick + pause());
            } else if (tick >= at) {
                nextFor.put(p.getUniqueId(), tick + pause());
                begin(p);
            }
        }
    }

    /** About the set number of seconds: half to one and a half times it, so nobody can count on it. */
    private long pause() {
        return Math.max(10, Math.round(cfg.seconds() * 20 * (0.5 + random.nextDouble())));
    }

    /** One of the lights near this player flickers, with the lamps that belong to it. */
    private void begin(Player p) {
        Location at = p.getLocation();
        List<Block> near = all.stream().filter(b -> b.getWorld().equals(at.getWorld()) && !busy.contains(b) && distance(b, at) <= cfg.within()).toList();
        if (near.isEmpty()) {
            return;
        }
        Block one = near.get(random.nextInt(near.size()));
        List<Block> blocks = new ArrayList<>();
        for (Block b : near) {
            if (b.getLocation().distanceSquared(one.getLocation()) <= TOGETHER * TOGETHER) {
                blocks.add(b);
            }
        }
        busy.addAll(blocks);
        flickers.add(new Flicker(blocks, steps(random)));
    }

    private static double distance(Block b, Location at) {
        return Math.sqrt(Math.pow(b.getX() + 0.5 - at.getX(), 2) + Math.pow(b.getY() + 0.5 - at.getY(), 2) + Math.pow(b.getZ() + 0.5 - at.getZ(), 2));
    }

    /** Shows a light as out, or as it really is, to everyone in the match who is near enough to see it. */
    private void show(List<Block> blocks, boolean asOut) {
        for (Block b : blocks) {
            BlockData d = asOut ? out(b) : b.getBlockData();
            if (d == null) {
                continue; // someone broke it
            }
            for (Player p : match.online()) {
                // (the light is always put back for everyone in the world: they may have walked away in the meantime)
                if (p.getWorld().equals(b.getWorld()) && (!asOut || distance(b, p.getLocation()) <= SEEN)) {
                    p.sendBlockChange(b.getLocation(), d);
                }
            }
        }
    }

    private void stopFlickers() {
        for (Flicker f : flickers) {
            show(f.blocks, false);
        }
        flickers.clear();
        busy.clear();
        for (Torch t : torches) {
            if (t.out) {
                t.out = false;
                show(List.of(t.block), false);
            }
        }
    }

    /** After the match every lamp is as it was before it. */
    void close() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        stopFlickers();
        lights.forEach((b, was) -> {
            if (was != null) {
                lit(b, was);
            }
        });
        lights.clear();
        all.clear();
        torches.clear();
    }
}
