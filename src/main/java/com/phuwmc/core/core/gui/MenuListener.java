package com.phuwmc.core.core.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes {@link Menu}s safe: while one is open every click and drag is cancelled (shift-click,
 * number keys, double-click collect, dropping...), so no item can ever leave or enter it.
 * Only a plain click on a slot of the menu itself runs that slot's action, by its owner,
 * at most once every 150 ms.
 */
public final class MenuListener implements Listener {

    private static final long CLICK_GAP_MS = 150;

    private final Plugin plugin;
    private final Map<UUID, Long> lastClick = new ConcurrentHashMap<>();

    public MenuListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !player.getUniqueId().equals(menu.viewer())) {
            return;
        }
        // Only clicks in the menu's own slots, never the player's inventory below it.
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        if (!event.getClick().isMouseClick() && !event.getClick().isShiftClick()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastClick.put(player.getUniqueId(), now);
        if (last != null && now - last < CLICK_GAP_MS) {
            return;
        }
        Menu.Action action = menu.action(event.getRawSlot());
        if (action != null) {
            // Next tick: opening another inventory from inside a click event is unsafe.
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    action.run(player, event.getClick());
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu) {
            menu.closed();
        }
    }
}
