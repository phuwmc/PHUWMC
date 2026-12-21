package com.phuwmc.core.worlds;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Forms;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankTag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The /worlds menus: the list, a world's settings, who may enter, making a world, plot options and plot rules. */
final class WorldsMenu {

    private static final TagResolver NONE = TagResolver.empty();
    private static final List<String> MODES = List.of("survival", "creative", "adventure");
    private static final List<String> DIFFICULTIES = List.of("peaceful", "easy", "normal", "hard");
    private static final List<String> TIMES = List.of("cycle", "day", "night");

    private final PHUWMCCore plugin;
    private final WorldsModule m;
    private final Map<UUID, WorldsModule.Draft> drafts = new HashMap<>();

    WorldsMenu(PHUWMCCore plugin, WorldsModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    private static boolean admin(Player p) {
        return p.hasPermission(WorldsModule.ADMIN);
    }

    private static ItemStack item(Material mat, String name, String... lore) {
        return Items.item(mat, name, List.of(lore), NONE);
    }

    private static String plainOf(String miniMessage) {
        return Text.plain(Text.parse(miniMessage == null ? "" : miniMessage));
    }

    private static String on(boolean b) {
        return b ? "<green>on" : "<red>off";
    }

    private static String nice(String id) {
        String s = id.replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static <T> T next(List<T> list, T now, boolean back) {
        int i = list.indexOf(now);
        int n = list.size();
        return list.get(((i < 0 ? 0 : i) + (back ? n - 1 : 1)) % n);
    }

    private Menu frame(Player p, int rows, String title) {
        Menu menu = new Menu(p, rows, Text.parse("<dark_gray>" + title));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        return menu;
    }

    private static Material icon(String name, Material fallback) {
        return Items.material(name, fallback);
    }

    // ---- The list ------------------------------------------------------------------------------

    void open(Player p) {
        boolean admin = admin(p);
        Menu menu = frame(p, 6, Text.escape(plainOf(m.settings().title())));
        List<String> worlds = m.visible(p, admin);
        int[] slots = inner(6);
        for (int i = 0; i < Math.min(worlds.size(), slots.length); i++) {
            String id = worlds.get(i);
            WorldsModule.Entry e = m.entry(id);
            World w = Bukkit.getWorld(id);
            boolean may = m.mayEnter(p, id);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>" + (e == null ? "Not set up in /worlds" : nice(e.type()) + " world"));
            lore.add("<gray>" + (w == null ? "<red>Not loaded" : w.getPlayers().size() + " player(s) here"));
            if (admin) {
                lore.add("<gray>Open to: <white>" + (e == null ? "everyone (not listed)" : accessWords(e.access())));
            }
            lore.add("");
            lore.add(may && w != null ? "<green>Click: go there" : "<red>You can't go here");
            if (admin) {
                lore.add("<aqua>Right-click: settings");
            }
            Material mat = e == null ? Material.MAP : icon(e.icon(), Material.GRASS_BLOCK);
            String name = (e == null ? Text.escape(id) : e.name()) + (admin && e != null && !e.name().equalsIgnoreCase(id) ? " <dark_gray>(" + Text.escape(id) + ")" : "");
            menu.set(slots[i], item(mat, "<gold>" + name, lore.toArray(String[]::new)), (pl, click) -> {
                if (admin(pl) && (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT)) {
                    settings(pl, id);
                } else {
                    go(pl, id);
                }
            });
        }
        if (admin) {
            menu.set(49, item(Material.LIME_DYE, "<green><bold>+ New world", "<gray>Make a world: normal, flat, void,", "<gray>nether, end, or a plot world."),
                    (pl, c) -> createType(pl));
            menu.set(45, item(Material.WRITABLE_BOOK, "<yellow>Plot rules", "<gray>How many plots each rank may own,", "<gray>claim and merge (PlotSquared)."),
                    (pl, c) -> plotRules(pl));
        }
        menu.set(53, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        menu.open(p);
    }

    private String accessWords(List<String> access) {
        if (access.contains(WorldAccess.EVERYONE)) {
            return "every rank";
        }
        if (access.isEmpty()) {
            return "staff only";
        }
        List<String> names = new ArrayList<>();
        for (String a : access) {
            Rank r = plugin.ranks() == null ? null : plugin.ranks().registry().get(a).orElse(null);
            names.add(r == null ? a : plainOf(r.styledName()));
        }
        return String.join(", ", names);
    }

    /** The slots inside the glass frame of a menu with this many rows. */
    private static int[] inner(int rows) {
        List<Integer> out = new ArrayList<>();
        for (int r = 1; r < rows - 1; r++) {
            for (int c = 1; c < 8; c++) {
                out.add(r * 9 + c);
            }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private void go(Player p, String id) {
        World w = Bukkit.getWorld(id);
        if (w == null) {
            plugin.messages().sendText(p, "error", "That world isn't loaded.");
            return;
        }
        if (!m.mayEnter(p, id)) {
            m.tellNoAccess(p, id);
            return;
        }
        p.closeInventory();
        p.teleportAsync(w.getSpawnLocation(), PlayerTeleportEvent.TeleportCause.COMMAND);
    }

    // ---- One world's settings ------------------------------------------------------------------

    void settings(Player p, String id) {
        if (!admin(p)) {
            return;
        }
        WorldsModule.Entry e = m.entry(id);
        World w = Bukkit.getWorld(id);
        String name = e == null ? id : e.name();
        Menu menu = frame(p, 5, "World: " + Text.escape(plainOf(name)));
        if (e == null) {
            // Not in worlds.yml yet: list it first (open to everyone, like before).
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("name", id);
            v.put("icon", "GRASS_BLOCK");
            v.put("access", new ArrayList<>(List.of(WorldAccess.EVERYONE)));
            v.put("show", true);
            v.put("type", "normal");
            m.saveWorld(id, v);
            e = m.entry(id);
            if (e == null) {
                return;
            }
        }
        WorldsModule.Entry entry = e;
        menu.set(10, item(Material.NAME_TAG, "<gold>Rename", "<gray>Now: <white>" + entry.name(), "<gray>The name shown in /worlds."), (pl, c) -> rename(pl, id));
        menu.set(11, item(icon(entry.icon(), Material.GRASS_BLOCK), "<gold>Icon", "<gray>Click with a block or item in your", "<gray>hand to use it as this world's icon."), (pl, c) -> {
            Material hand = pl.getInventory().getItemInMainHand().getType();
            if (!hand.isAir()) {
                m.saveWorld(id, Map.of("icon", hand.name()));
            }
            settings(pl, id);
        });
        if (w != null) {
            menu.set(12, item(Material.RED_BED, "<gold>Set spawn here", "<gray>Where players arrive: where you", "<gray>stand (you must be in this world)."), (pl, c) -> {
                if (!pl.getWorld().equals(w)) {
                    plugin.messages().sendText(pl, "error", "Go to " + Text.escape(id) + " first, then set its spawn.");
                    return;
                }
                m.setSpawn(pl);
                plugin.messages().sendText(pl, "success", "Spawn of " + Text.escape(id) + " set to where you stand.");
            });
            String mode = entry.mode().isEmpty() ? "survival" : entry.mode();
            menu.set(13, item(Material.DIAMOND_PICKAXE, "<gold>Mode: <white>" + nice(mode), "<gray>Click to change."), (pl, c) -> {
                m.setMode(w, next(MODES, mode, c.isRightClick()));
                settings(pl, id);
            });
            menu.set(14, item(Material.IRON_SWORD, "<gold>PvP: " + on(w.getPVP()), "<gray>Click to switch."), (pl, c) -> {
                m.setPvp(w, !w.getPVP());
                settings(pl, id);
            });
            String diff = w.getDifficulty().name().toLowerCase(Locale.ROOT);
            menu.set(15, item(Material.ZOMBIE_HEAD, "<gold>Difficulty: <white>" + nice(diff), "<gray>Click to change."), (pl, c) -> {
                m.setDifficulty(w, next(DIFFICULTIES, diff, c.isRightClick()));
                settings(pl, id);
            });
            String time = m.time(w);
            boolean fixedElsewhere = plugin.weatherTime() != null && plugin.weatherTime().isEnabled() && plugin.weatherTime().hasOwnTime(id);
            menu.set(16, item(Material.CLOCK, "<gold>Time: <white>" + (time.equals("cycle") ? "day and night" : "always " + time),
                    fixedElsewhere ? "<yellow>Set in weather-time.yml (world-times)," : "<gray>Click to change.",
                    fixedElsewhere ? "<yellow>which wins. Change it there." : ""), (pl, c) -> {
                if (fixedElsewhere) {
                    plugin.messages().sendText(pl, "info", Text.escape(id) + "'s time is set in weather-time.yml under world-times. Change or remove it there, then /phuwmc reload weathertime.");
                    return;
                }
                m.setTime(w, next(TIMES, time, c.isRightClick()));
                settings(pl, id);
            });
            boolean weather = m.weather(w);
            menu.set(19, item(Material.WATER_BUCKET, "<gold>Weather: " + on(weather), "<gray>Click to switch."), (pl, c) -> {
                m.setWeather(w, !weather);
                settings(pl, id);
            });
            boolean mobs = m.mobs(w);
            menu.set(20, item(Material.SPAWNER, "<gold>Mobs: " + on(mobs), "<gray>Natural mob spawning. Click to switch."), (pl, c) -> {
                m.setMobs(w, !mobs);
                settings(pl, id);
            });
            menu.set(24, item(Material.ENDER_PEARL, "<green>Go there"), (pl, c) -> go(pl, id));
        }
        menu.set(21, item(entry.show() ? Material.LIME_DYE : Material.GRAY_DYE, "<gold>Show in /worlds: " + on(entry.show()),
                "<gray>Off: hidden from players' list", "<gray>(staff still see it)."), (pl, c) -> {
            m.saveWorld(id, Map.of("show", !entry.show()));
            settings(pl, id);
        });
        menu.set(22, item(Material.IRON_DOOR, "<aqua>Who can enter", "<gray>Now: <white>" + accessWords(entry.access())), (pl, c) -> access(pl, id));
        menu.set(25, item(w == null ? Material.LIME_CONCRETE : Material.ORANGE_CONCRETE, w == null ? "<green>Load" : "<gold>Unload",
                "<gray>Through Multiverse."), (pl, c) -> {
            m.setLoaded(id, w == null);
            settings(pl, id);
        });
        int offNow = m.flags().off(id).size();
        menu.set(23, item(Material.REPEATER, "<aqua>Flags", "<gray>What this world's blocks may do by",
                "<gray>themselves: falling, leaf decay, fire...", offNow == 0 ? "<gray>Now: <white>everything on (normal)" : "<gray>Now: <red>" + offNow + " switched off"),
                (pl, c) -> flags(pl, id));
        menu.set(36, item(Material.ARROW, "<gray>Back"), (pl, c) -> open(pl));
        if (m.deletable(id)) {
            menu.set(43, item(Material.TNT, "<red>Delete world", "<gray>Asks you to type its name first.", "<red>This can't be undone."), (pl, c) -> delete(pl, id));
        }
        menu.set(44, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        menu.open(p);
    }

    private void rename(Player p, String id) {
        WorldsModule.Entry e = m.entry(id);
        Forms.show(plugin, p, Text.parse("<gold>Rename " + Text.escape(id)),
                List.of(Text.parse("<gray>The name players see in /worlds. Colours like &6 or <gold> work.")),
                List.of(Forms.text("name", Text.parse("Name"), e == null ? id : e.name(), 48)),
                Text.parse("<green>Save"), Text.parse("<red>Cancel"), (pl, view) -> {
                    String name = view.getText("name");
                    if (name != null && !name.isBlank()) {
                        m.saveWorld(id, Map.of("name", name.strip()));
                        if (m.multiverse()) {
                            m.console("mv modify " + id + " set alias " + plainOf(name.strip()).replace(' ', '_'));
                        }
                    }
                    settings(pl, id);
                }, () -> settings(p, id));
    }

    private void delete(Player p, String id) {
        Forms.show(plugin, p, Text.parse("<red>Delete " + Text.escape(id) + "?"),
                List.of(Text.parse("<gray>The world and its folder are deleted for good. Type its name to confirm.")),
                List.of(Forms.text("name", Text.parse("World name"), "", 32)),
                Text.parse("<red>Delete"), Text.parse("<gray>Cancel"), (pl, view) -> {
                    String typed = view.getText("name");
                    if (typed == null || !typed.strip().equals(id)) {
                        plugin.messages().sendText(pl, "error", "The name didn't match, so nothing was deleted.");
                        settings(pl, id);
                        return;
                    }
                    String why = m.delete(id);
                    plugin.messages().sendText(pl, why == null ? "success" : "error", why == null ? "Deleted " + Text.escape(id) + "." : Text.escape(why));
                    open(pl);
                }, () -> settings(p, id));
    }

    // ---- Who may enter -------------------------------------------------------------------------

    void access(Player p, String id) {
        WorldsModule.Entry e = m.entry(id);
        if (e == null || !admin(p)) {
            return;
        }
        Menu menu = frame(p, 5, "Who can enter: " + Text.escape(plainOf(e.name())));
        Rank op = plugin.ranks() == null ? null : plugin.ranks().opRank();
        boolean everyone = e.access().contains(WorldAccess.EVERYONE);
        int slot = 10;
        for (Rank r : m.ranks()) {
            if (slot > 16) {
                break;
            }
            boolean always = op != null && op.id().equalsIgnoreCase(r.id());
            boolean yes = always || everyone || e.access().stream().anyMatch(a -> a.equalsIgnoreCase(r.id()));
            String name = r.styledName();
            menu.set(slot++, item(always ? Material.LIGHT_BLUE_DYE : yes ? Material.LIME_DYE : Material.RED_DYE,
                    name + ": " + (always ? "<aqua>always" : yes ? "<green>YES" : "<red>no"),
                    always ? "<gray>The operator rank can enter every world." : "<gray>Click to switch."), (pl, c) -> {
                if (always) {
                    return;
                }
                List<String> now = new ArrayList<>(e.access());
                if (everyone) {
                    // "Every rank" becomes the list of ranks, without this one.
                    now.clear();
                    for (Rank other : m.ranks()) {
                        if (!other.id().equalsIgnoreCase(r.id())) {
                            now.add(other.id());
                        }
                    }
                } else {
                    now = WorldAccess.toggled(now, r.id(), !yes);
                }
                m.saveWorld(id, Map.of("access", now));
                access(pl, id);
            });
        }
        slot = 19;
        if (plugin.ranks() != null) {
            for (Map.Entry<String, RankTag> t : plugin.ranks().tags().entrySet()) {
                if (slot > 25) {
                    break;
                }
                String tag = t.getKey();
                boolean yes = e.access().stream().anyMatch(a -> a.equalsIgnoreCase(tag));
                menu.set(slot++, item(yes ? Material.LIME_DYE : Material.GRAY_DYE, "<white>Tag " + Text.escape(tag) + ": " + (yes ? "<green>YES" : "<red>no"),
                        "<gray>Players with this tag may enter", "<gray>whatever their rank."), (pl, c) -> {
                    m.saveWorld(id, Map.of("access", WorldAccess.toggled(e.access(), tag, !yes)));
                    access(pl, id);
                });
            }
        }
        menu.set(30, item(Material.EMERALD_BLOCK, "<green>Everyone", "<gray>Every rank may enter."), (pl, c) -> {
            m.saveWorld(id, Map.of("access", new ArrayList<>(List.of(WorldAccess.EVERYONE))));
            access(pl, id);
        });
        menu.set(32, item(Material.REDSTONE_BLOCK, "<red>Staff only", "<gray>Only the operator rank", "<gray>(and phuwmc.worlds.bypass)."), (pl, c) -> {
            m.saveWorld(id, Map.of("access", new ArrayList<String>()));
            access(pl, id);
        });
        menu.set(36, item(Material.ARROW, "<gray>Back"), (pl, c) -> {
            WorldsModule.Draft d = drafts.get(pl.getUniqueId());
            settings(pl, id);
        });
        menu.set(44, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        menu.open(p);
    }

    // ---- Making a world ------------------------------------------------------------------------

    void createType(Player p) {
        if (!admin(p)) {
            return;
        }
        Menu menu = frame(p, 4, "New world");
        Object[][] types = {
                {10, "normal", Material.GRASS_BLOCK, "<green>Normal", "Hills, caves, villages."},
                {11, "flat", Material.MOSS_BLOCK, "<green>Flat", "Flat land, for building."},
                {12, "void", Material.GLASS, "<green>Void", "Empty: no ground at all."},
                {14, "nether", Material.NETHERRACK, "<red>Nether", "A nether world."},
                {15, "end", Material.END_STONE, "<light_purple>End", "An end world."},
                {16, "plots", Material.OAK_SIGN, "<gold>Plots", "A PlotSquared plot world."}};
        for (Object[] t : types) {
            String type = (String) t[1];
            boolean needsMv = !type.equals("void") && !m.multiverse(), needsPs = type.equals("plots") && !m.plotSquared();
            menu.set((Integer) t[0], item((Material) t[2], (String) t[3], "<gray>" + t[4], needsMv ? "<red>Needs Multiverse-Core" : needsPs ? "<red>Needs PlotSquared" : "<yellow>Click to choose"),
                    (pl, c) -> {
                        if (needsMv || needsPs) {
                            return;
                        }
                        WorldsModule.Draft d = new WorldsModule.Draft();
                        d.type = type;
                        if (type.equals("plots")) {
                            d.mode = "creative";
                            d.mobs = false;
                            d.weather = false;
                            d.time = "day";
                        }
                        drafts.put(pl.getUniqueId(), d);
                        askName(pl, d);
                    });
        }
        menu.set(27, item(Material.ARROW, "<gray>Back"), (pl, c) -> open(pl));
        menu.set(35, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        menu.open(p);
    }

    private void askName(Player p, WorldsModule.Draft d) {
        Forms.show(plugin, p, Text.parse("<gold>Name the new " + d.type + " world"),
                List.of(Text.parse("<gray>Letters, numbers, _ and - (it is also the folder's name). Leave the seed empty for a random one.")),
                d.type.equals("plots") || d.type.equals("void") ? List.of(Forms.text("name", Text.parse("Name"), d.name, 32))
                        : List.of(Forms.text("name", Text.parse("Name"), d.name, 32), Forms.text("seed", Text.parse("Seed (optional)"), d.seed, 32)),
                Text.parse("<green>Next"), Text.parse("<gray>Back"), (pl, view) -> {
                    String name = view.getText("name") == null ? "" : view.getText("name").strip();
                    if (!WorldAccess.validName(name)) {
                        plugin.messages().sendText(pl, "error", "Use letters, numbers, _ and - only (up to 32).");
                        askName(pl, d);
                        return;
                    }
                    if (Bukkit.getWorld(name) != null) {
                        plugin.messages().sendText(pl, "error", "There is already a world called " + Text.escape(name) + ".");
                        askName(pl, d);
                        return;
                    }
                    d.name = name;
                    String seed = view.getText("seed");
                    d.seed = seed == null ? "" : seed.strip();
                    if (d.type.equals("plots")) {
                        plotOptions(pl, d);
                    } else {
                        options(pl, d);
                    }
                }, () -> createType(p));
    }

    private void options(Player p, WorldsModule.Draft d) {
        Menu menu = frame(p, 4, "New world: " + Text.escape(d.name));
        common(menu, p, d, () -> options(p, d));
        if (!d.type.equals("void")) {
            menu.set(12, item(Material.STRUCTURE_BLOCK, "<gold>Structures: " + on(d.structures), "<gray>Villages, temples...", "<gray>Click to switch."), (pl, c) -> {
                d.structures = !d.structures;
                options(pl, d);
            });
            menu.set(11, item(Material.WHEAT_SEEDS, "<gold>Seed: <white>" + (d.seed.isEmpty() ? "random" : Text.escape(d.seed)), "<gray>Click to change it."),
                    (pl, c) -> askName(pl, d));
        }
        menu.set(27, item(Material.ARROW, "<gray>Back"), (pl, c) -> createType(pl));
        menu.set(31, item(Material.EMERALD_BLOCK, "<green><bold>CREATE", "<gray>Makes <white>" + Text.escape(d.name) + "<gray> now.", "<gray>It can take a few seconds."), (pl, c) -> finish(pl, d));
        menu.set(35, item(Material.BARRIER, "<red>Cancel"), (pl, c) -> {
            drafts.remove(pl.getUniqueId());
            pl.closeInventory();
        });
        menu.open(p);
    }

    /** The buttons a normal and a plot world share: name, mode, PvP, difficulty, time, weather, mobs, who can enter. */
    private void common(Menu menu, Player p, WorldsModule.Draft d, Runnable again) {
        menu.set(10, item(Material.NAME_TAG, "<gold>Name: <white>" + Text.escape(d.name), "<gray>Click to change it."), (pl, c) -> askName(pl, d));
        menu.set(13, item(Material.DIAMOND_PICKAXE, "<gold>Mode: <white>" + nice(d.mode), "<gray>Click to change."), (pl, c) -> {
            d.mode = next(MODES, d.mode, c.isRightClick());
            again.run();
        });
        menu.set(14, item(Material.IRON_SWORD, "<gold>PvP: " + on(d.pvp), "<gray>Click to switch."), (pl, c) -> {
            d.pvp = !d.pvp;
            again.run();
        });
        menu.set(15, item(Material.ZOMBIE_HEAD, "<gold>Difficulty: <white>" + nice(d.difficulty), "<gray>Click to change."), (pl, c) -> {
            d.difficulty = next(DIFFICULTIES, d.difficulty, c.isRightClick());
            again.run();
        });
        menu.set(16, item(Material.CLOCK, "<gold>Time: <white>" + (d.time.equals("cycle") ? "day and night" : "always " + d.time), "<gray>Click to change."), (pl, c) -> {
            d.time = next(TIMES, d.time, c.isRightClick());
            again.run();
        });
        menu.set(19, item(Material.WATER_BUCKET, "<gold>Weather: " + on(d.weather), "<gray>Click to switch."), (pl, c) -> {
            d.weather = !d.weather;
            again.run();
        });
        menu.set(20, item(Material.SPAWNER, "<gold>Mobs: " + on(d.mobs), "<gray>Click to switch."), (pl, c) -> {
            d.mobs = !d.mobs;
            again.run();
        });
        menu.set(21, item(Material.IRON_DOOR, "<aqua>Who can enter", "<gray>Now: <white>" + accessWords(d.access), "<gray>Click a rank below to switch it."),
                (pl, c) -> draftAccess(pl, d, again));
    }

    /** Who may enter a world that isn't made yet: the same as {@link #access}, kept in the draft. */
    private void draftAccess(Player p, WorldsModule.Draft d, Runnable back) {
        Menu menu = frame(p, 4, "Who can enter: " + Text.escape(d.name));
        Rank op = plugin.ranks() == null ? null : plugin.ranks().opRank();
        int slot = 10;
        for (Rank r : m.ranks()) {
            if (slot > 16) {
                break;
            }
            boolean always = op != null && op.id().equalsIgnoreCase(r.id());
            boolean yes = always || d.access.contains(WorldAccess.EVERYONE) || d.access.stream().anyMatch(a -> a.equalsIgnoreCase(r.id()));
            menu.set(slot++, item(always ? Material.LIGHT_BLUE_DYE : yes ? Material.LIME_DYE : Material.RED_DYE,
                    r.styledName() + ": " + (always ? "<aqua>always" : yes ? "<green>YES" : "<red>no"), "<gray>Click to switch."), (pl, c) -> {
                if (!always) {
                    if (d.access.contains(WorldAccess.EVERYONE)) {
                        d.access.clear();
                        for (Rank other : m.ranks()) {
                            if (!other.id().equalsIgnoreCase(r.id())) {
                                d.access.add(other.id());
                            }
                        }
                    } else {
                        d.access = new ArrayList<>(WorldAccess.toggled(d.access, r.id(), !yes));
                    }
                }
                draftAccess(pl, d, back);
            });
        }
        menu.set(21, item(Material.EMERALD_BLOCK, "<green>Everyone"), (pl, c) -> {
            d.access = new ArrayList<>(List.of(WorldAccess.EVERYONE));
            draftAccess(pl, d, back);
        });
        menu.set(23, item(Material.REDSTONE_BLOCK, "<red>Staff only"), (pl, c) -> {
            d.access = new ArrayList<>();
            draftAccess(pl, d, back);
        });
        menu.set(27, item(Material.ARROW, "<gray>Back"), (pl, c) -> back.run());
        menu.open(p);
    }

    private void plotOptions(Player p, WorldsModule.Draft d) {
        Menu menu = frame(p, 5, "New plot world: " + Text.escape(d.name));
        common(menu, p, d, () -> plotOptions(p, d));
        // Row 3: the plot's shape and blocks.
        String typeIt = "<yellow>Click to type a value.";
        String typeBlock = "<yellow>Click to type a block, e.g. yellow_wool";
        menu.set(28, item(Material.GRASS_BLOCK, "<gold>Plot size: <white>" + d.plotSize, "<gray>Width and length of a plot, in blocks.", typeIt),
                (pl, c) -> askNumber(pl, d, "Plot size", d.plotSize, 2, v -> d.plotSize = v));
        menu.set(29, item(Material.QUARTZ_BLOCK, "<gold>Road width: <white>" + d.roadWidth, "<gray>Blocks between plots.", typeIt),
                (pl, c) -> askNumber(pl, d, "Road width", d.roadWidth, 0, v -> d.roadWidth = v));
        menu.set(30, item(icon(d.floor, Material.GRASS_BLOCK), "<gold>Floor: <white>" + nice(d.floor), "<gray>The plot's top layer.", typeBlock),
                (pl, c) -> askBlock(pl, d, "Floor", d.floor, v -> d.floor = v));
        menu.set(31, item(icon(d.filling, Material.DIRT), "<gold>Fill: <white>" + nice(d.filling), "<gray>Under the floor.", typeBlock),
                (pl, c) -> askBlock(pl, d, "Fill", d.filling, v -> d.filling = v));
        menu.set(32, item(icon(d.wall, Material.STONE_SLAB), "<gold>Wall: <white>" + nice(d.wall), "<gray>Round a plot nobody owns.", typeBlock),
                (pl, c) -> askBlock(pl, d, "Wall", d.wall, v -> d.wall = v));
        menu.set(33, item(icon(d.wallClaimed, Material.SANDSTONE_SLAB), "<gold>Wall when claimed: <white>" + nice(d.wallClaimed), typeBlock),
                (pl, c) -> askBlock(pl, d, "Wall when claimed", d.wallClaimed, v -> d.wallClaimed = v));
        menu.set(34, item(icon(d.road, Material.QUARTZ_BLOCK), "<gold>Road: <white>" + nice(d.road), typeBlock),
                (pl, c) -> askBlock(pl, d, "Road", d.road, v -> d.road = v));
        menu.set(22, item(Material.LADDER, "<gold>Height: <white>" + d.height, "<gray>The plot floor's height (y).", typeIt),
                (pl, c) -> askNumber(pl, d, "Height", d.height, -64, v -> d.height = v));
        menu.set(23, item(Material.WRITABLE_BOOK, "<aqua>Plot rules per rank", "<gray>How many plots each rank may own."), (pl, c) -> plotRules(pl));
        menu.set(36, item(Material.ARROW, "<gray>Back"), (pl, c) -> createType(pl));
        menu.set(40, item(Material.EMERALD_BLOCK, "<green><bold>CREATE", "<gray>Plots " + d.plotSize + " x " + d.plotSize + ", roads " + d.roadWidth + " wide.",
                "<gray>It can take a few seconds."), (pl, c) -> finish(pl, d));
        menu.set(44, item(Material.BARRIER, "<red>Cancel"), (pl, c) -> {
            drafts.remove(pl.getUniqueId());
            pl.closeInventory();
        });
        menu.open(p);
    }

    /** Asks for a whole number (at least min, no upper limit) in a form, then shows the plot options again. */
    private void askNumber(Player p, WorldsModule.Draft d, String what, int now, int min, java.util.function.IntConsumer set) {
        Forms.show(plugin, p, Text.parse("<gold>" + what), List.of(Text.parse("<gray>A whole number, " + min + " or more.")),
                List.of(Forms.text("value", Text.parse(what), String.valueOf(now), 9)), Text.parse("<green>Set"), Text.parse("<gray>Back"),
                (pl, view) -> {
                    String raw = view.getText("value") == null ? "" : view.getText("value").strip();
                    try {
                        int v = Integer.parseInt(raw);
                        if (v < min) {
                            throw new NumberFormatException();
                        }
                        set.accept(v);
                    } catch (NumberFormatException e) {
                        plugin.messages().sendText(pl, "error", Text.escape(raw) + " isn't a whole number of " + min + " or more.");
                    }
                    plotOptions(pl, d);
                }, () -> plotOptions(p, d));
    }

    /**
     * Asks for a block in a form ("yellow_wool"; PlotSquared's mixes like "50%stone,50%andesite" work too),
     * then shows the plot options again. Every block named must be a real Minecraft block.
     */
    private void askBlock(Player p, WorldsModule.Draft d, String what, String now, java.util.function.Consumer<String> set) {
        Forms.show(plugin, p, Text.parse("<gold>" + what),
                List.of(Text.parse("<gray>A Minecraft block name, like yellow_wool or stone_brick_slab. A mix works too: 50%stone,50%andesite")),
                List.of(Forms.text("value", Text.parse(what), now, 120)), Text.parse("<green>Set"), Text.parse("<gray>Back"),
                (pl, view) -> {
                    String raw = view.getText("value") == null ? "" : view.getText("value").strip().toLowerCase(Locale.ROOT).replace(' ', '_');
                    String bad = badBlock(raw);
                    if (bad == null) {
                        set.accept(raw);
                    } else {
                        plugin.messages().sendText(pl, "error", Text.escape(bad) + " isn't a Minecraft block.");
                    }
                    plotOptions(pl, d);
                }, () -> plotOptions(p, d));
    }

    /** The first part of a block (or block mix) that isn't a real block, or null when all are. */
    static String badBlock(String raw) {
        if (raw == null || raw.isBlank()) {
            return "(nothing)";
        }
        for (String part : raw.split(",")) {
            String name = part.strip().replaceFirst("^\\d+(\\.\\d+)?%", "").replaceFirst("^minecraft:", "");
            Material mat = Material.matchMaterial(name);
            if (name.isEmpty() || mat == null || !mat.isBlock() || mat.isAir() && !name.equals("air")) {
                return part.strip();
            }
        }
        return null;
    }

    private void finish(Player p, WorldsModule.Draft d) {
        p.closeInventory();
        plugin.messages().sendText(p, "info", "Making <white>" + Text.escape(d.name) + "</white>...");
        String why = m.create(d);
        if (why != null) {
            plugin.messages().sendText(p, "error", Text.escape(why));
            return;
        }
        drafts.remove(p.getUniqueId());
        m.applyNewWorldFlags(d.name);
        plugin.messages().sendText(p, "success", "Made <white>" + Text.escape(d.name) + "</white>. It's in /worlds; right-click it there for its settings.");
        if (!m.flags().newWorlds().isEmpty()) {
            plugin.messages().sendText(p, "info", "Switched off there, so a map stays as you place it: <white>"
                    + String.join(", ", m.flags().newWorlds().stream().map(f -> f.title.toLowerCase(java.util.Locale.ROOT)).toList())
                    + "</white>. Change it under Flags in the world's settings.");
        }
        settings(p, d.name);
    }

    // ---- Flags ---------------------------------------------------------------------------------

    /** A world's flags: click one to switch it; "Build map" switches everything off, "Normal" everything on. */
    void flags(Player p, String id) {
        if (!admin(p)) {
            return;
        }
        WorldsModule.Entry e = m.entry(id);
        Menu menu = frame(p, 4, "Flags: " + plainOf(e == null ? id : e.name()));
        java.util.Set<WorldFlags.Flag> off = m.flags().off(id);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22};
        WorldFlags.Flag[] all = WorldFlags.Flag.values();
        for (int i = 0; i < all.length && i < slots.length; i++) {
            WorldFlags.Flag f = all[i];
            boolean allowed = !off.contains(f);
            List<String> lore = new ArrayList<>();
            f.about.forEach(line -> lore.add("<gray>" + line));
            lore.add("");
            lore.add(allowed ? "<gray>Click to switch <red>off" : "<gray>Click to switch <green>on");
            menu.set(slots[i], item(f.icon, "<gold>" + f.title + ": " + on(allowed), lore.toArray(String[]::new)), (pl, c) -> {
                m.setFlags(id, List.of(f), !allowed);
                flags(pl, id);
            });
        }
        menu.set(30, item(Material.BRICKS, "<red>Build map: everything off", "<gray>Nothing changes by itself here:",
                "<gray>a map stays exactly as you place it."), (pl, c) -> {
            m.setFlags(id, List.of(all), false);
            flags(pl, id);
        });
        menu.set(32, item(Material.GRASS_BLOCK, "<green>Normal: everything on", "<gray>As in ordinary Minecraft."), (pl, c) -> {
            m.setFlags(id, List.of(all), true);
            flags(pl, id);
        });
        menu.set(27, item(Material.ARROW, "<gray>Back"), (pl, c) -> settings(pl, id));
        menu.set(35, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        menu.open(p);
    }

    // ---- Plot rules ----------------------------------------------------------------------------

    void plotRules(Player p) {
        if (!admin(p)) {
            return;
        }
        Menu menu = frame(p, 4, "Plot rules per rank");
        Rank op = plugin.ranks() == null ? null : plugin.ranks().opRank();
        int slot = 10;
        for (Rank r : m.ranks()) {
            if (slot > 16) {
                break;
            }
            if (op != null && op.id().equalsIgnoreCase(r.id())) {
                menu.set(slot++, item(Material.LIGHT_BLUE_DYE, r.styledName() + ": <aqua>no limit", "<gray>The operator rank has every", "<gray>PlotSquared permission."), null);
                continue;
            }
            WorldsModule.PlotRule rule = m.settings().plotRules().getOrDefault(r.id().toLowerCase(Locale.ROOT), new WorldsModule.PlotRule(1, true, false));
            menu.set(slot++, item(Material.OAK_SIGN, r.styledName(),
                    "<gray>Plots each: <white>" + (rule.plots() < 0 ? "no limit" : rule.plots()),
                    "<gray>Claim: " + on(rule.claim()), "<gray>Merge: " + on(rule.merge()), "",
                    "<yellow>Left/right-click: more/fewer plots", "<yellow>Shift-left: claim on/off", "<yellow>Shift-right: merge on/off"), (pl, c) -> {
                WorldsModule.PlotRule now = rule;
                if (c == ClickType.SHIFT_LEFT) {
                    now = new WorldsModule.PlotRule(rule.plots(), !rule.claim(), rule.merge());
                } else if (c == ClickType.SHIFT_RIGHT) {
                    now = new WorldsModule.PlotRule(rule.plots(), rule.claim(), !rule.merge());
                } else if (c.isLeftClick()) {
                    now = new WorldsModule.PlotRule(rule.plots() < 0 ? -1 : rule.plots() + 1, rule.claim(), rule.merge());
                } else if (c.isRightClick()) {
                    now = new WorldsModule.PlotRule(rule.plots() < 0 ? 50 : Math.max(0, rule.plots() - 1), rule.claim(), rule.merge());
                }
                m.savePlotRule(r.id(), now);
                plotRules(pl);
            });
        }
        menu.set(27, item(Material.ARROW, "<gray>Back"), (pl, c) -> {
            WorldsModule.Draft d = drafts.get(pl.getUniqueId());
            if (d != null && d.type.equals("plots")) {
                plotOptions(pl, d);
            } else {
                open(pl);
            }
        });
        menu.set(35, item(Material.BARRIER, "<red>Close"), (pl, c) -> pl.closeInventory());
        if (!m.plotSquared()) {
            menu.set(31, item(Material.PAPER, "<red>PlotSquared isn't installed", "<gray>These rules apply once it is."), null);
        }
        menu.open(p);
    }
}
