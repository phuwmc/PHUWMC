package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaSnapshot;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Arena packs: a whole arena (its saved blocks and every position) in one file, to build an arena on a
 * test server and put it on the game server. /minigames pack writes plugins/PHUWMC/arena-packs/NAME.zip;
 * on a network the pack also goes into the shared database, so /minigames unpack on another server finds
 * it without copying a file. Unpacking puts the arena where it was (same world and place), or, with
 * "here", with its lowest corner at the block the admin stands in.
 */
public final class ArenaPacks {

    /** What a pack holds. */
    public record Pack(String name, String game, String world, int minX, int minY, int minZ, byte[] arena, byte[] blocks) {
    }

    private final PHUWMCCore plugin;
    private final File folder;

    ArenaPacks(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "arena-packs");
    }

    /** The network's database (also reachable from a test server), or null on a single server. */
    private Database network() {
        return plugin.networkDatabase();
    }

    boolean isShared() {
        return shared();
    }

    private boolean shared() {
        return network() != null;
    }

    // ---- The file ---------------------------------------------------------------------------

    public static byte[] zip(Pack p) throws IOException {
        YamlConfiguration info = new YamlConfiguration();
        info.options().setHeader(List.of("A PHUWMC arena pack. Put it in plugins/PHUWMC/arena-packs/ and use /minigames unpack " + p.name() + "."));
        info.set("name", p.name());
        info.set("game", p.game());
        info.set("world", p.world());
        info.set("min.x", p.minX());
        info.set("min.y", p.minY());
        info.set("min.z", p.minZ());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : Map.of("pack.yml", info.saveToString().getBytes(StandardCharsets.UTF_8),
                    "arena.yml", p.arena(), "arena.blocks", p.blocks()).entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    public static Pack unzip(byte[] zip) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                parts.put(e.getName(), in.readAllBytes());
            }
        }
        if (!parts.containsKey("pack.yml") || !parts.containsKey("arena.yml") || !parts.containsKey("arena.blocks")) {
            throw new IOException("this is not an arena pack (pack.yml, arena.yml and arena.blocks are expected inside)");
        }
        YamlConfiguration info = new YamlConfiguration();
        try {
            info.loadFromString(new String(parts.get("pack.yml"), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new IOException("its pack.yml can't be read");
        }
        return new Pack(info.getString("name", ""), info.getString("game", ""), info.getString("world", ""),
                info.getInt("min.x"), info.getInt("min.y"), info.getInt("min.z"), parts.get("arena.yml"), parts.get("arena.blocks"));
    }

    /** The arena's file with every position moved to another world and by an offset. */
    public static String moved(String arenaYml, String world, int dx, int dy, int dz) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(arenaYml);
        } catch (InvalidConfigurationException e) {
            throw new IOException("its arena.yml can't be read");
        }
        List<ConfigurationSection> places = new ArrayList<>();
        for (String corner : List.of("corner1", "corner2")) {
            if (y.isConfigurationSection(corner)) {
                places.add(y.getConfigurationSection(corner));
            }
        }
        ConfigurationSection points = y.getConfigurationSection("points");
        if (points != null) {
            for (String group : points.getKeys(false)) {
                ConfigurationSection g = points.getConfigurationSection(group);
                if (g != null) {
                    for (String n : g.getKeys(false)) {
                        if (g.isConfigurationSection(n)) {
                            places.add(g.getConfigurationSection(n));
                        }
                    }
                }
            }
        }
        for (ConfigurationSection s : places) {
            s.set("world", world);
            s.set("x", Math.round((s.getDouble("x") + dx) * 100.0) / 100.0);
            s.set("y", Math.round((s.getDouble("y") + dy) * 100.0) / 100.0);
            s.set("z", Math.round((s.getDouble("z") + dz) * 100.0) / 100.0);
        }
        return y.saveToString();
    }

    // ---- Packing ----------------------------------------------------------------------------

    /** Writes the pack. Returns a line for the admin; throws with the reason when it can't. */
    String pack(MinigamesModule m, Arena a) throws IOException {
        File yml = new File(m.folder(), "arenas/" + a.name() + ".yml");
        File blocks = m.runtime().snapshotFile(a);
        if (!a.hasBounds() || !blocks.isFile() || !m.runtime().snapshotFits(a)) {
            throw new IOException("Save its blocks first: /minigames save " + a.name());
        }
        m.arenas().save(a);
        Pack p = new Pack(a.name(), a.game(), a.world(), a.minX(), a.minY(), a.minZ(), Files.readAllBytes(yml.toPath()), Files.readAllBytes(blocks.toPath()));
        byte[] zip = zip(p);
        folder.mkdirs();
        File file = new File(folder, a.name() + ".zip");
        Files.write(file.toPath(), zip);
        String where = "plugins/PHUWMC/arena-packs/" + file.getName() + " (" + Math.max(1, zip.length / 1024) + " KB)";
        if (!shared()) {
            return "Packed " + a.name() + " into " + where + ". Copy that file to the other server's arena-packs folder, then /minigames unpack " + a.name() + " there.";
        }
        String server = plugin.coreSettings().testServer() ? "test" : plugin.coreSettings().network().thisServer();
        network().query(c -> {
            try (PreparedStatement st = c.prepareStatement("INSERT INTO arena_packs (name, game, content, origin, updated) VALUES (?, ?, ?, ?, ?)"
                    + " ON CONFLICT(name) DO UPDATE SET game = excluded.game, content = excluded.content, origin = excluded.origin, updated = excluded.updated")) {
                st.setString(1, a.name().toLowerCase(Locale.ROOT));
                st.setString(2, a.game());
                st.setBytes(3, zip);
                st.setString(4, server);
                st.setLong(5, System.currentTimeMillis());
                st.executeUpdate();
            }
            return null;
        }).whenComplete((v, e) -> {
            if (e != null) {
                plugin.getLogger().warning("[Minigames] The pack of " + a.name() + " could not be shared with the network: " + e.getMessage()
                        + ". The file in arena-packs/ is fine: copy it by hand.");
            }
        });
        return "Packed " + a.name() + " into " + where + ", and shared it with the network: /minigames unpack " + a.name() + " on the other server.";
    }

    /** The packs this server can unpack: files in arena-packs/, and on a network the shared ones. */
    CompletableFuture<List<String>> list() {
        TreeSet<String> out = new TreeSet<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".zip"));
        if (files != null) {
            for (File f : files) {
                out.add(f.getName().substring(0, f.getName().length() - 4));
            }
        }
        if (!shared()) {
            return CompletableFuture.completedFuture(new ArrayList<>(out));
        }
        return network().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT name FROM arena_packs ORDER BY name"); ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
            return (List<String>) new ArrayList<>(out);
        });
    }

    /** A pack's bytes: the file here if there is one, else the network's. Completes with null when there is none. */
    CompletableFuture<byte[]> find(String name) {
        File file = new File(folder, name + ".zip");
        if (!file.isFile()) {
            File[] files = folder.listFiles((d, n) -> n.equalsIgnoreCase(name + ".zip"));
            file = files != null && files.length > 0 ? files[0] : file;
        }
        if (file.isFile()) {
            try {
                return CompletableFuture.completedFuture(Files.readAllBytes(file.toPath()));
            } catch (IOException e) {
                return CompletableFuture.failedFuture(e);
            }
        }
        if (!shared()) {
            return CompletableFuture.completedFuture(null);
        }
        return network().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT content FROM arena_packs WHERE name = ?")) {
                st.setString(1, name.toLowerCase(Locale.ROOT));
                try (ResultSet rs = st.executeQuery()) {
                    return rs.next() ? rs.getBytes(1) : null;
                }
            }
        });
    }

    /**
     * Puts a pack's arena on this server (its files; the caller then restores its blocks).
     *
     * @param world the world to put it in, and dx, dy, dz how far to move it from where it was packed
     * @return the arena's name
     */
    String install(MinigamesModule m, Pack p, String name, String world, int dx, int dy, int dz) throws IOException {
        if (!Arena.validName(name)) {
            throw new IOException("\"" + name + "\" can't be an arena's name");
        }
        File arenas = new File(m.folder(), "arenas");
        arenas.mkdirs();
        File tmp = File.createTempFile("pack", ".blocks", arenas);
        try {
            Files.write(tmp.toPath(), p.blocks());
            ArenaSnapshot snapshot = ArenaSnapshot.read(tmp);
            snapshot.movedTo(world, snapshot.minX + dx, snapshot.minY + dy, snapshot.minZ + dz).write(new File(arenas, name + ".blocks"));
        } finally {
            tmp.delete();
        }
        com.phuwmc.core.core.AsyncWriter.atomicWrite(new File(arenas, name + ".yml").toPath(),
                moved(new String(p.arena(), StandardCharsets.UTF_8), world, dx, dy, dz));
        return name;
    }
}
