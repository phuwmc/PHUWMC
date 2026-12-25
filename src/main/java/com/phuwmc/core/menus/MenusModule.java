package com.phuwmc.core.menus;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.menus.MenuSettings.ContentDef;
import com.phuwmc.core.menus.MenuSettings.ItemDef;
import com.phuwmc.core.menus.MenuSettings.MenuDef;
import com.phuwmc.core.ranks.Rank;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The server's menus (menus.yml): /menu and everything it leads to. Each menu is a list of
 * buttons with a slot, an icon, text and what a click does; text is drawn for the viewer with
 * PHUWMC's placeholders, so a menu shows real coins, levels, playtime and teams. Lists
 * (leaderboards, homes, ranks, rules, players) come from the modules that own that data.
 *
 * <p>This module is also the {@link Menu.Theme}: every PHUWMC menu, /mod and graves included,
 * gets the same window.
 */
public final class MenusModule extends Module implements Listener, Menu.Theme {

    public static final String USE = "phuwmc.menu";
    private static final Pattern TOKEN = Pattern.compile("%[A-Za-z0-9_:.\\-]+%");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final ConfigFile file;
    private volatile MenuSettings settings;
    private final Map<UUID, Open> open = new HashMap<>();
    private int sinceRefresh;

    /** Where a player came from, for the Back button. */
    private record Frame(String menu, UUID subject, int page) {
    }

    /** A menu someone is looking at. */
    private static final class Open {
        Menu menu;
        MenuDef def;
        UUID subject;
        int page;
        /** Only shown from the Network Studio: its buttons do nothing. */
        boolean preview;
        final Deque<Frame> history = new ArrayDeque<>();
    }

    /**
     * One entry of a list.
     *
     * @param vars text for the template, as MiniMessage (names already escaped)
     * @param args the same values as plain text, for commands
     */
    private record Row(UUID headId, String headName, String material, String icon, Map<String, String> vars, Map<String, String> args,
                       UUID subject) {
    }

    public MenusModule(PHUWMCCore plugin) {
        super(plugin, "menus");
        this.file = new ConfigFile(plugin, "menus.yml");
    }

    /** Each game's icon from minigames.yml, for the statistics pages made for games without their own. */
    private void readGameIcons() {
        java.util.Map<String, String> icons = new java.util.HashMap<>();
        try {
            org.bukkit.configuration.file.YamlConfiguration y = new ConfigFile(plugin, "minigames.yml").loadUser();
            org.bukkit.configuration.ConfigurationSection games = y.getConfigurationSection("games");
            if (games != null) {
                for (String id : games.getKeys(false)) {
                    String mat = games.getString(id + ".material", "");
                    if (org.bukkit.Material.matchMaterial(mat) != null) {
                        icons.put(id.toLowerCase(Locale.ROOT), mat.toUpperCase(Locale.ROOT));
                    }
                }
            }
        } catch (Exception ignored) {
            // the minigames module reports a broken minigames.yml
        }
        MenuSettings.gameIcons = java.util.Map.copyOf(icons);
    }

    @Override
    protected ReloadResult onEnable() {
        readGameIcons();
        ConfigFile.Loaded<MenuSettings> loaded = file.load(MenuSettings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(MenuSettings::from);
        Menu.theme(this);
        listen(this);
        listen(new ProfileClick(plugin, this));
        repeat(this::refreshOpen, 20, 10);
        registerPlaceholders();
        pauseButton();
        return loaded.result();
    }

    /** Writes the pause screen button's data pack (it shows after the next restart when it changed). */
    private void pauseButton() {
        var worlds = plugin.getServer().getWorlds();
        if (worlds.isEmpty()) {
            return;
        }
        int format = PauseButton.dataFormat();
        if (format <= 0) {
            plugin.getLogger().warning("[Menus] Pause button: this server's data pack format is unknown (no version.json), so it was not set up.");
            return;
        }
        try {
            if (PauseButton.write(PauseButton.datapacks(worlds.get(0)), settings.pause(), format, plugin.getLogger())) {
                plugin.getLogger().info("[Menus] Pause button: " + (settings.pause().enabled() ? "wrote" : "removed")
                        + " the data pack in " + worlds.get(0).getName() + "/datapacks/" + PauseButton.PACK + ". Restart the server to "
                        + (settings.pause().enabled() ? "show" : "hide") + " the button on the pause screen.");
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("[Menus] Pause button: could not write the data pack: " + e.getMessage());
        }
    }

    @Override
    protected ReloadResult onReload() {
        readGameIcons();
        ConfigFile.Loaded<MenuSettings> loaded = file.load(MenuSettings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        closeAll();
        pauseButton();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        closeAll();
        Menu.theme(null);
        for (String key : List.of("stat_deaths", "stat_player_kills", "stat_mob_kills", "stat_jumps", "stat_distance", "stat_fish",
                "first_join", "homes", "homes_limit")) {
            plugin.placeholders().unregister(key);
        }
    }

    private void closeAll() {
        for (UUID id : List.copyOf(open.keySet())) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                p.closeInventory();
            }
        }
        open.clear();
    }

    public MenuSettings settings() {
        return settings;
    }

    /** Numbers from Minecraft's own statistics and a few values menus need, as placeholders for any PHUWMC text. */
    private void registerPlaceholders() {
        var ph = plugin.placeholders();
        ph.register("stat_deaths", p -> p == null ? "" : number(p.getStatistic(Statistic.DEATHS)));
        ph.register("stat_player_kills", p -> p == null ? "" : number(p.getStatistic(Statistic.PLAYER_KILLS)));
        ph.register("stat_mob_kills", p -> p == null ? "" : number(p.getStatistic(Statistic.MOB_KILLS)));
        ph.register("stat_jumps", p -> p == null ? "" : number(p.getStatistic(Statistic.JUMP)));
        ph.register("stat_fish", p -> p == null ? "" : number(p.getStatistic(Statistic.FISH_CAUGHT)));
        ph.register("stat_distance", p -> {
            if (p == null) {
                return "";
            }
            long cm = 0;
            for (Statistic s : List.of(Statistic.WALK_ONE_CM, Statistic.SPRINT_ONE_CM, Statistic.SWIM_ONE_CM, Statistic.FLY_ONE_CM,
                    Statistic.AVIATE_ONE_CM, Statistic.BOAT_ONE_CM, Statistic.HORSE_ONE_CM, Statistic.CROUCH_ONE_CM)) {
                cm += p.getStatistic(s);
            }
            return cm >= 100_000 ? String.format(Locale.ENGLISH, "%,.1f km", cm / 100_000.0) : number(cm / 100) + " m";
        });
        ph.register("first_join", p -> p == null || p.getFirstPlayed() <= 0 ? "" : DATE.format(Instant.ofEpochMilli(p.getFirstPlayed())));
        ph.register("homes", p -> {
            var homes = plugin.homesModule();
            return p == null || homes == null ? "" : String.valueOf(homes.homesOf(p.getUniqueId()).size());
        });
        ph.register("homes_limit", p -> {
            var homes = plugin.homesModule();
            return p == null || homes == null ? "" : String.valueOf(homes.limit(p.getUniqueId()));
        });
    }

    private static String number(long n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    // ---- The shared look (Menu.Theme) -----------------------------------------------------

    @Override
    public boolean background(Player viewer) {
        return false;
    }

    @Override
    public Component title(Player viewer, int rows, Component title) {
        return title;
    }

    @Override
    public boolean hideItems(Player viewer) {
        MenuSettings s = settings;
        if (s == null) {
            return false;
        }
        return switch (s.theme().hideInventory()) {
            case "always" -> true;
            case "never" -> false;
            default -> background(viewer);
        };
    }

    /** Whether text for this viewer may use pack glyphs (there is no resource pack any more). */
    private boolean glyphs(Player viewer) {
        return false;
    }

    // ---- Opening ----------------------------------------------------------------------------

    /** Opens a menu about the viewer themselves. Returns false (with a message) when it can't be opened. */
    public boolean open(Player viewer, String id) {
        return open(viewer, id, viewer, new ArrayDeque<>(), 0);
    }

    /** Opens a menu about another online player (a profile). */
    public boolean open(Player viewer, String id, Player subject) {
        return open(viewer, id, subject, new ArrayDeque<>(), 0);
    }

    private boolean open(Player viewer, String id, Player subject, Deque<Frame> history, int page) {
        MenuSettings s = settings;
        MenuDef def = s.menus().get(id.toLowerCase(Locale.ROOT));
        if (def == null) {
            plugin.messages().send(viewer, "menus.unknown", Placeholder.unparsed("menu", id));
            return false;
        }
        if (!def.permission().isBlank() && !viewer.hasPermission(def.permission())) {
            plugin.messages().send(viewer, "no-permission");
            return false;
        }
        if (!def.module().isBlank() && !plugin.isModuleEnabled(def.module())) {
            plugin.messages().send(viewer, "module-disabled", Placeholder.unparsed("module", def.module()));
            return false;
        }
        Open o = new Open();
        o.def = def;
        o.subject = subject.getUniqueId();
        o.page = page;
        o.history.addAll(history);
        boolean g = glyphs(viewer);
        String text = s.theme().title().replace("<icon>", "").replace("<title>", def.title()).trim();
        Component title = Text.parse(plugin.placeholders().apply(text, subject), g, nameTags(viewer, subject));
        o.menu = new Menu(viewer, def.rows(), title);
        Menu mine = o.menu;
        o.menu.onClose(() -> {
            Open now = open.get(viewer.getUniqueId());
            if (now != null && now.menu == mine) {
                open.remove(viewer.getUniqueId());
            }
        });
        render(viewer, o);
        open.put(viewer.getUniqueId(), o);
        o.menu.open(viewer);
        Sounds.play(viewer, s.theme().open());
        return true;
    }

    private static final Menu.Action STILL = (p, click) -> { };

    /**
     * A menu as it is written in the Network Studio at the moment, for one player to look at. Its buttons do nothing.
     *
     * @param yaml the section of this menu in menus.yml
     * @return what is wrong with it, or null when it is open
     */
    public String preview(Player viewer, String id, String yaml) {
        if (!id.matches("[a-z0-9_-]{1,64}")) {
            return "That is not the name of a menu.";
        }
        org.bukkit.configuration.file.YamlConfiguration user;
        try {
            user = file.loadUser();
            var part = new org.bukkit.configuration.file.YamlConfiguration();
            part.loadFromString(yaml);
            user.set("menus." + id, null);
            user.createSection("menus." + id, part.getValues(false));
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            return "The menu can't be read.";
        }
        List<String> wrong = new ArrayList<>();
        MenuDef def = MenuSettings.from(new com.phuwmc.core.core.Cfg("menus.yml", user, file.bundled(), wrong::add)).menus().get(id);
        if (def == null) {
            return wrong.isEmpty() ? "The menu can't be read." : wrong.get(wrong.size() - 1);
        }
        Open o = new Open();
        o.def = def;
        o.preview = true;
        o.subject = viewer.getUniqueId();
        o.menu = new Menu(viewer, def.rows(), Text.parse(plugin.placeholders().apply(settings.theme().title().replace("<icon>", "").replace("<title>", def.title()).trim(), viewer), glyphs(viewer), nameTags(viewer, viewer)));
        Menu mine = o.menu;
        o.menu.onClose(() -> open.computeIfPresent(viewer.getUniqueId(), (k, now) -> now.menu == mine ? null : now));
        render(viewer, o);
        open.put(viewer.getUniqueId(), o);
        o.menu.open(viewer);
        return null;
    }

    private static TagResolver nameTags(Player viewer, Player subject) {
        return TagResolver.resolver(Placeholder.unparsed("viewer", viewer.getName()), Placeholder.unparsed("player", subject.getName()));
    }

    // ---- Drawing ----------------------------------------------------------------------------

    private void refreshOpen() {
        MenuSettings s = settings;
        if (s.theme().refreshTicks() <= 0 || open.isEmpty()) {
            return;
        }
        sinceRefresh += 10;
        if (sinceRefresh < s.theme().refreshTicks()) {
            return;
        }
        sinceRefresh = 0;
        for (var e : List.copyOf(open.entrySet())) {
            Player viewer = plugin.getServer().getPlayer(e.getKey());
            if (viewer == null || viewer.getOpenInventory().getTopInventory().getHolder(false) != e.getValue().menu) {
                open.remove(e.getKey(), e.getValue());
                continue;
            }
            render(viewer, e.getValue());
        }
    }

    private void render(Player viewer, Open o) {
        MenuSettings s = settings;
        MenuDef def = o.def;
        Menu menu = o.menu;
        Player subject = plugin.getServer().getPlayer(o.subject);
        if (subject == null) {
            subject = viewer; // they left: show the viewer's own values rather than nothing
            o.subject = viewer.getUniqueId();
        }
        int size = def.rows() * 9;
        for (int i = 0; i < size; i++) {
            menu.clear(i);
        }
        TagResolver names = nameTags(viewer, subject);
        for (ItemDef item : def.items()) {
            if (!visible(item, viewer, subject)) {
                continue;
            }
            ItemStack stack = build(item, viewer, subject, names, null);
            for (int slot : item.slots()) {
                menu.set(slot, stack, o.preview ? STILL : action(item, null));
            }
        }
        int pages = 1;
        ContentDef content = def.content();
        if (content != null && content.item() != null && !content.slots().isEmpty()) {
            List<Row> rows = rows(content.type(), viewer, subject);
            int per = content.slots().size();
            pages = Math.max(1, (rows.size() + per - 1) / per);
            o.page = Math.max(0, Math.min(pages - 1, o.page));
            if (rows.isEmpty() && content.empty() != null) {
                ItemStack stack = build(content.empty(), viewer, subject, names, null);
                List<Integer> at = content.empty().slots().isEmpty() ? List.of(content.slots().get(per / 2)) : content.empty().slots();
                at.forEach(slot -> menu.set(slot, stack, o.preview ? STILL : action(content.empty(), null)));
            }
            for (int i = 0; i < per; i++) {
                int index = o.page * per + i;
                if (index >= rows.size()) {
                    break;
                }
                Row row = rows.get(index);
                List<TagResolver> tags = new ArrayList<>();
                tags.add(names);
                row.vars().forEach((k, v) -> tags.add(Placeholder.parsed(k, v)));
                menu.set(content.slots().get(i), build(content.item(), viewer, subject, TagResolver.resolver(tags), row),
                        o.preview ? STILL : action(content.item(), row));
            }
        }
        if (s.theme().center() && def.center()) {
            // Each row's buttons sit in the middle; the navigation row and rows with a button in a corner stay as set.
            menu.centerRows(0, def.rows() - (def.nav() ? 2 : 1), true);
        }
        if (def.nav()) {
            int last = size - 9;
            if (!o.history.isEmpty()) {
                menu.set(last, build(s.theme().back(), viewer, subject, names, null), (p, click) -> back(p));
            }
            menu.set(size - 1, build(s.theme().close(), viewer, subject, names, null), (p, click) -> p.closeInventory());
            if (pages > 1) {
                TagResolver pageTags = TagResolver.resolver(names, Placeholder.unparsed("page", String.valueOf(o.page + 1)),
                        Placeholder.unparsed("pages", String.valueOf(pages)));
                if (o.page > 0) {
                    menu.set(last + 3, build(s.theme().previous(), viewer, subject, pageTags, null), (p, click) -> turn(p, -1));
                }
                if (o.page < pages - 1) {
                    menu.set(last + 5, build(s.theme().next(), viewer, subject, pageTags, null), (p, click) -> turn(p, 1));
                }
            }
        }
        if (!menu.themed() && s.theme().filler() != Material.AIR) {
            menu.fill(Items.filler(s.theme().filler()));
        }
    }

    private void turn(Player viewer, int by) {
        Open o = open.get(viewer.getUniqueId());
        if (o != null) {
            o.page += by;
            render(viewer, o);
        }
    }

    private void back(Player viewer) {
        Open o = open.get(viewer.getUniqueId());
        if (o == null || o.history.isEmpty()) {
            viewer.closeInventory();
            return;
        }
        Deque<Frame> history = new ArrayDeque<>(o.history);
        Frame f = history.removeLast();
        Player subject = plugin.getServer().getPlayer(f.subject());
        if (!open(viewer, f.menu(), subject == null ? viewer : subject, history, f.page())) {
            viewer.closeInventory();
        }
    }

    private boolean visible(ItemDef item, Player viewer, Player subject) {
        if (!item.permission().isBlank() && !viewer.hasPermission(item.permission())) {
            return false;
        }
        if (!item.module().isBlank() && !plugin.isModuleEnabled(item.module())) {
            return false;
        }
        // A button for a command this server doesn't have (another plugin's /vote, say) would do nothing: leave it out.
        for (String a : item.click()) {
            String[] parts = a.trim().split("\\s+", 3);
            if (parts.length >= 2 && List.of("command", "run", "suggest").contains(parts[0].toLowerCase(Locale.ROOT))
                    && !plugin.isPhuwmcCommand(stripSlash(parts[1]))
                    && plugin.getServer().getCommandMap().getCommand(stripSlash(parts[1]).toLowerCase(Locale.ROOT)) == null) {
                return false;
            }
        }
        boolean self = viewer.getUniqueId().equals(subject.getUniqueId());
        if (item.who().equals("self") && !self || item.who().equals("other") && self) {
            return false;
        }
        if (!item.showIf().isBlank() && !truthy(plugin.placeholders().apply(between(item.showIf(), viewer, subject), subject))) {
            return false;
        }
        return item.hideIf().isBlank() || !truthy(plugin.placeholders().apply(between(item.hideIf(), viewer, subject), subject));
    }

    /** What the last reload or switch from the admin menu said, by module. */
    private final Map<String, String> moduleResults = new java.util.concurrent.ConcurrentHashMap<>();

    private static final Pattern VIEWER_TOKEN = Pattern.compile("%viewer_([a-z0-9_]+)%"), INVITE_TOKEN = Pattern.compile("%invite_([a-z_]+)%"),
            FRIEND_TOKEN = Pattern.compile("%friend_(self|can|sent|asked|friends)%");

    /** Draws the menu a player has open again: something it shows has changed a moment after their click. */
    public void redraw(Player viewer) {
        Open now = open.get(viewer.getUniqueId());
        if (now != null && viewer.isOnline()) {
            render(viewer, now);
        }
    }

    /**
     * Fills in what depends on both players of a menu about someone else: %viewer_<placeholder>%
     * is that placeholder for the one looking (the rest are about the player the menu shows), and
     * %invite_<state>% is "yes" in exactly one state of inviting them to the viewer's team:
     * can, sent, same_team, in_team (they have another team), not_leader, no_team, full, self.
     * %friend_<state>% is the same for being friends: self, can, sent, asked (they asked the viewer), friends.
     */
    private String between(String text, Player viewer, Player subject) {
        if (text.indexOf('%') < 0) {
            return text;
        }
        String out = text;
        if (out.contains("%viewer_")) {
            Matcher m = VIEWER_TOKEN.matcher(out);
            StringBuilder b = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(b, Matcher.quoteReplacement(plugin.placeholders().apply("%" + m.group(1) + "%", viewer)));
            }
            m.appendTail(b);
            out = b.toString();
        }
        if (out.contains("%invite_")) {
            var teams = plugin.teams();
            String state = teams == null || !teams.isEnabled() ? "" : teams.inviteState(viewer, subject);
            Matcher m = INVITE_TOKEN.matcher(out);
            StringBuilder b = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(b, m.group(1).equals(state) ? "yes" : "");
            }
            m.appendTail(b);
            out = b.toString();
        }
        if (out.contains("%friend_")) {
            var friends = plugin.friends();
            String state = friends == null ? "" : friends.state(viewer, subject);
            out = FRIEND_TOKEN.matcher(out).replaceAll(r -> r.group(1).equals(state) ? "yes" : "");
        }
        return out;
    }

    /** A condition holds when its text, placeholders filled in, is not empty, "false", "no", "off" or "0". */
    static boolean truthy(String value) {
        String v = Text.plain(Text.parse(value == null ? "" : value)).trim().toLowerCase(Locale.ROOT);
        return !v.isEmpty() && !v.equals("false") && !v.equals("no") && !v.equals("off") && !v.equals("0");
    }

    /**
     * A lore line that shows a list value with several lines in it (a game's description) becomes one
     * line each: Minecraft can't break a line inside an item's tooltip, it would show a box instead.
     */
    static List<String> expand(List<String> lore, Row row) {
        if (row == null || row.vars() == null) {
            return lore;
        }
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            String done = null;
            for (Map.Entry<String, String> v : row.vars().entrySet()) {
                String tag = "<" + v.getKey() + ">";
                if (v.getValue() != null && v.getValue().contains("\n") && line.contains(tag)) {
                    List<String> parts = new ArrayList<>();
                    for (String part : v.getValue().split("\n", -1)) {
                        parts.add(line.replace(tag, part));
                    }
                    out.addAll(expand(parts, row));
                    done = line;
                    break;
                }
            }
            if (done == null) {
                out.add(line);
            }
        }
        return out;
    }

    private ItemStack build(ItemDef item, Player viewer, Player subject, TagResolver tags, Row row) {
        boolean g = glyphs(viewer);
        var ph = plugin.placeholders();
        String name = ph.apply(between(item.name(), viewer, subject), subject);
        List<String> lore = new ArrayList<>();
        for (String rawLine : expand(item.lore(), row)) {
            String line = between(rawLine, viewer, subject);
            // A line that is only there for its placeholders is dropped when they are all empty ("Team: " with no team).
            Matcher m = TOKEN.matcher(line);
            boolean any = false, filled = false;
            while (m.find()) {
                any = true;
                filled |= !ph.apply(m.group(), subject).isEmpty();
            }
            if (any && !filled) {
                continue;
            }
            lore.add(ph.apply(line, subject));
        }
        ItemStack stack;
        if (row != null && row.headName() != null) {
            stack = Items.head(row.headId(), row.headName(), name, lore, g, tags);
        } else if (item.material().equalsIgnoreCase("HEAD")) {
            stack = Items.head(subject.getUniqueId(), subject.getName(), name, lore, g, tags);
        } else {
            String material = row != null && row.material() != null ? row.material() : item.material();
            stack = Items.item(Items.material(material, Material.PAPER), name, lore, g, tags);
            // A list may show a number on the item (an arena's players).
            if (row != null && row.vars().containsKey("amount")) {
                try {
                    stack.setAmount(Math.max(1, Math.min(64, Integer.parseInt(row.vars().get("amount")))));
                } catch (NumberFormatException ignored) {
                    // one item
                }
            }
        }
        if (item.glow()) {
            try {
                stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            } catch (RuntimeException ignored) {
                // No glint.
            }
        }
        return stack;
    }

    // ---- Clicks -----------------------------------------------------------------------------

    private Menu.Action action(ItemDef item, Row row) {
        if (item.click().isEmpty() && item.rightClick().isEmpty()) {
            return null;
        }
        return (viewer, click) -> {
            Open o = open.get(viewer.getUniqueId());
            if (o == null) {
                return;
            }
            // What was allowed when the menu was drawn may have changed since.
            if (!item.permission().isBlank() && !viewer.hasPermission(item.permission())) {
                plugin.messages().send(viewer, "no-permission");
                return;
            }
            boolean right = click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT;
            List<String> actions = right && !item.rightClick().isEmpty() ? item.rightClick() : item.click();
            Sounds.play(viewer, settings.theme().click());
            run(viewer, o, actions, row);
        };
    }

    private void run(Player viewer, Open o, List<String> actions, Row row) {
        Player subject = plugin.getServer().getPlayer(o.subject);
        if (subject == null) {
            subject = viewer;
        }
        for (String raw : actions) {
            String line = raw.trim().replace("<player>", subject.getName()).replace("<viewer>", viewer.getName());
            if (row != null) {
                for (var e : row.args().entrySet()) {
                    line = line.replace("<" + e.getKey() + ">", e.getValue());
                }
            }
            String[] parts = line.split("\\s+", 2);
            String verb = parts[0].toLowerCase(Locale.ROOT), arg = parts.length > 1 ? parts[1].trim() : "";
            switch (verb) {
                case "menu" -> {
                    Deque<Frame> history = new ArrayDeque<>(o.history);
                    history.addLast(new Frame(o.def.id(), o.subject, o.page));
                    Player about = row != null && row.subject() != null ? plugin.getServer().getPlayer(row.subject()) : subject;
                    open(viewer, arg, about == null ? subject : about, history, 0);
                    return; // this menu is gone
                }
                case "back" -> {
                    back(viewer);
                    return;
                }
                case "close" -> {
                    viewer.closeInventory();
                    return;
                }
                case "refresh" -> render(viewer, o);
                case "command" -> {
                    viewer.closeInventory();
                    dispatch(viewer, arg);
                }
                case "run" -> {
                    dispatch(viewer, arg);
                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        Open now = open.get(viewer.getUniqueId());
                        if (now == o && viewer.isOnline()) {
                            render(viewer, o);
                        }
                    });
                }
                case "toggle" -> {
                    // A personal on/off setting: flipped quietly, and the menu shows the new state at once.
                    if (plugin.toggles().flip(viewer, arg) == null) {
                        plugin.getLogger().warning("[menus] " + o.def.id() + ": there is no setting called \"" + arg
                                + "\" to toggle. Settings: " + String.join(", ", plugin.toggles().ids()));
                    }
                    render(viewer, o);
                }
                case "module" -> {
                    // The admin menu: "module reload <id|all>" and "module toggle <id>", quietly; the menu shows the result.
                    if (!viewer.hasPermission("phuwmc.reload")) {
                        plugin.messages().send(viewer, "no-permission");
                        return;
                    }
                    String[] words = arg.split("\\s+");
                    String what = words[0].toLowerCase(Locale.ROOT), id = words.length > 1 ? words[1].toLowerCase(Locale.ROOT) : "";
                    if (what.equals("reload") && id.equals("all")) {
                        viewer.closeInventory();
                        Map<String, String> report = plugin.reloadAll();
                        moduleResults.clear();
                        moduleResults.putAll(report);
                        plugin.getLogger().info("[menus] " + viewer.getName() + " reloaded everything from the admin menu.");
                        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                            if (viewer.isOnline() && isEnabled()) {
                                open(viewer, "admin");
                            }
                        }, 2L);
                        return;
                    }
                    if (!com.phuwmc.core.core.CoreSettings.MODULE_IDS.contains(id)) {
                        return;
                    }
                    boolean self = id.equals("menus");
                    if (what.equals("toggle")) {
                        if (self) {
                            return; // this menu is the menus module: it can't switch itself off
                        }
                        String result = plugin.setModuleEnabled(id, !plugin.isModuleEnabled(id));
                        moduleResults.put(id, result == null ? "config.yml could not be changed (see console)" : result);
                        plugin.getLogger().info("[menus] " + viewer.getName() + " switched the module " + id + " "
                                + (plugin.isModuleEnabled(id) ? "on" : "off") + " from the admin menu.");
                    } else if (what.equals("reload")) {
                        if (self) {
                            viewer.closeInventory();
                        }
                        moduleResults.put(id, plugin.reloadModule(id));
                        if (self) {
                            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                                if (viewer.isOnline() && isEnabled()) {
                                    open(viewer, "admin");
                                }
                            }, 2L);
                            return;
                        }
                    }
                    render(viewer, o);
                }
                case "ask", "confirm" -> {
                    // A pop-up: "ask" has a box to type in (a name, an amount), "confirm" only Yes and Cancel.
                    // Then the command runs as the player, and the menu they came from opens again.
                    String[] halves = arg.split("\\|", 2);
                    if (halves.length < 2 || halves[1].isBlank()) {
                        plugin.getLogger().warning("[menus] " + o.def.id() + ": \"" + raw + "\" should be \"" + verb
                                + " <question> | <command>\"" + (verb.equals("ask") ? " ({input} is what was typed)." : "."));
                        return;
                    }
                    String question = halves[0].trim(), command = halves[1].trim();
                    boolean typed = verb.equals("ask");
                    String menu = o.def.id();
                    UUID about = o.subject;
                    viewer.closeInventory();
                    com.phuwmc.core.core.gui.Forms.show(plugin, viewer, Text.parse(plugin.placeholders().apply(question, viewer), plugin.packLoaded(viewer)), List.of(),
                            typed ? List.of(com.phuwmc.core.core.gui.Forms.text("value", plugin.messages().get("menus.ask-label"), "", 64)) : List.of(),
                            plugin.messages().get(typed ? "menus.ask-confirm" : "menus.confirm-yes"), plugin.messages().get("menus.cancel"),
                            (p, view) -> {
                                String value = "";
                                if (typed) {
                                    String got = view.getText("value");
                                    value = got == null ? "" : got.replaceAll("[\\r\\n]+", " ").trim();
                                    if (value.isEmpty()) {
                                        open(p, menu);
                                        return;
                                    }
                                }
                                dispatch(p, command.replace("{input}", value));
                                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                                    if (p.isOnline() && !open.containsKey(p.getUniqueId())) {
                                        Player subjectNow = plugin.getServer().getPlayer(about);
                                        open(p, menu, subjectNow == null ? p : subjectNow);
                                    }
                                }, 5L);
                            }, () -> open(viewer, menu));
                    return;
                }
                case "console" -> plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), stripSlash(arg));
                case "message" -> viewer.sendMessage(Text.parse(plugin.placeholders().apply(arg, subject), plugin.packLoaded(viewer)));
                case "suggest" -> {
                    viewer.closeInventory();
                    String command = arg.startsWith("/") ? arg : "/" + arg;
                    viewer.sendMessage(plugin.messages().get("menus.suggest", Placeholder.unparsed("command", command.trim()))
                            .clickEvent(ClickEvent.suggestCommand(command.endsWith(" ") ? command : command + " ")));
                }
                default -> plugin.getLogger().warning("[menus] " + o.def.id() + ": \"" + raw + "\" is not something a click can do"
                        + " (menu, back, close, refresh, command, run, toggle, module, ask, confirm, console, message, suggest).");
            }
        }
    }

    /**
     * Runs a command exactly as if the player had typed it: everything that listens for typed
     * commands still gets its say first (a frozen player, /pay before accepting the rules,
     * hidden commands), so a menu can never do more than the chat box can.
     */
    private void dispatch(Player viewer, String command) {
        org.bukkit.event.player.PlayerCommandPreprocessEvent typed =
                new org.bukkit.event.player.PlayerCommandPreprocessEvent(viewer, "/" + stripSlash(command));
        plugin.getServer().getPluginManager().callEvent(typed);
        if (typed.isCancelled()) {
            return;
        }
        viewer.performCommand(stripSlash(typed.getMessage()));
    }

    private static String stripSlash(String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }

    // ---- Lists ------------------------------------------------------------------------------

    private List<Row> rows(String type, Player viewer, Player subject) {
        List<Row> out = new ArrayList<>();
        var ph = plugin.placeholders();
        if (type.startsWith("minigame-top-")) {
            // minigame-top-wins-pillars: that game's ten best by wins (or kills, longest-hit, killstreak).
            // The game is the last word (game ids have no "-" in them); what comes before is the list.
            String rest = type.substring("minigame-top-".length());
            int cut = rest.lastIndexOf('-');
            String[] parts = cut <= 0 ? new String[]{rest} : new String[]{rest.substring(0, cut), rest.substring(cut + 1)};
            var mg = plugin.minigames();
            if (mg != null && mg.isEnabled() && parts.length == 2) {
                int place = 0;
                for (var top : mg.top(parts[1], parts[0])) {
                    place++;
                    var known = plugin.resolveKnown(top.name());
                    out.add(new Row(known == null ? null : known.uuid(), top.name(), null, null,
                            vars("place", String.valueOf(place), "name", Text.escape(top.name()), "value", number(top.value())),
                            Map.of("name", top.name(), "place", String.valueOf(place)), null));
                }
            }
            return out;
        }
        if (type.startsWith("minigame-arenas-")) {
            // minigame-arenas-pillars: that game's arenas, each showing what a click does right now.
            String game = type.substring("minigame-arenas-".length());
            var mg = plugin.minigames();
            if (mg != null && mg.isEnabled()) {
                for (String[] a : mg.arenaStates(game)) {
                    String state = a[1];
                    int players = Integer.parseInt(a[2]);
                    long secs = Long.parseLong(a[4]);
                    String clock = String.format("%d:%02d", Math.max(0, secs) / 60, Math.max(0, secs) % 60);
                    String status = switch (state) {
                        case "waiting" -> "<success>Waiting for players";
                        case "starting" -> "<accent>Starting in " + clock;
                        case "full" -> "<accent>Full" + (secs >= 0 ? ", starting in " + clock : "");
                        case "playing" -> "<error>In game, " + clock + " played";
                        default -> "<muted>Resetting the arena";
                    };
                    String count = state.equals("playing") ? "<gray>Alive <white>" + players + "</white><dark_gray>/</dark_gray>" + a[3]
                            : state.equals("resetting") ? "" : "<gray>Players <white>" + players + "</white><dark_gray>/</dark_gray>" + a[3];
                    String note = switch (state) {
                        case "waiting" -> a[5].equals("0") ? "" : "<gray>" + a[5] + " more needed to start";
                        case "playing" -> a[5].equals("0") ? "" : "<gray>" + a[5] + " waiting for the next game";
                        case "resetting" -> "<gray>Ready in a few seconds";
                        default -> "";
                    };
                    String action = switch (state) {
                        case "waiting", "starting" -> "<highlight>» Click to join";
                        case "full" -> "<muted>This arena is full";
                        case "playing" -> "<highlight>» Click to spectate\n<muted>Right-click: wait for the next game";
                        default -> "<muted>Not joinable yet";
                    };
                    String material = switch (state) {
                        case "waiting" -> "LIME_CONCRETE";
                        case "starting", "full" -> "YELLOW_CONCRETE";
                        case "playing" -> "RED_CONCRETE";
                        default -> "GRAY_CONCRETE";
                    };
                    out.add(new Row(null, null, material, null,
                            vars("arena", Text.escape(a[0]), "status", status, "action", action,
                                    "details", status + (count.isEmpty() ? "" : "\n" + count) + (note.isEmpty() ? "" : "\n" + note),
                                    "state", state, "players", a[2], "max", a[3], "amount", String.valueOf(players)),
                            Map.of("arena", a[0], "game", game), null));
                }
            }
            return out;
        }
        switch (type) {
            case "top-coins", "top-levels", "top-playtime", "top-afk" -> {
                String board = type.equals("top-coins") ? "coins" : type.equals("top-levels") ? "level" : type.equals("top-afk") ? "afk" : "playtime";
                for (int i = 1; i <= com.phuwmc.core.core.Leaderboards.SIZE; i++) {
                    String name = ph.applyOwn("%top_" + board + "_" + i + "_name%", null);
                    if (name.isEmpty() || name.equals("-") || name.startsWith("%")) {
                        continue;
                    }
                    String plain = Text.plain(Text.parse(name));
                    Map<String, String> vars = vars("place", String.valueOf(i), "name", name,
                            "value", ph.applyOwn("%top_" + board + "_" + i + "_value%", null));
                    var known = plugin.resolveKnown(plain); // their UUID finds the skin PHUWMC kept
                    out.add(new Row(known == null ? null : known.uuid(), plain, null, null, vars,
                            Map.of("name", plain, "place", String.valueOf(i)), null));
                }
            }
            case "top-teams" -> {
                var teams = plugin.teams();
                if (teams != null) {
                    int place = 0;
                    for (var t : teams.ranking()) {
                        if (++place > 10) {
                            break;
                        }
                        String leader = teams.leaderName(t.teamId());
                        Map<String, String> vars = vars("place", String.valueOf(place), "name", Text.escape(t.name()),
                                "value", number(t.score()), "members", String.valueOf(t.members()), "leader", Text.escape(leader));
                        out.add(new Row(null, leader.isEmpty() ? null : leader, "WHITE_BANNER", null, vars,
                                Map.of("name", t.name(), "place", String.valueOf(place)), null));
                    }
                }
            }
            case "homes" -> {
                var homes = plugin.homesModule();
                if (homes != null) {
                    for (var h : homes.homesOf(viewer.getUniqueId())) {
                        Map<String, String> vars = vars("name", Text.escape(h.name()), "world", Text.escape(h.world()),
                                "x", String.valueOf((int) Math.floor(h.x())), "y", String.valueOf((int) Math.floor(h.y())),
                                "z", String.valueOf((int) Math.floor(h.z())));
                        out.add(new Row(null, null, null, null, vars, Map.of("name", h.name()), null));
                    }
                }
            }
            case "ranks" -> {
                var ranks = plugin.ranks();
                if (ranks != null && ranks.isEnabled()) {
                    Rank mine = plugin.rankOf(subject.getUniqueId());
                    List<Rank> all = new ArrayList<>(ranks.registry().all());
                    all.sort(Comparator.comparingInt(Rank::weight).reversed());
                    for (Rank r : all) {
                        boolean yours = mine != null && mine.id().equals(r.id());
                        Map<String, String> vars = vars("rank", r.displayMiniMessage(), "prefix", r.showPrefix() ? r.prefixMiniMessage() : "",
                                "id", r.id(), "weight", String.valueOf(r.weight()), "yours", yours ? "yes" : "");
                        out.add(new Row(null, null, yours ? "ENCHANTED_BOOK" : null, null, vars, Map.of("id", r.id()), null));
                    }
                }
            }
            case "rules" -> {
                var v = plugin.verification();
                if (v != null) {
                    v.markViewed(viewer);
                    int n = 0;
                    for (String rule : v.settings().rules()) {
                        if (rule.isBlank()) {
                            continue;
                        }
                        n++;
                        out.add(new Row(null, null, null, null, vars("rule", ph.apply(rule, subject), "number", String.valueOf(n)),
                                Map.of("number", String.valueOf(n)), null));
                    }
                }
            }
            case "minigames" -> {
                var mg = plugin.minigames();
                if (mg != null && mg.isEnabled()) {
                    for (var g : mg.settings().games().values()) {
                        var gameType = mg.registry().get(g.id());
                        String status = mg.status(g);
                        String colour = switch (status) {
                            case "Open" -> "<success>";
                            case "Starting" -> "<yellow>";
                            default -> "<muted>";
                        };
                        Map<String, String> vars = vars("name", g.name() + "<reset>", "id", g.id(),
                                "description", g.description().isEmpty() ? "" : "<gray>" + String.join("\n<gray>", g.description()),
                                "waiting", String.valueOf(mg.waiting(g.id())), "playing", String.valueOf(mg.playing(g.id())),
                                "max", String.valueOf(gameType == null ? 0 : gameType.maxPlayers()), "min", String.valueOf(g.minPlayers()),
                                "status", colour + status, "joinable", status.equals("Open") || status.equals("Starting") ? "yes" : "");
                        out.add(new Row(null, null, g.material(), g.icon().isBlank() ? null : g.icon(), vars, Map.of("id", g.id()), null));
                    }
                }
            }
            case "minigame-stats" -> {
                // Every game, with the subject's own numbers in it: the /stats list. A click opens minigame-stats-<id>.
                var mg = plugin.minigames();
                if (mg != null && mg.isEnabled()) {
                    for (var g : mg.settings().games().values()) {
                        String id = g.id();
                        java.util.function.Function<String, String> n = key -> ph.apply("%minigame_" + id + "_" + key + "%", subject);
                        Map<String, String> vars = vars("name", g.name() + "<reset>", "id", id, "played", n.apply("played"),
                                "wins", n.apply("wins"), "losses", n.apply("losses"), "winrate", n.apply("winrate"),
                                "kills", n.apply("kills"), "best_streak", n.apply("best_streak"), "time", n.apply("time"));
                        out.add(new Row(null, null, g.material(), g.icon().isBlank() ? null : g.icon(), vars, Map.of("id", id), null));
                    }
                }
            }
            case "matches" -> {
                var mg = plugin.minigames();
                if (mg != null && mg.isEnabled()) {
                    for (String[] match : mg.liveMatches()) {
                        long secs = Long.parseLong(match[5]);
                        Map<String, String> vars = vars("arena", Text.escape(match[0]), "game", match[1] + "<reset>", "state", match[2],
                                "alive", match[3], "players", match[4], "time", String.format("%d:%02d", secs / 60, secs % 60),
                                "names", Text.escape(match[6]));
                        out.add(new Row(null, null, null, null, vars, Map.of("arena", match[0]), null));
                    }
                }
            }
            case "modules" -> {
                // Every part of the plugin, for the admin menu: is it on, and what the last reload from here said.
                for (String id : com.phuwmc.core.core.CoreSettings.MODULE_IDS) {
                    var module = plugin.modules().get(id);
                    boolean wanted = plugin.coreSettings().moduleEnabled(id);
                    boolean running = module != null && module.isEnabled();
                    String state = running ? "<success><bold>ON" : wanted ? "<error><bold>FAILED TO START" : "<error><bold>OFF";
                    String last = moduleResults.getOrDefault(id, "");
                    out.add(new Row(null, null, running ? "LIME_DYE" : wanted ? "RED_DYE" : "GRAY_DYE", null,
                            vars("id", id, "state", state, "result", last.isEmpty() ? "" : "<gray>Last reload: <white>" + Text.escape(last)),
                            Map.of("id", id), null));
                }
            }
            case "team-members" -> {
                var teams = plugin.teams();
                if (teams != null) {
                    boolean leading = teams.isLeader(viewer.getUniqueId());
                    for (var member : teams.membersOf(viewer.getUniqueId())) {
                        boolean self = member.uuid().equals(viewer.getUniqueId());
                        // What a click on this member does depends on who is looking.
                        String hint = self ? "<dark_gray>This is you"
                                : leading ? "<highlight>» Right-click to remove from the team"
                                : "";
                        Map<String, String> vars = vars("name", Text.escape(member.name()),
                                "role", member.leader() ? "<accent>Leader" : "<gray>Member",
                                "status", member.online() ? "<success>Online" : "<dark_gray>Offline", "hint", hint);
                        out.add(new Row(member.uuid(), member.name(), null, null, vars, Map.of("name", member.name()), null));
                    }
                }
            }
            case "players", "other-players" -> {
                // other-players: everyone but the viewer (the /report list).
                List<Player> online = new ArrayList<>();
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    if (viewer.canSee(p) && plugin.canFind(viewer, p) && !(type.equals("other-players") && p.equals(viewer))) {
                        online.add(p);
                    }
                }
                online.sort(Comparator.comparingInt((Player p) -> {
                    Rank r = plugin.rankOf(p.getUniqueId());
                    return r == null ? 0 : -r.weight();
                }).thenComparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
                for (Player p : online) {
                    Rank r = plugin.rankOf(p.getUniqueId());
                    Map<String, String> vars = vars("name", r == null ? Text.escape(p.getName()) : plugin.nameColor(r).wrap(p.getName()),
                            "rank", r == null ? "" : r.displayMiniMessage(), "level", ph.applyOwn("%level%", p));
                    out.add(new Row(p.getUniqueId(), p.getName(), null, null, vars, Map.of("name", p.getName()), p.getUniqueId()));
                }
            }
            default -> {
            }
        }
        return out;
    }

    private static Map<String, String> vars(String... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1] == null ? "" : pairs[i + 1]);
        }
        return m;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    // ---- Commands ---------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, MenusModule module) {
        // Everything is in /menu: there is no /profile, /stats, /settings, /options or /leaderboards of its own.
        return List.of(new MenuCommand(plugin, module));
    }

    /** /menu [name] */
    static final class MenuCommand extends CoreCommand {
        private final MenusModule m;

        MenuCommand(PHUWMCCore plugin, MenusModule module) {
            super(plugin, "menu", "Open the server menu", List.of(), "menus", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            String menu = args.length == 0 ? "main" : args[0];
            // /menu profile <player> and /menu minigame-stats <player>: another player's.
            if (args.length > 1 && OF_OTHERS.contains(menu.toLowerCase(java.util.Locale.ROOT))) {
                Player target = plugin.findVisiblePlayer(sender, args[1]);
                if (target == null) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
                    return;
                }
                m.open(p, menu, target);
                return;
            }
            m.open(p, menu);
        }

        /** The menus that can show another player. */
        private static final List<String> OF_OTHERS = List.of("profile", "minigame-stats");

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 2 && OF_OTHERS.contains(args[0].toLowerCase(java.util.Locale.ROOT))) {
                return visiblePlayers(sender);
            }
            if (args.length != 1) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (MenuDef d : m.settings().menus().values()) {
                if ((d.permission().isBlank() || sender.hasPermission(d.permission()))
                        && (d.module().isBlank() || plugin.isModuleEnabled(d.module()))) {
                    out.add(d.id());
                }
            }
            return out;
        }
    }

    /** /profile [player], /settings: one menu by its own command. */
    static final class Shortcut extends CoreCommand {
        private final MenusModule m;
        private final boolean others;

        private final String menu;

        Shortcut(PHUWMCCore plugin, MenusModule module, String menu, String description, boolean others) {
            this(plugin, module, menu, menu, description, others);
        }

        /** /command opens a menu of another name (/stats = minigame-stats). */
        Shortcut(PHUWMCCore plugin, MenusModule module, String command, String menu, String description, boolean others) {
            // /options is the same as /settings, for hosts that take /settings for themselves (Minehut does).
            super(plugin, command, description, command.equals("settings") ? List.of("options")
                    : command.equals("leaderboards") ? List.of("leaderboard", "lb") : List.of(), "menus", USE);
            this.m = module;
            this.others = others;
            this.menu = menu;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (!others || args.length == 0) {
                m.open(p, menu);
                return;
            }
            Player target = plugin.findVisiblePlayer(sender, args[0]);
            if (target == null) {
                messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                return;
            }
            m.open(p, menu, target);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return others && args.length == 1 ? visiblePlayers(sender) : List.of();
        }
    }
}
