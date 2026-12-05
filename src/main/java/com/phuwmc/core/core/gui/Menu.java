package com.phuwmc.core.core.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * An inventory menu. Items can never be taken out or put in ({@link MenuListener} cancels
 * every click and drag while one is open); a click on a slot runs that slot's action.
 *
 * Each menu belongs to one viewer. Actions must still check permissions themselves when
 * they run, because what was allowed when the menu was drawn may have changed since.
 */
public final class Menu implements InventoryHolder {

    /** What a click runs. */
    @FunctionalInterface
    public interface Action {
        void run(Player player, ClickType click);
    }

    private final Inventory inventory;
    private final UUID viewer;
    private final Map<Integer, Action> actions = new HashMap<>();
    private Runnable onClose;

    public Menu(Player viewer, int rows, Component title) {
        this.viewer = viewer.getUniqueId();
        this.inventory = Bukkit.createInventory(this, Math.max(1, Math.min(6, rows)) * 9, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public UUID viewer() {
        return viewer;
    }

    public int size() {
        return inventory.getSize();
    }

    /** Puts an item in a slot; a null action makes it decoration only. */
    public Menu set(int slot, ItemStack item, Action action) {
        if (slot < 0 || slot >= inventory.getSize()) {
            return this;
        }
        inventory.setItem(slot, item);
        if (action == null) {
            actions.remove(slot);
        } else {
            actions.put(slot, action);
        }
        return this;
    }

    public Menu fill(ItemStack item) {
        for (int i = 0; i < inventory.getSize(); i++) {
            if (inventory.getItem(i) == null) {
                inventory.setItem(i, item);
            }
        }
        return this;
    }

    public Menu onClose(Runnable onClose) {
        this.onClose = onClose;
        return this;
    }

    Action action(int slot) {
        return actions.get(slot);
    }

    void closed() {
        if (onClose != null) {
            onClose.run();
        }
    }

    public void open(Player player) {
        if (player.getUniqueId().equals(viewer)) {
            player.openInventory(inventory);
        }
    }
}
