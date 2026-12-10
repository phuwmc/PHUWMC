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

    /**
     * The shared look of every menu (set by the menus module): it may draw PHUWMC's own window
     * over the chest screen through the title. One theme for /menu, /mod and every other menu.
     */
    public interface Theme {
        /** True when this viewer gets the pack-drawn window (they have PHUWMC's interface art). */
        boolean background(Player viewer);

        /** The title to show: the given one, with the window drawn behind it when {@link #background} is true. */
        Component title(Player viewer, int rows, Component title);

        /** True when this viewer's own items are hidden (on their screen only) while a menu is open. */
        default boolean hideItems(Player viewer) {
            return false;
        }
    }

    private static volatile Theme theme;

    /** Sets (or with null removes) the theme used by menus created from now on. */
    public static void theme(Theme next) {
        theme = next;
    }

    private final Inventory inventory;
    private final UUID viewer;
    private final Map<Integer, Action> actions = new HashMap<>();
    private final boolean themed;
    private final boolean hidesItems;
    private Runnable onClose;

    public Menu(Player viewer, int rows, Component title) {
        this.viewer = viewer.getUniqueId();
        int r = Math.max(1, Math.min(6, rows));
        Theme t = theme;
        boolean drawn = false, hide = false;
        Component shown = title;
        if (t != null) {
            try {
                drawn = t.background(viewer);
                shown = t.title(viewer, r, title);
                hide = t.hideItems(viewer);
            } catch (RuntimeException e) {
                drawn = false;
                shown = title;
            }
        }
        this.themed = drawn;
        this.hidesItems = hide;
        this.inventory = Bukkit.createInventory(this, r * 9, shown);
    }

    /** True when PHUWMC's own window is drawn for this menu: its slots are part of the picture, so no glass frame is needed. */
    public boolean themed() {
        return themed;
    }

    /** True when the viewer's own items are not shown under this menu. */
    public boolean hidesItems() {
        return hidesItems;
    }

    /** Removes an item and its action. */
    public Menu clear(int slot) {
        if (slot >= 0 && slot < inventory.getSize()) {
            inventory.setItem(slot, null);
            actions.remove(slot);
        }
        return this;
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
        inventory.setItem(slot, forViewer(item));
        if (action == null) {
            actions.remove(slot);
        } else {
            actions.put(slot, action);
        }
        return this;
    }

    /** Changes a slot's item and keeps its action. */
    public Menu item(int slot, ItemStack item) {
        if (slot >= 0 && slot < inventory.getSize()) {
            inventory.setItem(slot, forViewer(item));
        }
        return this;
    }

    /** A PHUWMC Icon as an item's picture needs the interface art: without it the viewer gets the plain Minecraft item. */
    private ItemStack forViewer(ItemStack item) {
        if (themed || item == null) {
            return item;
        }
        try {
            net.kyori.adventure.key.Key model = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL);
            if (model != null && model.namespace().equals("phuwmc") && model.value().startsWith("ui/")) {
                ItemStack plain = item.clone();
                plain.resetData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL);
                return plain;
            }
        } catch (RuntimeException ignored) {
            // Shown as it is.
        }
        return item;
    }

    /** Fills the empty slots (the glass frame). Does nothing when PHUWMC's own window is drawn. */
    public Menu fill(ItemStack item) {
        if (themed) {
            return this;
        }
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
