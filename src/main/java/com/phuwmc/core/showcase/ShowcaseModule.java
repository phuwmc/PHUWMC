package com.phuwmc.core.showcase;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The build that won the latest Build Battle, standing in the lobby until a new one wins. The game server saves the winning
 * plot in the shared database; the server where an admin ran /showcase set puts it there. What was in that place is saved
 * first and put back before the next build comes, so the lobby itself never changes.
 */
public final class ShowcaseModule extends Module implements Listener {

    static final String ADMIN = "phuwmc.showcase";
    private static final String TAG = "phuwmc-showcase";
    private static final int PER_TICK = 4000;

    /** A piece of a world to save: its lowest and highest corner, and what it is. The lowest layer is the plot's floor. */
    public record Piece(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, UUID builder, String name, String theme, double score) {
    }

    /** What is in the database. */
    private record Latest(long created, String name, String theme, double score, byte[] content) {
    }

    /** A build standing in a world: its lowest corner, its size, and which one it is. */
    private record Standing(String world, int x, int y, int z, int sizeX, int sizeY, int sizeZ, long created, String name, String theme, double score) {

        boolean has(Block b) {
            return b.getX() >= x && b.getX() < x + sizeX && b.getY() >= y && b.getY() < y + sizeY && b.getZ() >= z && b.getZ() < z + sizeZ && b.getWorld().getName().equals(world);
        }
    }

    /** The piece of the lobby that belongs to the builds: its lowest layer is their floor. In it nothing is ever in the way. */
    record Area(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        static Area of(int x1, int y1, int z1, int x2, int y2, int z2) {
            return new Area(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2), Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
        }

        int width() {
            return maxX - minX + 1;
        }

        int length() {
            return maxZ - minZ + 1;
        }

        boolean has(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        boolean holds(int sizeX, int sizeZ) {
            return sizeX <= width() && sizeZ <= length();
        }

        /** The lowest corner of a build of this size, standing in the middle. */
        int fromX(int sizeX) {
            return minX + (width() - sizeX) / 2;
        }

        int fromZ(int sizeZ) {
            return minZ + (length() - sizeZ) / 2;
        }
    }

    /** Null = a place set by standing on it (before 3.112.0), which has no size. */
    private Area area;
    private TextDisplay empty;
    /** Where it goes: the middle of the lowest layer. */
    private String world;
    private int x, y, z;
    private Standing standing;
    private boolean working;
    private String problem = "";
    private final List<TextDisplay> signs = new ArrayList<>();

    public ShowcaseModule(PHUWMCCore plugin) {
        super(plugin, "showcase");
    }

    private File folder() {
        return new File(plugin.getDataFolder(), "data/showcase");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("The showcase needs the database, which isn't available (" + plugin.databaseProblem() + "). The showcase module is OFF.");
            return ReloadResult.FAILED;
        }
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File(folder(), "place.yml"));
        world = c.getString("world");
        x = c.getInt("x");
        y = c.getInt("y");
        z = c.getInt("z");
        area = !c.isConfigurationSection("area") ? null : Area.of(c.getInt("area.min-x"), c.getInt("area.min-y"), c.getInt("area.min-z"), c.getInt("area.max-x"), c.getInt("area.max-y"), c.getInt("area.max-z"));
        standing = !c.isConfigurationSection("standing") ? null : new Standing(c.getString("standing.world", ""), c.getInt("standing.x"), c.getInt("standing.y"), c.getInt("standing.z"),
                c.getInt("standing.size-x"), c.getInt("standing.size-y"), c.getInt("standing.size-z"), c.getLong("standing.created"), c.getString("standing.name", "?"),
                c.getString("standing.theme", ""), c.getDouble("standing.score"));
        listen(this);
        var net = plugin.network();
        if (net != null) {
            net.on("showcase", e -> look());
        }
        // Worlds are loaded by then; and now and again, for a message that was missed and for signs that went with their chunk.
        repeat(this::look, 100, 1200);
        repeat(this::signs, 120, 100);
        return ReloadResult.SUCCESS;
    }

    @Override
    protected ReloadResult onReload() {
        return ReloadResult.SUCCESS;
    }

    @Override
    protected void onDisable() {
        signs.forEach(Entity::remove);
        signs.clear();
        if (empty != null) {
            empty.remove();
            empty = null;
        }
    }

    private void save() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("world", world);
        c.set("x", x);
        c.set("y", y);
        c.set("z", z);
        if (area != null) {
            c.set("area.min-x", area.minX());
            c.set("area.min-y", area.minY());
            c.set("area.min-z", area.minZ());
            c.set("area.max-x", area.maxX());
            c.set("area.max-y", area.maxY());
            c.set("area.max-z", area.maxZ());
        }
        if (standing != null) {
            c.set("standing.world", standing.world());
            c.set("standing.x", standing.x());
            c.set("standing.y", standing.y());
            c.set("standing.z", standing.z());
            c.set("standing.size-x", standing.sizeX());
            c.set("standing.size-y", standing.sizeY());
            c.set("standing.size-z", standing.sizeZ());
            c.set("standing.created", standing.created());
            c.set("standing.name", standing.name());
            c.set("standing.theme", standing.theme());
            c.set("standing.score", standing.score());
        }
        try {
            folder().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(new File(folder(), "place.yml").toPath(), c.saveToString());
        } catch (IOException e) {
            plugin.getLogger().warning("[Showcase] Could not save where the build stands: " + e.getMessage());
        }
    }

    // ---- Saving the winner ------------------------------------------------------------------------

    /** Blocks that would burn, flow, take players away or run something are left out. */
    static boolean safe(String block) {
        String id = block.replaceFirst("^minecraft:", "").replaceFirst("\\[.*", "");
        return !(id.equals("lava") || id.equals("fire") || id.equals("soul_fire") || id.equals("tnt") || id.contains("portal") || id.equals("end_gateway") || id.contains("command_block")
                || id.contains("structure") || id.equals("jigsaw") || id.contains("spawner"));
    }

    private static Build copy(World w, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, boolean everything) {
        Build b = new Build(sizeX, sizeY, sizeZ);
        Map<BlockData, String> text = new HashMap<>();
        for (int dy = 0; dy < sizeY; dy++) {
            if (minY + dy < w.getMinHeight() || minY + dy >= w.getMaxHeight()) {
                continue;
            }
            for (int dz = 0; dz < sizeZ; dz++) {
                for (int dx = 0; dx < sizeX; dx++) {
                    String s = text.computeIfAbsent(w.getBlockAt(minX + dx, minY + dy, minZ + dz).getBlockData(), BlockData::getAsString);
                    if (!s.equals(Build.AIR) && (everything || safe(s))) {
                        b.set(dx, dy, dz, s);
                    }
                }
            }
        }
        return b;
    }

    /** A Build Battle was won (on the game server): the winning plot is saved, and every server told. False when there is nothing on it. */
    public boolean won(Piece p) {
        if (!isEnabled()) {
            return false;
        }
        Build b;
        byte[] content;
        try {
            b = copy(p.world(), p.minX(), p.minY(), p.minZ(), p.maxX() - p.minX() + 1, p.maxY() - p.minY() + 1, p.maxZ() - p.minZ() + 1, false).trimmed();
            content = b.bytes();
        } catch (IllegalArgumentException | IOException e) {
            plugin.getLogger().warning("[Showcase] The winning build was not saved: " + e.getMessage());
            return false;
        }
        if (b.sizeY < 2) {
            return false; // only the floor
        }
        long now = System.currentTimeMillis();
        plugin.database().transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM showcase")) {
                s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO showcase (created, uuid, name, theme, score, content) VALUES (?, ?, ?, ?, ?, ?)")) {
                s.setLong(1, now);
                s.setString(2, p.builder() == null ? null : p.builder().toString());
                s.setString(3, p.name());
                s.setString(4, p.theme());
                s.setDouble(5, p.score());
                s.setBytes(6, content);
                s.executeUpdate();
            }
            return null;
        }).whenComplete((ok, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Showcase] The winning build was not saved: " + e.getMessage());
                return;
            }
            plugin.getLogger().info("[Showcase] Saved the winning build of " + p.name() + " (" + b.volume() + " blocks, " + content.length / 1024 + " KB).");
            if (plugin.network() != null && plugin.network().active()) {
                plugin.network().publish("showcase", null, String.valueOf(now));
            }
            look();
        }));
        return true;
    }

    // ---- Showing it ---------------------------------------------------------------------------------

    /** Is there a newer build than the one that stands here? Only on a server where a place was set. */
    private void look() {
        if (world == null || working || Bukkit.getWorld(world) == null) {
            return;
        }
        long have = standing == null ? 0 : standing.created();
        working = true;
        plugin.database().query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT created, name, theme, score, content FROM showcase WHERE created > ? ORDER BY created DESC LIMIT 1")) {
                s.setLong(1, have);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next() ? new Latest(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getDouble(4), rs.getBytes(5)) : null;
                }
            }
        }).whenComplete((l, e) -> plugin.sync(() -> {
            working = false;
            if (e != null) {
                plugin.getLogger().warning("[Showcase] Could not read the winning build: " + e.getMessage());
            } else if (l != null && isEnabled()) {
                show(l);
            }
        }));
    }

    private void show(Latest l) {
        World w = world == null ? null : Bukkit.getWorld(world);
        if (w == null) {
            return;
        }
        Build b, ground = null;
        try {
            b = Build.read(l.content());
            if (standing != null) {
                ground = Build.read(Files.readAllBytes(new File(folder(), "ground.blocks").toPath()));
            }
        } catch (IOException e) {
            problem = "it could not be read (" + e.getMessage() + ")";
            plugin.getLogger().warning("[Showcase] The build was not put up: " + problem);
            return;
        }
        Area in = area;
        if (in != null && !in.holds(b.sizeX, b.sizeZ)) {
            refused(l, "it is " + b.sizeX + " by " + b.sizeZ + " blocks, and the area is " + in.width() + " by " + in.length() + ". Select a bigger area and run /showcase set");
            return;
        }
        int minX = in == null ? x - b.sizeX / 2 : in.fromX(b.sizeX), minZ = in == null ? z - b.sizeZ / 2 : in.fromZ(b.sizeZ);
        // Nothing of the lobby may be in the way above the ground. Grass and flowers may: they come back, and so does everything
        // that stands in the area itself.
        int inTheWay = 0;
        Block first = null;
        for (int dy = 1; dy < b.sizeY; dy++) {
            for (int dz = 0; dz < b.sizeZ; dz++) {
                for (int dx = 0; dx < b.sizeX; dx++) {
                    if (in != null && in.has(minX + dx, y + dy, minZ + dz)) {
                        continue;
                    }
                    Block at = w.getBlockAt(minX + dx, y + dy, minZ + dz);
                    boolean free = standing != null && standing.has(at) ? free(ground.get(at.getX() - standing.x(), at.getY() - standing.y(), at.getZ() - standing.z())) : at.isPassable();
                    if (!free && inTheWay++ == 0) {
                        first = at;
                    }
                }
            }
        }
        if (inTheWay > 0) {
            refused(l, "it is " + b.sizeX + " by " + b.sizeZ + " blocks and " + b.sizeY + " high, and " + inTheWay + " blocks are in the way, the first at " + first.getX() + " " + first.getY() + " " + first.getZ()
                    + ". Clear them, or select an area with nothing above it and run /showcase set");
            return;
        }
        problem = "";
        // The old one goes, what was there comes back, that place is saved for the next time, and then the new one is built.
        Standing old = standing;
        Runnable build = () -> {
            try {
                Files.createDirectories(folder().toPath());
                Files.write(new File(folder(), "ground.blocks").toPath(), copy(w, minX, y, minZ, b.sizeX, b.sizeY, b.sizeZ, true).bytes());
            } catch (IOException | IllegalArgumentException e) {
                working = false;
                problem = "what stands there could not be saved first (" + e.getMessage() + ")";
                plugin.getLogger().warning("[Showcase] The build was not put up: " + problem);
                return;
            }
            standing = new Standing(world, minX, y, minZ, b.sizeX, b.sizeY, b.sizeZ, l.created(), l.name(), l.theme(), l.score());
            save();
            put(w, b, minX, y, minZ, () -> {
                working = false;
                signs();
                plugin.getLogger().info("[Showcase] The build of " + l.name() + (l.theme().isEmpty() ? "" : " (" + l.theme() + ")") + " stands in " + world + " now.");
            });
        };
        working = true;
        if (old == null) {
            build.run();
        } else {
            clear(old, ground, build);
        }
    }

    /** Said once: in the console, and to the admins who are there. /showcase says it again. */
    private void refused(Latest l, String why) {
        if (why.equals(problem)) {
            return;
        }
        problem = why;
        plugin.getLogger().warning("[Showcase] The build of " + l.name() + " was not put up: " + why + ".");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(ADMIN)) {
                plugin.messages().send(p, "showcase.problem", Placeholder.unparsed("why", why));
            }
        }
    }

    /** With no build in it, the area says what it is for. */
    private void emptySign() {
        if (working) {
            return;
        }
        World w = area == null || standing != null || world == null ? null : Bukkit.getWorld(world);
        if (w == null) {
            if (empty != null) {
                empty.remove();
                empty = null;
            }
            return;
        }
        Location at = new Location(w, area.minX() + area.width() / 2.0, area.minY() + 2.6, area.minZ() + area.length() / 2.0);
        if (empty != null && empty.isValid() && empty.getLocation().distanceSquared(at) < 0.01 || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        if (empty != null) {
            empty.remove();
        }
        empty = w.spawn(at, TextDisplay.class, t -> {
            t.setPersistent(false);
            t.addScoreboardTag(TAG + "-empty");
            t.setBillboard(Display.Billboard.CENTER);
            t.setShadowed(true);
            t.text(plugin.messages().get("showcase.empty"));
        });
    }

    private static boolean free(String block) {
        return !Bukkit.createBlockData(block).getMaterial().isSolid();
    }

    /** Puts back what was there before the build. */
    private void clear(Standing old, Build ground, Runnable then) {
        signs.forEach(Entity::remove);
        signs.clear();
        World w = Bukkit.getWorld(old.world());
        if (w == null || ground == null) {
            standing = null;
            save();
            then.run();
            return;
        }
        put(w, ground, old.x(), old.y(), old.z(), () -> {
            standing = null;
            save();
            then.run();
        });
    }

    /** From the bottom up, a few thousand blocks a tick. */
    private void put(World w, Build b, int minX, int minY, int minZ, Runnable then) {
        for (int cx = minX >> 4; cx <= minX + b.sizeX - 1 >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= minZ + b.sizeZ - 1 >> 4; cz++) {
                w.addPluginChunkTicket(cx, cz, plugin);
            }
        }
        Map<String, BlockData> data = new HashMap<>();
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                for (int n = 0; n < PER_TICK && i < b.volume(); n++, i++) {
                    int dx = i % b.sizeX, dz = i / b.sizeX % b.sizeZ, dy = i / (b.sizeX * b.sizeZ);
                    BlockData d = data.computeIfAbsent(b.get(dx, dy, dz), s -> {
                        try {
                            return Bukkit.createBlockData(s);
                        } catch (IllegalArgumentException e) {
                            return Bukkit.createBlockData(Build.AIR); // a block of another Minecraft version
                        }
                    });
                    Block at = w.getBlockAt(minX + dx, minY + dy, minZ + dz);
                    if (!at.getBlockData().equals(d)) {
                        at.setBlockData(d, false);
                    }
                }
                if (i >= b.volume()) {
                    cancel();
                    for (int cx = minX >> 4; cx <= minX + b.sizeX - 1 >> 4; cx++) {
                        for (int cz = minZ >> 4; cz <= minZ + b.sizeZ - 1 >> 4; cz++) {
                            w.removePluginChunkTicket(cx, cz, plugin);
                        }
                    }
                    then.run();
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    /** One text on each side of the build, at eye height. They are not saved with the world, so they are put back here. */
    private void signs() {
        emptySign();
        Standing s = standing;
        World w = s == null || working ? null : Bukkit.getWorld(s.world());
        if (w == null || !w.isChunkLoaded(s.x() >> 4, s.z() >> 4)) {
            return;
        }
        if (signs.size() == 4 && signs.stream().allMatch(Entity::isValid)) {
            return;
        }
        signs.forEach(Entity::remove);
        signs.clear();
        double midX = s.x() + s.sizeX() / 2.0, midZ = s.z() + s.sizeZ() / 2.0, eye = s.y() + 3;
        double[][] sides = {{midX, s.z() - 0.6}, {midX, s.z() + s.sizeZ() + 0.6}, {s.x() - 0.6, midZ}, {s.x() + s.sizeX() + 0.6, midZ}};
        for (double[] at : sides) {
            signs.add(w.spawn(new Location(w, at[0], eye, at[1]), TextDisplay.class, t -> {
                t.setPersistent(false);
                t.addScoreboardTag(TAG);
                t.setBillboard(Display.Billboard.CENTER);
                t.setSeeThrough(false);
                t.setShadowed(true);
                t.text(plugin.messages().get(s.score() > 0 ? "showcase.sign" : "showcase.sign-plain", Placeholder.unparsed("player", s.name()), Placeholder.unparsed("theme", s.theme()),
                        Placeholder.unparsed("score", String.format(Locale.ROOT, "%.1f", s.score()))));
            }));
        }
    }

    // ---- It is a picture: nothing in it moves, and only admins break it ------------------------------

    private void still(Block b, Cancellable e) {
        if (standing != null && standing.has(b)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent e) {
        still(e.getBlock(), e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        mine(e.getPlayer(), e.getBlock(), e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        mine(e.getPlayer(), e.getBlock(), e);
    }

    /** The area belongs to the builds, also while it is empty: only admins build in it. */
    private void mine(Player p, Block b, Cancellable e) {
        if (p.hasPermission(ADMIN)) {
            return;
        }
        still(b, e);
        if (area != null && area.has(b.getX(), b.getY(), b.getZ()) && b.getWorld().getName().equals(world)) {
            e.setCancelled(true);
        }
    }

    // ---- /showcase -------------------------------------------------------------------------------------

    private void place(CommandSender who, Location at) {
        if (working) {
            plugin.messages().send(who, "showcase.busy");
            return;
        }
        Runnable set = () -> {
            area = null;
            world = at.getWorld().getName();
            x = at.getBlockX();
            y = at.getBlockY() - 1; // the plot's floor goes in the ground
            z = at.getBlockZ();
            working = false;
            problem = "";
            save();
            plugin.messages().send(who, "showcase.set");
            look();
        };
        takeDown(who, set);
    }

    /** This piece of the world belongs to the winning builds from now on. */
    private void place(CommandSender who, World w, Area box) {
        if (working) {
            plugin.messages().send(who, "showcase.busy");
            return;
        }
        if (box.width() < 3 || box.length() < 3 || box.width() > 129 || box.length() > 129) {
            plugin.messages().send(who, "showcase.bad-area", Placeholder.unparsed("size", box.width() + " by " + box.length()));
            return;
        }
        takeDown(who, () -> {
            // Only the floor was selected: the area goes up to the first roof over it (what stands on the floor itself doesn't count).
            Area all = box.maxY() > box.minY() ? box : Area.of(box.minX(), box.minY(), box.minZ(), box.maxX(), roof(w, box) - 1, box.maxZ());
            area = all;
            world = w.getName();
            x = all.minX() + all.width() / 2;
            y = all.minY();
            z = all.minZ() + all.length() / 2;
            working = false;
            problem = "";
            save();
            plugin.messages().send(who, "showcase.area", Placeholder.unparsed("size", all.width() + " by " + all.length()), Placeholder.unparsed("height", String.valueOf(all.maxY() - all.minY())));
            if (who instanceof Player p) {
                outline(p, w, all);
            }
            signs();
            look();
        });
    }

    private static final int ON_THE_FLOOR = 3, HIGHEST = 64;

    private static int roof(World w, Area floor) {
        int most = Math.min(w.getMaxHeight(), floor.minY() + HIGHEST);
        for (int y = floor.minY() + ON_THE_FLOOR + 1; y < most; y++) {
            for (int x = floor.minX(); x <= floor.maxX(); x++) {
                for (int z = floor.minZ(); z <= floor.maxZ(); z++) {
                    if (!w.getBlockAt(x, y, z).isPassable()) {
                        return y;
                    }
                }
            }
        }
        return most;
    }

    /** The edge of the floor in particles for ten seconds, only for the admin who set it. */
    private void outline(Player p, World w, Area a) {
        new BukkitRunnable() {
            int n = 0;

            @Override
            public void run() {
                if (n++ >= 20 || !p.isOnline() || p.getWorld() != w) {
                    cancel();
                    return;
                }
                double y = a.minY() + 1.2;
                for (int i = 0; i <= a.width(); i++) {
                    p.spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, a.minX() + i, y, a.minZ(), 1, 0, 0, 0, 0);
                    p.spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, a.minX() + i, y, a.maxZ() + 1, 1, 0, 0, 0, 0);
                }
                for (int i = 0; i <= a.length(); i++) {
                    p.spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, a.minX(), y, a.minZ() + i, 1, 0, 0, 0, 0);
                    p.spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, a.maxX() + 1, y, a.minZ() + i, 1, 0, 0, 0, 0);
                }
            }
        }.runTaskTimer(plugin, 1, 10);
    }

    /** The newest winner in the database, on any server: tells whether a game's build was sent at all. */
    private void newest(CommandSender who) {
        plugin.database().query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT created, name, theme FROM showcase ORDER BY created DESC LIMIT 1"); ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Latest(rs.getLong(1), rs.getString(2), rs.getString(3), 0, null) : null;
            }
        }).whenComplete((l, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(who, "showcase.problem", Placeholder.unparsed("why", "the database did not answer (" + e.getMessage() + ")"));
            } else if (l == null) {
                plugin.messages().send(who, "showcase.newest-none");
            } else {
                plugin.messages().send(who, "showcase.newest", Placeholder.unparsed("player", l.name()), Placeholder.unparsed("theme", l.theme().isEmpty() ? "-" : l.theme()),
                        Placeholder.unparsed("minutes", String.valueOf(Math.max(0, (System.currentTimeMillis() - l.created()) / 60_000))));
            }
        }));
    }

    private void takeDown(CommandSender who, Runnable then) {
        if (standing == null) {
            then.run();
            return;
        }
        Build ground;
        try {
            ground = Build.read(Files.readAllBytes(new File(folder(), "ground.blocks").toPath()));
        } catch (IOException e) {
            plugin.messages().send(who, "showcase.no-ground", Placeholder.unparsed("why", String.valueOf(e.getMessage())));
            return;
        }
        working = true;
        clear(standing, ground, then);
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, ShowcaseModule module) {
        return List.of(new Command(plugin, module));
    }

    private static final class Command extends CoreCommand {
        private final ShowcaseModule m;

        Command(PHUWMCCore plugin, ShowcaseModule m) {
            super(plugin, "showcase", "The latest Build Battle winner in the lobby", List.of(), "showcase", ADMIN);
            this.m = m;
        }

        private static Integer whole(String s) {
            return s.matches("-?\\d{1,8}") ? Integer.valueOf(s) : null;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
                case "set" -> {
                    // From the console: /showcase set <world> <x> <y> <z>, or with a second corner for an area
                    if (args.length == 8 && Bukkit.getWorld(args[1]) != null && java.util.stream.IntStream.range(2, 8).allMatch(i -> whole(args[i]) != null)) {
                        m.place(sender, Bukkit.getWorld(args[1]), Area.of(whole(args[2]), whole(args[3]), whole(args[4]), whole(args[5]), whole(args[6]), whole(args[7])));
                        return;
                    }
                    World w = args.length == 5 ? Bukkit.getWorld(args[1]) : null;
                    if (w != null && whole(args[2]) != null && whole(args[3]) != null && whole(args[4]) != null) {
                        m.place(sender, new Location(w, whole(args[2]), whole(args[3]), whole(args[4])));
                    } else {
                        Player p = requirePlayer(sender);
                        if (p == null) {
                            return;
                        }
                        int[][] box = com.phuwmc.core.particleareas.ParticleAreaCommand.worldEditSelection(p);
                        if (box == null) {
                            messages().send(p, "showcase.select");
                        } else {
                            m.place(p, p.getWorld(), Area.of(box[0][0], box[0][1], box[0][2], box[1][0], box[1][1], box[1][2]));
                        }
                    }
                }
                case "remove" -> {
                    if (m.working) {
                        messages().send(sender, "showcase.busy");
                        return;
                    }
                    m.takeDown(sender, () -> {
                        m.world = null;
                        m.area = null;
                        m.problem = "";
                        m.working = false;
                        m.save();
                        m.signs();
                        messages().send(sender, "showcase.removed");
                    });
                }
                case "share" -> {
                    // Any build, by its corners: /showcase share <world> <x1> <y1> <z1> <x2> <y2> <z2> <name>. The lowest layer is its floor.
                    World w = args.length < 9 ? null : Bukkit.getWorld(args[1]);
                    Integer[] n = new Integer[6];
                    boolean right = w != null;
                    for (int i = 0; i < 6 && right; i++) {
                        n[i] = whole(args[2 + i]);
                        right = n[i] != null;
                    }
                    if (!right) {
                        messages().send(sender, "usage", Placeholder.unparsed("usage", "/showcase share <world> <x1> <y1> <z1> <x2> <y2> <z2> <name>"));
                        return;
                    }
                    boolean done = m.won(new Piece(w, Math.min(n[0], n[3]), Math.min(n[1], n[4]), Math.min(n[2], n[5]), Math.max(n[0], n[3]), Math.max(n[1], n[4]), Math.max(n[2], n[5]), null,
                            String.join(" ", java.util.Arrays.copyOfRange(args, 8, args.length)), "", 0));
                    messages().send(sender, done ? "showcase.shared" : "showcase.nothing");
                }
                default -> {
                    Standing s = m.standing;
                    messages().send(sender, m.world == null ? "showcase.no-place" : s == null ? "showcase.waiting" : "showcase.now", Placeholder.unparsed("player", s == null ? "" : s.name()),
                            Placeholder.unparsed("theme", s == null ? "" : s.theme()), Placeholder.unparsed("world", String.valueOf(m.world)), Placeholder.unparsed("x", String.valueOf(m.x)),
                            Placeholder.unparsed("y", String.valueOf(m.y + 1)), Placeholder.unparsed("z", String.valueOf(m.z)));
                    if (!m.problem.isEmpty()) {
                        messages().send(sender, "showcase.problem", Placeholder.unparsed("why", m.problem));
                    }
                    m.newest(sender);
                }
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("set", "remove", "share") : List.of();
        }
    }
}
