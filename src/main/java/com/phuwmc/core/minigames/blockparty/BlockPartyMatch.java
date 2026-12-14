package com.phuwmc.core.minigames.blockparty;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** One match of Block Party: the floor, the block of the round, and who was standing on it. */
public final class BlockPartyMatch extends SimpleMatch {

    private enum Phase { FIND, GONE }

    private final BlockPartyGame.Settings settings;
    private final Random random = new Random();
    /** The floor: a rectangle of blocks at one height. */
    private final int minX, maxX, minZ, maxZ, floorY;
    private Phase phase = Phase.FIND;
    private int round;
    private int left;
    private Material target;

    BlockPartyMatch(MinigamesModule minigames, BlockPartyGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        List<Pos> corners = new ArrayList<>(new TreeMap<>(arena.points("floor")).values());
        Pos a = corners.get(0), b = corners.get(1);
        this.minX = Math.min(a.blockX(), b.blockX());
        this.maxX = Math.max(a.blockX(), b.blockX());
        this.minZ = Math.min(a.blockZ(), b.blockZ());
        this.maxZ = Math.max(a.blockZ(), b.blockZ());
        // The points are where someone stands on the floor: the floor is the block under their feet.
        this.floorY = Math.min(a.blockY(), b.blockY()) - 1;
    }

    @Override
    protected int startCountdown() {
        return settings.startCountdown();
    }

    @Override
    protected int maxSeconds() {
        return settings.maxSeconds();
    }

    @Override
    protected String rule() {
        return "Stand on the block in your hotbar before the rest of the floor disappears.";
    }

    /** Everyone starts spread over the floor. */
    @Override
    public Location startPlace(UUID id) {
        Integer place = places().get(id);
        World w = world();
        if (place == null || w == null) {
            return null;
        }
        int width = maxX - minX + 1, depth = maxZ - minZ + 1;
        int cols = (int) Math.ceil(Math.sqrt(Math.max(1, places().size())));
        int col = (place - 1) % cols, row = (place - 1) / cols;
        double x = minX + (col + 0.5) * width / cols, z = minZ + (row + 0.5) * depth / Math.max(1, (int) Math.ceil(places().size() / (double) cols));
        return new Location(w, Math.min(maxX + 0.5, x), floorY + 1, Math.min(maxZ + 0.5, z));
    }

    public static String nameOf(Material m) {
        StringBuilder out = new StringBuilder();
        for (String word : m.name().toLowerCase(Locale.ROOT).split("_")) {
            out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "round" -> String.valueOf(Math.max(1, round));
            case "block" -> target == null ? "-" : nameOf(target);
            case "find_time" -> state() != MatchState.RUNNING ? "-" : phase == Phase.FIND ? left + "s" : "0s";
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void setup() {
        paint(null);
    }

    /**
     * Paints the floor in squares of random blocks from the palette. At least two different blocks
     * are always there, so a round can never be one where everyone is safe or nobody can be.
     *
     * @return the blocks that are on the floor now
     */
    private List<Material> paint(Material only) {
        World w = world();
        Set<Material> used = new LinkedHashSet<>();
        if (w == null) {
            return List.of();
        }
        int patch = settings.patch();
        List<Material> palette = settings.palette();
        int cells = ((maxX - minX) / patch + 1) * ((maxZ - minZ) / patch + 1);
        int cell = 0;
        // With one cell only (a floor smaller than a square), the second block takes one corner.
        for (int px = minX; px <= maxX; px += patch) {
            for (int pz = minZ; pz <= maxZ; pz += patch) {
                Material m = only != null ? only : palette.get(random.nextInt(palette.size()));
                // The first two squares are always different blocks.
                if (only == null && cell == 1 && used.contains(m)) {
                    m = palette.get((palette.indexOf(m) + 1) % palette.size());
                }
                cell++;
                used.add(m);
                for (int x = px; x < px + patch && x <= maxX; x++) {
                    for (int z = pz; z < pz + patch && z <= maxZ; z++) {
                        w.getBlockAt(x, floorY, z).setType(m, false);
                    }
                }
            }
        }
        if (only == null && cells == 1 && palette.size() > 1) {
            Material second = palette.get((palette.indexOf(used.iterator().next()) + 1) % palette.size());
            w.getBlockAt(maxX, floorY, maxZ).setType(second, false);
            used.add(second);
        }
        return new ArrayList<>(used);
    }

    @Override
    protected void equip(Player p) {
        p.getInventory().setHeldItemSlot(4);
    }

    @Override
    protected void begun() {
        newRound();
    }

    private void newRound() {
        round++;
        if (settings.maxRounds() > 0 && round > settings.maxRounds()) {
            finish(null);
            return;
        }
        List<Material> on = paint(null);
        if (on.isEmpty()) {
            finish(null);
            return;
        }
        target = on.get(random.nextInt(on.size()));
        phase = Phase.FIND;
        left = settings.findSeconds(round);
        String name = nameOf(target);
        tell("minigames.blockparty.round", Placeholder.unparsed("round", String.valueOf(round)), Placeholder.unparsed("block", name),
                Placeholder.unparsed("seconds", String.valueOf(left)));
        for (Player p : alivePlayers()) {
            // The block of the round, in the middle of the hotbar and in the hand.
            p.getInventory().clear();
            p.getInventory().setItem(4, new ItemStack(target));
            p.getInventory().setHeldItemSlot(4);
            p.setFireTicks(0);
            title(p, "<white><bold>" + name, "<gray>Stand on it! <white>" + left + "s", 30);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.2f);
        }
    }

    @Override
    protected void running() {
        left--;
        if (phase == Phase.FIND) {
            for (Player p : online()) {
                p.sendActionBar(Text.parse("<white><bold>" + nameOf(target) + "</bold> <dark_gray>·</dark_gray> <white>" + Math.max(0, left) + "s"));
                if (left <= 3 && left > 0) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.6f);
                }
            }
            if (left <= 0) {
                drop();
            }
            return;
        }
        if (left <= 0) {
            // Whoever had nothing of the right block under them is out, wherever they are by now.
            for (Player p : alivePlayers()) {
                if (state() == MatchState.RUNNING && !standing(p)) {
                    eliminate(p, minigames.lastAttacker(p), "void");
                }
            }
            if (state() == MatchState.RUNNING) {
                newRound();
            }
        }
    }

    /** Every block of the floor but the round's block goes. */
    private void drop() {
        World w = world();
        phase = Phase.GONE;
        left = settings.gap();
        if (w == null) {
            return;
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (w.getBlockAt(x, floorY, z).getType() != target) {
                    w.getBlockAt(x, floorY, z).setType(Material.AIR, false);
                }
            }
        }
        for (Player p : online()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 0.7f);
        }
    }

    /** True when the player is on the floor with some of the round's block under their feet (the edge of a block counts). */
    private boolean standing(Player p) {
        Location l = p.getLocation();
        if (l.getY() < floorY + 0.5) {
            return false; // they fell
        }
        World w = l.getWorld();
        for (double dx = -0.3; dx <= 0.3; dx += 0.6) {
            for (double dz = -0.3; dz <= 0.3; dz += 0.6) {
                int x = (int) Math.floor(l.getX() + dx), z = (int) Math.floor(l.getZ() + dz);
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ && w.getBlockAt(x, floorY, z).getType() == target) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Punches push but take no health; lava under the floor puts a player out; nothing else hurts. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        switch (event.getCause()) {
            case VOID -> { }
            case LAVA, FIRE, FIRE_TICK, HOT_FLOOR -> event.setDamage(1000.0);
            default -> {
                if (attacker != null && attacker != victim && settings.pvp()) {
                    event.setDamage(0.0);
                } else {
                    event.setCancelled(true);
                }
            }
        }
    }

    @Override
    protected void gone(Player p, String reason) {
        p.setFireTicks(0);
    }

    int round() {
        return round;
    }
}
