package com.phuwmc.core.cosmetics;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** What is seen of a pet from the resource pack: an item for each part, riding on the unseen mob that does the walking. */
final class PetBody {

    /** How often the parts are moved, in ticks; the player's game fills in what is between. */
    static final int EVERY = 2;

    private final Plugin plugin;
    private final PetRig rig;
    private final Mob mob;
    private final List<ItemDisplay> parts = new ArrayList<>();
    private final Set<UUID> shownTo = new HashSet<>();
    private Location last;
    private float yaw;
    private double stride, walk;
    private int ticks, hopAt = 60 + (int) (Math.random() * 120), hop = -1;
    private static final int HOP = 14;

    PetBody(Plugin plugin, String model, PetRig rig, Mob mob) {
        this.plugin = plugin;
        this.rig = rig;
        this.mob = mob;
        this.yaw = mob.getLocation().getYaw();
        Location at = mob.getLocation();
        at.setYaw(0);
        at.setPitch(0);
        for (PetRig.Part part : rig.parts()) {
            if (!part.drawn()) {
                parts.add(null);
                continue;
            }
            ItemStack item = new ItemStack(Material.PAPER);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("nano", "pet/" + model + "/" + part.name()));
            parts.add(at.getWorld().spawn(at, ItemDisplay.class, d -> {
                d.addScoreboardTag(Hats.TAG);
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setItemStack(item);
                d.setViewRange(0.6f);
            }));
        }
        ride();
        move(null);
    }

    private void ride() {
        parts.stream().filter(java.util.Objects::nonNull).forEach(mob::addPassenger);
    }

    boolean valid() {
        return mob.isValid() && parts.stream().allMatch(d -> d == null || d.isValid());
    }

    void remove() {
        parts.stream().filter(java.util.Objects::nonNull).forEach(Entity::remove);
        parts.clear();
    }

    /** The mob can't be moved to another place with something on its back. */
    void teleport(Location to) {
        mob.eject();
        mob.teleport(to);
        parts.stream().filter(java.util.Objects::nonNull).forEach(d -> d.teleport(new Location(to.getWorld(), to.getX(), to.getY(), to.getZ(), 0, 0)));
        ride();
        last = null;
    }

    /** Who sees it: those with the pack, and not those in the wardrobe (or the one it is for). */
    void show(Predicate<Player> sees) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boolean want = sees.test(p);
            if (want && shownTo.add(p.getUniqueId())) {
                parts.stream().filter(java.util.Objects::nonNull).forEach(d -> p.showEntity(plugin, d));
            } else if (!want && shownTo.remove(p.getUniqueId())) {
                parts.stream().filter(java.util.Objects::nonNull).forEach(d -> p.hideEntity(plugin, d));
            }
        }
        shownTo.removeIf(id -> plugin.getServer().getPlayer(id) == null);
    }

    /** One step of its movement. It looks where it goes, and at its owner when it stands. */
    void move(Location owner) {
        ticks += EVERY;
        Location now = mob.getLocation();
        double dx = last == null ? 0 : now.getX() - last.getX(), dz = last == null ? 0 : now.getZ() - last.getZ();
        double went = Math.sqrt(dx * dx + dz * dz);
        last = now;
        walk += (Math.min(1, went / EVERY * 9) - walk) * 0.35;
        boolean walks = walk > 0.06;
        stride += Math.min(went, 1) * 4.2 / rig.scale();
        float to = yaw;
        if (went > 0.02) {
            to = (float) Math.toDegrees(Math.atan2(-dx, dz));
        } else if (owner != null && owner.getWorld() == now.getWorld()) {
            double ox = owner.getX() - now.getX(), oz = owner.getZ() - now.getZ();
            if (ox * ox + oz * oz > 0.1) {
                to = (float) Math.toDegrees(Math.atan2(-ox, oz));
            }
        } else if (owner == null) {
            to = now.getYaw();
        }
        float by = ((to - yaw) % 360 + 540) % 360 - 180;
        yaw += Math.clamp(by, -24, 24);
        if (walks) {
            hop = -1;
            hopAt = ticks + 100 + (int) (Math.random() * 160);
        } else if (hop < 0 && ticks >= hopAt) {
            hop = 0;
        }
        if (hop >= 0 && (hop += EVERY) > HOP) {
            hop = -1;
            hopAt = ticks + 120 + (int) (Math.random() * 200);
        }
        boolean jumps = hop >= 0;
        if (!walks && !jumps && Math.abs(by) < 1 && ticks % (EVERY * 2) != 0) {
            return; // standing still: half as often is enough
        }
        List<PetRig.Placed> pose = rig.pose(new PetRig.Motion(yaw, stride, walks ? walk : 0, ticks / 20.0, jumps ? hop / (double) HOP : 0));
        int over = walks || jumps ? EVERY + 1 : EVERY * 2 + 1;
        for (int i = 0; i < parts.size(); i++) {
            ItemDisplay d = parts.get(i);
            PetRig.Placed p = pose.get(i);
            if (d == null || p == null) {
                continue;
            }
            // A rider sits on the mob's back: what is drawn starts at its feet.
            float back = (float) Math.max(0, d.getLocation().getY() - now.getY());
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(over);
            d.setTransformation(new Transformation(new Vector3f(p.at()).add(0, -back, 0), p.turned(), new Vector3f(rig.scale()), new Quaternionf()));
        }
    }
}
