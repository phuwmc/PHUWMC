package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Forms;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.levels.XpLedger;
import com.phuwmc.core.moderation.Punishments.Entry;
import com.phuwmc.core.moderation.Punishments.Type;
import com.phuwmc.core.playtime.PlaytimeStore;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankModule;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * /mod: inventory menus for every moderation feature. Nothing here decides who may
 * do what: every action is handed to {@link ModerationService}, exactly like the commands,
 * and is checked again (permission, rank order, Mod limits) at the moment it happens.
 * Menus only hide the buttons a viewer couldn't use anyway.
 */
public final class ModerationGui {

    public static final String USE = "phuwmc.moderation.gui";
    private static final int PAGE = 45;

    /** icon: a PHUWMC Icon shown instead of the item to staff who have the interface art ("" = none). */
    record ItemSpec(Material material, String name, List<String> lore, String icon) {
    }

    record Settings(Map<String, String> titles, Material filler, List<Long> durations, Long defaultDuration,
                    List<String> reasons, Map<String, ItemSpec> main, List<String> playerInfo, Map<String, ItemSpec> actions,
                    Map<String, ItemSpec> nav, Map<String, ItemSpec> picker, Map<String, String> forms) {
    }

    private final PHUWMCCore plugin;
    private final ModerationModule m;
    private volatile Settings settings;

    ModerationGui(PHUWMCCore plugin, ModerationModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    // ---- Settings -------------------------------------------------------------------------

    static Settings parse(Cfg c) {
        Map<String, String> titles = strings(c, "titles");
        Map<String, String> forms = strings(c, "forms");
        Material filler = c.string("filler").equalsIgnoreCase("AIR") ? Material.AIR
                : Items.material(c.string("filler"), Material.GRAY_STAINED_GLASS_PANE);
        List<Long> durations = new ArrayList<>();
        for (String d : c.lines("durations")) {
            String t = d.trim().toLowerCase(Locale.ROOT);
            if (t.equals("custom")) {
                continue; // the Custom button is always there
            }
            Long ms = Durations.parse(t);
            if (ms == null || ms == 0) {
                c.warn("durations: '" + d + "' isn't a duration (like 1h, 1d or perm). Skipped.");
            } else if (!durations.contains(ms)) {
                durations.add(ms);
            }
        }
        // Shortest first, permanent last: the order of the bar.
        durations.sort((a, b) -> a == Durations.PERMANENT ? 1 : b == Durations.PERMANENT ? -1 : Long.compare(a, b));
        if (durations.isEmpty()) {
            c.warn("durations has no valid durations. Using 1h, 1d, 7d and perm.");
            durations.addAll(List.of(Durations.HOUR, Durations.DAY, 7 * Durations.DAY, Durations.PERMANENT));
        }
        if (durations.size() > 14) {
            c.warn("durations: only the first 14 fit in the menu.");
            durations = new ArrayList<>(durations.subList(0, 14));
        }
        Long def = Durations.parse(c.string("default-duration").trim().toLowerCase(Locale.ROOT));
        return new Settings(titles, filler, List.copyOf(durations), def, c.lines("reasons"), specs(c, "main"),
                c.lines("player-info"), specs(c, "actions"), specs(c, "nav"), specs(c, "picker"), forms);
    }

    private static Map<String, String> strings(Cfg c, String path) {
        Map<String, String> out = new HashMap<>();
        ConfigurationSection bundled = c.bundled().getConfigurationSection(path);
        if (bundled != null) {
            for (String key : bundled.getKeys(false)) {
                out.put(key, c.string(path + "." + key));
            }
        }
        return Map.copyOf(out);
    }

    private static Map<String, ItemSpec> specs(Cfg c, String path) {
        Map<String, ItemSpec> out = new HashMap<>();
        ConfigurationSection bundled = c.bundled().getConfigurationSection(path);
        if (bundled == null) {
            return out;
        }
        for (String key : bundled.getKeys(false)) {
            String p = path + "." + key;
            String mat = c.string(p + ".material");
            Material material = Items.material(mat, Items.material(bundled.getString(key + ".material"), Material.PAPER));
            if (Material.matchMaterial(mat) == null) {
                c.warn(p + ".material: '" + mat + "' isn't an item. Using " + material.name() + ".");
            }
            String icon = c.user().getString(p + ".icon", c.bundled().getString(p + ".icon", ""));
            out.put(key, new ItemSpec(material, c.string(p + ".name"), c.user().isList(p + ".lore") || c.bundled().isList(p + ".lore")
                    ? c.lines(p + ".lore") : List.of(), icon == null ? "" : icon.trim()));
        }
        return Map.copyOf(out);
    }

    void update(Settings s) {
        this.settings = s;
    }

    private Component title(String key, TagResolver... tags) {
        return Text.parse(settings.titles().getOrDefault(key, key), tags);
    }

    private String form(String key) {
        return settings.forms().getOrDefault(key, key);
    }

    private ItemStack spec(Map<String, ItemSpec> map, String key, TagResolver tags) {
        ItemSpec s = map.get(key);
        if (s == null) {
            return Items.item(Material.PAPER, key, List.of(), tags);
        }
        ItemStack stack = Items.item(s.material(), s.name(), s.lore(), tags);
        return stack;
    }

    private ItemStack nav(String key, TagResolver... tags) {
        return spec(settings.nav(), key, TagResolver.resolver(tags));
    }

    private void frame(Menu menu) {
        if (settings.filler() != Material.AIR) {
            menu.fill(Items.filler(settings.filler()));
        }
    }

    // ---- Permissions per action -------------------------------------------------------------

    static String node(Type type) {
        return "phuwmc." + type.id();
    }

    static String liftNode(Type type) {
        return "phuwmc.un" + type.id();
    }

    private boolean allowed(Player viewer, String node) {
        if (!viewer.hasPermission(USE) || !viewer.hasPermission(node)) {
            plugin.messages().send(viewer, "no-permission");
            return false;
        }
        return true;
    }

    // ---- Main menu --------------------------------------------------------------------------

    public void openMain(Player viewer) {
        if (!viewer.hasPermission(USE)) {
            plugin.messages().send(viewer, "no-permission");
            return;
        }
        Menu menu = new Menu(viewer, 5, title("main"));
        Map<String, ItemSpec> main = settings.main();
        long online = plugin.getServer().getOnlinePlayers().stream().filter(viewer::canSee).count() + elsewhere().size();
        long vanished = plugin.getServer().getOnlinePlayers().stream().filter(m.vanish::isVanished).count();
        menu.set(11, spec(main, "search", count(0)), (p, c) -> openSearch(p));
        menu.set(12, spec(main, "online", count(online)), (p, c) -> openPlayers(p, Kind.ONLINE, null, 0));
        menu.set(13, spec(main, "offline", count(0)), (p, c) -> openPlayers(p, Kind.OFFLINE, null, 0));
        menu.set(14, spec(main, "bans", count(m.service().allActive(Type.BAN).size())), (p, c) -> openActive(p, Type.BAN, 0));
        menu.set(15, spec(main, "mutes", count(m.service().allActive(Type.MUTE).size())), (p, c) -> openActive(p, Type.MUTE, 0));
        menu.set(20, spec(main, "freezes", count(m.service().allActive(Type.FREEZE).size())), (p, c) -> openActive(p, Type.FREEZE, 0));
        if (viewer.hasPermission(Vanish.SEE)) {
            menu.set(21, spec(main, "vanished", count(vanished)), (p, c) -> openPlayers(p, Kind.VANISHED, null, 0));
        }
        if (viewer.hasPermission("phuwmc.history")) {
            // The warning count needs the database; it is filled in when it arrives.
            menu.set(22, spec(main, "warnings", count("…")), (p, c) -> openRecent(p, Type.WARN, 0));
            menu.set(23, spec(main, "history", count(0)), (p, c) -> openRecent(p, null, 0));
            plugin.database().query(c -> Punishments.countRecent(c, Type.WARN)).thenAccept(n -> plugin.sync(() ->
                    menu.item(22, spec(main, "warnings", count(n)))));
        }
        if (viewer.hasPermission(Vanish.USE)) {
            boolean on = m.vanish.isVanished(viewer);
            menu.set(24, spec(main, "vanish", TagResolver.resolver(
                            Placeholder.parsed("status", on ? "<success>ON" : "<gray>OFF"),
                            Placeholder.unparsed("toggle", on ? "off" : "on"))),
                    (p, c) -> {
                        if (allowed(p, Vanish.USE)) {
                            m.service().toggleVanish(p);
                            openMain(p);
                        }
                    });
        }
        if (viewer.hasPermission("phuwmc.reload")) {
            menu.set(31, spec(main, "settings", count(0)), (p, c) -> openSettings(p));
        }
        // Player reports waiting for staff. The count needs the database; it is filled in when it arrives.
        menu.set(32, spec(main, "reports", count("…")), (p, c) -> openReports(p, 0));
        plugin.database().query(Reports::countOpen).thenAccept(n -> plugin.sync(() -> menu.item(32, spec(main, "reports", count(n)))));
        // Live minigame matches: the list (and watching unseen) is the menus module's "live-games" menu.
        var minigames = plugin.minigames();
        if (minigames != null && minigames.isEnabled() && viewer.hasPermission("phuwmc.minigames.mod")
                && plugin.menus() != null && plugin.menus().isEnabled()) {
            ItemStack live = main.containsKey("live") ? spec(main, "live", count(minigames.liveMatches().size()))
                    : Items.item(Material.SPYGLASS, "<primary>Live Games", List.of("<gray>" + minigames.liveMatches().size()
                    + " minigame match(es) being played.", "<gray>Watch one without being seen.", "", "<highlight>Click to view"), TagResolver.empty());
            menu.set(30, live, (p, c) -> {
                if (allowed(p, "phuwmc.minigames.mod")) {
                    plugin.menus().open(p, "live-games");
                }
            });
        }
        frame(menu);
        menu.open(viewer);
    }

    private static TagResolver count(Object n) {
        return Placeholder.unparsed("count", String.valueOf(n));
    }

    private void openSettings(Player viewer) {
        if (!allowed(viewer, "phuwmc.reload")) {
            return;
        }
        Menu menu = new Menu(viewer, 3, title("settings"));
        ModerationModule.Settings s = m.settings();
        List<String> lore = new ArrayList<>();
        for (Type t : List.of(Type.BAN, Type.MUTE, Type.FREEZE)) {
            long limit = s.limits().get(t);
            lore.add("<gray>Mod limit for " + t.id() + ": <white>" + (limit == Durations.PERMANENT ? "none" : Durations.formatShort(limit)));
        }
        lore.add("");
        lore.add("<highlight>Click to reload moderation.yml and moderation-gui.yml");
        menu.set(13, Items.item(Material.COMPARATOR, "<primary>Reload moderation", lore, TagResolver.empty()), (p, c) -> {
            if (allowed(p, "phuwmc.reload")) {
                String result = plugin.reloadModule("moderation");
                plugin.getLogger().info("[Moderation] " + p.getName() + " reloaded moderation from the menu: " + result + ".");
                p.sendMessage(Text.parse("<gray>Moderation reloaded: <white>" + Text.escape(result)));
                openMain(p);
            }
        });
        menu.set(18, nav("back"), (p, c) -> openMain(p));
        frame(menu);
        menu.open(viewer);
    }

    // ---- Player lists -------------------------------------------------------------------------

    enum Kind { ONLINE, OFFLINE, SEARCH, VANISHED }

    record Known(UUID uuid, String name, long lastSeen) {
    }

    private void openSearch(Player viewer) {
        if (!viewer.hasPermission(USE)) {
            return;
        }
        Forms.show(plugin, viewer, Text.parse(form("search-title")), List.of(),
                List.of(Forms.text("name", Component.text(form("search-label")), "", 16)),
                Text.parse(form("next")), Text.parse(form("cancel")),
                (p, view) -> {
                    String q = view.getText("name");
                    q = q == null ? "" : q.trim();
                    if (q.isEmpty()) {
                        openMain(p);
                        return;
                    }
                    // An exact name goes straight to that player.
                    Player exact = plugin.getServer().getPlayerExact(q);
                    if (exact != null && p.canSee(exact)) {
                        openPlayer(p, new RankModule.Target(exact.getUniqueId(), exact.getName()));
                        return;
                    }
                    openPlayers(p, Kind.SEARCH, q, 0);
                }, () -> openMain(viewer));
    }

    /** Players on the other servers of a network (none without one). */
    private List<com.phuwmc.core.network.Network.Remote> elsewhere() {
        var network = plugin.network();
        return network != null && network.active() ? network.playersElsewhere() : List.of();
    }

    /** The server (as players know it) this player is on, if that is another server of the network; else null. */
    private String serverOf(UUID id) {
        var network = plugin.network();
        var r = network != null && network.active() ? network.elsewhere(id) : null;
        return r == null ? null : network.settings().display(r.server());
    }

    private void openPlayers(Player viewer, Kind kind, String search, int page) {
        if (!viewer.hasPermission(USE)) {
            return;
        }
        if (kind == Kind.ONLINE || kind == Kind.VANISHED) {
            List<Known> list = new ArrayList<>();
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                boolean v = m.vanish.isVanished(p);
                if (kind == Kind.ONLINE ? viewer.canSee(p) : v && viewer.hasPermission(Vanish.SEE)) {
                    list.add(new Known(p.getUniqueId(), p.getName(), System.currentTimeMillis()));
                }
            }
            if (kind == Kind.ONLINE) {
                // A network: everyone on the other servers too.
                for (var r : elsewhere()) {
                    if (plugin.getServer().getPlayer(r.uuid()) == null) {
                        list.add(new Known(r.uuid(), r.name(), System.currentTimeMillis()));
                    }
                }
            }
            list.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
            int from = Math.min(page * PAGE, list.size());
            showPlayers(viewer, kind, search, page, list.subList(from, Math.min(list.size(), from + PAGE)), list.size());
            return;
        }
        String like = search == null ? null : "%" + search.toLowerCase(Locale.ROOT).replace("\\", "\\\\")
                .replace("%", "\\%").replace("_", "\\_") + "%";
        plugin.database().query(c -> {
            List<Known> out = new ArrayList<>();
            String where = like == null ? "" : " WHERE name_lower LIKE ? ESCAPE '\\'";
            try (PreparedStatement s = c.prepareStatement("SELECT uuid, name, last_seen FROM players" + where
                    + " ORDER BY last_seen DESC LIMIT ? OFFSET ?")) {
                int i = 1;
                if (like != null) {
                    s.setString(i++, like);
                }
                s.setInt(i++, PAGE);
                s.setInt(i, page * PAGE);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Known(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getLong(3)));
                    }
                }
            }
            int total;
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM players" + where)) {
                if (like != null) {
                    s.setString(1, like);
                }
                try (ResultSet rs = s.executeQuery()) {
                    total = rs.next() ? rs.getInt(1) : 0;
                }
            }
            return new Object[]{out, total};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(viewer, "storage-error");
                return;
            }
            @SuppressWarnings("unchecked")
            List<Known> list = (List<Known>) r[0];
            showPlayers(viewer, kind, search, page, list, (Integer) r[1]);
        }));
    }

    private void showPlayers(Player viewer, Kind kind, String search, int page, List<Known> list, int total) {
        if (!viewer.isOnline()) {
            return;
        }
        String titleKey = switch (kind) {
            case ONLINE -> "online";
            case OFFLINE -> "offline";
            case SEARCH -> "search";
            case VANISHED -> "vanished";
        };
        Menu menu = new Menu(viewer, 6, title(titleKey, Placeholder.unparsed("search", search == null ? "" : search)));
        int slot = 0;
        for (Known k : list) {
            List<String> lore = new ArrayList<>(shortInfo(k.uuid()));
            if (kind == Kind.OFFLINE || kind == Kind.SEARCH) {
                boolean on = plugin.getServer().getPlayer(k.uuid()) != null && viewer.canSee(plugin.getServer().getPlayer(k.uuid()));
                lore.add("<gray>Last seen: <white>" + (on || serverOf(k.uuid()) != null ? "online now" : Text.escape(ago(k.lastSeen()))));
            }
            String server = serverOf(k.uuid());
            if (server != null) {
                lore.add("<gray>On: <white>" + Text.escape(server));
            }
            lore.add("");
            lore.add("<highlight>Click to manage");
            menu.set(slot++, Items.head(k.uuid(), k.name(), "<white>" + Text.escape(k.name()), lore, TagResolver.empty()),
                    (p, c) -> openPlayer(p, new RankModule.Target(k.uuid(), k.name())));
        }
        if (list.isEmpty()) {
            menu.set(22, Items.item(Material.GRAY_DYE, "<gray>Nobody here", List.of(), TagResolver.empty()), null);
        }
        menu.centerRows(0, 4, false); // a part-full last row sits in the middle
        pager(menu, page, total, p -> openPlayers(p, kind, search, page - 1), p -> openPlayers(p, kind, search, page + 1),
                p -> openPlayers(p, kind, search, page));
        menu.set(45, nav("back"), (p, c) -> openMain(p));
        menu.set(53, nav("search"), (p, c) -> openSearch(p));
        frame(menu);
        menu.open(viewer);
    }

    /** Rank and current punishments, from memory (no database wait). */
    private List<String> shortInfo(UUID id) {
        List<String> lore = new ArrayList<>();
        Rank rank = plugin.rankOf(id);
        lore.add("<gray>Rank: <white>" + (rank == null ? "-" : rank.styledName()));
        lore.add("<gray>Status: " + status(id));
        return lore;
    }

    private String status(UUID id) {
        List<String> parts = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Type t : List.of(Type.BAN, Type.MUTE, Type.FREEZE)) {
            Entry e = m.active(t, id);
            if (e != null) {
                String left = e.expires() == null ? "permanent" : Durations.formatShort(Math.max(0, e.expires() - now)) + " left";
                parts.add((t == Type.BAN ? "<red>Banned" : t == Type.MUTE ? "<accent>Muted" : "<aqua>Frozen")
                        + " <dark_gray>(" + left + ")</dark_gray>");
            }
        }
        Player online = plugin.getServer().getPlayer(id);
        if (online != null && m.vanish.isVanished(online)) {
            parts.add("<light_purple>Vanished");
        }
        return parts.isEmpty() ? "<success>Clean" : String.join("<gray>, ", parts);
    }

    private static String ago(long time) {
        if (time <= 0) {
            return "never";
        }
        return Durations.formatShort(Math.max(0, System.currentTimeMillis() - time)) + " ago";
    }

    private void pager(Menu menu, int page, int total, Consumer<Player> prev, Consumer<Player> next, Consumer<Player> refresh) {
        int pages = Math.max(1, (total + PAGE - 1) / PAGE);
        if (page > 0) {
            menu.set(48, nav("previous"), (p, c) -> prev.accept(p));
        }
        menu.set(49, nav("page", Placeholder.unparsed("page", String.valueOf(page + 1)),
                Placeholder.unparsed("pages", String.valueOf(pages))), (p, c) -> refresh.accept(p));
        if (page + 1 < pages) {
            menu.set(50, nav("next"), (p, c) -> next.accept(p));
        }
    }

    // ---- Reports -------------------------------------------------------------------------------

    private void openReports(Player viewer, int page) {
        if (!viewer.hasPermission(USE)) {
            return;
        }
        plugin.database().query(Reports::open).whenComplete((all, error) -> plugin.sync(() -> {
            if (!viewer.isOnline()) {
                return;
            }
            if (error != null) {
                plugin.messages().send(viewer, "storage-error");
                return;
            }
            Menu menu = new Menu(viewer, 6, title("reports"));
            int from = Math.min(page * PAGE, all.size());
            int slot = 0;
            for (Reports.Report r : all.subList(from, Math.min(all.size(), from + PAGE))) {
                List<String> lore = new ArrayList<>();
                lore.add("<gray>Reported by: <white>" + Reports.escape(r.reporterName()));
                lore.add("<gray>When: <white>" + Reports.when(r.created()));
                lore.add("<gray>What happened:");
                for (String line : wrap(r.reason(), 38)) {
                    lore.add("<white>" + Text.escape(line));
                }
                lore.add("");
                lore.add("<highlight>Left-click to manage " + Text.escape(r.targetName()));
                lore.add("<success>Right-click to mark as handled");
                RankModule.Target target = new RankModule.Target(r.target(), r.targetName());
                menu.set(slot++, Items.head(r.target(), r.targetName(), "<white>" + Text.escape(r.targetName()) + " <dark_gray>#" + r.id(),
                        lore, TagResolver.empty()), (p, c) -> {
                    if (!c.isRightClick()) {
                        openPlayer(p, target);
                        return;
                    }
                    plugin.database().transaction(con -> Reports.handle(con, r.id(), p.getName(), System.currentTimeMillis()))
                            .whenComplete((done, err) -> plugin.sync(() -> {
                                if (err == null && Boolean.TRUE.equals(done)) {
                                    plugin.getLogger().info("[Reports] #" + r.id() + " (" + r.reporterName() + " about " + r.targetName()
                                            + ") was marked handled by " + p.getName() + ".");
                                }
                                if (p.isOnline()) {
                                    openReports(p, page);
                                }
                            }));
                });
            }
            if (all.isEmpty()) {
                menu.set(22, Items.item(Material.GRAY_DYE, "<gray>No open reports", List.of(), TagResolver.empty()), null);
            }
            menu.centerRows(0, 4, false); // a part-full last row sits in the middle
            pager(menu, page, all.size(), p -> openReports(p, page - 1), p -> openReports(p, page + 1), p -> openReports(p, page));
            menu.set(45, nav("back"), (p, c) -> openMain(p));
            frame(menu);
            menu.open(viewer);
        }));
    }

    /** Text broken into lines of at most {@code width} characters, at spaces where it can. */
    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            while (word.length() > width) {
                if (line.length() > 0) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                out.add(word.substring(0, width));
                word = word.substring(width);
            }
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                out.add(line.toString());
                line.setLength(0);
            }
            if (!word.isEmpty()) {
                line.append(line.length() > 0 ? " " : "").append(word);
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }

    // ---- Active punishments and history lists --------------------------------------------------

    private void openActive(Player viewer, Type type, int page) {
        if (!viewer.hasPermission(USE)) {
            return;
        }
        List<Entry> all = m.service().allActive(type);
        String key = type == Type.BAN ? "bans" : type == Type.MUTE ? "mutes" : "freezes";
        Menu menu = new Menu(viewer, 6, title(key));
        int from = Math.min(page * PAGE, all.size());
        int slot = 0;
        boolean canLift = viewer.hasPermission(liftNode(type));
        for (Entry e : all.subList(from, Math.min(all.size(), from + PAGE))) {
            List<String> lore = entryLore(e);
            lore.add("");
            lore.add("<highlight>Left-click to manage");
            if (canLift && m.service().mayOverride(viewer, e)) {
                lore.add("<success>Right-click to un" + type.id());
            }
            RankModule.Target target = new RankModule.Target(e.uuid(), e.name());
            menu.set(slot++, Items.head(e.uuid(), e.name(), "<white>" + Text.escape(e.name()), lore, TagResolver.empty()),
                    (p, c) -> {
                        if (c.isRightClick()) {
                            openLift(p, target, type, () -> openActive(p, type, page));
                        } else {
                            openPlayer(p, target);
                        }
                    });
        }
        if (all.isEmpty()) {
            menu.set(22, Items.item(Material.GRAY_DYE, "<gray>Nobody", List.of(), TagResolver.empty()), null);
        }
        menu.centerRows(0, 4, false); // a part-full last row sits in the middle
        pager(menu, page, all.size(), p -> openActive(p, type, page - 1), p -> openActive(p, type, page + 1),
                p -> openActive(p, type, page));
        menu.set(45, nav("back"), (p, c) -> openMain(p));
        frame(menu);
        menu.open(viewer);
    }

    /** Lore lines describing one history entry. */
    private List<String> entryLore(Entry e) {
        long now = System.currentTimeMillis();
        List<String> lore = new ArrayList<>();
        lore.add("<gray>Reason: <white>" + Text.escape(e.reason() == null ? "-" : e.reason()));
        lore.add("<gray>By: <white>" + Text.escape(e.actorName() == null ? "?" : e.actorName()));
        lore.add("<gray>When: <white>" + ModerationModule.DATE.format(Instant.ofEpochMilli(e.created()).atZone(java.time.ZoneId.systemDefault())));
        if (e.type().lasting()) {
            lore.add("<gray>Length: <white>" + (e.expires() == null ? "permanent" : Durations.formatShort(e.expires() - e.created())));
            String state;
            if (e.activeAt(now)) {
                state = "<red>active" + (e.expires() == null ? "" : " <dark_gray>(" + Durations.formatShort(e.expires() - now) + " left)");
            } else if ("replaced".equals(e.endNote())) {
                state = "<gray>replaced";
            } else if (e.ended() == null || "expired".equals(e.endNote())) {
                state = "<gray>expired";
            } else {
                state = "<success>lifted <gray>by " + Text.escape(e.endedBy() == null ? "?" : e.endedBy());
            }
            lore.add("<gray>Status: " + state);
        }
        return lore;
    }

    private static Material icon(Type t) {
        return switch (t) {
            case BAN -> Material.RED_CONCRETE;
            case MUTE -> Material.ORANGE_CONCRETE;
            case FREEZE -> Material.LIGHT_BLUE_CONCRETE;
            case WARN -> Material.YELLOW_CONCRETE;
            case KICK -> Material.IRON_DOOR;
            case BANISH -> Material.TNT;
        };
    }

    /** Recent actions on everyone (type null = all), or warnings only. */
    private void openRecent(Player viewer, Type type, int page) {
        if (!viewer.hasPermission(USE) || !viewer.hasPermission("phuwmc.history")) {
            return;
        }
        plugin.database().query(c -> new Object[]{Punishments.recent(c, type, page * PAGE, PAGE), Punishments.countRecent(c, type)})
                .whenComplete((r, err) -> plugin.sync(() -> {
                    if (err != null) {
                        plugin.messages().send(viewer, "storage-error");
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<Entry> list = (List<Entry>) r[0];
                    showEntries(viewer, title(type == Type.WARN ? "warnings" : "history"), list, (Integer) r[1], page,
                            p -> openRecent(p, type, page - 1), p -> openRecent(p, type, page + 1),
                            p -> openRecent(p, type, page), this::openMain, true);
                }));
    }

    private void openPlayerHistory(Player viewer, RankModule.Target target, int page) {
        if (!viewer.hasPermission(USE) || !viewer.hasPermission("phuwmc.history")) {
            return;
        }
        UUID id = target.uuid();
        plugin.database().query(c -> {
            int[] n = Punishments.counts(c, id);
            return new Object[]{Punishments.history(c, id, page * PAGE, PAGE), n[n.length - 1]};
        }).whenComplete((r, err) -> plugin.sync(() -> {
            if (err != null) {
                plugin.messages().send(viewer, "storage-error");
                return;
            }
            @SuppressWarnings("unchecked")
            List<Entry> list = (List<Entry>) r[0];
            showEntries(viewer, title("player-history", Placeholder.unparsed("player", target.name())), list, (Integer) r[1], page,
                    p -> openPlayerHistory(p, target, page - 1), p -> openPlayerHistory(p, target, page + 1),
                    p -> openPlayerHistory(p, target, page), p -> openPlayer(p, target), false);
        }));
    }

    private void showEntries(Player viewer, Component title, List<Entry> list, int total, int page, Consumer<Player> prev,
                             Consumer<Player> next, Consumer<Player> refresh, Consumer<Player> back, boolean showName) {
        if (!viewer.isOnline()) {
            return;
        }
        Menu menu = new Menu(viewer, 6, title);
        int slot = 0;
        for (Entry e : list) {
            List<String> lore = new ArrayList<>();
            if (showName) {
                lore.add("<gray>Player: <white>" + Text.escape(e.name()));
            }
            lore.addAll(entryLore(e));
            if (showName) {
                lore.add("");
                lore.add("<highlight>Click to manage " + Text.escape(e.name()));
            }
            String name = "<white>" + e.type().name() + " <dark_gray>#" + e.id();
            RankModule.Target target = new RankModule.Target(e.uuid(), e.name());
            menu.set(slot++, Items.item(icon(e.type()), name, lore, TagResolver.empty()),
                    showName ? (p, c) -> openPlayer(p, target) : null);
        }
        if (list.isEmpty()) {
            menu.set(22, Items.item(Material.GRAY_DYE, "<gray>Nothing yet", List.of(), TagResolver.empty()), null);
        }
        menu.centerRows(0, 4, false); // a part-full last row sits in the middle
        pager(menu, page, total, prev, next, refresh);
        menu.set(45, nav("back"), (p, c) -> back.accept(p));
        frame(menu);
        menu.open(viewer);
    }

    // ---- One player -------------------------------------------------------------------------

    record Info(int level, String levelTag, long playtimeMs, long coins, int[] counts, List<Entry> recent, long lastSeen) {
    }

    /** Opens a player's page with fresh information (read again every time). */
    public void openPlayer(Player viewer, RankModule.Target target) {
        if (!viewer.hasPermission(USE)) {
            plugin.messages().send(viewer, "no-permission");
            return;
        }
        UUID id = target.uuid();
        var levels = plugin.levels();
        var curve = levels != null ? levels.settings().curve() : null;
        plugin.flushPlaytime(id).thenCompose(v -> plugin.database().query(c -> {
            long xp = XpLedger.get(c, id).xp();
            long playtime = PlaytimeStore.totals(c, id).totalMs();
            long coins = CoinLedger.balance(c, id);
            int[] counts = Punishments.counts(c, id);
            List<Entry> recent = Punishments.history(c, id, 0, 3);
            long seen = 0;
            try (PreparedStatement s = c.prepareStatement("SELECT last_seen FROM players WHERE uuid=?")) {
                s.setString(1, id.toString());
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next()) {
                        seen = rs.getLong(1);
                    }
                }
            }
            int level = curve == null ? 1 : curve.levelFor(xp);
            return new Info(level, levels == null ? "-" : "", playtime, coins, counts, recent, seen);
        })).whenComplete((info, err) -> plugin.sync(() -> {
            if (err != null) {
                plugin.messages().send(viewer, "storage-error");
                return;
            }
            if (viewer.isOnline()) {
                showPlayer(viewer, target, info);
            }
        }));
    }

    private void showPlayer(Player viewer, RankModule.Target target, Info info) {
        UUID id = target.uuid();
        Player online = plugin.getServer().getPlayer(id);
        String otherServer = serverOf(id);
        boolean isOnline = (online != null && viewer.canSee(online)) || otherServer != null;
        Rank rank = plugin.rankOf(id);
        var verification = plugin.verification();
        var levels = plugin.levels();
        var economy = plugin.economy();
        TagResolver tags = TagResolver.resolver(
                Placeholder.unparsed("player", target.name()),
                Placeholder.parsed("rank", rank == null ? "-" : rank.styledName()),
                Placeholder.component("verified", Text.parse(verification == null ? "<gray>-"
                        : verification.isVerified(id) ? "<white>:check:</white> <success>Yes" : "<red>No",
                        plugin.packLoaded(viewer))),
                Placeholder.component("level", levels == null ? Component.text("-")
                        : Text.parse(levels.tagFor(info.level()), plugin.packLoaded(viewer))),
                Placeholder.unparsed("playtime", Durations.format(info.playtimeMs())),
                Placeholder.unparsed("coins", economy != null ? economy.number(info.coins()) : String.valueOf(info.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", info.coins(), plugin.packLoaded(viewer)),
                Placeholder.parsed("status", status(id)),
                Placeholder.unparsed("warnings", String.valueOf(info.counts()[Type.WARN.ordinal()])),
                Placeholder.unparsed("punishments", String.valueOf(info.counts()[info.counts().length - 1])),
                Placeholder.unparsed("seen", otherServer != null ? "online now (" + otherServer + ")" : isOnline ? "online now" : ago(info.lastSeen())),
                Placeholder.unparsed("joined", joined(id)),
                Placeholder.unparsed("team", plugin.teams() == null || plugin.teams().teamName(id).isEmpty() ? "none"
                        : plugin.teams().teamName(id)));
        Menu menu = new Menu(viewer, 6, title("player", Placeholder.unparsed("player", target.name())));
        menu.set(4, Items.head(id, target.name(), "<white><bold>" + Text.escape(target.name()), settings.playerInfo(),
                plugin.packLoaded(viewer), tags),
                (p, c) -> openPlayer(p, target));

        boolean mayAct = m.service().mayAct(viewer, id);
        int[] slots = {19, 20, 21, 22, 23, 24, 25};
        int i = 0;
        for (Type type : List.of(Type.BAN, Type.MUTE, Type.FREEZE)) {
            Entry active = m.active(type, id);
            if (active != null) {
                if (viewer.hasPermission(liftNode(type)) && m.service().mayOverride(viewer, active)) {
                    String detail = (active.expires() == null ? "permanent" : Durations.formatShort(Math.max(0,
                            active.expires() - System.currentTimeMillis())) + " left") + ", " + active.reason();
                    menu.set(slots[i++], spec(settings.actions(), "un" + type.id(), Placeholder.unparsed("detail", detail)),
                            (p, c) -> openLift(p, target, type, () -> openPlayer(p, target)));
                }
            } else if (mayAct && viewer.hasPermission(node(type))) {
                menu.set(slots[i++], spec(settings.actions(), type.id(), TagResolver.empty()),
                        (p, c) -> openPunish(p, target, type));
            }
        }
        if (mayAct && viewer.hasPermission(node(Type.WARN))) {
            menu.set(slots[i++], spec(settings.actions(), "warn", TagResolver.empty()), (p, c) -> openPunish(p, target, Type.WARN));
        }
        if (mayAct && isOnline && viewer.hasPermission(node(Type.KICK))) {
            menu.set(slots[i++], spec(settings.actions(), "kick", TagResolver.empty()), (p, c) -> openPunish(p, target, Type.KICK));
        }
        if (mayAct && viewer.hasPermission(node(Type.BANISH))) {
            menu.set(slots[i], spec(settings.actions(), "banish", TagResolver.empty()), (p, c) -> openPunish(p, target, Type.BANISH));
        }
        if (viewer.hasPermission("phuwmc.history")) {
            List<String> recent = new ArrayList<>();
            for (Entry e : info.recent()) {
                recent.add("<dark_gray>• <white>" + e.type().id() + " <gray>" + Text.escape(e.reason() == null ? "" : e.reason())
                        + " <dark_gray>(" + ago(e.created()) + ")");
            }
            if (recent.isEmpty()) {
                recent.add("<dark_gray>• nothing");
            }
            ItemSpec h = settings.actions().get("history");
            List<String> lore = new ArrayList<>();
            for (String line : h == null ? List.of("<recent>") : h.lore()) {
                if (line.trim().equals("<recent>")) {
                    lore.addAll(recent);
                } else {
                    lore.add(line);
                }
            }
            menu.set(31, Items.item(h == null ? Material.WRITABLE_BOOK : h.material(), h == null ? "History" : h.name(), lore,
                    TagResolver.empty()), (p, c) -> openPlayerHistory(p, target, 0));
        }
        // Teleport to them: Minecraft's own /tp, with its permission (staff only), no countdown or cost.
        if (isOnline && !viewer.getUniqueId().equals(id) && plugin.teleports().mayUseStaffTp(viewer)) {
            menu.set(33, spec(settings.actions(), "teleport", Placeholder.unparsed("player", target.name())), (p, c) -> {
                Player now = plugin.getServer().getPlayer(id);
                if (now == null && plugin.teleports().mayUseStaffTp(p) && plugin.networkTeleport() != null
                        && plugin.networkTeleport().goTo(p, target.name())) {
                    p.closeInventory();
                    plugin.getLogger().info("[Moderation] " + p.getName() + " teleported to " + target.name() + " (another server) from the moderation menu.");
                    return;
                }
                if (now == null || !p.canSee(now)) {
                    plugin.messages().send(p, "moderation.tp-offline", Placeholder.unparsed("player", target.name()));
                    openPlayer(p, target);
                    return;
                }
                if (!plugin.teleports().mayUseStaffTp(p)) {
                    plugin.messages().send(p, "no-permission");
                    return;
                }
                p.closeInventory();
                if (!plugin.teleports().staffTeleport(p, now)) {
                    plugin.messages().send(p, "moderation.tp-failed", Placeholder.unparsed("player", now.getName()));
                } else {
                    plugin.getLogger().info("[Moderation] " + p.getName() + " teleported to " + now.getName() + " from the moderation menu.");
                }
            });
        }
        if (!mayAct && !(viewer.getUniqueId().equals(id))) {
            menu.set(40, Items.item(Material.GRAY_DYE, "<gray>You can't act on this player",
                    List.of("<gray>Their rank is the same as yours or higher."), TagResolver.empty()), null);
        }
        menu.set(45, nav("back"), (p, c) -> openMain(p));
        menu.set(53, nav("refresh"), (p, c) -> openPlayer(p, target));
        frame(menu);
        menu.open(viewer);
    }

    /** The date of a player's first join, or "-". */
    private static String joined(UUID id) {
        long first = org.bukkit.Bukkit.getOfflinePlayer(id).getFirstPlayed();
        return first <= 0 ? "-" : java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                .format(Instant.ofEpochMilli(first).atZone(java.time.ZoneId.systemDefault()));
    }

    // ---- Actions: duration picker, reason, review, confirm ------------------------------------

    private static String actionName(Type type) {
        return switch (type) {
            case BAN -> "Ban";
            case MUTE -> "Mute";
            case FREEZE -> "Freeze";
            case WARN -> "Warn";
            case KICK -> "Kick";
            case BANISH -> "Banish";
        };
    }

    /**
     * An action being put together in the menus.
     *
     * @param duration for ban, mute and freeze: milliseconds or {@link Durations#PERMANENT}; null for the others
     * @param reason   null = the default reason
     */
    record Draft(RankModule.Target target, Type type, Long duration, String reason) {
        Draft withDuration(Long d) {
            return new Draft(target, type, d, reason);
        }

        Draft withReason(String r) {
            return new Draft(target, type, duration, r);
        }
    }

    /** "1 hour", "30 minutes", "Permanent", "2d 12h" for anything in between. */
    static String durationLabel(long ms) {
        if (ms == Durations.PERMANENT) {
            return "Permanent";
        }
        long[] units = {Durations.DAY, Durations.HOUR, Durations.MINUTE};
        String[] names = {"day", "hour", "minute"};
        for (int i = 0; i < units.length; i++) {
            if (ms >= units[i] && ms % units[i] != 0 && ms >= Durations.DAY) {
                break; // mixed days and hours: "2d12h"
            }
            if (ms >= units[i] && ms % units[i] == 0) {
                long n = ms / units[i];
                return n + " " + names[i] + (n == 1 ? "" : "s");
            }
        }
        return Durations.formatShort(ms);
    }

    private boolean withinLimit(long ms, long limit) {
        return limit == Durations.PERMANENT || (ms != Durations.PERMANENT && ms <= limit);
    }

    /** Step 1 for every action: a duration (ban, mute, freeze) or straight to the reason. */
    private void openPunish(Player viewer, RankModule.Target target, Type type) {
        if (!allowed(viewer, node(type)) || !m.service().mayAct(viewer, target.uuid())) {
            return;
        }
        if (!type.lasting()) {
            openReason(viewer, new Draft(target, type, null, null));
            return;
        }
        long limit = m.service().limit(viewer, type);
        List<Long> presets = settings.durations();
        Long start = settings.defaultDuration();
        if (start == null || !withinLimit(start, limit)) {
            start = null;
            for (Long p : presets) {
                if (withinLimit(p, limit)) {
                    start = p;
                }
                if (start != null && p == Durations.HOUR) {
                    break;
                }
            }
        }
        if (start == null) {
            plugin.messages().send(viewer, "no-permission");
            return;
        }
        openDuration(viewer, new Draft(target, type, start, null));
    }

    private Map<String, ItemSpec> picker() {
        return settings.picker();
    }

    private TagResolver draftTags(Draft d) {
        boolean perm = d.duration() != null && d.duration() == Durations.PERMANENT;
        return TagResolver.resolver(Placeholder.unparsed("action", actionName(d.type())),
                Placeholder.unparsed("player", d.target().name()),
                Placeholder.unparsed("duration", d.duration() == null ? "-" : durationLabel(d.duration())),
                Placeholder.parsed("kind", d.duration() == null ? "" : perm ? form("permanent") : form("temporary")),
                Placeholder.unparsed("reason", d.reason() == null ? m.settings().defaultReason() : d.reason()));
    }

    /** The duration "slider": - and + buttons, a bar you can click along, presets and a custom one. */
    private void openDuration(Player viewer, Draft d) {
        long limit = m.service().limit(viewer, d.type());
        List<Long> presets = settings.durations();
        int n = presets.size();
        long current = d.duration();
        boolean perm = current == Durations.PERMANENT;
        // Position on the bar: the preset it is, or the nearest below it (custom durations).
        int index = 0;
        for (int i = 0; i < n; i++) {
            long p = presets.get(i);
            if (p == current || (!perm && p != Durations.PERMANENT && p <= current)) {
                index = i;
            }
        }
        TagResolver tags = TagResolver.resolver(draftTags(d), Placeholder.unparsed("limit",
                limit == Durations.PERMANENT ? "none" : durationLabel(limit)));
        Menu menu = new Menu(viewer, 6, title("duration", tags));
        menu.set(4, Items.head(d.target().uuid(), d.target().name(), "<white><bold>" + actionName(d.type()) + " "
                + Text.escape(d.target().name()), List.of(), tags), null);

        // The bar (slots 9-17): filled up to the chosen duration; click a pane to jump there.
        int filled = perm ? 9 : Math.max(1, Math.round((index + 1) * 9f / n));
        for (int j = 0; j < 9; j++) {
            int target = Math.round(j * (n - 1) / 8f);
            long to = presets.get(target);
            boolean lit = j < filled;
            Material mat = !lit ? Material.BLACK_STAINED_GLASS_PANE : perm ? Material.RED_STAINED_GLASS_PANE
                    : Material.LIME_STAINED_GLASS_PANE;
            boolean ok = withinLimit(to, limit);
            menu.set(9 + j, Items.item(mat, "<white>" + durationLabel(current),
                    List.of(ok ? "<gray>Click to set <white>" + durationLabel(to) : "<red>" + durationLabel(to) + " is over your limit"),
                    TagResolver.empty()), ok ? (p, c) -> openDuration(p, d.withDuration(to)) : null);
        }

        // - / current / +
        int lower = -1, higher = -1;
        for (int i = index - (presets.get(index) == current ? 1 : 0); i >= 0; i--) {
            if (presets.get(i) != current && withinLimit(presets.get(i), limit)) {
                lower = i;
                break;
            }
        }
        for (int i = index + 1; i < n; i++) {
            if (withinLimit(presets.get(i), limit)) {
                higher = i;
                break;
            }
        }
        if (lower >= 0) {
            long to = presets.get(lower);
            menu.set(20, spec(picker(), "decrease", TagResolver.resolver(tags, Placeholder.unparsed("to", durationLabel(to)))),
                    (p, c) -> openDuration(p, d.withDuration(to)));
        } else {
            menu.set(20, spec(picker(), "decrease-none", tags), null);
        }
        menu.set(22, spec(picker(), perm ? "current-permanent" : "current", tags), (p, c) -> openReason(p, d));
        if (higher >= 0) {
            long to = presets.get(higher);
            menu.set(24, spec(picker(), "increase", TagResolver.resolver(tags, Placeholder.unparsed("to", durationLabel(to)))),
                    (p, c) -> openDuration(p, d.withDuration(to)));
        } else {
            menu.set(24, spec(picker(), "increase-none", tags), null);
        }

        // Presets (slots 28-34, 37-43).
        int[] slots = {28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
        for (int i = 0; i < Math.min(n, slots.length); i++) {
            long p = presets.get(i);
            TagResolver pt = TagResolver.resolver(tags, Placeholder.unparsed("preset", durationLabel(p)));
            String key = !withinLimit(p, limit) ? "preset-locked" : p == current ? "preset-selected"
                    : p == Durations.PERMANENT ? "preset-permanent" : "preset";
            menu.set(slots[i], spec(picker(), key, pt), key.equals("preset-locked") ? null : (pl, c) -> openDuration(pl, d.withDuration(p)));
        }
        menu.set(45, nav("back"), (p, c) -> openPlayer(p, d.target()));
        menu.set(49, spec(picker(), "custom", tags), (p, c) -> askCustomDuration(p, d));
        menu.set(53, spec(picker(), "next", tags), (p, c) -> openReason(p, d));
        frame(menu);
        menu.open(viewer);
    }

    /** A typed duration (e.g. 2d12h) in Minecraft's own text box. */
    private void askCustomDuration(Player viewer, Draft d) {
        TagResolver tags = draftTags(d);
        Forms.show(plugin, viewer, Text.parse(form("custom-title"), tags), List.of(),
                List.of(Forms.text("custom", Component.text(form("custom-duration-label")), "", 16)),
                Text.parse(form("next"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> {
                    String typed = view.getText("custom");
                    Long ms = typed == null ? null : Durations.parse(typed.trim());
                    if (ms == null || ms == 0) {
                        p.sendMessage(Text.parse(form("bad-duration"), Placeholder.unparsed("input", typed == null ? "" : typed)));
                        openDuration(p, d);
                        return;
                    }
                    long limit = m.service().limit(p, d.type());
                    if (!withinLimit(ms, limit)) {
                        p.sendMessage(Text.parse(form("over-limit"), Placeholder.unparsed("limit", durationLabel(limit))));
                        openDuration(p, d);
                        return;
                    }
                    openDuration(p, d.withDuration(ms));
                }, () -> openDuration(viewer, d));
    }

    /** Step 2: pick a ready-made reason, type one, or use the default. */
    private void openReason(Player viewer, Draft d) {
        TagResolver tags = draftTags(d);
        Menu menu = new Menu(viewer, 5, title(d.type() == Type.WARN ? "warning" : "reason", tags));
        menu.set(4, Items.head(d.target().uuid(), d.target().name(), "<white><bold>" + actionName(d.type()) + " "
                + Text.escape(d.target().name()), d.duration() == null ? List.of() : List.of("<gray>Duration: <white><duration> <kind>"),
                tags), null);
        int[] slots = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
        List<String> reasons = settings.reasons();
        for (int i = 0; i < Math.min(reasons.size(), slots.length); i++) {
            String r = reasons.get(i);
            menu.set(slots[i], spec(picker(), "reason", TagResolver.resolver(tags, Placeholder.unparsed("choice", r))),
                    (p, c) -> openReview(p, d.withReason(r)));
        }
        menu.set(13, spec(picker(), d.type() == Type.WARN ? "type-warning" : d.type() == Type.KICK ? "type-kick" : "type-reason", tags),
                (p, c) -> askReason(p, d));
        menu.set(36, nav("back"), (p, c) -> {
            if (d.type().lasting()) {
                openDuration(p, d);
            } else {
                openPlayer(p, d.target());
            }
        });
        menu.set(40, spec(picker(), "default-reason", TagResolver.resolver(tags,
                Placeholder.unparsed("choice", m.settings().defaultReason()))), (p, c) -> openReview(p, d.withReason(null)));
        frame(menu);
        menu.open(viewer);
    }

    private void askReason(Player viewer, Draft d) {
        TagResolver tags = draftTags(d);
        String label = form(d.type() == Type.WARN ? "warning-label" : d.type() == Type.KICK ? "kick-label" : "reason-label");
        Forms.show(plugin, viewer, Text.parse(form("reason-title"), tags), List.of(),
                List.of(Forms.text("reason", Component.text(label), d.reason() == null ? "" : d.reason(), 200)),
                Text.parse(form("next"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> {
                    String typed = view.getText("reason");
                    String clean = typed == null ? "" : typed.replaceAll("\\s+", " ").trim();
                    if (clean.isEmpty()) {
                        p.sendMessage(Text.parse(form("empty-reason")));
                        openReason(p, d);
                        return;
                    }
                    openReview(p, d.withReason(clean));
                }, () -> openReason(viewer, d));
    }

    /** Step 3: everything spelled out, then Confirm. */
    private void openReview(Player viewer, Draft d) {
        TagResolver tags = draftTags(d);
        boolean perm = d.duration() != null && d.duration() == Durations.PERMANENT;
        Menu menu = new Menu(viewer, 5, title("review", tags));
        menu.set(4, Items.head(d.target().uuid(), d.target().name(), "<white><bold>" + Text.escape(d.target().name()),
                List.of(), tags), null);
        ItemSpec action = settings.actions().get(d.type().id());
        menu.set(20, Items.item(action == null ? Material.PAPER : action.material(), "<white><bold><action> <player>",
                List.of(), tags), null);
        if (d.duration() != null) {
            menu.set(22, spec(picker(), perm ? "review-permanent" : "review-duration", tags),
                    (p, c) -> openDuration(p, d));
        }
        menu.set(24, spec(picker(), "review-reason", tags), (p, c) -> openReason(p, d));
        menu.set(38, spec(picker(), "cancel", tags), (p, c) -> openPlayer(p, d.target()));
        menu.set(42, spec(picker(), d.type() == Type.BANISH ? "confirm-banish" : "confirm", tags), (p, c) -> {
            if (d.type() == Type.BANISH) {
                openBanishAgain(p, d);
            } else {
                execute(p, d);
            }
        });
        frame(menu);
        menu.open(viewer);
    }

    /** Banish asks a second time, with the buttons swapped so a double click can't confirm it. */
    private void openBanishAgain(Player viewer, Draft d) {
        Rank lowest = m.service().lowestRank();
        TagResolver tags = TagResolver.resolver(draftTags(d), Placeholder.parsed("rank",
                lowest == null ? "the lowest rank" : lowest.styledName()));
        Menu menu = new Menu(viewer, 3, title("banish", tags));
        menu.set(13, spec(picker(), "banish-warning", tags), null);
        menu.set(11, spec(picker(), "confirm-banish-again", tags), (p, c) -> execute(p, d));
        menu.set(15, spec(picker(), "cancel", tags), (p, c) -> openPlayer(p, d.target()));
        frame(menu);
        menu.open(viewer);
    }

    /** The action itself, through the same service as the commands (which checks everything again). */
    private void execute(Player viewer, Draft d) {
        viewer.closeInventory();
        if (!allowed(viewer, node(d.type()))) {
            return;
        }
        if (d.type() == Type.BANISH) {
            run(viewer, d.target(), m.service().banish(viewer, d.target(), d.reason(), ModerationService.VIA_GUI));
        } else {
            run(viewer, d.target(), m.service().punish(viewer, d.target(), d.type(), d.duration(), d.reason(),
                    ModerationService.VIA_GUI));
        }
    }

    /** Unban / unmute / unfreeze: a review screen, with an optional note. */
    private void openLift(Player viewer, RankModule.Target target, Type type, Runnable back) {
        openLift(viewer, target, type, null, back);
    }

    private void openLift(Player viewer, RankModule.Target target, Type type, String note, Runnable back) {
        if (!allowed(viewer, liftNode(type))) {
            return;
        }
        Entry active = m.active(type, target.uuid());
        TagResolver tags = TagResolver.resolver(Placeholder.unparsed("action", "Un" + type.id()),
                Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("note", note == null ? "-" : note),
                Placeholder.unparsed("reason", active == null || active.reason() == null ? "-" : active.reason()),
                Placeholder.unparsed("by", active == null ? "-" : active.actorName()));
        Menu menu = new Menu(viewer, 5, title("lift", tags));
        menu.set(4, Items.head(target.uuid(), target.name(), "<white><bold>" + Text.escape(target.name()), List.of(), tags), null);
        menu.set(20, spec(picker(), "lift-what", tags), null);
        menu.set(24, spec(picker(), "lift-note", tags), (p, c) -> Forms.show(plugin, p, Text.parse(form("lift-title"), tags), List.of(),
                List.of(Forms.text("note", Component.text(form("lift-reason-label")), note == null ? "" : note, 200)),
                Text.parse(form("next"), tags), Text.parse(form("cancel"), tags),
                (pl, view) -> {
                    String typed = view.getText("note");
                    openLift(pl, target, type, typed == null || typed.isBlank() ? null : typed.trim(), back);
                }, () -> openLift(p, target, type, note, back)));
        menu.set(38, spec(picker(), "cancel", tags), (p, c) -> back.run());
        menu.set(42, spec(picker(), "confirm-lift", tags), (p, c) -> {
            p.closeInventory();
            if (allowed(p, liftNode(type))) {
                m.service().lift(p, target, type, note, ModerationService.VIA_GUI).whenComplete((e, err) -> plugin.sync(back));
            }
        });
        frame(menu);
        menu.open(viewer);
    }

    /** After an action: back to the (refreshed) player page. */
    private void run(Player viewer, RankModule.Target target, CompletableFuture<Entry> action) {
        action.whenComplete((e, err) -> plugin.sync(() -> {
            if (viewer.isOnline()) {
                openPlayer(viewer, target);
            }
        }));
    }

    // ---- /mod ------------------------------------------------------------------------

    static final class Command extends CoreCommand {
        private final ModerationGui gui;

        Command(PHUWMCCore plugin, ModerationGui gui) {
            super(plugin, "mod", "Open the moderation menus", List.of(), "moderation", USE);
            this.gui = gui;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (args.length > 0) {
                RankModule.Target target = plugin.resolveKnown(args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                    return;
                }
                gui.openPlayer(p, target);
                return;
            }
            gui.openMain(p);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? plugin.knownNames(sender, true) : List.of();
        }
    }
}
