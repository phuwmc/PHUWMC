package com.phuwmc.core.network;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A WorldEdit clipboard follows its builder from server to server (config.yml network: share-clipboards).
 * When someone who has copied something leaves a server, the clipboard is kept in the network's database
 * as a schematic; when they turn up on another server it is put back in their WorldEdit session, ready
 * to //paste. WorldEdit and FastAsyncWorldEdit are both used by name, so PHUWMC needs neither.
 */
public final class Clipboards implements Listener {

    /** A clipboard older than this is not carried over: it is yesterday's work, not what they just copied. */
    static final long FRESH_MS = 30 * 60_000L;
    /** The biggest schematic that is kept (it is already compressed). */
    static final int MOST_BYTES = 24 * 1024 * 1024;
    /** The schematic formats to try, newest first (FastAsyncWorldEdit's own, then WorldEdit's). */
    static final List<String> FORMATS = List.of("FAST_V3", "SPONGE_V3_SCHEMATIC", "FAST_V2", "SPONGE_V2_SCHEMATIC", "FAST", "SPONGE_SCHEMATIC");

    private final PHUWMCCore plugin;
    private final Network network;
    /** The clipboard (by its save time) each player was last given here, so the same one isn't given twice. */
    private final Map<UUID, Long> given = new ConcurrentHashMap<>();

    public Clipboards(PHUWMCCore plugin, Network network) {
        this.plugin = plugin;
        this.network = network;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        network.on("clipboard", e -> {
            if (e.uuid() != null && Bukkit.getPlayer(e.uuid()) != null) {
                restore(e.uuid());
            }
        });
    }

    private boolean on() {
        return network.active() && network.settings().shareClipboards() && worldEdit() && plugin.database() != null && plugin.database().isOpen();
    }

    private static boolean worldEdit() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldEdit") || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
    }

    /** Whether a clipboard saved then should be given to someone arriving now. Visible for tests. */
    public static boolean carries(long savedAt, long now, String savedOn, String thisServer, Long givenBefore) {
        return now - savedAt <= FRESH_MS && now >= savedAt && !savedOn.equalsIgnoreCase(thisServer) && (givenBefore == null || givenBefore != savedAt);
    }

    // ---- WorldEdit, by name -------------------------------------------------------------------------

    private static Object session(Player p, boolean create) throws ReflectiveOperationException {
        Object wePlayer = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter").getMethod("adapt", Player.class).invoke(null, p);
        Class<?> we = Class.forName("com.sk89q.worldedit.WorldEdit");
        Object sessions = we.getMethod("getSessionManager").invoke(we.getMethod("getInstance").invoke(null));
        for (String name : create ? new String[]{"get"} : new String[]{"getIfPresent", "get"}) {
            for (Method m : sessions.getClass().getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(wePlayer)) {
                    return m.invoke(sessions, wePlayer);
                }
            }
        }
        return null;
    }

    private static Object format(String name) throws ReflectiveOperationException {
        Class<?> formats = Class.forName("com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat");
        for (Object f : formats.getEnumConstants()) {
            if (((Enum<?>) f).name().equals(name)) {
                return f;
            }
        }
        return null;
    }

    private static Method method(Object on, String name, Class<?> arg) {
        for (Method m : on.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(arg)) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    /** The player's clipboard as a schematic: {format name, bytes}, or null when they have none. */
    private static Object[] write(Player p) throws ReflectiveOperationException, java.io.IOException {
        Object session = session(p, false);
        if (session == null) {
            return null;
        }
        Object holder;
        try {
            holder = session.getClass().getMethod("getClipboard").invoke(session);
        } catch (java.lang.reflect.InvocationTargetException empty) {
            return null; // nothing copied
        }
        Object clipboard = holder.getClass().getMethod("getClipboard").invoke(holder);
        for (String name : FORMATS) {
            Object format = format(name);
            if (format == null) {
                continue;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Method getWriter = method(format, "getWriter", OutputStream.class);
            if (getWriter == null) {
                continue;
            }
            Object writer = getWriter.invoke(format, out);
            Method write = null;
            for (Method m : writer.getClass().getMethods()) {
                if (m.getName().equals("write") && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(clipboard)) {
                    write = m;
                    break;
                }
            }
            if (write == null) {
                continue;
            }
            write.setAccessible(true);
            write.invoke(writer, clipboard);
            if (writer instanceof java.io.Closeable c) {
                c.close();
            }
            return new Object[]{name, out.toByteArray()};
        }
        return null;
    }

    private static void read(Player p, String formatName, byte[] bytes) throws ReflectiveOperationException, java.io.IOException {
        Object format = format(formatName);
        if (format == null) {
            throw new NoSuchFieldException("this server's WorldEdit has no schematic format " + formatName);
        }
        Object reader = method(format, "getReader", InputStream.class).invoke(format, new ByteArrayInputStream(bytes));
        Method read = reader.getClass().getMethod("read");
        read.setAccessible(true);
        Object clipboard = read.invoke(reader);
        if (reader instanceof java.io.Closeable c) {
            c.close();
        }
        Class<?> holderClass = Class.forName("com.sk89q.worldedit.session.ClipboardHolder");
        Object holder = null;
        for (var ctor : holderClass.getConstructors()) {
            if (ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0].isInstance(clipboard)) {
                holder = ctor.newInstance(clipboard);
                break;
            }
        }
        Object session = session(p, true);
        if (holder == null || session == null) {
            throw new NoSuchMethodException("WorldEdit's session could not be given a clipboard");
        }
        method(session, "setClipboard", holderClass).invoke(session, holder);
    }

    // ---- Leaving and arriving -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        given.remove(p.getUniqueId());
        if (!on() || !p.hasPermission("worldedit.clipboard.copy")) {
            return;
        }
        Object[] made;
        try {
            made = write(p);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Network] " + p.getName() + "'s WorldEdit clipboard could not be kept for the other servers: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
            return;
        }
        if (made == null) {
            return;
        }
        byte[] bytes = (byte[]) made[1];
        if (bytes.length > MOST_BYTES) {
            plugin.getLogger().info("[Network] " + p.getName() + "'s WorldEdit clipboard is too big to carry to the other servers ("
                    + bytes.length / (1024 * 1024) + " MB). Save it with //schem save and move the file instead.");
            return;
        }
        UUID id = p.getUniqueId();
        String server = network.settings().thisServer();
        long now = System.currentTimeMillis();
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("INSERT INTO clipboards (uuid, format, content, origin, updated) VALUES (?, ?, ?, ?, ?)"
                    + " ON CONFLICT(uuid) DO UPDATE SET format = excluded.format, content = excluded.content, origin = excluded.origin, updated = excluded.updated")) {
                st.setString(1, id.toString());
                st.setString(2, (String) made[0]);
                st.setBytes(3, bytes);
                st.setString(4, server);
                st.setLong(5, now);
                st.executeUpdate();
            }
            return null;
        }).whenComplete((v, e) -> {
            if (e != null) {
                plugin.getLogger().warning("[Network] A WorldEdit clipboard could not be saved: " + e.getMessage());
            } else {
                network.publish("clipboard", id, null); // they may already be on the other server: Velocity connects there first
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> restore(id), 40L);
    }

    private record Kept(String format, byte[] content, String origin, long updated) {
    }

    private void restore(UUID id) {
        Player there = Bukkit.getPlayer(id);
        if (!on() || there == null || !there.hasPermission("worldedit.clipboard.paste")) {
            return;
        }
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT format, content, origin, updated FROM clipboards WHERE uuid = ?")) {
                st.setString(1, id.toString());
                try (ResultSet rs = st.executeQuery()) {
                    return rs.next() ? new Kept(rs.getString(1), rs.getBytes(2), rs.getString(3), rs.getLong(4)) : null;
                }
            }
        }).whenComplete((kept, e) -> plugin.sync(() -> {
            Player p = Bukkit.getPlayer(id);
            if (e != null || kept == null || p == null
                    || !carries(kept.updated(), System.currentTimeMillis(), kept.origin(), network.settings().thisServer(), given.get(id))) {
                return;
            }
            try {
                read(p, kept.format(), kept.content());
                given.put(id, kept.updated());
                plugin.messages().send(p, "network.clipboard-came", Placeholder.unparsed("server", network.settings().display(kept.origin())));
            } catch (Throwable t) {
                plugin.getLogger().warning("[Network] " + p.getName() + "'s WorldEdit clipboard from " + kept.origin() + " could not be put back: "
                        + t.getClass().getSimpleName() + ": " + t.getMessage());
                p.sendMessage(Text.parse("<gray>Your WorldEdit clipboard could not be brought over from the other server. Use <white>//schem save</white> there instead."));
            }
        }));
    }
}
