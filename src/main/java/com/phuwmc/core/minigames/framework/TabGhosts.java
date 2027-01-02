package com.phuwmc.core.minigames.framework;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Keeps those who only watch in the tab list. A player who is hidden from another is taken out of that player's tab list by
 * the server, so a game's watchers looked as if they had left. Their line is sent again on its own: in Minecraft's own
 * spectator style (grey and slanted), and without the player ever being shown in the world.
 * <p>
 * There is no Paper call for a line without a visible player, so this sends the server's own packet. When a new server version
 * doesn't have it any more, the watchers are missing from the list again and the console says so once; nothing else changes.
 */
public final class TabGhosts {

    /** A line is sent again after this long, so a new rank or ping shows. */
    private static final long AGAIN_MS = 15_000;

    /** Who watches -> who has their line, since when. */
    private static final Map<UUID, Map<UUID, Long>> SENT = new HashMap<>();
    private static boolean broken;
    private static Method getHandle, initializing, entries, actions, send;
    private static Field connection;
    private static Constructor<?> update, entry, remove;
    private static RecordComponent[] parts;
    private static Object spectator;

    private TabGhosts() {
    }

    /**
     * Once a second for each ghost: whoever can't see them has their line.
     *
     * @param asSpectator false = the line looks like any player's (nobody may know yet that they are out)
     */
    static void keep(Plugin plugin, Player ghost, boolean asSpectator) {
        if (broken) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<UUID, Long> sent = SENT.computeIfAbsent(ghost.getUniqueId(), k -> new HashMap<>());
        Object packet = null;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer == ghost) {
                continue;
            }
            if (viewer.canSee(ghost)) {
                sent.remove(viewer.getUniqueId()); // the server does their line itself
                continue;
            }
            Long at = sent.get(viewer.getUniqueId());
            if (at != null && now - at < AGAIN_MS) {
                continue;
            }
            try {
                if (packet == null) {
                    packet = line(ghost, asSpectator);
                }
                send.invoke(connection.get(getHandle.invoke(viewer)), packet);
                sent.put(viewer.getUniqueId(), now);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                broken = true;
                plugin.getLogger().log(Level.WARNING, "[Minigames] Players who only watch can't be kept in the tab list on this server version ("
                        + e + "). Nothing else is affected.");
                return;
            }
        }
    }

    /** Takes the lines away again that were sent for this player: they left, or may not be seen at all (a vanished staff member). */
    public static void gone(Player ghost) {
        Map<UUID, Long> sent = SENT.remove(ghost.getUniqueId());
        if (sent == null || broken) {
            return;
        }
        for (UUID id : sent.keySet()) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer == null || viewer.canSee(ghost)) {
                continue;
            }
            try {
                send.invoke(connection.get(getHandle.invoke(viewer)), remove.newInstance(List.of(ghost.getUniqueId())));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return; // (said in keep)
            }
        }
    }

    /** They play again and everyone is shown them: the server's own line takes over. */
    static void over(Player ghost) {
        SENT.remove(ghost.getUniqueId());
    }

    /** A player has joined (again): they have nobody's line yet. */
    public static void joined(Player viewer) {
        SENT.values().forEach(m -> m.remove(viewer.getUniqueId()));
    }

    private static Object line(Player ghost, boolean asSpectator) throws ReflectiveOperationException {
        if (update == null) {
            link(ghost);
        }
        Object whole = initializing.invoke(null, List.of(getHandle.invoke(ghost)));
        if (!asSpectator) {
            return whole;
        }
        Object one = ((List<?>) entries.invoke(whole)).getFirst();
        Object[] values = new Object[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = parts[i].getType().isInstance(spectator) ? spectator : parts[i].getAccessor().invoke(one);
        }
        return update.newInstance(actions.invoke(whole), List.of(entry.newInstance(values)));
    }

    private static void link(Player player) throws ReflectiveOperationException {
        String protocol = "net.minecraft.network.protocol.game.";
        Class<?> updateType = Class.forName(protocol + "ClientboundPlayerInfoUpdatePacket"), entryType = Class.forName(protocol + "ClientboundPlayerInfoUpdatePacket$Entry");
        getHandle = player.getClass().getMethod("getHandle");
        connection = getHandle.getReturnType().getField("connection");
        send = connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
        initializing = updateType.getMethod("createPlayerInitializing", Collection.class);
        entries = updateType.getMethod("entries");
        actions = updateType.getMethod("actions");
        remove = Class.forName(protocol + "ClientboundPlayerInfoRemovePacket").getConstructor(List.class);
        spectator = Class.forName("net.minecraft.world.level.GameType").getField("SPECTATOR").get(null);
        parts = entryType.getRecordComponents();
        Class<?>[] types = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) {
            types[i] = parts[i].getType();
            parts[i].getAccessor().setAccessible(true);
        }
        entry = entryType.getDeclaredConstructor(types);
        entry.setAccessible(true);
        update = updateType.getConstructor(EnumSet.class, List.class);
    }
}
