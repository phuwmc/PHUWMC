package com.phuwmc.core.network;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Database;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Servers behind Velocity that share one MySQL database (config.yml network). They talk through the
 * database, so it works even when nobody is online on one side (Velocity's own messaging needs a player):
 * <ul>
 *   <li><b>events</b>: rows in network_events, read by every server about once a second (rank changed,
 *       player banned, a chat line...). Handlers are registered with {@link #on}.</li>
 *   <li><b>status</b>: each server writes its state to server_status every few seconds (who is on it, and
 *       on the game server the Nano Games session), so the lobby can show it.</li>
 *   <li><b>join notes</b>: before sending a player to the game server, the lobby writes what they want
 *       ("party": join Nano Games); the game server reads it when they arrive.</li>
 * </ul>
 * Players are moved with Velocity's standard BungeeCord-channel "Connect" message.
 */
public final class Network implements Listener {

    /** A message from another server. */
    public record Event(long id, String origin, String kind, UUID uuid, String data) {
    }

    /** What a server last said about itself. */
    public record Status(String server, long updated, List<String> players, Map<String, String> data, Map<String, String> ids) {
        public boolean online() {
            return System.currentTimeMillis() - updated < OFFLINE_AFTER_MS;
        }
    }

    static final long OFFLINE_AFTER_MS = 15_000;
    private static final String CHANNEL = "BungeeCord";
    private static final Gson GSON = new Gson();

    private final PHUWMCCore plugin;
    private volatile NetworkSettings settings;
    private final Map<String, Consumer<Event>> handlers = new ConcurrentHashMap<>();
    private final Map<String, Supplier<Map<String, String>>> statusParts = new ConcurrentHashMap<>();
    private final Map<String, java.util.function.BiConsumer<Player, String>> arrivals = new ConcurrentHashMap<>();
    /** When each player last joined another server of the network (from its "arrived" event). */
    private final Map<UUID, Long> arrivedElsewhere = new ConcurrentHashMap<>();
    private volatile Map<String, Status> statuses = Map.of();
    /** When each player, by name, was last on another server. */
    private final Map<String, Long> lastElsewhere = new ConcurrentHashMap<>();
    /** Players this server sent elsewhere a moment ago: their quit message is left out. */
    private final Map<UUID, Long> sentAway = new ConcurrentHashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private volatile Inbox inbox = new Inbox(-1);
    private volatile boolean polling;
    private boolean started;

    /** network.return-after-session, as it is now: /phuwmc reload and the settings menu change it without a restart. */
    private volatile boolean returnAfterSession;

    public void returnAfterSession(boolean on) {
        returnAfterSession = on;
    }

    public boolean returnAfterSession() {
        return returnAfterSession;
    }

    /** Whether "after a session" is a choice on this server: the game server of a network, not its lobby. */
    public boolean choosesReturn() {
        return started && settings.runsGames() && !settings.isLobby();
    }

    public Network(PHUWMCCore plugin, NetworkSettings settings) {
        this.plugin = plugin;
        this.returnAfterSession = settings.returnAfterSession();
        // What Velocity called this server last time wins over config.yml's this-server, so that never needs setting.
        String learned = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(nameFile()).getString("name", "");
        String name = NetworkSettings.effectiveName(settings.thisServer(), learned);
        if (settings.enabled() && !name.equals(settings.thisServer())) {
            plugin.getLogger().info("[Network] This server is \"" + name + "\" (what Velocity calls it), not \"" + settings.thisServer()
                    + "\" as config.yml network: this-server says. Velocity's name is used.");
        }
        this.settings = name.equals(settings.thisServer()) ? settings : settings.withThisServer(name);
    }

    private java.io.File nameFile() {
        return new java.io.File(plugin.getDataFolder(), "data/proxy-name.yml");
    }

    /**
     * Velocity has said what it calls this server. It is remembered for the next start, and if it is not the
     * name in use, it is used from now on.
     */
    public void learned(String name) {
        if (name == null || name.isBlank()) {
            return;
        }
        String n = name.trim().toLowerCase(java.util.Locale.ROOT);
        velocityName = name;
        java.io.File file = nameFile();
        if (!n.equals(org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file).getString("name", ""))) {
            var y = new org.bukkit.configuration.file.YamlConfiguration();
            y.set("name", n);
            y.setComments("name", java.util.List.of("What the proxy calls this server. PHUWMC writes this; it wins over config.yml network: this-server."));
            try {
                file.getParentFile().mkdirs();
                com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), y.saveToString());
            } catch (Exception e) {
                plugin.getLogger().warning("[Network] Could not save data/proxy-name.yml: " + e.getMessage());
            }
        }
        if (!n.equals(settings.thisServer())) {
            String was = settings.thisServer();
            settings = settings.withThisServer(n);
            if (settings.enabled()) {
                plugin.getLogger().warning("[Network] Velocity calls this server \"" + n + "\"; config.yml said \"" + was + "\". It is \"" + n
                        + "\" from now on (" + (settings.isLobby() ? "the lobby" : settings.runsGames() ? "runs Nano Games" : "neither the lobby nor the game server")
                        + "). Restart once so every part of the plugin starts with it.");
            }
        }
    }

    public NetworkSettings settings() {
        return settings;
    }

    /** The network is on and this server talks to the others. */
    public boolean active() {
        return started;
    }

    private volatile String velocityName;

    /** What Velocity calls this server, once a player has joined through it (null before). */
    public String velocityName() {
        return velocityName;
    }

    /** Nano Games runs on another server: joining it here sends players there. */
    public boolean routesGames() {
        return started && !settings.runsGames();
    }

    /** This is the game server of a network, with a lobby elsewhere to send players back to. */
    public boolean returnsToLobby() {
        return started && settings.runsGames() && !settings.isLobby() && returnAfterSession;
    }

    // ---- Start and stop ----------------------------------------------------------------------

    public void start() {
        if (!settings.enabled()) {
            return;
        }
        Database db = plugin.database();
        if (db == null || !db.isOpen() || db.kind() != Database.Kind.MYSQL) {
            plugin.getLogger().warning("[Network] network.enabled is true, but storage is not a MySQL database"
                    + " (config.yml storage: type: mysql). The servers can't talk to each other; the network is off.");
            return;
        }
        try {
            inbox = new Inbox(db.<Long>query(c -> {
                try (var st = c.createStatement(); var rs = st.executeQuery("SELECT MAX(id) FROM network_events")) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            }).get(10, java.util.concurrent.TimeUnit.SECONDS));
        } catch (Exception e) {
            plugin.getLogger().warning("[Network] Could not read the network events: " + e.getMessage() + ". The network is off.");
            return;
        }
        started = true;
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, (channel, player, message) -> {
            // Velocity's answer to GetServer: what it calls this server.
            try {
                var in = ByteStreams.newDataInput(message);
                if (in.readUTF().equals("GetServer")) {
                    learned(in.readUTF());
                }
            } catch (RuntimeException ignored) {
                // another plugin's message on the same channel
            }
        });
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        on("chat", this::showChat);
        on("arrived", e -> {
            if (e.uuid() != null) {
                arrivedElsewhere.put(e.uuid(), System.currentTimeMillis());
            }
        });
        on("left", e -> {
            if (e.uuid() != null) {
                arrivedElsewhere.remove(e.uuid());
            }
            if (e.data() != null) {
                lastElsewhere.remove(e.data()); // so coming back a moment later is a join again
            }
        });
        on("say", this::showSay);
        placeholders();
        tasks.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::poll, 20L, 20L));
        tasks.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::writeStatus, 5L, 60L));
        if (settings.isLobby()) {
            tasks.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::cleanUp, 200L, 1200L));
        }
        plugin.getLogger().info("[Network] This is " + settings.thisServer() + (settings.isLobby() ? " (the lobby)" : "")
                + (settings.runsGames() ? " (runs Nano Games)" : "") + ". Lobby: " + settings.lobby() + ", games: " + settings.games() + ".");
    }

    public void stop() {
        if (!started) {
            return;
        }
        started = false;
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        HandlerList.unregisterAll(this);
        Database db = plugin.database();
        if (db != null && db.isOpen()) {
            try {
                db.query(c -> {
                    try (PreparedStatement st = c.prepareStatement("UPDATE server_status SET updated = ? WHERE server = ?")) {
                        // Below zero = stopped at that time: offline at once for the other servers, and the Network
                        // Studio still lists the server and knows when it was last on.
                        st.setLong(1, -System.currentTimeMillis());
                        st.setString(2, settings.thisServer());
                        st.executeUpdate();
                    }
                    return null;
                }).get(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // the others see it go offline a few seconds later anyway
            }
        }
        try {
            plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL);
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL);
        } catch (IllegalArgumentException ignored) {
            // not registered
        }
    }

    // ---- Events ------------------------------------------------------------------------------

    /**
     * Runs {@code handler} (on the main thread) for every event of this kind from another server. One
     * handler per kind: registering again (a module reloading) replaces it.
     */
    public void on(String kind, Consumer<Event> handler) {
        handlers.put(kind, handler);
    }

    /** Tells another server ({@code target}), or every other server ("*"). Any thread. */
    public void publish(String target, String kind, UUID uuid, String data) {
        if (!started) {
            return;
        }
        long now = System.currentTimeMillis();
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement(
                    "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, ?, ?, ?)")) {
                st.setLong(1, now);
                st.setString(2, settings.thisServer());
                st.setString(3, target);
                st.setString(4, kind);
                st.setString(5, uuid == null ? null : uuid.toString());
                st.setString(6, data);
                st.executeUpdate();
            }
            return null;
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Network] Could not tell the other servers (" + kind + "): " + e.getMessage());
            return null;
        });
    }

    /** Tells every other server. */
    public void publish(String kind, UUID uuid, String data) {
        publish("*", kind, uuid, data);
    }

    private void poll() {
        if (polling || !started) {
            return;
        }
        polling = true;
        Inbox in = inbox;
        long after = in.after();
        String self = settings.thisServer();
        plugin.database().query(c -> {
            List<Event> out = new ArrayList<>();
            try (PreparedStatement st = c.prepareStatement("SELECT id, origin, kind, uuid, data FROM network_events"
                    + " WHERE id > ? AND origin <> ? AND (target = '*' OR target = ?) ORDER BY id LIMIT 500")) {
                st.setLong(1, after);
                st.setString(2, self);
                st.setString(3, self);
                try (ResultSet rs = st.executeQuery()) {
                    while (rs.next()) {
                        String u = rs.getString(4);
                        out.add(new Event(rs.getLong(1), rs.getString(2), rs.getString(3), u == null ? null : UUID.fromString(u), rs.getString(5)));
                    }
                }
            }
            return out;
        }).whenComplete((result, error) -> plugin.sync(() -> {
            polling = false;
            if (error != null || result == null) {
                return;
            }
            for (Event e : in.take(result)) {
                Consumer<Event> h = handlers.get(e.kind());
                if (h == null) {
                    continue;
                }
                try {
                    h.accept(e);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("[Network] Handling " + e.kind() + " from " + e.origin() + " failed: " + ex);
                }
            }
        }));
    }

    /** The lobby clears out old events and notes now and then. */
    private void cleanUp() {
        long now = System.currentTimeMillis();
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("DELETE FROM network_events WHERE time < ?")) {
                st.setLong(1, now - 10 * 60_000L);
                st.executeUpdate();
            }
            try (PreparedStatement st = c.prepareStatement("DELETE FROM join_notes WHERE created < ?")) {
                st.setLong(1, now - 5 * 60_000L);
                st.executeUpdate();
            }
            return null;
        });
        sentAway.values().removeIf(t -> now - t > 60_000);
    }

    // ---- Status ------------------------------------------------------------------------------

    /** Adds to this server's status: {@code part} is called on the main thread every few seconds. */
    public void statusPart(String name, Supplier<Map<String, String>> part) {
        statusParts.put(name, part);
    }

    private void writeStatus() {
        if (!started) {
            return;
        }
        List<String> names = new ArrayList<>();
        Map<String, String> ids = new HashMap<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!plugin.isVanished(p)) {
                names.add(p.getName());
                ids.put(p.getName(), p.getUniqueId().toString());
            }
        }
        long cutoff = System.currentTimeMillis() - 120_000;
        arrivedElsewhere.values().removeIf(t -> t < cutoff);
        lastElsewhere.values().removeIf(t -> t < cutoff);
        Map<String, String> data = new HashMap<>();
        statusParts.forEach((name, part) -> {
            try {
                Map<String, String> got = part.get();
                if (got != null) {
                    got.forEach((k, v) -> data.put(name + "." + k, v));
                }
            } catch (RuntimeException e) {
                plugin.getLogger().fine("[Network] Status part " + name + " failed: " + e);
            }
        });
        Map<String, Object> json = new HashMap<>();
        json.put("players", names);
        json.put("ids", ids);
        json.put("data", data);
        String body = GSON.toJson(json);
        long now = System.currentTimeMillis();
        String self = settings.thisServer();
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("INSERT INTO server_status (server, updated, data) VALUES (?, ?, ?)"
                    + " ON CONFLICT(server) DO UPDATE SET updated = excluded.updated, data = excluded.data")) {
                st.setString(1, self);
                st.setLong(2, now);
                st.setString(3, body);
                st.executeUpdate();
            }
            Map<String, Status> all = new HashMap<>();
            try (var st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT server, updated, data FROM server_status")) {
                while (rs.next()) {
                    all.put(rs.getString(1), parse(rs.getString(1), rs.getLong(2), rs.getString(3)));
                }
            }
            return all;
        }).whenComplete((all, error) -> {
            if (all != null) {
                statuses = Map.copyOf(all);
                long seen = System.currentTimeMillis();
                all.values().stream().filter(s -> s.online() && !s.server().equals(settings.thisServer()))
                        .forEach(s -> s.players().forEach(name -> lastElsewhere.put(name, seen)));
            }
        });
    }

    static Status parse(String server, long updated, String body) {
        List<String> players = List.of();
        Map<String, String> data = Map.of();
        Map<String, String> ids = Map.of();
        try {
            Map<String, Object> json = GSON.fromJson(body, new TypeToken<Map<String, Object>>() { }.getType());
            if (json != null) {
                if (json.get("players") instanceof List<?> list) {
                    players = list.stream().map(String::valueOf).toList();
                }
                if (json.get("data") instanceof Map<?, ?> map) {
                    Map<String, String> d = new HashMap<>();
                    map.forEach((k, v) -> d.put(String.valueOf(k), String.valueOf(v)));
                    data = d;
                }
                if (json.get("ids") instanceof Map<?, ?> map) {
                    Map<String, String> d = new HashMap<>();
                    map.forEach((k, v) -> d.put(String.valueOf(k), String.valueOf(v)));
                    ids = d;
                }
            }
        } catch (RuntimeException ignored) {
            // a status we can't read counts as empty
        }
        return new Status(server, updated, players, data, ids);
    }

    /** What a server last said about itself (null if it never has); check {@link Status#online()}. */
    public Status status(String server) {
        return statuses.get(server);
    }

    /** Everyone on every server that is online (this one included), by server. */
    public Map<String, Status> statuses() {
        return statuses;
    }

    /** Players on every online server, this one counted live. */
    /** Players on the other servers of the network (safe from any thread). */
    public int onlineElsewhere() {
        int n = 0;
        for (Status s : statuses.values()) {
            if (s.online() && !s.server().equals(settings.thisServer())) {
                n += s.players().size();
            }
        }
        return n;
    }

    public int onlineEverywhere() {
        int n = onlineElsewhere();
        return n + (int) plugin.getServer().getOnlinePlayers().stream().filter(p -> !plugin.isVanished(p)).count();
    }

    /** The names of the players on the other servers of the network. */
    public List<String> namesElsewhere() {
        List<String> out = new ArrayList<>();
        for (Status s : statuses.values()) {
            if (s.online() && !s.server().equals(settings.thisServer())) {
                out.addAll(s.players());
            }
        }
        return out;
    }

    /** Someone on another server of the network. */
    public record Remote(UUID uuid, String name, String server) {
    }

    /** Everyone on the other servers of the network (vanished players are never listed). */
    public List<Remote> playersElsewhere() {
        List<Remote> out = new ArrayList<>();
        for (Status s : statuses.values()) {
            if (!s.online() || s.server().equals(settings.thisServer())) {
                continue;
            }
            for (String name : s.players()) {
                UUID id = null;
                try {
                    String raw = s.ids().get(name);
                    id = raw == null ? null : UUID.fromString(raw);
                } catch (IllegalArgumentException ignored) {
                    // an older version on that server: no ids
                }
                if (id != null) {
                    out.add(new Remote(id, name, s.server()));
                }
            }
        }
        return out;
    }

    /** The player of this name on another server (any capitals), or null. */
    public Remote elsewhere(String name) {
        for (Remote r : playersElsewhere()) {
            if (r.name().equalsIgnoreCase(name)) {
                return r;
            }
        }
        return null;
    }

    /** The player on another server, or null. */
    public Remote elsewhere(UUID id) {
        for (Remote r : playersElsewhere()) {
            if (r.uuid().equals(id)) {
                return r;
            }
        }
        return null;
    }

    /** Whether this player joined another server of the network in the last {@code withinMs}. */
    public boolean arrivedElsewhere(UUID id, long withinMs) {
        Long t = arrivedElsewhere.get(id);
        return t != null && System.currentTimeMillis() - t < withinMs;
    }

    /**
     * Removes a player from the whole network with this screen. A plain kick on a server behind Velocity
     * only drops them onto the lobby; Velocity is asked to disconnect them, and the plain kick follows if it didn't.
     */
    public void kick(Player p, Component reason) {
        if (!started) {
            p.kick(reason);
            return;
        }
        UUID id = p.getUniqueId();
        try {
            ByteArrayDataOutput out = ByteStreams.newDataOutput();
            out.writeUTF("KickPlayerRaw");
            out.writeUTF(p.getName());
            out.writeUTF(GsonComponentSerializer.gson().serialize(reason));
            p.sendPluginMessage(plugin, CHANNEL, out.toByteArray());
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                Player still = plugin.getServer().getPlayer(id);
                if (still != null) {
                    still.kick(reason);
                }
            }, 20L);
        } catch (RuntimeException e) {
            p.kick(reason);
        }
    }

    /** Shows a line to everyone on every server (join, leave and welcome lines). This server shows it itself. */
    public void say(Component line) {
        if (started && line != null) {
            publish("say", null, GsonComponentSerializer.gson().serialize(line));
        }
    }

    private void showSay(Event e) {
        if (e.data() == null) {
            return;
        }
        Component line;
        try {
            line = GsonComponentSerializer.gson().deserialize(e.data());
        } catch (RuntimeException ex) {
            return;
        }
        plugin.getServer().getConsoleSender().sendMessage(line);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!com.phuwmc.core.core.Calm.quiet(p)) {
                p.sendMessage(line);
            }
        }
    }

    /** Whether this player was just seen on another server (they are moving across, not new to the network). */
    public boolean seenElsewhere(String name) {
        for (Status s : statuses.values()) {
            if (s.online() && !s.server().equals(settings.thisServer()) && s.players().contains(name)) {
                return true;
            }
        }
        return false;
    }

    /** Whether this player who joins here comes from another server: that one may have said already that they are gone. */
    public boolean comesFromElsewhere(Player p) {
        Long t = lastElsewhere.get(p.getName());
        return t != null && System.currentTimeMillis() - t < 20_000 || seenElsewhere(p.getName()) || arrivedElsewhere(p.getUniqueId(), 30_000);
    }

    /** This player left the whole network from here: every server is told, and their next join is a join again. */
    public void leftNetwork(UUID id, String name) {
        lastElsewhere.remove(name);
        publish("left", id, name);
    }

    // ---- Moving players ----------------------------------------------------------------------

    /** Sends a player to another server through Velocity. */
    public void send(Player p, String server) {
        if (!started || server.equals(settings.thisServer())) {
            return;
        }
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Connect");
        out.writeUTF(server);
        sentAway.put(p.getUniqueId(), System.currentTimeMillis());
        Runnable go = () -> p.sendPluginMessage(plugin, CHANNEL, out.toByteArray());
        if (plugin.transitions() != null && plugin.transitions().isEnabled()) {
            plugin.transitions().leave(p, go); // once the screen is dark
        } else {
            go.run();
        }
    }

    /** Back to the lobby (/lobby). */
    public void sendToLobby(Player p) {
        send(p, settings.lobby());
    }

    /** What to do with a player who arrives with a note of this kind ("party": join Nano Games). */
    public void onArrival(String kind, Consumer<Player> action) {
        arrivals.put(kind, (p, data) -> action.accept(p));
    }

    /** The same, for a note that carries something (who to teleport to). */
    public void onArrival(String kind, java.util.function.BiConsumer<Player, String> action) {
        arrivals.put(kind, action);
    }

    /**
     * Sends a player to the game server to do something there ({@code kind}, see {@link #onArrival}).
     * If the game server is offline they stay, and are told.
     */
    public void sendToGames(Player p, String kind) {
        Status games = status(settings.games());
        if (games == null || !games.online()) {
            plugin.messages().send(p, "network.games-offline", Placeholder.unparsed("server", settings.display(settings.games())));
            return;
        }
        plugin.messages().send(p, "network.sending", Placeholder.unparsed("server", settings.display(settings.games())));
        sendWithNote(p, settings.games(), kind, null);
    }

    /** Sends a player to {@code target} with a note for it: what to do with them when they arrive ({@link #onArrival}). */
    public void sendWithNote(Player p, String target, String kind, String data) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("INSERT INTO join_notes (uuid, target, kind, data, created) VALUES (?, ?, ?, ?, ?)"
                    + " ON CONFLICT(uuid) DO UPDATE SET target = excluded.target, kind = excluded.kind, data = excluded.data,"
                    + " created = excluded.created")) {
                st.setString(1, id.toString());
                st.setString(2, target);
                st.setString(3, kind);
                st.setString(4, data);
                st.setLong(5, now);
                st.executeUpdate();
            }
            return null;
        }).whenComplete((ok, error) -> plugin.sync(() -> {
            Player still = plugin.getServer().getPlayer(id);
            if (error != null) {
                plugin.getLogger().warning("[Network] Could not save where " + p.getName() + " is going: " + error.getMessage());
            }
            if (still != null) {
                send(still, target);
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        if (velocityName == null) {
            // Ask Velocity what it calls this server (the answer needs a player to travel through).
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && started) {
                    ByteArrayDataOutput ask = ByteStreams.newDataOutput();
                    ask.writeUTF("GetServer");
                    p.sendPluginMessage(plugin, CHANNEL, ask.toByteArray());
                }
            }, 40L);
        }
        long now = System.currentTimeMillis();
        String self = settings.thisServer();
        // The other servers learn at once that this player is on the network (not waiting for the next status).
        publish("arrived", id, null);
        arrivedElsewhere.remove(id);
        plugin.getServer().getScheduler().runTask(plugin, this::writeStatus);
        plugin.database().query(c -> {
            String[] kind = null;
            try (PreparedStatement st = c.prepareStatement("SELECT kind, created, data FROM join_notes WHERE uuid = ? AND target = ?")) {
                st.setString(1, id.toString());
                st.setString(2, self);
                try (ResultSet rs = st.executeQuery()) {
                    if (rs.next() && now - rs.getLong(2) < 2 * 60_000L) {
                        kind = new String[]{rs.getString(1), rs.getString(3)};
                    }
                }
            }
            try (PreparedStatement st = c.prepareStatement("DELETE FROM join_notes WHERE uuid = ? AND target = ?")) {
                st.setString(1, id.toString());
                st.setString(2, self);
                st.executeUpdate();
            }
            return kind;
        }).whenComplete((kind, error) -> {
            if (kind == null) {
                return;
            }
            java.util.function.BiConsumer<Player, String> action = arrivals.get(kind[0]);
            if (action == null) {
                return;
            }
            // A moment after joining, once spawn and the join messages are done.
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                Player still = plugin.getServer().getPlayer(id);
                if (still != null) {
                    action.accept(still, kind[1]);
                }
            }, 10L);
        });
    }

    /** This player is leaving for another server of the network (sent from here a moment ago). */
    public boolean leavingForNetwork(UUID id) {
        Long t = sentAway.get(id);
        return t != null && System.currentTimeMillis() - t < 15_000;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // Kept a little while: the quit message reads it first (it runs before this).
        UUID id = event.getPlayer().getUniqueId();
        if (!plugin.isEnabled()) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> sentAway.remove(id), 100L);
        plugin.getServer().getScheduler().runTask(plugin, this::writeStatus);
    }

    // ---- Shared chat -------------------------------------------------------------------------

    /** Chat outside games goes to the other servers too (network.shared-chat). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!settings.sharedChat()) {
            return;
        }
        Player p = event.getPlayer();
        var minigames = plugin.minigames();
        if (minigames != null && minigames.inSession(p.getUniqueId())) {
            return; // chat in a game stays in that game
        }
        Component line = event.renderer().render(p, p.displayName(), event.message(), plugin.getServer().getConsoleSender());
        publish("chat", p.getUniqueId(), GsonComponentSerializer.gson().serialize(line));
    }

    /** A chat line from another server: shown to everyone here who isn't in a game. */
    public void showChat(Event e) {
        if (!settings.sharedChat() || e.data() == null) {
            return;
        }
        Component line;
        try {
            line = GsonComponentSerializer.gson().deserialize(e.data());
        } catch (RuntimeException ex) {
            return;
        }
        Component tag = settings.chatTag().isBlank() ? Component.empty()
                : com.phuwmc.core.core.Text.parse(settings.chatTag(), Placeholder.unparsed("server", settings.display(e.origin())));
        Component full = tag.append(line);
        var minigames = plugin.minigames();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (minigames == null || !minigames.inSession(p.getUniqueId())) {
                p.sendMessage(full);
            }
        }
        plugin.getServer().getConsoleSender().sendMessage(full);
    }

    /** For tests and /phuwmc info: the state in one line. */
    public String describe() {
        if (!started) {
            return settings.enabled() ? "on in config.yml, but not running (see the console)" : "off";
        }
        StringBuilder sb = new StringBuilder("this is " + settings.thisServer());
        for (Status s : statuses.values()) {
            if (!s.server().equals(settings.thisServer())) {
                sb.append("; ").append(s.server()).append(": ").append(s.online() ? s.players().size() + " online" : "offline");
            }
        }
        return sb.toString();
    }

    /**
     * %network_online% (everyone on every server), %network_server% (this one's name), %network_in_games%
     * and %network_in_games_list% (players on the game server, for the tab list), %network_<server>_online%.
     */
    private void placeholders() {
        var ph = plugin.placeholders();
        ph.register("network_online", p -> String.valueOf(onlineEverywhere()));
        ph.register("network_server", p -> settings.display(settings.thisServer()));
        ph.register("network_in_games", p -> {
            Status s = status(settings.games());
            return settings.runsGames() ? String.valueOf(plugin.getServer().getOnlinePlayers().size())
                    : s == null || !s.online() ? "0" : String.valueOf(s.players().size());
        });
        ph.register("network_in_games_list", p -> {
            if (settings.runsGames()) {
                return "";
            }
            Status s = status(settings.games());
            if (s == null || !s.online() || s.players().isEmpty()) {
                return "";
            }
            List<String> names = s.players();
            String shown = String.join(", ", names.subList(0, Math.min(20, names.size())));
            return com.phuwmc.core.core.Text.escape(names.size() > 20 ? shown + " and " + (names.size() - 20) + " more" : shown);
        });
        java.util.Set<String> servers = new java.util.LinkedHashSet<>(List.of(settings.lobby(), settings.games()));
        servers.addAll(settings.names().keySet());
        for (String server : servers) {
            ph.register("network_" + server + "_online", p -> {
                if (server.equals(settings.thisServer())) {
                    return String.valueOf(plugin.getServer().getOnlinePlayers().size());
                }
                Status s = status(server);
                return s == null || !s.online() ? "0" : String.valueOf(s.players().size());
            });
        }
    }
}
