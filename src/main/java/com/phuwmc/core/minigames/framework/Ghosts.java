package com.phuwmc.core.minigames.framework;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * A ghost: someone watching a match as themselves, not in Minecraft's spectator mode. They fly, nobody
 * sees or hears them, nothing can touch them and they can touch nothing, but they have a hotbar, so
 * they can hold real items (the list of players to fly to, the bed that leaves, the bet ingot).
 * <p>
 * Being a ghost is written on the player, so it is always undone: when they play again, when they
 * leave, and when they next join after a crash.
 */
public final class Ghosts {

    private static final NamespacedKey KEY = new NamespacedKey("phuwmc", "ghost");

    private Ghosts() {
    }

    public static boolean is(Player p) {
        return p.getPersistentDataContainer().has(KEY, PersistentDataType.BYTE);
    }

    /** Makes this player a ghost (again): safe to call every second, it only puts right what has slipped. */
    public static void apply(Plugin plugin, Player p) {
        apply(plugin, p, null);
    }

    /**
     * @param company null = they fly and nobody sees them. Otherwise they are on foot in a viewing room, and the players
     *                this is true for (the others up there) see them; everyone else doesn't.
     */
    public static void apply(Plugin plugin, Player p, java.util.function.Predicate<Player> company) {
        if (!is(p)) {
            p.getPersistentDataContainer().set(KEY, PersistentDataType.BYTE, (byte) 1);
            p.getInventory().clear();
            p.setItemOnCursor(null);
            p.setFireTicks(0);
            p.setFallDistance(0f);
        }
        if (p.getGameMode() != GameMode.ADVENTURE) {
            p.setGameMode(GameMode.ADVENTURE);
        }
        if (company != null) {
            if (p.getAllowFlight()) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        } else {
            if (!p.getAllowFlight()) {
                p.setAllowFlight(true);
            }
            if (!p.isFlying() && !p.isOnGround()) {
                p.setFlying(true);
            }
        }
        if (!p.isInvulnerable()) {
            p.setInvulnerable(true);
        }
        if (p.isCollidable()) {
            p.setCollidable(false);
        }
        if (p.getCanPickupItems()) {
            p.setCanPickupItems(false);
        }
        if (!p.isSilent()) {
            p.setSilent(true);
        }
        if (!p.isSleepingIgnored()) {
            p.setSleepingIgnored(true);
        }
        if (company != null) {
            p.removePotionEffect(PotionEffectType.INVISIBILITY);
        } else if (!p.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false, false));
        }
        if (p.getFoodLevel() < 20) {
            p.setFoodLevel(20);
        }
        // Nobody sees a ghost, other ghosts included (an unseen player's held item would float in the air).
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p) {
                continue;
            }
            boolean sees = company != null && company.test(other);
            if (!sees && other.canSee(p)) {
                other.hidePlayer(plugin, p);
            } else if (sees && !other.canSee(p)) {
                other.showPlayer(plugin, p);
            }
        }
    }

    /**
     * Undoes it. A staff member who is vanished stays unseen ({@code staysHidden}).
     */
    public static void restore(Plugin plugin, Player p, boolean staysHidden) {
        if (!is(p)) {
            return;
        }
        p.getPersistentDataContainer().remove(KEY);
        p.setInvulnerable(false);
        p.setCollidable(true);
        p.setCanPickupItems(true);
        p.setSilent(false);
        p.setSleepingIgnored(false);
        p.removePotionEffect(PotionEffectType.INVISIBILITY);
        PotionEffect night = p.getPotionEffect(PotionEffectType.NIGHT_VISION);
        if (night != null && night.isInfinite()) {
            p.removePotionEffect(PotionEffectType.NIGHT_VISION); // given to them as a watcher (Match.watching)
        }
        if (staysHidden) {
            TabGhosts.gone(p);
        } else {
            TabGhosts.over(p);
        }
        if (p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
        p.setFallDistance(0f);
        if (!staysHidden && plugin != null) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p) {
                    other.showPlayer(plugin, p);
                }
            }
        }
    }
}
