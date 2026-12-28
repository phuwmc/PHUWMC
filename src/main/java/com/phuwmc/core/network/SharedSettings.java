package com.phuwmc.core.network;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * One edit, every server: the settings files (every .yml in the plugin folder and in games/, except
 * the ones that describe one server's own worlds or connection) are kept the same on all servers of a
 * network through the shared database (config.yml network.shared-settings).
 * <p>
 * A file is sent when the server it was edited on reloads it (/phuwmc reload, or a restart) and it
 * loads without mistakes. The other servers take it within seconds, keep a copy of what they had in
 * backups/settings/, and reload the module that reads it. If two servers changed the same file, the
 * one that was reloaded first is used and the other edit is kept in backups/settings/.
 * <p>
 * data/shared-settings.yml remembers, for each file, the version this server last had in step with
 * the network: that is how an edit made here is told from a change that came from elsewhere.
 */
public final class SharedSettings {

    /** What to do with one file, from its three versions (see {@link #decide}). */
    public enum Action {
        /** In step, or only edited here and not reloaded yet. */
        NOTHING,
        /** Already the same as the network's: only remember it. */
        MARK,
        /** The network's version is newer: take it. */
        TAKE,
        /** This server never had the file in step: take the network's (the first time). */
        TAKE_FIRST,
        /** The network's version is newer and this server has an edit that was never sent: take it, keep the edit. */
        TAKE_OVER_EDIT
    }

    /**
     * @param local  the file here now (null: no file)
     * @param synced the version this server last had in step with the network (null: never)
     * @param shared the version in the database (null: none)
     */
    public static Action decide(String local, String synced, String shared) {
        if (shared == null) {
            return Action.NOTHING;
        }
        if (shared.equals(local)) {
            return shared.equals(synced) ? Action.NOTHING : Action.MARK;
        }
        if (synced == null) {
            return Action.TAKE_FIRST;
        }
        if (shared.equals(synced)) {
            return Action.NOTHING;
        }
        return local == null || local.equals(synced) ? Action.TAKE : Action.TAKE_OVER_EDIT;
    }

    /**
     * Whether a file reloaded here goes to the network: it differs from what was last in step, and nobody
     * else changed it meanwhile. A file no server has sent yet goes out from the lobby (the starting
     * point), or from anywhere once the network has files.
     */
    public static boolean sends(String local, String synced, String shared, boolean lobby, boolean networkHasFiles) {
        if (local == null || local.equals(shared)) {
            return false;
        }
        if (shared == null) {
            return synced == null ? lobby || networkHasFiles : true;
        }
        return shared.equals(synced) && !local.equals(synced);
    }

    /** Whether a path is one of the shared files: a .yml in the plugin folder or in games/, not listed as per-server. */
    public static boolean isShared(String path, Set<String> perServer) {
        String p = path.toLowerCase(Locale.ROOT);
        if (!p.endsWith(".yml") || perServer.contains(p)) {
            return false;
        }
        int slash = p.indexOf('/');
        return slash < 0 || (p.startsWith("games/") && p.indexOf('/', slash + 1) < 0);
    }

    /**
     * Files that stay different on every server, but which the Network Studio can change for each server on its own: they
     * travel as that server's own version ("@games/holograms.yml") and never reach another one.
     */
    static final Set<String> OWN = Set.of("holograms.yml", "boards.yml");

    static boolean isOwn(String path, Set<String> perServer) {
        return OWN.contains(path.toLowerCase(Locale.ROOT)) && perServer.contains(path.toLowerCase(Locale.ROOT));
    }

    private boolean travels(String path) {
        return isShared(path, settings().perServer()) || isOwn(path, settings().perServer());
    }

    /** The module that reads a file (to reload after it changed), or null: reload everything. */
    public static String moduleOf(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.startsWith("games/")) {
            return "minigames";
        }
        return switch (p) {
            case "ambient-sounds.yml" -> "ambient";
            case "community-rewards.yml" -> "community";
            case "death-messages.yml" -> "deathmessages";
            case "first-join.yml" -> "firstjoin";
            case "hub-items.yml" -> "hubitems";
            case "level-rewards.yml" -> "levels";
            case "moderation-gui.yml" -> "moderation";
            case "party.yml" -> "minigames";
            case "rules.yml" -> "verification";
            case "particle-areas.yml" -> "particleareas";
            case "weather-time.yml" -> "weathertime";
            // Read by more than one module, or by the core itself.
            case "messages.yml", "branding.yml", "config.yml", "minigames.yml", "commands.yml" -> null;
            default -> {
                String id = p.substring(0, p.length() - 4);
                yield com.phuwmc.core.core.CoreSettings.MODULE_IDS.contains(id) ? id : null;
            }
        };
    }

    public static String hash(byte[] content) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(content)) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Why a file can't be read as YAML (with the line), or null when it's fine. */
    public static String mistake(byte[] content) {
        try {
            new YamlConfiguration().loadFromString(new String(content, StandardCharsets.UTF_8));
            return null;
        } catch (InvalidConfigurationException e) {
            String m = e.getMessage() == null ? "not valid YAML" : e.getMessage().strip();
            int line = m.indexOf("line ");
            String first = m.lines().findFirst().orElse(m);
            return line >= 0 ? first + " (" + m.substring(line).split("[,:\\n]")[0] + ")" : first;
        }
    }

    /** One file taken from the network. backup: where the copy of what was here went (null: there was no file). */
    public record Taken(String path, String origin, String backup, boolean overEdit) {
    }

    /** own: this server's own version of the file (made in the Network Studio), stored as "@server/path". */
    record Row(String hash, String origin, boolean own, String server) {
        String stored(String path) {
            return own ? "@" + server + "/" + path : path;
        }
    }

    /** The files as this server should have them: its own version of a file goes before the shared one; other servers' versions are left out. */
    static Map<String, Row> mine(Map<String, Row> all, String server) {
        return mine(all, server, Set.of());
    }

    /** own: the files every server has for itself alone, so a shared version of them (from before) counts for nothing. */
    static Map<String, Row> mine(Map<String, Row> all, String server, Set<String> own) {
        Map<String, Row> out = new LinkedHashMap<>();
        String start = "@" + server + "/";
        all.forEach((path, row) -> {
            if (!path.startsWith("@") && !own.contains(path)) {
                out.putIfAbsent(path, row);
            }
        });
        all.forEach((path, row) -> {
            // A version of a file nobody shares any more has nothing to stand in for.
            if (path.startsWith(start) && (out.containsKey(path.substring(start.length())) || own.contains(path.substring(start.length())))) {
                out.put(path.substring(start.length()), new Row(row.hash(), row.origin(), true, server));
            }
        });
        return out;
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final PHUWMCCore plugin;
    private final Path folder;
    private final Path stateFile;
    private final Map<String, String> synced = new HashMap<>();
    private volatile boolean on;
    private boolean pulling;
    /** Something was published while the last ones were being read: read again afterwards. */
    private boolean pullAgain;

    public SharedSettings(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.folder = plugin.getDataFolder().toPath();
        this.stateFile = folder.resolve("data").resolve("shared-settings.yml");
    }

    public boolean on() {
        return on;
    }

    private NetworkSettings settings() {
        return plugin.coreSettings().network();
    }

    private boolean wanted() {
        Database db = plugin.database();
        return settings().enabled() && settings().sharedSettings() && db != null && db.isOpen() && db.kind() == Database.Kind.MYSQL;
    }

    /**
     * At startup, before any module reads its file: takes what changed on the network while this server
     * was off. Blocks (startup only).
     */
    public void startup() {
        if (!wanted()) {
            return;
        }
        loadState();
        try {
            List<Taken> taken = plugin.database().query(this::take).get(60, TimeUnit.SECONDS);
            on = true;
            if (!taken.isEmpty()) {
                plugin.getLogger().info("[Shared settings] Took " + taken.size() + " file(s) from the network: " + names(taken)
                        + ". What was here is kept in backups/settings/.");
            }
            for (Taken t : taken) {
                if (t.overEdit()) {
                    plugin.getLogger().warning("[Shared settings] " + t.path() + " was changed on " + t.origin() + " and also here."
                            + " Theirs is in use; this server's edit is kept in " + t.backup());
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Shared settings] Could not read the shared settings: " + e.getMessage()
                    + ". This server uses its own files until the next restart.");
        }
    }

    /** After the modules loaded and the network started: sends what was edited here while the server was off, and listens. */
    public void started() {
        Network net = plugin.network();
        if (!on || net == null || !net.active()) {
            on = false;
            return;
        }
        net.on("settings", e -> pull());
        net.on("settings-applied", e -> tellStaff("network.settings-applied",
                Placeholder.unparsed("server", settings().display(e.origin())), Placeholder.unparsed("files", e.data() == null ? "" : e.data())));
        // A missed message must not leave a server behind: look again every minute.
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::pull, 20L * 60, 20L * 60);
        // Holograms are made in the game, so a change of the file is sent without a reload: the Studio must never work on an old one.
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::ownChanged, 20L * 10, 20L * 5);
        plugin.getLogger().info("[Shared settings] On: settings files are kept the same on every server of the network.");
        send(null, Set.of());
    }

    private final Map<String, Long> seen = new HashMap<>();

    private void ownChanged() {
        boolean changed = false;
        for (String path : OWN) {
            long at = folder.resolve(path).toFile().lastModified();
            Long before = seen.put(path, at);
            changed |= before != null && before != at && isOwn(path, settings().perServer());
        }
        if (changed) {
            send(null, Set.of());
        }
    }

    // ---- Switching it on from the Network Studio ----------------------------------------------

    /** Before {@link #started()}: says how things stand here, and lets the Studio switch it on. It works from the next restart. */
    public void listen(Network net) {
        boolean[] written = {false};
        net.statusPart("shared", () -> Map.of("state", on ? "on" : written[0] || settings().sharedSettings() ? "restart" : "off",
                "lobby", String.valueOf(settings().isLobby())));
        net.on("shared-settings-on", e -> {
            if (!e.origin().equals("studio") || on) {
                return;
            }
            Path file = folder.resolve("config.yml");
            try {
                String after = switchedOn(Files.readString(file, StandardCharsets.UTF_8));
                if (after == null) {
                    plugin.getLogger().warning("[Shared settings] config.yml has no \"shared-settings: enabled\" under network, so the Studio could not switch it on.");
                    return;
                }
                AsyncWriter.atomicWrite(file, after);
                written[0] = true;
                plugin.getLogger().info("[Shared settings] Switched on in config.yml by the Network Studio. It starts at the next restart.");
            } catch (IOException x) {
                plugin.getLogger().warning("[Shared settings] config.yml could not be changed: " + x.getMessage());
            }
        });
    }

    /** config.yml with network: shared-settings: enabled: true and every other character as it was; null when that line is not there. */
    static String switchedOn(String text) {
        String[] lines = text.split("\n", -1);
        boolean network = false, shared = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i], bare = line.strip();
            if (bare.isEmpty() || bare.startsWith("#")) {
                continue;
            }
            int indent = line.length() - line.stripLeading().length();
            if (indent == 0) {
                network = bare.startsWith("network:");
                shared = false;
            } else if (network && bare.startsWith("shared-settings:")) {
                shared = true;
            } else if (network && shared && bare.matches("enabled:\\s*(true|false)\\b.*")) {
                lines[i] = line.replaceFirst("(enabled:\\s*)(true|false)", "$1true");
                return String.join("\n", lines);
            } else if (indent <= 2) {
                shared = false;
            }
        }
        return null;
    }

    // ---- Sending ----------------------------------------------------------------------------

    /**
     * After a reload (or a restart): the shared files that changed here go to the network, unless they
     * have a mistake or their module did not load.
     *
     * @param sender  who reloaded (told what happened), or null
     * @param failed  the modules that did not load in this reload
     */
    public void send(CommandSender sender, Set<String> failed) {
        if (!on) {
            return;
        }
        plugin.database().query(c -> {
            List<String> sent = new ArrayList<>();
            Map<String, String> refused = new LinkedHashMap<>();
            // Someone else's change first: an edit here must not overwrite one this server has not seen yet.
            List<Taken> taken = take(c);
            Map<String, Row> rows = mine(rows(c), settings().thisServer(), OWN.stream().filter(p -> isOwn(p, settings().perServer())).collect(java.util.stream.Collectors.toSet()));
            for (String path : localFiles()) {
                byte[] content = read(path);
                if (content == null) {
                    continue;
                }
                String local = hash(content);
                Row row = rows.get(path);
                boolean own = isOwn(path, settings().perServer());
                if (!sends(local, synced.get(path), row == null ? null : row.hash(), own || settings().isLobby(), !rows.isEmpty())) {
                    continue;
                }
                String mistake = mistake(content);
                String module = moduleOf(path);
                if (mistake == null && (module == null ? !failed.isEmpty() : failed.contains(module))) {
                    mistake = "its module did not load (see the console)";
                }
                if (mistake != null) {
                    refused.put(path, mistake);
                    continue;
                }
                String stored = row != null ? row.stored(path) : own ? "@" + settings().thisServer() + "/" + path : path;
                remember(c, stored);
                try (PreparedStatement st = c.prepareStatement("INSERT INTO shared_files (path, hash, content, origin, updated) VALUES (?, ?, ?, ?, ?)"
                        + " ON CONFLICT(path) DO UPDATE SET hash = excluded.hash, content = excluded.content, origin = excluded.origin,"
                        + " updated = excluded.updated")) {
                    st.setString(1, stored);
                    st.setString(2, local);
                    st.setBytes(3, content);
                    st.setString(4, settings().thisServer());
                    st.setLong(5, System.currentTimeMillis());
                    st.executeUpdate();
                }
                synced.put(path, local);
                sent.add(path);
            }
            if (!sent.isEmpty()) {
                saveState();
            }
            return new Object[]{sent, refused, taken};
        }).whenComplete((result, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().warning("[Shared settings] Could not send the settings: " + error.getMessage());
                return;
            }
            @SuppressWarnings("unchecked") List<String> sent = (List<String>) result[0];
            @SuppressWarnings("unchecked") Map<String, String> refused = (Map<String, String>) result[1];
            @SuppressWarnings("unchecked") List<Taken> taken = (List<Taken>) result[2];
            applied(taken);
            report();
            if (!sent.isEmpty()) {
                plugin.network().publish("settings", null, String.join(", ", sent));
                plugin.getLogger().info("[Shared settings] Shared with the network: " + String.join(", ", sent));
                if (sender != null && !(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
                    plugin.messages().send(sender, "network.settings-shared", Placeholder.unparsed("files", shorten(sent)));
                }
            }
            refused.forEach((path, why) -> {
                plugin.getLogger().warning("[Shared settings] " + path + " was not shared: " + why);
                if (sender != null && !(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
                    plugin.messages().send(sender, "network.settings-not-shared", Placeholder.unparsed("file", path), Placeholder.unparsed("reason", why));
                }
            });
        }));
    }

    // ---- Taking -----------------------------------------------------------------------------

    /** Another server sent something (or a minute passed): take what's new, and reload what reads it. */
    private void pull() {
        if (!on) {
            return;
        }
        if (pulling) {
            pullAgain = true;
            return;
        }
        pulling = true;
        pullAgain = false;
        plugin.database().query(this::take).whenComplete((taken, error) -> plugin.sync(() -> {
            pulling = false;
            if (error != null) {
                plugin.getLogger().warning("[Shared settings] Could not read the shared settings: " + error.getMessage());
                return;
            }
            applied(taken);
            report();
            if (pullAgain) {
                pull();
            }
        }));
    }

    /** On the main thread, after files were replaced: reload their modules, and say so here and on the network. */
    private void applied(List<Taken> taken) {
        if (taken == null || taken.isEmpty()) {
            return;
        }
        Set<String> modules = new LinkedHashSet<>();
        boolean everything = false;
        for (Taken t : taken) {
            String module = moduleOf(t.path());
            if (module == null) {
                everything = true;
            } else {
                modules.add(module);
            }
        }
        if (everything) {
            plugin.reloadAll();
        } else {
            modules.forEach(plugin::reloadModule);
        }
        Map<String, List<String>> byOrigin = new LinkedHashMap<>();
        for (Taken t : taken) {
            byOrigin.computeIfAbsent(t.origin(), o -> new ArrayList<>()).add(t.path());
            if (t.overEdit()) {
                tellStaff("network.settings-conflict", Placeholder.unparsed("file", t.path()),
                        Placeholder.unparsed("server", settings().display(t.origin())), Placeholder.unparsed("backup", t.backup()));
            }
        }
        byOrigin.forEach((origin, files) -> tellStaff("network.settings-taken",
                Placeholder.unparsed("server", settings().display(origin)), Placeholder.unparsed("files", shorten(files))));
        plugin.network().publish("settings-applied", null, shorten(taken.stream().map(Taken::path).toList()));
    }

    /** What this server last said it runs, by file; null until it has said so since it started. */
    private volatile Map<String, String> reported;

    /**
     * For the Network Studio: says which version of every shared file this server runs, after the modules that read
     * them were reloaded. It is kept in a table, so it still holds when nobody was looking or the server is off.
     */
    private void report() {
        if (!on) {
            return;
        }
        String server = settings().thisServer();
        plugin.database().transaction(c -> {
            Map<String, String> now = new java.util.TreeMap<>(synced);
            if (now.equals(reported)) {
                return null;
            }
            try (PreparedStatement st = c.prepareStatement("DELETE FROM server_files WHERE server = ?")) {
                st.setString(1, server);
                st.executeUpdate();
            }
            try (PreparedStatement st = c.prepareStatement("INSERT INTO server_files (server, path, hash, updated) VALUES (?, ?, ?, ?)")) {
                for (Map.Entry<String, String> e : now.entrySet()) {
                    st.setString(1, server);
                    st.setString(2, e.getKey());
                    st.setString(3, e.getValue());
                    st.setLong(4, System.currentTimeMillis());
                    st.addBatch();
                }
                st.executeBatch();
            }
            return now;
        }).whenComplete((now, error) -> {
            if (error != null) {
                plugin.getLogger().warning("[Shared settings] Could not say which versions this server runs: " + error.getMessage());
            } else if (now != null) {
                reported = now;
            }
        });
    }

    /** On the database thread: replaces every file the network has a newer version of. */
    private List<Taken> take(Connection c) throws SQLException {
        List<Taken> out = new ArrayList<>();
        Map<String, Row> rows = mine(rows(c), settings().thisServer(), OWN.stream().filter(p -> isOwn(p, settings().perServer())).collect(java.util.stream.Collectors.toSet()));
        boolean changed = false;
        for (Map.Entry<String, Row> e : rows.entrySet()) {
            String path = e.getKey();
            if (!travels(path) || path.contains("..")) {
                continue;
            }
            byte[] here = read(path);
            Action action = decide(here == null ? null : hash(here), synced.get(path), e.getValue().hash());
            if (action == Action.NOTHING) {
                continue;
            }
            if (action != Action.MARK) {
                byte[] content = null;
                try (PreparedStatement st = c.prepareStatement("SELECT content FROM shared_files WHERE path = ?")) {
                    st.setString(1, e.getValue().stored(path));
                    try (ResultSet rs = st.executeQuery()) {
                        if (rs.next()) {
                            content = rs.getBytes(1);
                        }
                    }
                }
                if (content == null || !hash(content).equals(e.getValue().hash())) {
                    continue;
                }
                try {
                    String backup = here == null ? null : backUp(path, here);
                    Path file = folder.resolve(path);
                    Files.createDirectories(file.getParent());
                    AsyncWriter.atomicWrite(file, new String(content, StandardCharsets.UTF_8));
                    out.add(new Taken(path, e.getValue().origin(), backup, action == Action.TAKE_OVER_EDIT));
                } catch (IOException ex) {
                    plugin.getLogger().warning("[Shared settings] Could not write " + path + ": " + ex.getMessage());
                    continue;
                }
            }
            synced.put(path, e.getValue().hash());
            changed = true;
        }
        if (changed) {
            saveState();
        }
        return out;
    }

    private String backUp(String path, byte[] content) throws IOException {
        String name = path.replace('/', '_') + "." + LocalDateTime.now().format(STAMP);
        Path dir = folder.resolve("backups").resolve("settings");
        Files.createDirectories(dir);
        Path file = dir.resolve(name);
        for (int n = 2; Files.exists(file); n++) {
            file = dir.resolve(name + "-" + n);
        }
        Files.write(file, content);
        return "backups/settings/" + file.getFileName();
    }

    // ---- Undo -------------------------------------------------------------------------------

    /** How many earlier versions of each file are kept. */
    static final int KEPT = 10;

    /** Before a file's shared version is replaced: the one being replaced goes into the history. */
    private void remember(Connection c, String path) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("INSERT INTO shared_file_history (path, hash, content, origin, updated)"
                + " SELECT path, hash, content, origin, updated FROM shared_files WHERE path = ?")) {
            st.setString(1, path);
            st.executeUpdate();
        }
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT id FROM shared_file_history WHERE path = ? ORDER BY id DESC")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        for (int i = KEPT; i < ids.size(); i++) {
            try (PreparedStatement st = c.prepareStatement("DELETE FROM shared_file_history WHERE id = ?")) {
                st.setLong(1, ids.get(i));
                st.executeUpdate();
            }
        }
    }

    /** "ranks", "ranks.yml" or "games/sumo" as a shared file's path, or null when it isn't one. */
    public String pathOf(String typed) {
        String p = typed.trim().replace('\\', '/');
        p = p.toLowerCase(Locale.ROOT).endsWith(".yml") ? p : p + ".yml";
        for (String file : localFiles()) {
            if (file.equalsIgnoreCase(p)) {
                return file;
            }
        }
        return travels(p) && !p.contains("..") ? p : null;
    }

    /**
     * /phuwmc shared undo <file>: the version the network had before the current one is put back, here
     * and on every server. Undoing again brings the undone version back.
     */
    public void undo(CommandSender sender, String typed) {
        if (!on) {
            sender.sendMessage(Text.parse("<red>Shared settings are off on this server, so there is nothing to undo."));
            return;
        }
        String path = pathOf(typed);
        if (path == null) {
            sender.sendMessage(Text.parse("<red><file> is not a shared settings file. <gray>/phuwmc shared lists what is and isn't.",
                    Placeholder.unparsed("file", typed)));
            return;
        }
        plugin.database().query(c -> {
            String current = null;
            // This server's own version has its own history.
            Row row = mine(rows(c), settings().thisServer(), OWN.stream().filter(p -> isOwn(p, settings().perServer())).collect(java.util.stream.Collectors.toSet())).get(path);
            String stored = row == null ? path : row.stored(path);
            try (PreparedStatement st = c.prepareStatement("SELECT hash FROM shared_files WHERE path = ?")) {
                st.setString(1, stored);
                try (ResultSet rs = st.executeQuery()) {
                    if (rs.next()) {
                        current = rs.getString(1);
                    }
                }
            }
            try (PreparedStatement st = c.prepareStatement("SELECT hash, content, origin, updated FROM shared_file_history WHERE path = ? ORDER BY id DESC")) {
                st.setString(1, stored);
                try (ResultSet rs = st.executeQuery()) {
                    while (rs.next()) {
                        if (rs.getString(1).equals(current)) {
                            continue;
                        }
                        byte[] content = rs.getBytes(2);
                        byte[] here = read(path);
                        String backup = here == null ? null : backUp(path, here);
                        Path file = folder.resolve(path);
                        Files.createDirectories(file.getParent());
                        AsyncWriter.atomicWrite(file, new String(content, StandardCharsets.UTF_8));
                        return new String[]{rs.getString(3), String.valueOf(rs.getLong(4)), backup};
                    }
                }
            } catch (IOException e) {
                throw new SQLException("the file could not be written: " + e.getMessage());
            }
            return null;
        }).whenComplete((found, error) -> plugin.sync(() -> {
            if (error != null) {
                sender.sendMessage(Text.parse("<red>Could not undo: <white><why>", Placeholder.unparsed("why", String.valueOf(error.getMessage()))));
                return;
            }
            if (found == null) {
                sender.sendMessage(Text.parse("<red>There is no earlier version of <white><file></white> to go back to.", Placeholder.unparsed("file", path)));
                return;
            }
            String module = moduleOf(path);
            String result = module == null ? String.join(", ", plugin.reloadAll().values()) : plugin.reloadModule(module);
            String when = java.time.Instant.ofEpochMilli(Long.parseLong(found[1])).atZone(java.time.ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM HH:mm"));
            sender.sendMessage(Text.parse("<green>Put back <white><file></white> as it was before the last change <gray>(that version is from <server>, <when>)."
                            + " What was here is kept in <white><backup></white>.",
                    Placeholder.unparsed("file", path), Placeholder.unparsed("server", settings().display(found[0])),
                    Placeholder.unparsed("when", when), Placeholder.unparsed("backup", String.valueOf(found[2]))));
            plugin.getLogger().info("[Shared settings] " + sender.getName() + " undid the last change to " + path + ".");
            send(sender, result.contains("FAILED") ? (module == null ? Set.of("config") : Set.of(module)) : Set.of());
        }));
    }

    // ---- /phuwmc shared ---------------------------------------------------------------------

    /** /phuwmc shared: which files are in step, which wait for a reload, which stay on this server. */
    public void status(CommandSender sender) {
        if (!on) {
            sender.sendMessage(Text.parse("<gray>Shared settings are <white>off</white>. They need a network (config.yml <white>network</white>,"
                    + " <white>storage: type: mysql</white>) and <white>network: shared-settings: enabled: true</white> on every server."));
            return;
        }
        java.util.concurrent.CompletableFuture<List<String>> asked = plugin.database().query(c -> {
            Map<String, Row> rows = mine(rows(c), settings().thisServer(), OWN.stream().filter(p -> isOwn(p, settings().perServer())).collect(java.util.stream.Collectors.toSet()));
            List<String> lines = new ArrayList<>();
            int same = 0, waiting = 0;
            Set<String> all = new TreeSet<>(localFiles());
            for (String path : rows.keySet()) {
                if (travels(path)) {
                    all.add(path);
                }
            }
            for (String path : all) {
                byte[] here = read(path);
                String local = here == null ? null : hash(here);
                Row row = rows.get(path);
                if (row != null && row.hash().equals(local)) {
                    same++;
                } else if (row == null) {
                    waiting++;
                    lines.add(" <yellow>●</yellow> <white>" + path + "</white> <gray>only here so far: sent at the next reload");
                } else if (row.hash().equals(synced.get(path))) {
                    waiting++;
                    lines.add(" <yellow>●</yellow> <white>" + path + "</white> <gray>edited here, not reloaded yet");
                } else {
                    lines.add(" <aqua>●</aqua> <white>" + path + "</white> <gray>newer on " + settings().display(row.origin()) + ", arriving");
                }
            }
            lines.add(0, "<gray>Shared settings: <green>" + same + "</green> the same on every server"
                    + (waiting > 0 ? ", <yellow>" + waiting + "</yellow> waiting for a reload here" : "") + ".");
            lines.add("<gray>This server only: <white>" + String.join(", ", new TreeSet<>(settings().perServer())) + "</white>, and everything in folders"
                    + " other than games/.");
            return lines;
        });
        if (!(sender instanceof Player)) {
            // The console (and RCON) get the answer with the command, not a moment later.
            try {
                asked.get(10, TimeUnit.SECONDS).forEach(line -> sender.sendMessage(Text.parse(line)));
            } catch (Exception e) {
                sender.sendMessage(Text.parse("<red>Could not read the shared settings: <white><why>", Placeholder.unparsed("why", String.valueOf(e.getMessage()))));
            }
            return;
        }
        asked.whenComplete((lines, error) -> plugin.sync(() -> {
            if (error != null) {
                sender.sendMessage(Text.parse("<red>Could not read the shared settings: <white><why>", Placeholder.unparsed("why", String.valueOf(error.getMessage()))));
                return;
            }
            lines.forEach(line -> sender.sendMessage(Text.parse(line)));
        }));
    }

    // ---- Files and state --------------------------------------------------------------------

    private Map<String, Row> rows(Connection c) throws SQLException {
        Map<String, Row> out = new LinkedHashMap<>();
        try (PreparedStatement st = c.prepareStatement("SELECT path, hash, origin FROM shared_files ORDER BY path"); ResultSet rs = st.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1), new Row(rs.getString(2), rs.getString(3), false, null));
            }
        }
        return out;
    }

    /** The shared files this server has, as paths from the plugin folder ("chat.yml", "games/sumo.yml"). */
    private List<String> localFiles() {
        List<String> out = new ArrayList<>();
        for (Path dir : List.of(folder, folder.resolve("games"))) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.list(dir)) {
                files.filter(Files::isRegularFile).forEach(f -> {
                    String path = folder.relativize(f).toString().replace('\\', '/');
                    if (travels(path)) {
                        out.add(path);
                    }
                });
            } catch (IOException e) {
                plugin.getLogger().warning("[Shared settings] Could not list " + dir + ": " + e.getMessage());
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    private byte[] read(String path) {
        Path file = folder.resolve(path);
        try {
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private void loadState() {
        synced.clear();
        if (!Files.isRegularFile(stateFile)) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile.toFile());
        var files = y.getConfigurationSection("files");
        if (files != null) {
            for (String key : files.getKeys(false)) {
                synced.put(key.replace('|', '.'), files.getString(key));
            }
        }
    }

    private void saveState() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Kept by PHUWMC Core: the version of each shared settings file this server last had in step",
                "with the network. Don't edit; deleting it makes this server take the network's files again (yours are backed up)."));
        // A dot would make YAML sections out of file names.
        new java.util.TreeMap<>(synced).forEach((path, hash) -> y.set("files." + path.replace('.', '|'), hash));
        try {
            Files.createDirectories(stateFile.getParent());
            AsyncWriter.atomicWrite(stateFile, y.saveToString());
        } catch (IOException e) {
            plugin.getLogger().warning("[Shared settings] Could not save data/shared-settings.yml: " + e.getMessage());
        }
    }

    private void tellStaff(String key, TagResolver... tags) {
        plugin.messages().send(plugin.getServer().getConsoleSender(), key, tags);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (p.hasPermission("phuwmc.reload")) {
                plugin.messages().send(p, key, tags);
            }
        }
    }

    private static String names(List<Taken> taken) {
        return shorten(taken.stream().map(Taken::path).toList());
    }

    private static String shorten(List<String> files) {
        return files.size() <= 6 ? String.join(", ", files) : String.join(", ", files.subList(0, 5)) + " and " + (files.size() - 5) + " more";
    }
}
