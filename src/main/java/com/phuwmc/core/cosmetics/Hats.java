package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.cosmetics.CosmeticsSettings.HatPart;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hats built from block and item displays (no resource pack). Each piece is its own display, moved to the
 * top of its wearer's head every tick and turned the way they look. They are not passengers: an entity
 * with passengers can't be teleported, and players are teleported all the time (spawn, games, /worlds).
 */
final class Hats {

    static final String TAG = "phuwmc_hat";

    /** A hat on someone (a player, or the wardrobe's copy of a player): its key and its pieces. */
    static final class Worn {
        final String key;
        final List<Display> parts;
        /** Where the pieces were last put; they are only moved again when this changes. */
        Location last;

        Worn(String key, List<Display> parts) {
            this.key = key;
            this.parts = parts;
        }

        boolean valid() {
            for (Display d : parts) {
                if (!d.isValid()) {
                    return false;
                }
            }
            return true;
        }

        void remove() {
            parts.forEach(Entity::remove);
            parts.clear();
        }
    }

    private final PHUWMCCore plugin;
    private final Map<UUID, Worn> worn = new HashMap<>();

    Hats(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** Every hat piece now on players, by wearer (for the wardrobe, which hides other players' hats from its user). */
    Map<UUID, Worn> worn() {
        return worn;
    }

    /**
     * Once a tick: every player wears the hat they should (key, or null for none), moved to their head.
     *
     * @param wanted     the hat each online player should wear now, or null
     * @param hideFrom   players who must not see these hats (in the wardrobe)
     * @param seeOwn     whether wearers see their own hat (cosmetics.yml wear-options.see-own-hat)
     */
    void tick(Map<Player, String> wanted, List<Player> hideFrom, Map<String, List<HatPart>> parts, boolean seeOwn) {
        for (UUID id : new ArrayList<>(worn.keySet())) {
            boolean still = false;
            for (Player p : wanted.keySet()) {
                if (p.getUniqueId().equals(id)) {
                    still = wanted.get(p) != null;
                    break;
                }
            }
            if (!still) {
                worn.remove(id).remove();
            }
        }
        for (Map.Entry<Player, String> e : wanted.entrySet()) {
            Player p = e.getKey();
            String key = e.getValue();
            if (key == null) {
                continue;
            }
            Worn w = worn.get(p.getUniqueId());
            if (w == null || !w.key.equals(key) || !w.valid() || !w.parts.isEmpty() && !w.parts.get(0).getWorld().equals(p.getWorld())) {
                if (w != null) {
                    w.remove();
                }
                w = new Worn(key, build(p, parts.getOrDefault(key, List.of()), null));
                for (Player h : hideFrom) {
                    w.parts.forEach(d -> h.hideEntity(plugin, d));
                }
                if (!seeOwn) {
                    w.parts.forEach(d -> p.hideEntity(plugin, d));
                }
                worn.put(p.getUniqueId(), w);
            }
            follow(w, p, p.getLocation().getYaw());
        }
    }

    /** Takes every hat off (the module stops, or reloads). */
    void clear() {
        worn.values().forEach(Worn::remove);
        worn.clear();
    }

    /**
     * Builds a hat's pieces on top of this entity's head.
     *
     * @param onlyFor null: everyone sees it; a player: only they do (the wardrobe's copy)
     */
    List<Display> build(LivingEntity on, List<HatPart> parts, Player onlyFor) {
        List<Display> out = new ArrayList<>();
        Location at = top(on, on.getLocation().getYaw());
        World w = at.getWorld();
        for (HatPart part : parts) {
            Display d;
            Transformation t = transform(part);
            if (part.block()) {
                d = w.spawn(at, BlockDisplay.class, b -> {
                    b.setBlock(part.material().createBlockData());
                    setUp(b, t, onlyFor);
                });
            } else {
                d = w.spawn(at, ItemDisplay.class, i -> {
                    i.setItemStack(new ItemStack(part.material()));
                    i.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                    setUp(i, t, onlyFor);
                });
            }
            if (onlyFor != null) {
                onlyFor.showEntity(plugin, d);
            }
            out.add(d);
        }
        return out;
    }

    private static void setUp(Display d, Transformation t, Player onlyFor) {
        d.addScoreboardTag(TAG);
        d.setPersistent(false);
        d.setTransformation(t);
        d.setTeleportDuration(2);
        d.setInterpolationDuration(0);
        d.setViewRange(0.5f);
        if (onlyFor != null) {
            d.setVisibleByDefault(false);
        }
    }

    /**
     * A piece's shape: its rotation, then moved so a block's bottom middle (an item's middle bottom) is at
     * the offset, sized by scale. The display itself sits on top of the head, turned the way the wearer looks.
     */
    static Transformation transform(HatPart part) {
        float[] o = part.offset(), s = part.scale(), r = part.rotation();
        Quaternionf rot = new Quaternionf().rotateXYZ((float) Math.toRadians(r[0]), (float) Math.toRadians(r[1]), (float) Math.toRadians(r[2]));
        Vector3f corner = part.block() ? new Vector3f(-s[0] / 2f, 0f, -s[2] / 2f) : new Vector3f(0f, s[1] / 2f, 0f);
        rot.transform(corner);
        Vector3f translation = new Vector3f(o[0], o[1], o[2]).add(corner);
        return new Transformation(translation, rot, new Vector3f(s[0], s[1], s[2]), new Quaternionf());
    }

    /** The top of an entity's head (its height: lower while sneaking), turned to yaw. */
    static Location top(LivingEntity e, float yaw) {
        Location l = e.getLocation();
        Location at = new Location(l.getWorld(), l.getX(), l.getY() + e.getHeight(), l.getZ(), yaw, 0f);
        return at;
    }

    /** Moves a hat's pieces to the top of this entity's head, turned to yaw. */
    void follow(Worn w, LivingEntity on, float yaw) {
        Location at = top(on, yaw);
        if (w.last != null && w.last.getWorld() == at.getWorld() && w.last.distanceSquared(at) < 1.0E-6
                && Math.abs(w.last.getYaw() - at.getYaw()) < 0.01f) {
            return; // standing still: nothing to send
        }
        w.last = at;
        for (Display d : w.parts) {
            d.teleport(at);
        }
    }
}
