package com.phuwmc.core.minigames.trytodeath;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * One TryToDeath challenge, as trytodeath.yml describes it. It is done the moment the player does
 * any one of the things it lists, and nothing else counts:
 * <ul>
 *   <li>{@code damage}: hurt by one of these kinds of damage (Minecraft's names: cactus, lava,
 *       stalagmite, hot_floor, sweet_berry_bush, falling_anvil, sting, fall, in_fire, campfire...)</li>
 *   <li>{@code touch}: touching or standing in one of these blocks</li>
 *   <li>{@code eat}: eating one of these items</li>
 *   <li>{@code underwater-seconds}: head under water this long without coming up</li>
 *   <li>{@code void}: dropping out of the bottom of the arena</li>
 *   <li>{@code lightning}: standing on a "lightning" point when it strikes</li>
 * </ul>
 * What the game does for it: {@code give} items, drop anvils on the "anvil" points, set angry
 * bees loose at the "bee" points, strike lightning on the "lightning" points.
 */
public record Challenge(String id, String title, String subtitle, int seconds, Set<String> damage, Set<Material> touch,
                        Set<Material> eat, int underwaterTicks, boolean fallOut, boolean lightning, List<Material> give,
                        boolean anvils, boolean bees, Set<Material> needsBlocks, String needsPoints) {

    /** Can this arena play it: the blocks it needs are built, the points it needs are set. */
    public boolean playable(Set<Material> built, Set<String> groups) {
        if (!needsBlocks.isEmpty() && needsBlocks.stream().noneMatch(built::contains)) {
            return false;
        }
        return needsPoints.isEmpty() || groups.contains(needsPoints);
    }

    static Challenge from(String id, ConfigurationSection c, Consumer<String> warn) {
        Set<String> damage = new TreeSet<>();
        for (String d : c.getStringList("damage")) {
            damage.add(d.trim().toLowerCase(Locale.ROOT).replace("minecraft:", ""));
        }
        Set<Material> touch = materials(id, "touch", c.getStringList("touch"), true, warn);
        Set<Material> eat = materials(id, "eat", c.getStringList("eat"), false, warn);
        List<Material> give = new ArrayList<>(materials(id, "give", c.getStringList("give"), false, warn));
        Set<Material> needs = materials(id, "needs-blocks", c.getStringList("needs-blocks"), true, warn);
        boolean fallOut = c.getBoolean("void"), lightning = c.getBoolean("lightning");
        int underwater = (int) Math.round(c.getDouble("underwater-seconds", 0) * 20);
        if (damage.isEmpty() && touch.isEmpty() && eat.isEmpty() && underwater <= 0 && !fallOut && !lightning) {
            warn.accept("challenges." + id + ": it has nothing to do (damage, touch, eat, underwater-seconds, void or lightning). Left out.");
            return null;
        }
        String points = c.getBoolean("anvils") ? "anvil" : c.getBoolean("bees") ? "bee" : lightning ? "lightning" : "";
        if (needs.isEmpty()) {
            needs = new TreeSet<>(touch);
        }
        return new Challenge(id, c.getString("title", id.toUpperCase(Locale.ROOT)), c.getString("subtitle", ""),
                Math.max(3, c.getInt("seconds", 20)), Set.copyOf(damage), Set.copyOf(touch), Set.copyOf(eat), underwater,
                fallOut, lightning, List.copyOf(give), c.getBoolean("anvils"), c.getBoolean("bees"), Set.copyOf(needs), points);
    }

    private static Set<Material> materials(String id, String key, List<String> names, boolean blocks, Consumer<String> warn) {
        Set<Material> out = new TreeSet<>();
        for (String n : names) {
            Material m = Material.matchMaterial(n.trim().toUpperCase(Locale.ROOT));
            if (m == null || blocks && !m.isBlock()) {
                warn.accept("challenges." + id + "." + key + ": \"" + n + "\" is not a Minecraft " + (blocks ? "block" : "item") + ". Left out.");
            } else {
                out.add(m);
            }
        }
        return out;
    }

    /** The seconds for this challenge in a given round: a second less each round, down to the shortest. */
    public int secondsIn(int round, int perRound, int shortest) {
        return Math.max(Math.min(seconds, shortest), seconds - (round - 1) * perRound);
    }
}
