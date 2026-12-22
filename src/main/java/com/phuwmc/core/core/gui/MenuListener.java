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
        hideSoon(player); // a refused click makes the server show the real items again
        // Only clicks in the menu's own slots, never the player's inventory below it.
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        if (!event.getClick().isMouseClick() && !event.getClick().isShiftClick()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastClick.put(player.getUniqueId(), now);
        if (!menu.isQuick() && last != null && now - last < CLICK_GAP_MS) {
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
            if (event.getWhoClicked() instanceof Player player) {
                hideSoon(player);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu) {
            menu.closed();
            if (menu.hidesItems() && event.getPlayer() instanceof Player player) {
                // Their real items again, unless another menu that hides them opened in the same moment.
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && !hiding(player)) {
                        player.updateInventory();
                    }
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu && menu.hidesItems() && event.getPlayer() instanceof Player player) {
            hideSoon(player);
        }
    }

    private static boolean hiding(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu menu && menu.hidesItems();
    }

    /** Next tick (after the server has sent what it was going to send): the player's own slots shown empty. */
    private void hideSoon(Player player) {
        // No check here: while a menu is being opened it is not the player's open inventory yet.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && hiding(player)) {
                HiddenItems.hide(plugin, player);
            }
        });
    }

    /** Their click timer is only needed while they are online. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        lastClick.remove(event.getPlayer().getUniqueId());
    }
}
