package com.phuwmc.core.cosmetics;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Hats from the resource pack (pack/cosmetics). Players are told that the wearer has the hat on their head, so the game itself
 * keeps it there: it turns and nods with the head and never lags behind. Nothing is put in anyone's inventory. A player without
 * the pack is told nothing, as they would see a purple and black block.
 */
final class ModelHats implements Listener {

    /** A hat is told again this often: the game forgets it when the wearer changes world or armour. */
    private static final int AGAIN = 40;

    private record On(LivingEntity who, String model, ItemStack item, boolean self) {
    }

    private final Plugin plugin;
    private final Predicate<Player> sees;
    private final Map<UUID, On> on = new HashMap<>();
    private int ticks;

    ModelHats(Plugin plugin, Predicate<Player> sees) {
        this.plugin = plugin;
        this.sees = sees;
    }

    static ItemStack item(String model, String name) {
        ItemStack item = new ItemStack(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("nano", "hat/" + model));
        item.setData(DataComponentTypes.CUSTOM_NAME, Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        return item;
    }

    /** What this one wears from now on; null: nothing, and what is really on their head shows again. self: they see it too. */
    void wear(LivingEntity who, String model, String name, boolean self) {
        On now = on.get(who.getUniqueId());
        if (model == null) {
            if (now != null) {
                on.remove(who.getUniqueId());
                bare(now);
            }
            return;
        }
        if (now != null && now.who() == who && now.model().equals(model) && now.self() == self) {
            return;
        }
        if (now != null && now.self() && !self) {
            bare(now);
        }
        On next = new On(who, model, item(model, name), self);
        on.put(who.getUniqueId(), next);
        show(next);
    }

    String worn(UUID id) {
        On o = on.get(id);
        return o == null ? null : o.model();
    }

    /** Everyone who wears one and is not in this list any more takes it off. */
    void keep(Set<UUID> those) {
        for (UUID id : new ArrayList<>(on.keySet())) {
            if (!those.contains(id)) {
                bare(on.remove(id));
            }
        }
    }

    Set<UUID> wearers() {
        return new HashSet<>(on.keySet());
    }

    void tick() {
        if (++ticks % AGAIN == 0) {
            on.values().removeIf(o -> !o.who().isValid() && !(o.who() instanceof Player));
            on.values().forEach(this::show);
        }
    }

    void clear() {
        on.values().forEach(this::bare);
        on.clear();
    }

    private void show(On o) {
        for (Player p : o.who().getTrackedBy()) {
            tell(p, o);
        }
        // In Creative the game itself decides what is in the inventory, so a hat there would become a real item.
        if (o.self() && o.who() instanceof Player p && p.getGameMode() != GameMode.CREATIVE) {
            tell(p, o);
        }
    }

    private void tell(Player viewer, On o) {
        if (sees.test(viewer)) {
            viewer.sendEquipmentChange(o.who(), EquipmentSlot.HEAD, o.item());
        }
    }

    private void bare(On o) {
        var has = o.who().getEquipment();
        ItemStack real = has == null || has.getHelmet() == null ? new ItemStack(Material.AIR) : has.getHelmet();
        for (Player p : o.who().getTrackedBy()) {
            p.sendEquipmentChange(o.who(), EquipmentSlot.HEAD, real);
        }
        if (o.self() && o.who() instanceof Player p && p.isOnline()) {
            p.sendEquipmentChange(p, EquipmentSlot.HEAD, real);
        }
    }

    /** Someone comes near a wearer: they are told of the hat just after they are told of the player. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (!on.containsKey(event.getEntity().getUniqueId())) {
            return;
        }
        UUID id = event.getEntity().getUniqueId();
        Player viewer = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            On o = on.get(id);
            if (o != null && viewer.isOnline()) {
                tell(viewer, o);
            }
        }, 2L);
    }
}
