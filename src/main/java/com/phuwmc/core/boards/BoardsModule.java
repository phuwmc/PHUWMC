package com.phuwmc.core.boards;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Interactive leaderboards (boards.yml, /board): a top ten in floating text with each player's face,
 * and a Global / Team button under it that each player clicks for their own view. Every player sees their own copy of the text, so one player's clicks don't change the
 * board for anyone else. Nothing needs a resource pack: faces are Minecraft's own heads in text.
 * <p>
 * The numbers are worked out from the database every {@code update-minutes}. Boards are placed with
 * /board create and kept in data/boards.yml. The entities are never saved with the world: they are
 * made while players are near and removed when the plugin stops.
 */
public final class BoardsModule extends Module implements Listener {

    /** The statistics a board can show: Nano Games wins, and the fastest parkour runs. */
    public static final List<String> STATS = List.of("wins", "parkour");

    record Settings(int updateMinutes, int viewDistance, int rowWidth, float scale, int backgroundAlpha,
                    Map<String, String> titles, String row, String rowYou, String value, String emptyRow, String footer,
                    String footerPlace, String noTeam, String global, String team,
                    String toggleHint, Sound clickSound) {

        static Settings from(Cfg c) {
            Map<String, String> titles = new LinkedHashMap<>();
            for (String stat : STATS) {
                titles.put(stat, c.string("titles." + stat));
            }
            Sound sound = null;
            String raw = c.string("click-sound").trim();
            if (!raw.isEmpty()) {
                sound = org.bukkit.Registry.SOUNDS.get(NamespacedKey.minecraft(raw.toLowerCase(Locale.ROOT).replace("minecraft:", "")));
                if (sound == null) {
                    c.warn("click-sound: \"" + raw + "\" is not a Minecraft sound. No sound is played.");
                }
            }
            return new Settings(c.integer("update-minutes", 1, 1440), c.integer("view-distance", 8, 128),
                    c.integer("row-width", 100, 400), (float) c.decimal("scale", 0.3, 3.0), c.integer("background-opacity", 0, 255),
                    titles, c.string("row"), c.string("row-you"), c.string("value"), c.string("empty-row"), c.string("footer"),
                    c.string("footer-place"), c.string("no-team"),
                    c.string("buttons.global"), c.string("buttons.team"), c.string("buttons.hint"), sound);
        }
    }

    /** A placed board. */
    public record Board(String id, String stat, String world, double x, double y, double z, float yaw) {
        Location base(World w) {
            return new Location(w, x, y, z);
        }
    }

    /** What one player sees of one board: their text and their button's label. */
    private static final class View {
        TextDisplay main;
        TextDisplay[] buttons = new TextDisplay[BUTTONS];
        String text = "";
        String[] labels = {""};
    }

    private final ConfigFile file;
    private final NamespacedKey key;
    private volatile Settings settings;
    private final Map<String, Board> boards = new LinkedHashMap<>();
    /** board id -> viewer -> what they see. */
    private final Map<String, Map<UUID, View>> views = new HashMap<>();
    /** How many buttons a board has: Global / Team. */
    static final int BUTTONS = 1;
    /** board id -> its click areas (shared by everyone). */
    private final Map<String, Interaction[]> buttons = new HashMap<>();
    /** Each player's choice: [0] Team instead of Global. */
    private final Map<UUID, boolean[]> choices = new HashMap<>();
    private final Map<UUID, Long> lastClick = new HashMap<>();
    /** stat -> everyone with a number, best first. */
    private volatile Map<String, List<BoardLayout.Entry>> ranked = Map.of();
    private volatile Map<UUID, Integer> teamOf = Map.of();
    private volatile Map<Integer, String> teamNames = Map.of();
    private volatile long nextUpdate;

    public BoardsModule(PHUWMCCore plugin) {
        super(plugin, "boards");
        this.file = new ConfigFile(plugin, "boards.yml");
        this.key = new NamespacedKey(plugin, "board");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        loadBoards();
        listen(this);
        removeStrays();
        update();
        repeat(this::tick, 20, 20);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        clearAll();
        loadBoards();
        update();
        return r;
    }

    @Override
    protected void onDisable() {
        clearAll();
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : settings != null ? settings : file.loadBundled(Settings::from);
        return loaded.value() == null ? ReloadResult.FAILED : loaded.result();
    }

    // ---- Placed boards (data/boards.yml) ---------------------------------------------------

    private File dataFile() {
        return new File(new File(plugin.getDataFolder(), "data"), "boards.yml");
    }

    private void loadBoards() {
        boards.clear();
        File f = dataFile();
        if (!f.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        var section = y.getConfigurationSection("boards");
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            var b = section.getConfigurationSection(id);
            if (b == null) {
                continue;
            }
            String stat = b.getString("stat", "wins");
            if (!STATS.contains(stat)) {
                plugin.getLogger().warning("[Boards] data/boards.yml: board " + id + " shows \"" + stat + "\", which isn't a board statistic ("
                        + String.join(", ", STATS) + "). It shows wins.");
                stat = "wins";
            }
            boards.put(id, new Board(id, stat, b.getString("world", "world"), b.getDouble("x"), b.getDouble("y"), b.getDouble("z"),
                    (float) b.getDouble("yaw")));
        }
    }

    private void saveBoards() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Interactive leaderboards placed with /board create. Change them in game with /board."));
        for (Board b : boards.values()) {
            String p = "boards." + b.id() + ".";
            y.set(p + "stat", b.stat());
            y.set(p + "world", b.world());
            y.set(p + "x", b.x());
            y.set(p + "y", b.y());
            y.set(p + "z", b.z());
            y.set(p + "yaw", (double) b.yaw());
        }
        try {
            dataFile().getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(dataFile().toPath(), y.saveToString());
        } catch (IOException e) {
            plugin.getLogger().warning("[Boards] Could not save data/boards.yml: " + e.getMessage());
        }
    }

    /** Places a board where the player stands, facing the way they look. False if the name is taken. */
    public boolean create(String id, String stat, Location at) {
        if (boards.containsKey(id)) {
            return false;
        }
        // Square to the nearest 45 degrees so it lines up with the blocks round it.
        float yaw = Math.round(at.getYaw() / 45f) * 45f;
        boards.put(id, new Board(id, stat, at.getWorld().getName(), at.getBlockX() + 0.5, at.getY(), at.getBlockZ() + 0.5, yaw));
        saveBoards();
        return true;
    }

    public boolean remove(String id) {
        Board b = boards.remove(id);
        if (b == null) {
            return false;
        }
        clear(id);
        saveBoards();
        return true;
    }

    /** Changes a board's place or facing (/board move, nudge, up, down, rotate) and draws it again. Null if no such board. */
    public Board change(String id, java.util.function.UnaryOperator<Board> how) {
        Board b = boards.get(id);
        if (b == null) {
            return null;
        }
        Board moved = how.apply(b);
        boards.put(id, moved);
        clear(id);
        saveBoards();
        return moved;
    }

    public Map<String, Board> boards() {
        return boards;
    }

    // ---- The numbers -----------------------------------------------------------------------

    /** Reads every board statistic and the teams from the database, then redraws. */
    void update() {
        nextUpdate = System.currentTimeMillis() + settings.updateMinutes() * 60_000L;
        if (plugin.database() == null) {
            return;
        }
        plugin.database().transaction(c -> {
            Map<String, List<BoardLayout.Entry>> stats = new HashMap<>();
            List<BoardLayout.Entry> wins = new ArrayList<>();
            try (PreparedStatement st = c.prepareStatement("SELECT s.uuid, p.name, s.wins FROM minigame_stats s"
                    + " LEFT JOIN players p ON p.uuid = s.uuid WHERE s.game = 'party' AND s.wins > 0"
                    + " ORDER BY s.wins DESC, p.name_lower LIMIT 10000");
                 ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    UUID id = parse(rs.getString(1));
                    if (id != null) {
                        String name = rs.getString(2);
                        wins.add(new BoardLayout.Entry(id, name == null ? "?" : name, rs.getLong(3)));
                    }
                }
            }
            stats.put("wins", List.copyOf(wins));
            List<BoardLayout.Entry> parkour = new ArrayList<>();
            try (PreparedStatement st = c.prepareStatement("SELECT uuid, name, best FROM parkour_times ORDER BY best, achieved LIMIT 10000"); ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    UUID id = parse(rs.getString(1));
                    if (id != null) {
                        parkour.add(new BoardLayout.Entry(id, rs.getString(2), rs.getLong(3)));
                    }
                }
            }
            stats.put("parkour", List.copyOf(parkour));
            Map<UUID, Integer> members = new HashMap<>();
            Map<Integer, String> names = new HashMap<>();
            try (PreparedStatement st = c.prepareStatement("SELECT m.uuid, t.id, t.name FROM team_members m JOIN teams t ON t.id = m.team_id");
                 ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    UUID id = parse(rs.getString(1));
                    if (id != null) {
                        members.put(id, rs.getInt(2));
                        names.put(rs.getInt(2), rs.getString(3));
                    }
                }
            }
            ranked = Map.copyOf(stats);
            teamOf = Map.copyOf(members);
            teamNames = Map.copyOf(names);
            return null;
        }).whenComplete((v, e) -> {
            if (e != null) {
                plugin.getLogger().warning("[Boards] Could not read the leaderboards: " + e.getMessage());
            }
            plugin.sync(this::redrawAll);
        });
    }

    /** Something on a board has just changed: works the numbers out now, not at the next turn. */
    public void changed() {
        if (isEnabled()) {
            update();
        }
    }

    private static UUID parse(String s) {
        try {
            return s == null ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- Drawing ---------------------------------------------------------------------------

    /** Every second: work out who is near each board, make or remove their copy, keep it up to date. */
    private void tick() {
        if (System.currentTimeMillis() >= nextUpdate) {
            update();
        }
        int range = settings.viewDistance();
        for (Board b : boards.values()) {
            World w = Bukkit.getWorld(b.world());
            Map<UUID, View> seen = views.computeIfAbsent(b.id(), x -> new HashMap<>());
            if (w == null) {
                continue;
            }
            Location base = b.base(w);
            boolean loaded = w.isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4);
            for (Iterator<Map.Entry<UUID, View>> it = seen.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<UUID, View> e = it.next();
                Player p = Bukkit.getPlayer(e.getKey());
                if (!loaded || p == null || !p.getWorld().equals(w) || p.getLocation().distanceSquared(base) > (double) range * range) {
                    remove(e.getValue());
                    it.remove();
                }
            }
            if (!loaded) {
                clearButtons(b.id());
                continue;
            }
            ensureButtons(b, base);
            for (Player p : w.getPlayers()) {
                if (p.getLocation().distanceSquared(base) > (double) range * range) {
                    continue;
                }
                View v = seen.get(p.getUniqueId());
                if (v == null || v.main == null || !v.main.isValid()) {
                    if (v != null) {
                        remove(v);
                    }
                    v = spawn(b, base, p);
                    seen.put(p.getUniqueId(), v);
                }
                draw(b, p, v);
            }
        }
    }

    private void redrawAll() {
        for (Board b : boards.values()) {
            Map<UUID, View> seen = views.get(b.id());
            if (seen == null) {
                continue;
            }
            for (Map.Entry<UUID, View> e : seen.entrySet()) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    draw(b, p, e.getValue());
                }
            }
        }
    }

    /** To the viewer's right, along the board's face. */
    /** Keeps a facing between -180 and 180. */
    static float wrap(float yaw) {
        float y = yaw % 360f;
        if (y >= 180f) {
            y -= 360f;
        } else if (y < -180f) {
            y += 360f;
        }
        return y;
    }

    /**
     * One block in a direction (x, y, z): compass ones, up/down, or forward/back/left/right as seen by
     * a player reading the board (forward = towards the board's back, away from the reader). Null if unknown.
     */
    static double[] offset(String dir, float yaw) {
        double r = Math.toRadians(yaw);
        // Minecraft: yaw 0 looks south (+z), 90 looks west (-x). (fx, fz) is the way the board's creator
        // looked, towards the readers; a reader looks the other way, so their forward is -(fx, fz).
        double fx = -Math.sin(r), fz = Math.cos(r);
        return switch (dir) {
            case "north" -> new double[] {0, 0, -1};
            case "south" -> new double[] {0, 0, 1};
            case "east" -> new double[] {1, 0, 0};
            case "west" -> new double[] {-1, 0, 0};
            case "up" -> new double[] {0, 1, 0};
            case "down" -> new double[] {0, -1, 0};
            case "forward" -> new double[] {-fx, 0, -fz};
            case "back", "backward" -> new double[] {fx, 0, fz};
            // The same right as the buttons' (right(yaw)): the reader's right hand.
            case "right" -> new double[] {fz, 0, -fx};
            case "left" -> new double[] {-fz, 0, fx};
            default -> null;
        };
    }

    private static Vector right(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vector(Math.cos(r), 0, Math.sin(r));
    }

    private Location buttonAt(Board b, Location base, int i) {
        double side = (i - (BUTTONS - 1) / 2.0) * 2.2 * settings.scale();
        Location at = base.clone().add(right(b.yaw()).multiply(side)).add(0, 0.75, 0);
        at.setYaw(b.yaw());
        at.setPitch(0);
        return at;
    }

    private View spawn(Board b, Location base, Player viewer) {
        View v = new View();
        Location top = base.clone().add(0, 1.25, 0);
        top.setYaw(b.yaw());
        top.setPitch(0);
        v.main = text(top, viewer, b.id());
        for (int i = 0; i < BUTTONS; i++) {
            v.buttons[i] = text(buttonAt(b, base, i), viewer, b.id());
        }
        return v;
    }

    private TextDisplay text(Location at, Player viewer, String board) {
        Settings s = settings;
        return at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setLineWidth(1000);
            d.setShadowed(true);
            d.setBackgroundColor(Color.fromARGB(s.backgroundAlpha(), 0, 0, 0));
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(s.scale(), s.scale(), s.scale()), new AxisAngle4f()));
            d.getPersistentDataContainer().set(key, PersistentDataType.STRING, board);
            viewer.showEntity(plugin, d);
        });
    }

    private void ensureButtons(Board b, Location base) {
        Interaction[] areas = buttons.get(b.id());
        if (areas != null && java.util.Arrays.stream(areas).allMatch(Entity::isValid)) {
            return;
        }
        clearButtons(b.id());
        areas = new Interaction[BUTTONS];
        for (int i = 0; i < BUTTONS; i++) {
            Location at = buttonAt(b, base, i).add(0, -0.05, 0);
            areas[i] = at.getWorld().spawn(at, Interaction.class, e -> {
                e.setPersistent(false);
                e.setInteractionWidth(1.6f * settings.scale());
                e.setInteractionHeight(0.6f * settings.scale());
                e.setResponsive(true);
                e.getPersistentDataContainer().set(key, PersistentDataType.STRING, b.id());
            });
        }
        buttons.put(b.id(), areas);
    }

    private void draw(Board b, Player p, View v) {
        String text = render(b, p.getUniqueId());
        if (!text.equals(v.text)) {
            v.text = text;
            v.main.text(Text.parse(text));
        }
        boolean[] c = choices.getOrDefault(p.getUniqueId(), new boolean[BUTTONS]);
        Settings s = settings;
        String[] labels = {(c[0] ? s.team() : s.global()) + "\n" + s.toggleHint()};
        for (int i = 0; i < BUTTONS; i++) {
            if (!labels[i].equals(v.labels[i])) {
                v.labels[i] = labels[i];
                v.buttons[i].text(Text.parse(labels[i]));
            }
        }
    }

    /** The whole board for one viewer, as MiniMessage. */
    String render(Board b, UUID viewer) {
        Settings s = settings;
        boolean[] c = choices.getOrDefault(viewer, new boolean[BUTTONS]);
        List<BoardLayout.Entry> all = ranked.getOrDefault(b.stat(), List.of());
        String scope = "Global";
        String note = null;
        if (c[0]) {
            Integer team = teamOf.get(viewer);
            if (team == null) {
                all = List.of();
                scope = "Party";
                note = s.noTeam();
            } else {
                List<BoardLayout.Entry> mine = new ArrayList<>();
                for (BoardLayout.Entry e : all) {
                    if (team.equals(teamOf.get(e.id()))) {
                        mine.add(e);
                    }
                }
                all = mine;
                scope = "Party " + teamNames.getOrDefault(team, "");
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(s.titles().getOrDefault(b.stat(), b.stat()).replace("<scope>", Text.escape(scope))).append('\n');
        for (BoardLayout.Row row : BoardLayout.rows(all, viewer)) {
            out.append(line(b.stat(), row)).append('\n');
        }
        if (note != null) {
            out.append(note).append('\n');
        } else {
            int place = BoardLayout.placeOf(all, viewer);
            if (place > 0) {
                out.append(s.footerPlace().replace("<place>", String.valueOf(place))).append('\n');
            }
        }
        long left = Math.max(0, nextUpdate - System.currentTimeMillis());
        out.append(s.footer().replace("<time>", minutes(left)));
        return out.toString();
    }

    /** One row, padded with dots so its value lines up with every other row's. */
    private String line(String stat, BoardLayout.Row row) {
        Settings s = settings;
        String place = row.place() + ".";
        if (row.entry() == null) {
            int used = BoardLayout.width(place + " ", false) + 2 * BoardLayout.width("-/-", false);
            return s.emptyRow().replace("<place>", place).replace("<dots>", "<dark_gray>" + BoardLayout.dots(s.rowWidth() - used) + "</dark_gray>");
        }
        BoardLayout.Entry e = row.entry();
        String value = stat.equals("parkour") ? com.phuwmc.core.parkour.ParkourModule.time(e.value()) : Currency.number(e.value());
        int used = BoardLayout.width(place + " ", false) + BoardLayout.HEAD + BoardLayout.width(" ", false)
                + BoardLayout.width(e.name(), row.you()) + BoardLayout.width(" " + value, false);
        String dots = "<dark_gray>" + BoardLayout.dots(s.rowWidth() - used) + "</dark_gray>";
        return (row.you() ? s.rowYou() : s.row()).replace("<place>", place).replace("<head>", "<head:" + e.name() + ">")
                .replace("<name>", Text.escape(e.name())).replace("<dots>", dots) + " " + s.value().replace("<value>", value);
    }

    static String minutes(long millis) {
        long m = Math.max(1, (millis + 59_999) / 60_000);
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
    }

    // ---- Clicks ----------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent e) {
        if (clicked(e.getPlayer(), e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLeftClick(PrePlayerAttackEntityEvent e) {
        if (clicked(e.getPlayer(), e.getAttacked())) {
            e.setCancelled(true);
        }
    }

    private boolean clicked(Player p, Entity entity) {
        if (!(entity instanceof Interaction)) {
            return false;
        }
        String board = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        Interaction[] areas = board == null ? null : buttons.get(board);
        if (areas == null) {
            return board != null;
        }
        int which = -1;
        for (int i = 0; i < areas.length; i++) {
            if (areas[i].getUniqueId().equals(entity.getUniqueId())) {
                which = i;
            }
        }
        if (which < 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        Long last = lastClick.get(p.getUniqueId());
        if (last != null && now - last < 250) {
            return true; // a right click also counts as a use: one toggle per click
        }
        lastClick.put(p.getUniqueId(), now);
        boolean[] c = choices.computeIfAbsent(p.getUniqueId(), x -> new boolean[BUTTONS]);
        c[which] = !c[which];
        if (settings.clickSound() != null) {
            p.playSound(p.getLocation(), settings.clickSound(), 0.6f, 1.4f);
        }
        Board b = boards.get(board);
        View v = views.getOrDefault(board, Map.of()).get(p.getUniqueId());
        if (b != null && v != null) {
            draw(b, p, v);
        }
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        for (Map<UUID, View> seen : views.values()) {
            View v = seen.remove(id);
            if (v != null) {
                remove(v);
            }
        }
        lastClick.remove(id);
    }

    // ---- Clearing up -----------------------------------------------------------------------

    private static void remove(View v) {
        if (v.main != null) {
            v.main.remove();
        }
        for (TextDisplay d : v.buttons) {
            if (d != null) {
                d.remove();
            }
        }
    }

    private void clearButtons(String id) {
        Interaction[] areas = buttons.remove(id);
        if (areas != null) {
            for (Interaction i : areas) {
                if (i != null) {
                    i.remove();
                }
            }
        }
    }

    private void clear(String id) {
        Map<UUID, View> seen = views.remove(id);
        if (seen != null) {
            seen.values().forEach(BoardsModule::remove);
        }
        clearButtons(id);
    }

    private void clearAll() {
        for (String id : new ArrayList<>(views.keySet())) {
            clear(id);
        }
        for (String id : new ArrayList<>(buttons.keySet())) {
            clearButtons(id);
        }
    }

    /** Board entities left by a crash (they are never saved, but a chunk saved mid-crash could keep one). */
    private void removeStrays() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if ((e instanceof TextDisplay || e instanceof Interaction) && e.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                    e.remove();
                }
            }
        }
    }

    /** For /board: a message about a player-facing name. */
    static net.kyori.adventure.text.minimessage.tag.resolver.TagResolver name(String id) {
        return Placeholder.unparsed("board", id);
    }
}
