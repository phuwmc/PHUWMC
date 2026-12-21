package com.phuwmc.core.homes;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.ranks.Rank;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Homes (homes.yml): /home set, /home &lt;name&gt;, /home list, /home delete. How many homes a
 * player may have comes from their PHUWMC rank (1 for everyone, 3 for Patron by default).
 * Homes are kept in data/phuwmc.db (world, position, yaw, pitch), so they survive restarts.
 * Teleporting home is a normal command teleport, so /back can take the player back.
 */
public final class HomesModule extends Module implements Listener {

    public static final String USE = "phuwmc.homes";
    static final Pattern NAME = Pattern.compile("[a-z0-9_\\-]{1,16}");
    /** Words that are sub-commands, so they can't be home names. */
    static final Set<String> RESERVED = Set.of("set", "list", "delete", "del", "remove", "help", "confirm", "rename", "add", "create");

    public record Settings(int defaultLimit, Map<String, Integer> limits, int countdown, double maxMove) {
        static Settings from(Cfg c) {
            Map<String, Integer> limits = new LinkedHashMap<>();
            ConfigurationSection sec = c.user().getConfigurationSection("limits");
            if (sec == null) {
                sec = c.bundled().getConfigurationSection("limits");
            }
            int def = 1;
            if (sec != null) {
                for (String k : sec.getKeys(false)) {
                    int v = sec.getInt(k, -1);
                    if (v < 0) {
                        c.warn("limits." + k + " should be a number of homes (0 or more). Skipped.");
                        continue;
                    }
                    if (k.equalsIgnoreCase("default")) {
                        def = v;
                    } else {
                        limits.put(k.toLowerCase(Locale.ROOT), v);
                    }
                }
            }
            return new Settings(def, Map.copyOf(limits), c.integer("teleport.countdown-seconds", 0, 60),
                    Math.max(0.1, c.user().getDouble("teleport.max-move", c.bundled().getDouble("teleport.max-move", 0.5))));
        }
    }

    /** One saved home. */
    public record Home(String name, String world, double x, double y, double z, float yaw, float pitch) {
        Location toLocation(World w) {
            return new Location(w, x, y, z, yaw, pitch);
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** Online players' homes (loaded on join), by name. */
    private final Map<UUID, Map<String, Home>> homes = new ConcurrentHashMap<>();

    public HomesModule(PHUWMCCore plugin) {
        super(plugin, "homes");
        this.file = new ConfigFile(plugin, "homes.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Homes need the database, which isn't available (" + plugin.databaseProblem() + "). The homes module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(p -> load(p.getUniqueId()));
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        homes.clear();
    }

    public Settings settings() {
        return settings;
    }

    /** An online player's homes, oldest first (empty until they have loaded). */
    public List<Home> homesOf(UUID id) {
        Map<String, Home> mine = homes.get(id);
        return mine == null ? List.of() : List.copyOf(mine.values());
    }

    /** How many homes a player may have: their rank's number, or the default. */
    public int limit(UUID id) {
        Settings s = settings;
        Rank rank = plugin.rankOf(id);
        return rank != null && s.limits().containsKey(rank.id().toLowerCase(Locale.ROOT)) ? s.limits().get(rank.id().toLowerCase(Locale.ROOT))
                : s.defaultLimit();
    }

    // ---- Storage --------------------------------------------------------------------------

    private java.util.concurrent.CompletableFuture<Map<String, Home>> load(UUID id) {
        return plugin.database().query(c -> read(c, id)).whenComplete((map, e) -> {
            if (e == null) {
                homes.put(id, map);
            } else {
                plugin.getLogger().warning("[Homes] Could not load homes for " + id + ": " + e.getMessage());
            }
        });
    }

    static Map<String, Home> read(Connection c, UUID id) throws SQLException {
        Map<String, Home> out = new LinkedHashMap<>();
        try (PreparedStatement s = c.prepareStatement(
                "SELECT name, world, x, y, z, yaw, pitch FROM homes WHERE uuid=? ORDER BY created")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1), new Home(rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                            rs.getDouble(5), rs.getFloat(6), rs.getFloat(7)));
                }
            }
        }
        return out;
    }

    /** Saves a home, unless the player would go over their limit (checked again inside the transaction). */
    static boolean save(Connection c, UUID id, Home h, int limit) throws SQLException {
        boolean exists;
        try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM homes WHERE uuid=? AND name=?")) {
            s.setString(1, id.toString());
            s.setString(2, h.name());
            try (ResultSet rs = s.executeQuery()) {
                exists = rs.next();
            }
        }
        if (!exists) {
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM homes WHERE uuid=?")) {
                s.setString(1, id.toString());
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next() && rs.getInt(1) >= limit) {
                        return false;
                    }
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("INSERT INTO homes (uuid, name, world, x, y, z, yaw, pitch, created)"
                + " VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(uuid, name) DO UPDATE SET world=excluded.world, x=excluded.x,"
                + " y=excluded.y, z=excluded.z, yaw=excluded.yaw, pitch=excluded.pitch")) {
            s.setString(1, id.toString());
            s.setString(2, h.name());
            s.setString(3, h.world());
            s.setDouble(4, h.x());
            s.setDouble(5, h.y());
            s.setDouble(6, h.z());
            s.setFloat(7, h.yaw());
            s.setFloat(8, h.pitch());
            s.setLong(9, System.currentTimeMillis());
            s.executeUpdate();
        }
        return true;
    }

    static boolean delete(Connection c, UUID id, String name) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM homes WHERE uuid=? AND name=?")) {
            s.setString(1, id.toString());
            s.setString(2, name);
            return s.executeUpdate() > 0;
        }
    }

    // ---- Events ---------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        homes.remove(event.getPlayer().getUniqueId());
    }

    // ---- Actions ----------------------------------------------------------------------------

    private TagResolver tags(Player p, String name) {
        return TagResolver.resolver(Placeholder.unparsed("name", name),
                Placeholder.unparsed("limit", String.valueOf(limit(p.getUniqueId()))),
                Placeholder.unparsed("count", String.valueOf(homes.getOrDefault(p.getUniqueId(), Map.of()).size())));
    }

    void set(Player p, String raw) {
        String name = raw.toLowerCase(Locale.ROOT);
        if (RESERVED.contains(name)) {
            plugin.messages().send(p, "homes.reserved", Placeholder.unparsed("name", name));
            return;
        }
        if (!NAME.matcher(name).matches()) {
            plugin.messages().send(p, "homes.bad-name", Placeholder.unparsed("name", raw));
            return;
        }
        Location l = p.getLocation();
        Home h = new Home(name, l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        UUID id = p.getUniqueId();
        int limit = limit(id);
        boolean existed = homes.getOrDefault(id, Map.of()).containsKey(name);
        plugin.database().transaction(c -> save(c, id, h, limit)).whenComplete((ok, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Homes] Could not save a home for " + p.getName() + ": " + e.getMessage());
                plugin.messages().send(p, "storage-error");
                return;
            }
            if (!ok) {
                plugin.messages().send(p, "homes.limit", tags(p, name), Placeholder.unparsed("rank", rankName(id)));
                return;
            }
            homes.computeIfAbsent(id, k -> new LinkedHashMap<>()).put(name, h);
            plugin.messages().send(p, existed ? "homes.moved" : "homes.set", tags(p, name));
        }));
    }

    void delete(Player p, String raw) {
        String name = raw.toLowerCase(Locale.ROOT);
        UUID id = p.getUniqueId();
        plugin.database().transaction(c -> delete(c, id, name)).whenComplete((ok, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(p, "storage-error");
                return;
            }
            if (!ok) {
                plugin.messages().send(p, "homes.not-found", Placeholder.unparsed("name", name));
                return;
            }
            Map<String, Home> mine = homes.get(id);
            if (mine != null) {
                mine.remove(name);
            }
            plugin.messages().send(p, "homes.deleted", tags(p, name));
        }));
    }

    void list(Player p) {
        Map<String, Home> mine = homes.getOrDefault(p.getUniqueId(), Map.of());
        if (mine.isEmpty()) {
            plugin.messages().send(p, "homes.none", tags(p, ""));
            return;
        }
        plugin.messages().send(p, "homes.list-header", tags(p, ""));
        for (Home h : mine.values()) {
            plugin.messages().send(p, "homes.list-entry", com.phuwmc.core.core.Messages.literal("name", h.name()),
                    Placeholder.unparsed("world", h.world()), Placeholder.unparsed("x", String.valueOf((int) Math.floor(h.x()))),
                    Placeholder.unparsed("y", String.valueOf((int) Math.floor(h.y()))),
                    Placeholder.unparsed("z", String.valueOf((int) Math.floor(h.z()))));
        }
    }

    void go(Player p, String raw) {
        String name = raw.toLowerCase(Locale.ROOT);
        Home h = homes.getOrDefault(p.getUniqueId(), Map.of()).get(name);
        if (h == null) {
            plugin.messages().send(p, "homes.not-found", Placeholder.unparsed("name", name));
            return;
        }
        if (plugin.getServer().getWorld(h.world()) == null) {
            plugin.messages().send(p, "homes.world-missing", Placeholder.unparsed("name", name), Placeholder.unparsed("world", h.world()));
            return;
        }
        var mod = plugin.moderation();
        if (mod != null && mod.isFrozen(p)) {
            plugin.messages().send(p, "homes.frozen");
            return;
        }
        Settings s = settings;
        if (s.countdown() > 0) {
            plugin.messages().send(p, "homes.countdown-started", Placeholder.unparsed("name", name),
                    Placeholder.unparsed("seconds", String.valueOf(s.countdown())));
        }
        plugin.teleports().countdown(p, s.countdown(), s.maxMove(),
                sec -> plugin.messages().send(p, "homes.countdown", Placeholder.unparsed("name", name),
                        Placeholder.unparsed("seconds", String.valueOf(sec))),
                () -> plugin.getServer().getWorld(h.world()) != null,
                () -> plugin.messages().send(p, "homes.world-missing", Placeholder.unparsed("name", name), Placeholder.unparsed("world", h.world())),
                () -> plugin.messages().send(p, "homes.cancelled-moved"),
                () -> {
                    World w = plugin.getServer().getWorld(h.world());
                    if (w == null) {
                        plugin.messages().send(p, "homes.world-missing", Placeholder.unparsed("name", name), Placeholder.unparsed("world", h.world()));
                        return;
                    }
                    p.teleportAsync(h.toLocation(w), PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(ok -> plugin.sync(() ->
                            plugin.messages().send(p, Boolean.TRUE.equals(ok) ? "homes.teleported" : "homes.failed", Placeholder.unparsed("name", name))));
                });
    }

    private String rankName(UUID id) {
        Rank r = plugin.rankOf(id);
        return r == null ? "your rank" : r.plainName();
    }

    List<String> names(UUID id) {
        return new ArrayList<>(homes.getOrDefault(id, Map.of()).keySet());
    }

    // ---- /home --------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, HomesModule module) {
        return List.of(new HomeCommand(plugin, module));
    }

    static final class HomeCommand extends CoreCommand {
        private final HomesModule m;

        HomeCommand(PHUWMCCore plugin, HomesModule module) {
            super(plugin, "home", "Set and go to your homes", List.of("homes"), "homes", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "" -> {
                    List<String> mine = m.names(p.getUniqueId());
                    if (mine.size() == 1) {
                        m.go(p, mine.getFirst());
                    } else {
                        m.list(p);
                    }
                }
                case "set", "add", "create" -> {
                    if (args.length != 2) {
                        messages().send(p, "usage", Placeholder.unparsed("usage", "/home set <name>"));
                    } else {
                        m.set(p, args[1]);
                    }
                }
                case "delete", "del", "remove" -> {
                    if (args.length != 2) {
                        messages().send(p, "usage", Placeholder.unparsed("usage", "/home delete <name>"));
                    } else {
                        m.delete(p, args[1]);
                    }
                }
                case "list" -> m.list(p);
                case "help" -> messages().sendList(p, "homes.help");
                default -> {
                    if (args.length != 1) {
                        messages().sendList(p, "homes.help");
                    } else {
                        m.go(p, sub);
                    }
                }
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (!(sender instanceof Player p)) {
                return List.of();
            }
            if (args.length == 1) {
                List<String> out = new ArrayList<>(List.of("set", "list", "delete", "help"));
                out.addAll(m.names(p.getUniqueId()));
                return out;
            }
            if (args.length == 2 && List.of("delete", "del", "remove", "set").contains(args[0].toLowerCase(Locale.ROOT))) {
                return m.names(p.getUniqueId());
            }
            return List.of();
        }
    }
}
