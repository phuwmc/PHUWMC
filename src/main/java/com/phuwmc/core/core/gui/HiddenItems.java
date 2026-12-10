package com.phuwmc.core.core.gui;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.logging.Level;

/**
 * Hides the player's own items while a menu is open, on their screen only: the game always
 * draws the player's inventory under a chest menu, and a menu whose window is PHUWMC's own
 * picture has no slots there. Nothing is taken or moved: the server tells that one client the
 * lower slots are empty, and tells it the truth again when the menu closes
 * ({@link Player#updateInventory()}).
 *
 * Paper has no call for "send this player a made-up window", so this reaches the server's own
 * classes by name. If a Minecraft update renames them, hiding switches itself off (one line in
 * the console) and the items simply show, as before.
 */
final class HiddenItems {

    private static volatile boolean broken;
    private static Method getHandle, getStateId, getItem, send;
    private static java.lang.reflect.Field containerMenu, containerId, slots, connection;
    private static Constructor<?> packet;
    private static Method withSize;
    private static Object empty;

    private HiddenItems() {
    }

    /** Shows the open menu's own slots as they are and the player's slots under it as empty. */
    static void hide(Plugin plugin, Player player) {
        if (broken) {
            return;
        }
        try {
            if (packet == null) {
                link(player);
            }
            Object handle = getHandle.invoke(player);
            Object menu = containerMenu.get(handle);
            List<?> all = (List<?>) slots.get(menu);
            int top = player.getOpenInventory().getTopInventory().getSize();
            if (top <= 0 || top >= all.size()) {
                return;
            }
            @SuppressWarnings("unchecked")
            List<Object> items = (List<Object>) withSize.invoke(null, all.size(), empty);
            for (int i = 0; i < top; i++) {
                items.set(i, getItem.invoke(all.get(i)));
            }
            Object p = packet.newInstance(containerId.getInt(menu), (int) getStateId.invoke(menu), items, empty);
            send.invoke(connection.get(handle), p);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            plugin.getLogger().log(Level.WARNING, "Menus can't hide the player's items on this server version (" + e
                    + "). They are shown under the menu instead; nothing else is affected.");
        }
    }

    static boolean working() {
        return !broken;
    }

    private static void link(Player player) throws ReflectiveOperationException {
        getHandle = player.getClass().getMethod("getHandle");
        Class<?> serverPlayer = getHandle.getReturnType();
        Class<?> menu = Class.forName("net.minecraft.world.inventory.AbstractContainerMenu");
        Class<?> item = Class.forName("net.minecraft.world.item.ItemStack");
        Class<?> list = Class.forName("net.minecraft.core.NonNullList");
        Class<?> slot = Class.forName("net.minecraft.world.inventory.Slot");
        Class<?> packetType = Class.forName("net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket");
        containerMenu = serverPlayer.getField("containerMenu");
        connection = serverPlayer.getField("connection");
        containerId = menu.getField("containerId");
        slots = menu.getField("slots");
        getStateId = menu.getMethod("getStateId");
        getItem = slot.getMethod("getItem");
        empty = item.getField("EMPTY").get(null);
        withSize = list.getMethod("withSize", int.class, Object.class);
        send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
        Constructor<?> found = null;
        for (Constructor<?> c : packetType.getConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length == 4 && t[0] == int.class && t[1] == int.class && t[2].isAssignableFrom(list) && t[3] == item) {
                found = c;
            }
        }
        if (found == null) {
            throw new NoSuchMethodException("ClientboundContainerSetContentPacket(int, int, List, ItemStack)");
        }
        packet = found;
    }
}
