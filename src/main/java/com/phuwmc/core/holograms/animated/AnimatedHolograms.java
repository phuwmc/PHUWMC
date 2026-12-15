package com.phuwmc.core.holograms.animated;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.holograms.animated.HoloModel.Action;
import com.phuwmc.core.holograms.animated.HoloModel.Clip;
import com.phuwmc.core.holograms.animated.HoloModel.Element;
import com.phuwmc.core.holograms.animated.HoloModel.Hologram;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Holograms made in the Creator Studio's Hologram Animator, one JSON file each in
 * plugins/PHUWMC/holograms/. Each element is a text, item or block display; positions
 * move by teleporting (so billboards stay correct) and rotation/scale move through the
 * display transformation, both smoothed by the client between updates.
 *
 * Entities are never saved with the world, are created when the hologram's chunk loads
 * and removed when it unloads, and leftovers from a crash are cleaned up.
 */
public final class AnimatedHolograms implements Listener {

    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final double PER_PLAYER_RANGE = 48;

    private final PHUWMCCore plugin;
    private final NamespacedKey key;
    private final Path folder;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Map<String, Live> live = new TreeMap<>();
    private final Map<String, String> problems = new TreeMap<>();
    private final Map<UUID, ElemRt> byHitbox = new HashMap<>();
    private final Set<UUID> tracked = new HashSet<>();
    private long ticks;

    /** A loaded hologram file. */
    public final class Live {
        final String name;
        final Path file;
        JsonObject raw;
        Hologram model;
        long start;
        boolean spawned;
        final List<ElemRt> elems = new ArrayList<>();

        Live(String name, Path file) {
            this.name = name;
            this.file = file;
        }

        Location base() {
            if (model.location() == null) return null;
            World w = Bukkit.getWorld(model.location().world());
            return w == null ? null : new Location(w, model.location().x(), model.location().y(), model.location().z());
        }

        long holoTick() {
            return Bukkit.getCurrentTick() - start;
        }

        public String name() {
            return name;
        }

        public Hologram model() {
            return model;
        }

        public boolean spawned() {
            return spawned;
        }
    }

    /** One element's entities and state. */
    final class ElemRt {
        final Live owner;
        final Element el;
        final int index;
        Display display;
        final Map<UUID, TextDisplay> perPlayer = new HashMap<>();
        Interaction hitbox;
        final Map<Integer, Long> triggers = new HashMap<>();
        final Map<UUID, Long> lastClick = new HashMap<>();
        final Set<UUID> shownTo = new HashSet<>();
        final Set<UUID> fresh = new HashSet<>();
        boolean someoneNear;
        String lastText;
        final Map<UUID, String> lastPlayerText = new HashMap<>();
        final Map<UUID, Boolean> lastPack = new HashMap<>();
        Transformation lastTf;
        int lastOpacity = -2;

        ElemRt(Live owner, Element el, int index) {
            this.owner = owner;
            this.el = el;
            this.index = index;
        }
    }

    public AnimatedHolograms(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "anim-hologram");
        this.folder = plugin.getDataFolder().toPath().resolve("holograms");
    }

    public Path folder() {
        return folder;
    }

    public Map<String, Live> all() {
        return live;
    }

    public Map<String, String> problems() {
        return problems;
    }

    public Live get(String name) {
        return live.get(name.toLowerCase(Locale.ROOT));
    }

    // ---- Loading ----------------------------------------------------------------------

    /** Reads every .json file in the holograms folder and shows the enabled ones. */
    public int loadAll() {
        despawnAll();
        live.clear();
        problems.clear();
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not create plugins/PHUWMC/holograms: " + e.getMessage());
            return 0;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.json")) {
            for (Path file : files) {
                readFile(file);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not list plugins/PHUWMC/holograms: " + e.getMessage());
        }
        live.values().forEach(this::spawnIfLoaded);
        if (!live.isEmpty() || !problems.isEmpty()) {
            plugin.getLogger().info("Loaded " + live.size() + " animated holograms" + (problems.isEmpty() ? "." : " (" + problems.size() + " files with errors, see above)."));
        }
        return live.size();
    }

    private Live readFile(Path file) {
        String name = file.getFileName().toString().replaceFirst("\\.json$", "").toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            problems.put(name, "file name must use a-z, 0-9, - and _");
            plugin.getLogger().warning("[holograms/" + file.getFileName() + "] File names must use a-z, 0-9, - and _. Skipped.");
            return null;
        }
        try {
            JsonObject raw = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            List<String> warnings = new ArrayList<>();
            Hologram model = HoloModel.parse(raw, name, warnings::add);
            warnings.forEach(w -> plugin.getLogger().warning("[holograms/" + file.getFileName() + "] " + w));
            Live l = new Live(name, file);
            l.raw = raw;
            l.model = model;
            l.start = Bukkit.getCurrentTick();
            for (int i = 0; i < model.elements().size(); i++) l.elems.add(new ElemRt(l, model.elements().get(i), i));
            live.put(name, l);
            problems.remove(name);
            return l;
        } catch (IOException | RuntimeException e) {
            String why = describe(e);
            problems.put(name, why);
            plugin.getLogger().warning("[holograms/" + file.getFileName() + "] Not loaded: " + why);
            return null;
        }
    }

    /** A readable reason, without Java class names. */
    private static String describe(Exception e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        msg = msg.replaceFirst("^[a-z]+(\\.[a-zA-Z]+)+: ", "").lines().findFirst().orElse("");
        if (e instanceof com.google.gson.JsonParseException || e instanceof IllegalStateException) {
            return "the file is not valid JSON (" + msg + ")";
        }
        return msg;
    }

    /** Re-reads one file. Returns null and records the problem if it can't be read. */
    public Live reload(String name) {
        Live old = live.remove(name);
        if (old != null) despawn(old);
        Path file = folder.resolve(name + ".json");
        if (Files.notExists(file)) {
            problems.put(name, "no file holograms/" + name + ".json");
            return null;
        }
        Live l = readFile(file);
        if (l != null) spawnIfLoaded(l);
        return l;
    }

    /** Sets the hologram's location (and enables it), saves the file and shows it. */
    public Live place(String name, Location at) {
        Live l = live.get(name);
        if (l == null) return null;
        JsonObject loc = new JsonObject();
        loc.addProperty("world", at.getWorld().getName());
        loc.addProperty("x", round(at.getX()));
        loc.addProperty("y", round(at.getY()));
        loc.addProperty("z", round(at.getZ()));
        l.raw.add("location", loc);
        l.raw.addProperty("enabled", true);
        save(l);
        return reload(name);
    }

    /** Sets how the hologram faces (mode elements/static/player, yaw, pitch), saves the file and shows it again. */
    public Live setOrientation(String name, String mode, Double yaw, Double pitch) {
        Live l = live.get(name);
        if (l == null) return null;
        JsonObject o = l.raw.has("orientation") && l.raw.get("orientation").isJsonObject() ? l.raw.getAsJsonObject("orientation") : new JsonObject();
        o.addProperty("mode", mode);
        if (yaw != null) o.addProperty("yaw", round(yaw));
        if (pitch != null) o.addProperty("pitch", round(Math.max(-90, Math.min(90, pitch))));
        l.raw.add("orientation", o);
        save(l);
        return reload(name);
    }

    /** Moves the hologram's location by a vector, saves the file and shows it again. */
    public Live nudge(String name, double dx, double dy, double dz) {
        Live l = live.get(name);
        if (l == null || l.model.location() == null) return null;
        JsonObject loc = l.raw.getAsJsonObject("location");
        loc.addProperty("x", round(l.model.location().x() + dx));
        loc.addProperty("y", round(l.model.location().y() + dy));
        loc.addProperty("z", round(l.model.location().z() + dz));
        save(l);
        return reload(name);
    }

    public Live setEnabled(String name, boolean enabled) {
        Live l = live.get(name);
        if (l == null) return null;
        l.raw.addProperty("enabled", enabled);
        save(l);
        return reload(name);
    }

    private void save(Live l) {
        // Written straight away (not on the async writer), because reload() reads the file next.
        try {
            Files.writeString(l.file, gson.toJson(l.raw) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save " + l.file.getFileName() + ": " + e.getMessage());
        }
    }

    /** Writes a JSON export (for editing in the Hologram Animator) and returns its path. */
    public Path writeExport(String name, JsonObject json) throws IOException {
        Path dir = folder.resolve("export");
        Files.createDirectories(dir);
        Path out = dir.resolve(name + ".json");
        Files.writeString(out, gson.toJson(json) + "\n", StandardCharsets.UTF_8);
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    // ---- Spawning ---------------------------------------------------------------------

    private void spawnIfLoaded(Live l) {
        if (l.spawned || !l.model.enabled()) return;
        Location base = l.base();
        if (base == null || !base.getWorld().isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4)) return;
        boolean rules = l.model.hasVisibilityRules();
        for (ElemRt rt : l.elems) {
            Element el = rt.el;
            Location at = worldPos(l.model, base, el, new double[]{0, 0, 0});
            if (!(el.type().equals("text") && el.perPlayer())) {
                rt.display = spawnDisplay(l, el, at, !rules);
                tracked.add(rt.display.getUniqueId());
                rt.fresh.add(rt.display.getUniqueId());
            }
            if (el.click().enabled()) {
                double[] box = hitboxSize(el);
                Location hb = at.clone().subtract(0, el.type().equals("text") ? 0 : box[1] / 2, 0);
                rt.hitbox = at.getWorld().spawn(hb, Interaction.class, i -> {
                    i.setPersistent(false);
                    i.setInteractionWidth((float) box[0]);
                    i.setInteractionHeight((float) box[1]);
                    i.setResponsive(true);
                    i.setVisibleByDefault(!rules);
                    i.getPersistentDataContainer().set(key, PersistentDataType.STRING, l.name);
                });
                tracked.add(rt.hitbox.getUniqueId());
                byHitbox.put(rt.hitbox.getUniqueId(), rt);
            }
        }
        l.spawned = true;
        update(l);
        refreshViewers(l);
    }

    private Display spawnDisplay(Live l, Element el, Location at, boolean visibleByDefault) {
        World w = at.getWorld();
        Display d = switch (el.type()) {
            case "item" -> w.spawn(at, ItemDisplay.class, i -> {
                Material m = Material.matchMaterial(el.itemId());
                if (m == null || !m.isItem()) {
                    plugin.getLogger().warning("[holograms/" + l.name + ".json] Unknown item '" + el.itemId() + "'. Showing a barrier.");
                    m = Material.BARRIER;
                }
                i.setItemStack(new ItemStack(m));
                try {
                    i.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.valueOf(el.itemDisplay().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    i.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                }
            });
            case "block" -> w.spawn(at, BlockDisplay.class, b -> {
                BlockData data;
                try {
                    data = Bukkit.createBlockData(el.blockId());
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("[holograms/" + l.name + ".json] Unknown block '" + el.blockId() + "'. Showing stone.");
                    data = Material.STONE.createBlockData();
                }
                b.setBlock(data);
            });
            default -> w.spawn(at, TextDisplay.class, t -> configureText(t, el));
        };
        configureDisplay(d, l, el, visibleByDefault);
        return d;
    }

    private void configureText(TextDisplay t, Element el) {
        t.setLineWidth(el.lineWidth());
        t.setShadowed(el.shadow());
        t.setSeeThrough(el.seeThrough());
        try {
            t.setAlignment(TextDisplay.TextAlignment.valueOf(el.alignment().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            t.setAlignment(TextDisplay.TextAlignment.CENTER);
        }
        String bg = el.background().trim().toLowerCase(Locale.ROOT);
        if (bg.equals("default") || bg.isEmpty()) {
            t.setDefaultBackground(true);
        } else {
            t.setDefaultBackground(false);
            if (bg.equals("none") || bg.equals("transparent")) {
                t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            } else {
                try {
                    String hex = bg.startsWith("#") ? bg.substring(1) : bg;
                    long argb = Long.parseLong(hex, 16);
                    t.setBackgroundColor(Color.fromARGB((int) (hex.length() == 6 ? 0x40000000L | argb : argb)));
                } catch (NumberFormatException e) {
                    t.setDefaultBackground(true);
                }
            }
        }
    }

    private void configureDisplay(Display d, Live l, Element el, boolean visibleByDefault) {
        d.setPersistent(false);
        d.setVisibleByDefault(visibleByDefault);
        d.getPersistentDataContainer().set(key, PersistentDataType.STRING, l.name);
        d.setViewRange((float) l.model.viewRange());
        d.setTeleportDuration(Math.min(59, l.model.updateTicks()));
        try {
            d.setBillboard(Display.Billboard.valueOf(l.model.billboardOf(el).toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            d.setBillboard(Display.Billboard.CENTER);
        }
        if (el.brightness() >= 0) d.setBrightness(new Display.Brightness(el.brightness(), el.brightness()));
        if (!el.glow().isBlank() && !el.type().equals("text")) {
            try {
                d.setGlowing(true);
                d.setGlowColorOverride(Color.fromRGB(Integer.parseInt(el.glow().replace("#", ""), 16) & 0xFFFFFF));
            } catch (NumberFormatException e) {
                d.setGlowing(false);
            }
        }
    }

    private static double[] hitboxSize(Element el) {
        double sx = Math.abs(el.scale()[0]), sy = Math.abs(el.scale()[1]);
        if (el.click().hitboxWidth() > 0 && el.click().hitboxHeight() > 0) return new double[]{el.click().hitboxWidth(), el.click().hitboxHeight()};
        return switch (el.type()) {
            case "text" -> {
                // Roughly the size of the text: 6 pixels (0.15 blocks) per letter, 0.25 blocks per line.
                String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Text.parse(el.text()));
                String[] lines = plain.split("\n", -1);
                int longest = 0;
                for (String line : lines) longest = Math.max(longest, line.length());
                yield new double[]{Math.max(0.5, Math.min(6, longest * 0.15) * sx), Math.max(0.3, 0.25 * lines.length * sy)};
            }
            case "item" -> new double[]{0.6 * sx, 0.6 * sy};
            default -> new double[]{Math.max(sx, Math.abs(el.scale()[2])), sy};
        };
    }

    /** The whole hologram's turn: yaw (Minecraft's: 0 = south) then tilt. */
    static Quaternionf orientation(Hologram h) {
        return new Quaternionf().rotateY((float) Math.toRadians(-h.yaw())).rotateX((float) Math.toRadians(h.pitch()));
    }

    private static Location worldPos(Hologram h, Location base, Element el, double[] offset) {
        Vector3f v = new Vector3f((float) (el.position()[0] + offset[0]), (float) (el.position()[1] + offset[1]),
                (float) (el.position()[2] + offset[2]));
        if (h.yaw() != 0 || h.pitch() != 0) {
            v.rotate(orientation(h));
        }
        return base.clone().add(v.x, v.y, v.z);
    }

    private void despawn(Live l) {
        for (ElemRt rt : l.elems) {
            if (rt.display != null) { remove(rt.display); rt.display = null; }
            rt.perPlayer.values().forEach(this::remove);
            rt.perPlayer.clear();
            rt.lastPlayerText.clear();
            rt.lastPack.clear();
            if (rt.hitbox != null) { byHitbox.remove(rt.hitbox.getUniqueId()); remove(rt.hitbox); rt.hitbox = null; }
            rt.shownTo.clear();
            rt.fresh.clear();
            rt.lastText = null;
            rt.lastTf = null;
            rt.lastOpacity = -2;
        }
        l.spawned = false;
    }

    private void remove(Entity e) {
        tracked.remove(e.getUniqueId());
        if (e.isValid()) e.remove();
    }

    public void despawnAll() {
        live.values().forEach(this::despawn);
        byHitbox.clear();
        tracked.clear();
    }

    // ---- Animation --------------------------------------------------------------------

    /** Called every tick by the hologram module. */
    public void tick() {
        ticks++;
        boolean slow = ticks % 10 == 0;
        for (Live l : live.values()) {
            if (!l.spawned) continue;
            if (slow) refreshViewers(l);
            if (l.holoTick() % l.model.updateTicks() == 0) update(l);
        }
    }

    private void update(Live l) {
        Location base = l.base();
        if (base == null) return;
        long t = l.holoTick();
        for (ElemRt rt : l.elems) {
            HoloAnimator.State s = HoloAnimator.evaluate(rt.el, t, rt.triggers);
            Location target = worldPos(l.model, base, rt.el, s.offset());
            Transformation tf = transformation(l.model, rt.el, s);
            int opacity = (int) Math.round(s.opacity() * rt.el.opacity());
            if (rt.display != null) apply(l, rt, rt.display, target, tf, opacity, s.text(), null);
            for (Map.Entry<UUID, TextDisplay> e : rt.perPlayer.entrySet()) {
                apply(l, rt, e.getValue(), target, tf, opacity, s.text(), Bukkit.getPlayer(e.getKey()));
            }
            rt.lastTf = tf;
            rt.lastOpacity = opacity;
        }
    }

    private void apply(Live l, ElemRt rt, Display d, Location target, Transformation tf, int opacity, String text, Player viewer) {
        if (!d.isValid()) return;
        if (d.getLocation().distanceSquared(target) > 1e-8) d.teleport(target);
        boolean fresh = rt.fresh.remove(d.getUniqueId());
        if (fresh || !tf.equals(rt.lastTf)) {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(l.model.updateTicks());
            d.setTransformation(tf);
        }
        if (d instanceof TextDisplay td && text != null) {
            String rendered = plugin.placeholders().apply(text, viewer);
            // Text everyone shares uses the server's pack glyphs, like normal holograms and the tab list;
            // personal text follows that player's pack.
            boolean pack = viewer == null || plugin.packLoaded(viewer);
            String last = viewer == null ? rt.lastText : rt.lastPlayerText.get(viewer.getUniqueId());
            Boolean wasPack = viewer == null ? null : rt.lastPack.get(viewer.getUniqueId());
            if (!rendered.equals(last) || (viewer != null && (wasPack == null || wasPack != pack))) {
                td.text(Text.parse(rendered, pack));
                if (viewer == null) {
                    rt.lastText = rendered;
                } else {
                    rt.lastPlayerText.put(viewer.getUniqueId(), rendered);
                    rt.lastPack.put(viewer.getUniqueId(), pack);
                }
            }
            if (fresh || opacity != rt.lastOpacity) {
                // Minecraft treats opacity 0-3 as fully opaque, so fading out stops at 4 (invisible).
                td.setTextOpacity(opacity >= 255 ? (byte) -1 : (byte) Math.max(4, opacity));
            }
        }
    }

    /** Rotation and scale; block displays are shifted so they turn around their centre. */
    static Transformation transformation(Hologram h, Element el, HoloAnimator.State s) {
        double[] r = new double[3], sc = new double[3];
        for (int k = 0; k < 3; k++) {
            r[k] = el.rotation()[k] + s.rotation()[k];
            sc[k] = el.scale()[k] * s.scale()[k];
        }
        Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(r[1])).rotateX((float) Math.toRadians(r[0])).rotateZ((float) Math.toRadians(r[2]));
        if (h.billboardOf(el).equals("fixed") && (h.yaw() != 0 || h.pitch() != 0)) {
            q = orientation(h).mul(q);
        }
        Vector3f scale = new Vector3f((float) sc[0], (float) sc[1], (float) sc[2]);
        Vector3f translation = new Vector3f();
        if (el.type().equals("block")) translation = new Vector3f(-0.5f * scale.x, -0.5f * scale.y, -0.5f * scale.z).rotate(q);
        return new Transformation(translation, q, scale, new Quaternionf());
    }

    // ---- Who sees what ----------------------------------------------------------------

    private boolean hologramAllows(Hologram h, Player p, Location base) {
        if (!h.permission().isBlank() && !p.hasPermission(h.permission())) return false;
        if (!h.players().isEmpty() && h.players().stream().noneMatch(n -> n.equalsIgnoreCase(p.getName()))) return false;
        return h.showWithin() <= 0 || p.getLocation().distanceSquared(base) <= h.showWithin() * h.showWithin();
    }

    private boolean elementAllows(Element el, Player p, Location pos) {
        double d2 = p.getLocation().distanceSquared(pos);
        if (el.proximityWithin() > 0 && d2 > el.proximityWithin() * el.proximityWithin()) return false;
        return el.proximityBeyond() <= 0 || d2 >= el.proximityBeyond() * el.proximityBeyond();
    }

    /** Visibility rules, per-player text copies and "approach" triggers. Runs every 10 ticks. */
    private void refreshViewers(Live l) {
        Location base = l.base();
        if (base == null) return;
        boolean rules = l.model.hasVisibilityRules();
        List<Player> players = base.getWorld().getPlayers();
        for (ElemRt rt : l.elems) {
            Location pos = worldPos(l.model, base, rt.el, new double[]{0, 0, 0});
            Set<UUID> allowed = new HashSet<>();
            for (Player p : players) {
                if (hologramAllows(l.model, p, base) && elementAllows(rt.el, p, pos)) allowed.add(p.getUniqueId());
            }
            if (rules) {
                for (Player p : players) {
                    boolean should = allowed.contains(p.getUniqueId()), shown = rt.shownTo.contains(p.getUniqueId());
                    if (should == shown) continue;
                    for (Entity e : new Entity[]{rt.display, rt.hitbox}) {
                        if (e == null) continue;
                        if (should) p.showEntity(plugin, e); else p.hideEntity(plugin, e);
                    }
                    if (should) rt.shownTo.add(p.getUniqueId()); else rt.shownTo.remove(p.getUniqueId());
                }
            }
            if (rt.el.type().equals("text") && rt.el.perPlayer()) syncPerPlayer(l, rt, pos, players, allowed);
            boolean hasApproach = rt.el.animations().stream().anyMatch(c -> c.trigger().equals("approach"));
            if (hasApproach) {
                boolean near = false;
                for (int i = 0; i < rt.el.animations().size() && !near; i++) {
                    Clip c = rt.el.animations().get(i);
                    if (!c.trigger().equals("approach")) continue;
                    for (Player p : players) {
                        if (allowed.contains(p.getUniqueId()) && p.getLocation().distanceSquared(pos) <= c.radius() * c.radius()) { near = true; break; }
                    }
                }
                if (near && !rt.someoneNear) {
                    for (int i = 0; i < rt.el.animations().size(); i++) {
                        if (rt.el.animations().get(i).trigger().equals("approach")) rt.triggers.put(i, l.holoTick());
                    }
                }
                rt.someoneNear = near;
            }
        }
    }

    private void syncPerPlayer(Live l, ElemRt rt, Location pos, List<Player> players, Set<UUID> allowed) {
        Set<UUID> keep = new HashSet<>();
        for (Player p : players) {
            if (!allowed.contains(p.getUniqueId()) || p.getLocation().distanceSquared(pos) > PER_PLAYER_RANGE * PER_PLAYER_RANGE) continue;
            keep.add(p.getUniqueId());
            if (!rt.perPlayer.containsKey(p.getUniqueId())) {
                TextDisplay d = (TextDisplay) spawnDisplay(l, rt.el, pos, false);
                tracked.add(d.getUniqueId());
                rt.fresh.add(d.getUniqueId());
                p.showEntity(plugin, d);
                rt.perPlayer.put(p.getUniqueId(), d);
                rt.lastPlayerText.remove(p.getUniqueId());
                rt.lastPack.remove(p.getUniqueId());
            }
        }
        rt.perPlayer.entrySet().removeIf(e -> {
            if (keep.contains(e.getKey())) return false;
            remove(e.getValue());
            rt.lastPlayerText.remove(e.getKey());
            rt.lastPack.remove(e.getKey());
            return true;
        });
    }

    // ---- Clicks -----------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent event) {
        ElemRt rt = byHitbox.get(event.getRightClicked().getUniqueId());
        if (rt != null) {
            event.setCancelled(true);
            click(event.getPlayer(), rt, "right");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeftClick(PrePlayerAttackEntityEvent event) {
        ElemRt rt = byHitbox.get(event.getAttacked().getUniqueId());
        if (rt != null) {
            event.setCancelled(true);
            click(event.getPlayer(), rt, "left");
        }
    }

    private void click(Player player, ElemRt rt, String button) {
        HoloModel.Click c = rt.el.click();
        if (!c.button().equals("any") && !c.button().equals(button)) return;
        long now = Bukkit.getCurrentTick();
        Long last = rt.lastClick.get(player.getUniqueId());
        if (last != null && now - last < c.cooldown()) return;
        rt.lastClick.put(player.getUniqueId(), now);
        restartClickClips(rt);
        for (Action a : c.actions()) {
            String value = a.value().replace("%player_name%", player.getName()).replace("%player%", player.getName());
            switch (a.type()) {
                case "player_command" -> player.performCommand(value.startsWith("/") ? value.substring(1) : value);
                case "console_command" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), value.startsWith("/") ? value.substring(1) : value);
                case "message" -> player.sendMessage(Text.parse(plugin.placeholders().apply(a.value(), player), plugin.packLoaded(player)));
                case "sound" -> player.playSound(player.getLocation(), a.value(), 1f, 1f);
                case "play" -> restartClickClips(rt);
                default -> plugin.getLogger().warning("[holograms/" + rt.owner.name + ".json] Unknown click action '" + a.type() + "'.");
            }
        }
    }

    private void restartClickClips(ElemRt rt) {
        for (int i = 0; i < rt.el.animations().size(); i++) {
            if (rt.el.animations().get(i).trigger().equals("click")) rt.triggers.put(i, rt.owner.holoTick());
        }
    }

    // ---- Chunks, worlds, players ------------------------------------------------------

    private boolean inChunk(Live l, Chunk chunk) {
        HoloModel.Location loc = l.model.location();
        return loc != null && loc.world().equals(chunk.getWorld().getName())
                && ((int) Math.floor(loc.x()) >> 4) == chunk.getX() && ((int) Math.floor(loc.z()) >> 4) == chunk.getZ();
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Live l : live.values()) {
            if (inChunk(l, event.getChunk())) {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (live.get(l.name) == l) spawnIfLoaded(l);
                });
            }
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        for (Live l : live.values()) if (inChunk(l, event.getChunk())) despawn(l);
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        for (Live l : live.values()) {
            if (l.model.location() != null && l.model.location().world().equals(event.getWorld().getName())) despawn(l);
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (e.getPersistentDataContainer().has(key, PersistentDataType.STRING) && !tracked.contains(e.getUniqueId())) e.remove();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        for (Live l : live.values()) {
            for (ElemRt rt : l.elems) {
                TextDisplay d = rt.perPlayer.remove(id);
                if (d != null) remove(d);
                rt.lastPlayerText.remove(id);
                rt.lastPack.remove(id);
                rt.shownTo.remove(id);
                rt.lastClick.remove(id);
            }
        }
    }

    // ---- Converting simple holograms ---------------------------------------------------

    /** A phuwmc-hologram JSON object for a simple holograms.yml hologram, so it can be opened in the editor. */
    public static JsonObject fromLines(String name, HoloModel.Location location, List<String> lines, double spacing) {
        JsonObject root = new JsonObject();
        root.addProperty("format", "phuwmc-hologram");
        root.addProperty("version", 1);
        root.addProperty("name", name);
        root.addProperty("enabled", true);
        if (location != null) {
            JsonObject loc = new JsonObject();
            loc.addProperty("world", location.world());
            loc.addProperty("x", round(location.x()));
            loc.addProperty("y", round(location.y()));
            loc.addProperty("z", round(location.z()));
            root.add("location", loc);
        }
        JsonArray elements = new JsonArray();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            JsonObject el = new JsonObject();
            el.addProperty("id", "line" + (i + 1));
            el.addProperty("type", "text");
            el.addProperty("name", "Line " + (i + 1));
            JsonArray pos = new JsonArray();
            pos.add(0);
            pos.add(round(-i * spacing));
            pos.add(0);
            el.add("position", pos);
            el.addProperty("billboard", "center");
            JsonObject text = new JsonObject();
            text.addProperty("text", lines.get(i));
            el.add("text", text);
            el.add("animations", new JsonArray());
            elements.add(el);
        }
        root.add("elements", elements);
        return root;
    }

    /** Used by /hologram list. */
    public String describe(Live l) {
        String state = !l.model.enabled() ? "unloaded" : l.model.location() == null ? "no location yet" : l.spawned ? "shown" : "waiting for its chunk";
        return l.model.elements().size() + " elements, " + state;
    }
}
