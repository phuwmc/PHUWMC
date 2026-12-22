package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Pos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tools for building maps: rings of points, the arena's box drawn in the air, edit mode, a warning (and
 * a place out of the rotation) for an arena that was changed and not saved, and the last few saves of
 * each arena kept so a bad one can be undone.
 */
final class ArenaTools implements Listener {

    /** How many earlier saves of an arena are kept. */
    static final int KEPT = 5;

    private final PHUWMCCore plugin;
    private final MinigamesModule m;
    /** Arenas changed since their last save (lower-case names). Each also has a marker file, so a restart keeps it. */
    private final Set<String> unsaved = ConcurrentHashMap.newKeySet();
    /** Who is in edit mode, in which arena, and the game mode they had. */
    private final Map<UUID, Object[]> editing = new HashMap<>();
    /** Who is being shown which arena's box, and until when. */
    private final Map<UUID, Object[]> showing = new HashMap<>();
    /** "arena|kind" -> the points of that kind before the last ring was placed. */
    private final Map<String, Map<Integer, Pos>> ringUndo = new HashMap<>();
    private final Map<String, Long> told = new HashMap<>();

    ArenaTools(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
        File[] marks = new File(m.folder(), "arenas").listFiles((dir, name) -> name.endsWith(".edited"));
        if (marks != null) {
            for (File f : marks) {
                unsaved.add(f.getName().substring(0, f.getName().length() - ".edited".length()).toLowerCase(Locale.ROOT));
            }
        }
    }

    // ---- Rings (no server needed) ---------------------------------------------------------------

    /** One point of a ring: the middle of a block, and the way someone standing there looks. */
    record RingPoint(double x, double y, double z, float yaw) {
    }

    /**
     * {@code count} points evenly round a centre. The first is {@code radius} blocks from the centre in the
     * direction {@code startYaw} looks; the rest follow clockwise seen from above. Each is put in the middle
     * of its block and faces the centre ({@code inward}) or straight away from it.
     */
    static List<RingPoint> ring(double cx, double cy, double cz, int count, double radius, float startYaw, boolean inward) {
        List<RingPoint> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double yaw = Math.toRadians(startYaw + i * 360.0 / count);
            // Minecraft: yaw 0 looks along +z, yaw 90 along -x.
            double x = Math.floor(cx - radius * Math.sin(yaw)) + 0.5;
            double z = Math.floor(cz + radius * Math.cos(yaw)) + 0.5;
            double toCentre = Math.toDegrees(Math.atan2(-(cx - x), cz - z));
            double face = inward ? toCentre : toCentre + 180.0;
            face = ((face + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
            out.add(new RingPoint(x, cy, z, (float) (Math.round(face * 10.0) / 10.0)));
        }
        return out;
    }

    /** Whether two points of a ring landed in the same block (the radius is too small for that many). */
    static boolean overlaps(List<RingPoint> ring) {
        Set<String> seen = new java.util.HashSet<>();
        for (RingPoint p : ring) {
            if (!seen.add(p.x() + "," + p.z())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Places a ring of points of one kind round where the admin stands, replacing that kind's points.
     * Returns the problem in words, or null when it was done (the arena still has to be saved by the caller).
     */
    String placeRing(Player p, Arena a, String kind, int count, double radius, boolean inward) {
        if (count < 2 || count > 64) {
            return "A ring has 2 to 64 points.";
        }
        if (radius < 1 || radius > 96) {
            return "The radius is 1 to 96 blocks.";
        }
        Location l = p.getLocation();
        List<RingPoint> ring = ring(l.getBlockX() + 0.5, l.getBlockY(), l.getBlockZ() + 0.5, count, radius, l.getYaw(), inward);
        if (overlaps(ring)) {
            return count + " points don't fit on a ring of radius " + trim(radius) + ": two would share a block. Use a bigger radius.";
        }
        ringUndo.put(a.name().toLowerCase(Locale.ROOT) + "|" + kind, new TreeMap<>(a.points(kind)));
        for (Integer old : new ArrayList<>(a.points(kind).keySet())) {
            a.removePoint(kind, old);
        }
        String world = l.getWorld().getName();
        for (int i = 0; i < ring.size(); i++) {
            RingPoint r = ring.get(i);
            a.point(kind, i + 1, new Pos(world, r.x(), r.y(), r.z(), r.yaw(), 0f));
        }
        return null;
    }

    /** Puts a kind's points back as they were before the last ring. False if there is nothing to undo. */
    boolean undoRing(Arena a, String kind) {
        Map<Integer, Pos> before = ringUndo.remove(a.name().toLowerCase(Locale.ROOT) + "|" + kind);
        if (before == null) {
            return false;
        }
        for (Integer now : new ArrayList<>(a.points(kind).keySet())) {
            a.removePoint(kind, now);
        }
        before.forEach((n, pos) -> a.point(kind, n, pos));
        return true;
    }

    static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    // ---- Changed and not saved ------------------------------------------------------------------

    private File mark(Arena a) {
        return new File(m.folder(), "arenas/" + a.name() + ".edited");
    }

    /** Whether this arena was changed since it was last saved: it is kept out of the rotation until it is saved or put back. */
    boolean unsaved(Arena a) {
        return unsaved.contains(a.name().toLowerCase(Locale.ROOT));
    }

    void markUnsaved(Arena a) {
        if (unsaved.add(a.name().toLowerCase(Locale.ROOT))) {
            try {
                File f = mark(a);
                f.getParentFile().mkdirs();
                Files.writeString(f.toPath(), "changed since the last /minigames save\n");
            } catch (IOException e) {
                plugin.getLogger().warning("[Minigames] Could not note that " + a.name() + " has unsaved changes: " + e.getMessage());
            }
        }
    }

    /** The arena's blocks in the world are its saved blocks again (just saved, or just put back). */
    void saved(Arena a) {
        if (unsaved.remove(a.name().toLowerCase(Locale.ROOT))) {
            mark(a).delete();
        }
    }

    /** The arena whose box this block is in, if it has saved blocks and nothing is being played or restored there. */
    private Arena idleArenaAt(Block b) {
        for (Arena a : m.arenas().all()) {
            if (a.hasBounds() && b.getWorld().getName().equals(a.world())
                    && b.getX() >= a.minX() && b.getX() <= a.maxX() && b.getY() >= a.minY() && b.getY() <= a.maxY()
                    && b.getZ() >= a.minZ() && b.getZ() <= a.maxZ()
                    && m.runtime().snapshotFile(a).isFile() && !m.runtime().busy(a)) {
                return a;
            }
        }
        return null;
    }

    private void changed(Player p, Block b) {
        if (m.runtime().matchOf(p.getUniqueId()) != null) {
            return; // building inside a match is the game
        }
        Arena a = idleArenaAt(b);
        if (a == null) {
            return;
        }
        markUnsaved(a);
        String key = p.getUniqueId() + "|" + a.name();
        long now = System.currentTimeMillis();
        Long last = told.get(key);
        if (last == null || now - last > 120_000) {
            told.put(key, now);
            String n = a.name();
            plugin.messages().sendText(p, "info", "<yellow>You changed <white>" + n + "</white>.</yellow> It stays out of the games until it is saved, so a match"
                    + " can't wipe your work. <click:run_command:'/minigames save " + n + "'><highlight>[Save]</highlight></click> keeps the change,"
                    + " <click:run_command:'/minigames reset " + n + "'><highlight>[Put it back]</highlight></click> drops it.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        changed(event.getPlayer(), event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        changed(event.getPlayer(), event.getBlock());
    }

    /** WorldEdit changes blocks without telling anyone: a // command from someone standing in an arena counts as a change. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldEdit(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage();
        if (msg.startsWith("//") && msg.length() > 2 && !msg.startsWith("//wand") && !msg.startsWith("//pos")
                && !msg.startsWith("//sel") && !msg.startsWith("//size") && !msg.startsWith("//count")
                && !msg.startsWith("//copy") && !msg.startsWith("//schem") && !msg.startsWith("//hpos")
                && !msg.startsWith("//expand") && !msg.startsWith("//contract") && !msg.startsWith("//shift")) {
            changed(event.getPlayer(), event.getPlayer().getLocation().getBlock());
        }
    }

    /** An admin who joins is told which arenas are waiting to be saved. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (unsaved.isEmpty() || !p.hasPermission(MinigamesModule.ADMIN)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            List<String> names = new ArrayList<>();
            for (Arena a : m.arenas().all()) {
                if (unsaved(a)) {
                    names.add(a.name());
                }
            }
            if (p.isOnline() && !names.isEmpty()) {
                plugin.messages().sendText(p, "info", "<yellow>Changed and not saved, so out of the games:</yellow> <white>" + String.join(", ", names)
                        + "</white>. <gray>/minigames save <arena> to keep the changes, /minigames reset <arena> to drop them.");
            }
        }, 80L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Object[] was = editing.remove(id);
        if (was != null && event.getPlayer().getGameMode() != was[1]) {
            event.getPlayer().setGameMode((GameMode) was[1]);
        }
        showing.remove(id);
    }

    // ---- Earlier saves --------------------------------------------------------------------------

    private File history(Arena a) {
        return new File(m.folder(), "arenas/history/" + a.name().toLowerCase(Locale.ROOT));
    }

    /** Before a save replaces an arena's saved blocks: the copy that is there is kept (the newest {@link #KEPT}). */
    void keep(Arena a) {
        File current = m.runtime().snapshotFile(a);
        if (!current.isFile()) {
            return;
        }
        try {
            File dir = history(a);
            dir.mkdirs();
            Files.copy(current.toPath(), new File(dir, System.currentTimeMillis() + ".blocks").toPath(), StandardCopyOption.REPLACE_EXISTING);
            File[] all = dir.listFiles((d, name) -> name.endsWith(".blocks"));
            if (all != null && all.length > KEPT) {
                Arrays.sort(all, java.util.Comparator.comparing(File::getName));
                for (int i = 0; i < all.length - KEPT; i++) {
                    all[i].delete();
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[Minigames] Could not keep the earlier save of " + a.name() + ": " + e.getMessage());
        }
    }

    /** How many earlier saves of this arena there are to go back to. */
    int earlier(Arena a) {
        File[] all = history(a).listFiles((d, name) -> name.endsWith(".blocks"));
        return all == null ? 0 : all.length;
    }

    /**
     * Makes the save before the last one the arena's saved blocks again. The caller then puts them back in
     * the world. Returns when that earlier save was made (ms), or 0 if there is none.
     */
    long stepBack(Arena a) throws IOException {
        File[] all = history(a).listFiles((d, name) -> name.endsWith(".blocks"));
        if (all == null || all.length == 0) {
            return 0;
        }
        Arrays.sort(all, java.util.Comparator.comparing(File::getName));
        File newest = all[all.length - 1];
        long when;
        try {
            when = Long.parseLong(newest.getName().replace(".blocks", ""));
        } catch (NumberFormatException e) {
            when = newest.lastModified();
        }
        Files.move(newest.toPath(), m.runtime().snapshotFile(a).toPath(), StandardCopyOption.REPLACE_EXISTING);
        return when;
    }

    // ---- Edit mode and the box ------------------------------------------------------------------

    String editing(UUID id) {
        Object[] e = editing.get(id);
        return e == null ? null : (String) e[0];
    }

    /** Takes the arena out of the games, and the admin to it in Creative with its box showing. */
    void edit(Player p, Arena a) {
        stopEditing(p, false);
        markUnsaved(a);
        editing.put(p.getUniqueId(), new Object[]{a.name(), p.getGameMode()});
        World w = a.world() == null ? null : Bukkit.getWorld(a.world());
        if (w != null && a.hasBounds()) {
            Location to = null;
            for (Map<Integer, Pos> group : a.allPoints().values()) {
                for (Pos pos : group.values()) {
                    if (to == null && pos.world().equals(a.world())) {
                        to = new Location(w, pos.x(), pos.y() + 0.1, pos.z(), pos.yaw(), 0f);
                    }
                }
            }
            if (to == null) {
                to = new Location(w, (a.minX() + a.maxX()) / 2.0 + 0.5, a.maxY(), (a.minZ() + a.maxZ()) / 2.0 + 0.5);
            }
            p.teleportAsync(to);
        }
        p.setGameMode(GameMode.CREATIVE);
        p.setAllowFlight(true);
    }

    /** Ends edit mode for this admin: their game mode is put back. */
    void stopEditing(Player p, boolean message) {
        Object[] was = editing.remove(p.getUniqueId());
        if (was != null && p.getGameMode() != was[1]) {
            p.setGameMode((GameMode) was[1]);
        }
    }

    /** Shows (or stops showing) an arena's box to someone for five minutes. True if it is now showing. */
    boolean toggleShow(Player p, Arena a) {
        Object[] now = showing.get(p.getUniqueId());
        if (now != null && now[0].equals(a.name())) {
            showing.remove(p.getUniqueId());
            return false;
        }
        showing.put(p.getUniqueId(), new Object[]{a.name(), System.currentTimeMillis() + 300_000L});
        return true;
    }

    void toggleShowOn(Player p, Arena a) {
        showing.put(p.getUniqueId(), new Object[]{a.name(), System.currentTimeMillis() + 300_000L});
    }

    /** Twice a second: the box of the arena being edited or shown, as lines of particles along its edges. */
    void tick() {
        long now = System.currentTimeMillis();
        showing.values().removeIf(v -> (long) v[1] < now);
        Map<UUID, String> draw = new HashMap<>();
        showing.forEach((id, v) -> draw.put(id, (String) v[0]));
        editing.forEach((id, v) -> draw.put(id, (String) v[0]));
        for (Map.Entry<UUID, String> e : draw.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            Arena a = m.arenas().get(e.getValue());
            if (p != null && a != null) {
                drawBox(p, a);
                if (m.setup() == null || !m.setup().active(p.getUniqueId())) {
                    drawPoints(p, a); // (the arena guide draws them itself)
                }
            }
        }
        for (UUID id : editing.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendActionBar(Text.parse("<yellow>Editing <white>" + Text.escape(editing(id)) + "</white> <dark_gray>·</dark_gray> <gray>/minigames done to save"));
            }
        }
    }

    /** The twelve edges of an arena's box, drawn for one player (only the parts within 64 blocks of them). */
    void drawBox(Player p, Arena a) {
        if (!a.hasBounds() || !p.getWorld().getName().equals(a.world())) {
            return;
        }
        double x0 = a.minX(), y0 = a.minY(), z0 = a.minZ(), x1 = a.maxX() + 1.0, y1 = a.maxY() + 1.0, z1 = a.maxZ() + 1.0;
        double length = 4 * ((x1 - x0) + (y1 - y0) + (z1 - z0));
        double step = Math.max(1.0, length / 600.0); // never more than about 600 particles a time
        Location eye = p.getLocation();
        double[][] xs = {{y0, z0}, {y0, z1}, {y1, z0}, {y1, z1}};
        for (double[] yz : xs) {
            for (double x = x0; x <= x1; x += step) {
                dot(p, eye, x, yz[0], yz[1]);
            }
        }
        double[][] ys = {{x0, z0}, {x0, z1}, {x1, z0}, {x1, z1}};
        for (double[] xz : ys) {
            for (double y = y0; y <= y1; y += step) {
                dot(p, eye, xz[0], y, xz[1]);
            }
        }
        double[][] zs = {{x0, y0}, {x0, y1}, {x1, y0}, {x1, y1}};
        for (double[] xy : zs) {
            for (double z = z0; z <= z1; z += step) {
                dot(p, eye, xy[0], xy[1], z);
            }
        }
    }

    /**
     * An arena's points for one player: a glowing column at each, and a short line going out the way a
     * player standing there looks.
     */
    static void drawPoints(Player p, Arena a) {
        Location eye = p.getLocation();
        // The moving walls of a maze: the edges of each section.
        if (a.points("wall").size() > 1) {
            Map<Integer, int[]> corners = new java.util.HashMap<>();
            for (Map.Entry<Integer, Pos> e : a.points("wall").entrySet()) {
                Pos at = e.getValue();
                if (p.getWorld().getName().equals(at.world())) {
                    corners.put(e.getKey(), new int[]{(int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())});
                }
            }
            for (com.phuwmc.core.minigames.hunters.MovingWalls.Box b : com.phuwmc.core.minigames.hunters.MovingWalls.boxes(corners)) {
                if (eye.distanceSquared(new Location(p.getWorld(), b.minX(), b.minY(), b.minZ())) > 64 * 64) {
                    continue;
                }
                double[] xs = {b.minX(), b.maxX() + 1.0}, ys = {b.minY(), b.maxY() + 1.0}, zs = {b.minZ(), b.maxZ() + 1.0};
                for (double y : ys) {
                    for (double z : zs) {
                        for (double x = xs[0]; x <= xs[1]; x += 0.5) {
                            p.spawnParticle(Particle.WAX_ON, x, y, z, 1, 0, 0, 0, 0);
                        }
                    }
                    for (double x : xs) {
                        for (double z = zs[0]; z <= zs[1]; z += 0.5) {
                            p.spawnParticle(Particle.WAX_ON, x, y, z, 1, 0, 0, 0, 0);
                        }
                    }
                }
                for (double x : xs) {
                    for (double z : zs) {
                        for (double y = ys[0]; y <= ys[1]; y += 0.5) {
                            p.spawnParticle(Particle.WAX_ON, x, y, z, 1, 0, 0, 0, 0);
                        }
                    }
                }
            }
        }
        for (Map<Integer, Pos> group : a.allPoints().values()) {
            for (Pos at : group.values()) {
                if (!p.getWorld().getName().equals(at.world())) {
                    continue;
                }
                double dx = at.x() - eye.getX(), dy = at.y() - eye.getY(), dz = at.z() - eye.getZ();
                if (dx * dx + dy * dy + dz * dz > 64 * 64) {
                    continue;
                }
                p.spawnParticle(Particle.END_ROD, at.x(), at.y() + 0.6, at.z(), 3, 0.05, 0.4, 0.05, 0.0);
                double yaw = Math.toRadians(at.yaw());
                for (double d = 0.4; d <= 1.6; d += 0.3) {
                    p.spawnParticle(Particle.WAX_OFF, at.x() - Math.sin(yaw) * d, at.y() + 1.5, at.z() + Math.cos(yaw) * d, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    private static void dot(Player p, Location eye, double x, double y, double z) {
        double dx = x - eye.getX(), dy = y - eye.getY(), dz = z - eye.getZ();
        if (dx * dx + dy * dy + dz * dz < 64 * 64) {
            p.spawnParticle(Particle.WAX_ON, x, y, z, 1, 0, 0, 0, 0);
        }
    }

    /** /minigames arenas for an admin: every arena with how it stands, and what a click does. */
    void openArenas(Player viewer) {
        List<Arena> all = new ArrayList<>(m.arenas().all());
        all.sort((x, y) -> (x.game() + " " + x.name()).compareToIgnoreCase(y.game() + " " + y.name()));
        int rows = Math.max(1, Math.min(6, (all.size() + 8) / 9));
        com.phuwmc.core.core.gui.Menu menu = new com.phuwmc.core.core.gui.Menu(viewer, rows, Text.parse("<dark_gray>Arenas (" + all.size() + ")"));
        int slot = 0;
        for (Arena a : all) {
            if (slot >= rows * 9) {
                break;
            }
            List<String> problems = m.problemsOf(a);
            boolean playing = m.runtime().matchIn(a) != null;
            org.bukkit.Material icon;
            String state;
            if (playing) {
                icon = org.bukkit.Material.LIGHT_BLUE_CONCRETE;
                state = "<aqua>A match is being played";
            } else if (!problems.isEmpty()) {
                icon = org.bukkit.Material.RED_CONCRETE;
                state = "<red>Not finished: " + problems.size() + " thing(s) missing";
            } else if (unsaved(a)) {
                icon = org.bukkit.Material.YELLOW_CONCRETE;
                state = "<yellow>Changed and not saved: out of the games";
            } else if (!a.enabled()) {
                icon = org.bukkit.Material.GRAY_CONCRETE;
                state = "<gray>Complete, switched off";
            } else if (!m.runtime().snapshotFits(a)) {
                icon = org.bukkit.Material.ORANGE_CONCRETE;
                state = "<gold>Its blocks need saving (/minigames save)";
            } else {
                icon = org.bukkit.Material.LIME_CONCRETE;
                state = "<green>Ready";
            }
            List<String> lore = new ArrayList<>();
            lore.add("<gray>" + a.game() + (a.world() == null ? "" : " <dark_gray>· " + Text.escape(a.world())));
            lore.add(state);
            for (int i = 0; i < problems.size() && i < 3; i++) {
                lore.add("<red>✘ <gray>" + Text.escape(problems.get(i).length() > 60 ? problems.get(i).substring(0, 60) + "..." : problems.get(i)));
            }
            int earlier = earlier(a);
            if (earlier > 0) {
                lore.add("<dark_gray>" + earlier + " earlier save(s) (/minigames undo " + a.name() + ")");
            }
            lore.add("");
            lore.add("<gray>Click: <white>edit it</white> (go there, out of the games)");
            lore.add("<gray>Right-click: <white>test it</white> on your own");
            lore.add("<gray>Shift + click: <white>show its box</white>");
            lore.add("<gray>Shift + right-click: <white>" + (a.enabled() ? "switch it off" : "switch it on"));
            String name = a.name(), game = a.game();
            boolean on = a.enabled();
            menu.set(slot++, com.phuwmc.core.core.gui.Items.item(icon, "<white>" + Text.escape(name), lore,
                    net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.empty()), (who, click) -> {
                who.closeInventory();
                switch (click) {
                    case RIGHT -> who.performCommand("game test " + game + " " + name);
                    case SHIFT_LEFT -> who.performCommand("minigames show " + name);
                    case SHIFT_RIGHT -> who.performCommand("minigames " + (on ? "disable " : "enable ") + name);
                    default -> who.performCommand("minigames edit " + name);
                }
            });
        }
        menu.open(viewer);
    }

    void endAll() {
        for (UUID id : new ArrayList<>(editing.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                stopEditing(p, false);
            }
        }
        editing.clear();
        showing.clear();
    }
}
