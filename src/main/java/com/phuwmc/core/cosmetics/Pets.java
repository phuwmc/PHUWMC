package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.cosmetics.CosmeticsSettings.PetSpec;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Breedable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pets: a real mob that follows its owner. Its own goals are taken away (it never wanders, eats, attacks
 * or runs off), it can't be hurt, pushed, sheared, ridden, leashed or fed, and it is never saved with the
 * world: a server stop or crash leaves nothing behind. It walks after its owner and is brought over when
 * it falls too far behind or the owner changes world.
 */
final class Pets {

    static final String TAG = "phuwmc_pet";

    /** body: what is seen of a pet from the resource pack; null for a mob that is seen itself. */
    record Pet(String key, Mob mob, PetBody body) {

        void remove() {
            if (body != null) {
                body.remove();
            }
            mob.remove();
        }

        boolean valid() {
            return mob.isValid() && (body == null || body.valid());
        }
    }

    private final PHUWMCCore plugin;
    private final Map<UUID, Pet> pets = new HashMap<>();

    Pets(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    Map<UUID, Pet> pets() {
        return pets;
    }

    /** Whether this entity is a pet (or a wardrobe's pet). */
    static boolean isPet(Entity e) {
        return e.getScoreboardTags().contains(TAG);
    }

    /**
     * Every few ticks: every player has the pet they should (key, or null for none), and it follows them.
     *
     * @param hideFrom players who must not see these pets (in the wardrobe)
     */
    void tick(Map<Player, String> wanted, List<Player> hideFrom, Map<String, PetSpec> specs, double follow, double teleport) {
        Map<UUID, String> want = new HashMap<>();
        Map<UUID, Player> owners = new HashMap<>();
        wanted.forEach((p, k) -> {
            owners.put(p.getUniqueId(), p);
            if (k != null) {
                want.put(p.getUniqueId(), k);
            }
        });
        for (UUID id : new ArrayList<>(pets.keySet())) {
            if (!want.containsKey(id)) {
                pets.remove(id).remove();
            }
        }
        for (Map.Entry<UUID, String> e : want.entrySet()) {
            Player owner = owners.get(e.getKey());
            PetSpec spec = specs.get(e.getValue());
            Pet pet = pets.get(e.getKey());
            if (spec == null) {
                if (pet != null) {
                    pets.remove(e.getKey()).remove();
                }
                continue;
            }
            if (pet == null || !pet.key().equals(e.getValue()) || !pet.valid()
                    || pet.body() != null && pet.mob().getWorld() != owner.getWorld()) {
                if (pet != null) {
                    pet.remove();
                }
                Mob mob = spawn(beside(owner, 1.5), spec, owner, null);
                if (mob == null) {
                    pets.remove(e.getKey());
                    continue;
                }
                for (Player h : hideFrom) {
                    h.hideEntity(plugin, mob);
                }
                pet = new Pet(e.getValue(), mob, body(spec, mob));
                pets.put(e.getKey(), pet);
            }
            follow(pet, owner, follow, teleport);
        }
    }

    void clear() {
        pets.values().forEach(Pet::remove);
        pets.clear();
    }

    /** What is seen of a pet from the resource pack, or null when its mob is the pet. */
    PetBody body(PetSpec spec, Mob mob) {
        return spec.model() == null ? null : new PetBody(plugin, spec.model(), PetRig.all().get(spec.model()), mob);
    }

    /** Every {@link PetBody#EVERY} ticks: the parts of the pets from the resource pack move. */
    void move() {
        pets.forEach((id, pet) -> {
            if (pet.body() != null && pet.mob().isValid()) {
                Player owner = plugin.getServer().getPlayer(id);
                pet.body().move(owner == null ? null : owner.getLocation());
            }
        });
    }

    /** Who sees the pets from the resource pack. */
    void show(java.util.function.Predicate<Player> sees) {
        pets.values().forEach(pet -> {
            if (pet.body() != null) {
                pet.body().show(sees);
            }
        });
    }

    /** Removes pets and hats left over from before a /reload (they are never saved, so a restart leaves none). */
    static void removeLeftovers(PHUWMCCore plugin) {
        for (org.bukkit.World w : plugin.getServer().getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (isPet(e) || e.getScoreboardTags().contains(Hats.TAG) || e.getScoreboardTags().contains(Wardrobe.TAG)) {
                    e.remove();
                }
            }
        }
    }

    /** A spot next to the player, a little behind them. */
    static Location beside(Player p, double distance) {
        Location l = p.getLocation();
        Vector back = l.getDirection().setY(0);
        if (back.lengthSquared() < 1e-4) {
            back = new Vector(0, 0, 1);
        }
        back.normalize().multiply(-distance);
        Vector side = new Vector(-back.getZ(), 0, back.getX()).normalize().multiply(0.8);
        return l.clone().add(back).add(side);
    }

    /**
     * Spawns a pet mob.
     *
     * @param onlyFor null: everyone sees it; a player: only they do (the wardrobe's pet)
     */
    Mob spawn(Location at, PetSpec spec, Player owner, Player onlyFor) {
        Class<? extends Entity> raw = spec.type().getEntityClass();
        if (raw == null || !Mob.class.isAssignableFrom(raw)) {
            return null;
        }
        @SuppressWarnings("unchecked") Class<Entity> type = (Class<Entity>) raw;
        try {
            Entity spawned = at.getWorld().spawn(at, type, (Entity e) -> {
                e.addScoreboardTag(TAG);
                e.setPersistent(false);
                e.setInvulnerable(true);
                e.setSilent(true);
                if (e instanceof LivingEntity le) {
                    le.setCollidable(false);
                    le.setRemoveWhenFarAway(false);
                    le.setCanPickupItems(false);
                }
                if (e instanceof Ageable a) {
                    if (spec.baby()) {
                        a.setBaby();
                    } else {
                        a.setAdult();
                    }
                }
                if (e instanceof Breedable b) {
                    b.setAgeLock(true);
                    b.setBreed(false);
                }
                if (owner != null) {
                    e.customName(Component.text(owner.getName() + "'s pet", NamedTextColor.GRAY));
                    e.setCustomNameVisible(false);
                }
                if (onlyFor != null) {
                    e.setVisibleByDefault(false);
                }
            });
            if (!(spawned instanceof Mob mob) || !mob.isValid()) {
                spawned.remove();
                return null;
            }
            Bukkit.getMobGoals().removeAllGoals(mob);
            mob.setInvisible(spec.model() != null);
            if (onlyFor != null) {
                mob.setAI(false);
                onlyFor.showEntity(plugin, mob);
            }
            return mob;
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Cosmetics] A " + spec.type() + " pet could not be placed: " + e);
            return null;
        }
    }

    private static void follow(Pet pet, Player owner, double follow, double teleport) {
        Mob mob = pet.mob();
        Location at = mob.getLocation(), to = owner.getLocation();
        if (at.getWorld() != to.getWorld() || at.distanceSquared(to) > teleport * teleport) {
            mob.getPathfinder().stopPathfinding();
            if (pet.body() != null) {
                pet.body().teleport(beside(owner, 1.5));
            } else {
                mob.teleport(beside(owner, 1.5));
            }
            return;
        }
        double d2 = at.distanceSquared(to);
        if (d2 > follow * follow) {
            mob.getPathfinder().moveTo(beside(owner, 1.2), d2 > follow * follow * 4 ? 1.6 : 1.15);
        } else {
            mob.getPathfinder().stopPathfinding();
            mob.lookAt(owner.getEyeLocation());
        }
    }
}
