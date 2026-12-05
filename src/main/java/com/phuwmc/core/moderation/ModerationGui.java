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
 * /moderation: inventory menus for every moderation feature. Nothing here decides who may
 * do what: every action is handed to {@link ModerationService}, exactly like the commands,
 * and is checked again (permission, rank order, Mod limits) at the moment it happens.
 * Menus only hide the buttons a viewer couldn't use anyway.
 */
public final class ModerationGui {

    public static final String USE = "phuwmc.moderation.gui";
    private static final int PAGE = 45;

    record ItemSpec(Material material, String name, List<String> lore) {
    }

    record Settings(Map<String, String> titles, Material filler, List<String> durations, List<String> reasons,
                    Map<String, ItemSpec> main, List<String> playerInfo, Map<String, ItemSpec> actions,
                    Map<String, ItemSpec> nav, Map<String, String> forms) {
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
        List<String> durations = new ArrayList<>();
        for (String d : c.lines("durations")) {
            String t = d.trim().toLowerCase(Locale.ROOT);
            if (t.equals("custom") || Durations.parse(t) != null) {
                durations.add(t);
            } else {
                c.warn("durations: '" + d + "' isn't a duration (like 1h, 1d, perm or custom). Skipped.");
            }
        }
        return new Settings(titles, filler, List.copyOf(durations), c.lines("reasons"), specs(c, "main"),
                c.lines("player-info"), specs(c, "actions"), specs(c, "nav"), forms);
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
            out.put(key, new ItemSpec(material, c.string(p + ".name"), c.user().isList(p + ".lore") || c.bundled().isList(p + ".lore")
                    ? c.lines(p + ".lore") : List.of()));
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
        return Items.item(s.material(), s.name(), s.lore(), tags);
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
        long online = plugin.getServer().getOnlinePlayers().stream().filter(viewer::canSee).count();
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
                    menu.getInventory().setItem(22, spec(main, "warnings", count(n)))));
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
                lore.add("<gray>Last seen: <white>" + (on ? "online now" : Text.escape(ago(k.lastSeen()))));
            }
            lore.add("");
            lore.add("<highlight>Click to manage");
            menu.set(slot++, Items.head(k.uuid(), k.name(), "<white>" + Text.escape(k.name()), lore, TagResolver.empty()),
                    (p, c) -> openPlayer(p, new RankModule.Target(k.uuid(), k.name())));
        }
        if (list.isEmpty()) {
            menu.set(22, Items.item(Material.GRAY_DYE, "<gray>Nobody here", List.of(), TagResolver.empty()), null);
        }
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
        lore.add("<gray>Rank: <white>" + (rank == null ? "-" : Text.escape(rank.displayName())));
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
        boolean isOnline = online != null && viewer.canSee(online);
        Rank rank = plugin.rankOf(id);
        var verification = plugin.verification();
        var levels = plugin.levels();
        var economy = plugin.economy();
        TagResolver tags = TagResolver.resolver(
                Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("rank", rank == null ? "-" : rank.displayName()),
                Placeholder.parsed("verified", verification == null ? "<gray>-"
                        : verification.isVerified(id) ? "<white>:check:</white> <success>Yes" : "<red>No"),
                Placeholder.component("level", levels == null ? Component.text("-") : Text.parse(levels.tagFor(info.level()))),
                Placeholder.unparsed("playtime", Durations.format(info.playtimeMs())),
                Placeholder.unparsed("coins", economy != null ? economy.number(info.coins()) : String.valueOf(info.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", info.coins()),
                Placeholder.parsed("status", status(id)),
                Placeholder.unparsed("warnings", String.valueOf(info.counts()[Type.WARN.ordinal()])),
                Placeholder.unparsed("punishments", String.valueOf(info.counts()[info.counts().length - 1])),
                Placeholder.unparsed("seen", isOnline ? "online now" : ago(info.lastSeen())));
        Menu menu = new Menu(viewer, 6, title("player", Placeholder.unparsed("player", target.name())));
        menu.set(4, Items.head(id, target.name(), "<white><bold>" + Text.escape(target.name()), settings.playerInfo(), tags),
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
        if (!mayAct && !(viewer.getUniqueId().equals(id))) {
            menu.set(40, Items.item(Material.GRAY_DYE, "<gray>You can't act on this player",
                    List.of("<gray>Their rank is the same as yours or higher."), TagResolver.empty()), null);
        }
        menu.set(45, nav("back"), (p, c) -> openMain(p));
        menu.set(53, nav("refresh"), (p, c) -> openPlayer(p, target));
        frame(menu);
        menu.open(viewer);
    }

    // ---- Actions through forms ---------------------------------------------------------------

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

    /** Step 1: duration (if any) and reason. */
    private void openPunish(Player viewer, RankModule.Target target, Type type) {
        if (!allowed(viewer, node(type)) || !m.service().mayAct(viewer, target.uuid())) {
            return;
        }
        List<DialogInput> inputs = new ArrayList<>();
        long limit = type.lasting() ? m.service().limit(viewer, type) : Durations.PERMANENT;
        if (type.lasting()) {
            List<String[]> options = new ArrayList<>();
            for (String d : settings.durations()) {
                if (d.equals("custom")) {
                    options.add(new String[]{"custom", "Custom…"});
                    continue;
                }
                Long ms = Durations.parse(d);
                boolean perm = ms != null && ms == Durations.PERMANENT;
                if (limit == Durations.PERMANENT || (!perm && ms != null && ms <= limit)) {
                    options.add(new String[]{d, perm ? "Permanent" : Durations.formatShort(ms)});
                }
            }
            inputs.add(Forms.choice("duration", Component.text(form("duration-label")), options, null));
            inputs.add(Forms.text("custom", Component.text(form("custom-duration-label")), "", 16));
        }
        List<String[]> reasons = new ArrayList<>();
        reasons.add(new String[]{"typed", form("typed-reason")});
        for (int i = 0; i < settings.reasons().size(); i++) {
            reasons.add(new String[]{"r" + i, settings.reasons().get(i)});
        }
        inputs.add(Forms.choice("preset", Component.text(form("reason-preset-label")), reasons, null));
        inputs.add(Forms.text("reason", Component.text(form("reason-label")), "", 200));
        TagResolver tags = TagResolver.resolver(Placeholder.unparsed("action", actionName(type)),
                Placeholder.unparsed("player", target.name()));
        Forms.show(plugin, viewer, Text.parse(form("punish-title"), tags), List.of(), inputs,
                Text.parse(form("next"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> afterPunishForm(p, target, type, view), () -> openPlayer(viewer, target));
    }

    private void afterPunishForm(Player viewer, RankModule.Target target, Type type, DialogResponseView view) {
        Long requested = null;
        String length = "";
        if (type.lasting()) {
            String choice = view.getText("duration");
            if ("custom".equals(choice)) {
                String typed = view.getText("custom");
                Long ms = typed == null ? null : Durations.parse(typed.trim());
                if (ms == null) {
                    viewer.sendMessage(Text.parse(form("bad-duration"), Placeholder.unparsed("input", typed == null ? "" : typed)));
                    openPunish(viewer, target, type);
                    return;
                }
                requested = ms;
            } else {
                requested = choice == null ? null : Durations.parse(choice);
            }
            length = requested == null ? "" : requested == Durations.PERMANENT ? "permanently" : "for " + Durations.formatShort(requested);
        }
        String typed = view.getText("reason");
        String preset = view.getText("preset");
        String reason = typed != null && !typed.isBlank() ? typed.trim() : presetReason(preset);
        Long finalRequested = requested;
        String finalLength = length;
        if (type == Type.WARN) {
            run(viewer, target, m.service().punish(viewer, target, type, null, reason, ModerationService.VIA_GUI));
            return;
        }
        confirm(viewer, target, type, finalLength, reason, () -> {
            if (type == Type.BANISH) {
                confirmBanishAgain(viewer, target, reason);
            } else if (allowed(viewer, node(type))) {
                run(viewer, target, m.service().punish(viewer, target, type, finalRequested, reason, ModerationService.VIA_GUI));
            }
        });
    }

    private String presetReason(String preset) {
        if (preset != null && preset.startsWith("r")) {
            try {
                int i = Integer.parseInt(preset.substring(1));
                if (i >= 0 && i < settings.reasons().size()) {
                    return settings.reasons().get(i);
                }
            } catch (NumberFormatException ignored) {
                // fall through to the default reason
            }
        }
        return null; // the service uses the default reason
    }

    /** Step 2: "Are you sure?" with everything spelled out. */
    private void confirm(Player viewer, RankModule.Target target, Type type, String length, String reason, Runnable yes) {
        TagResolver tags = TagResolver.resolver(Placeholder.unparsed("action", actionName(type)),
                Placeholder.unparsed("player", target.name()), Placeholder.unparsed("length", length),
                Placeholder.unparsed("reason", reason == null ? m.settings().defaultReason() : reason));
        Forms.show(plugin, viewer, Text.parse(form("confirm-title"), tags), List.of(Text.parse(form("confirm-body"), tags)),
                List.of(), Text.parse(form("confirm"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> yes.run(), () -> openPlayer(viewer, target));
    }

    /** Banish asks a second time. */
    private void confirmBanishAgain(Player viewer, RankModule.Target target, String reason) {
        Rank lowest = m.service().lowestRank();
        TagResolver tags = TagResolver.resolver(Placeholder.unparsed("player", target.name()),
                Placeholder.unparsed("rank", lowest == null ? "the lowest rank" : lowest.displayName()));
        Forms.show(plugin, viewer, Text.parse(form("confirm-title"), tags), List.of(Text.parse(form("banish-again"), tags)),
                List.of(), Text.parse(form("confirm"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> {
                    if (allowed(p, node(Type.BANISH))) {
                        run(p, target, m.service().banish(p, target, reason, ModerationService.VIA_GUI));
                    }
                }, () -> openPlayer(viewer, target));
    }

    /** Unban / unmute / unfreeze with an optional note. */
    private void openLift(Player viewer, RankModule.Target target, Type type, Runnable back) {
        if (!allowed(viewer, liftNode(type))) {
            return;
        }
        TagResolver tags = TagResolver.resolver(Placeholder.unparsed("action", "Un" + type.id()),
                Placeholder.unparsed("player", target.name()));
        Forms.show(plugin, viewer, Text.parse(form("lift-title"), tags), List.of(),
                List.of(Forms.text("note", Component.text(form("lift-reason-label")), "", 200)),
                Text.parse(form("confirm"), tags), Text.parse(form("cancel"), tags),
                (p, view) -> {
                    if (allowed(p, liftNode(type))) {
                        m.service().lift(p, target, type, view.getText("note"), ModerationService.VIA_GUI)
                                .whenComplete((e, err) -> plugin.sync(back));
                    }
                }, back);
    }

    /** After an action: back to the (refreshed) player page. */
    private void run(Player viewer, RankModule.Target target, CompletableFuture<Entry> action) {
        action.whenComplete((e, err) -> plugin.sync(() -> {
            if (viewer.isOnline()) {
                openPlayer(viewer, target);
            }
        }));
    }

    // ---- /moderation ------------------------------------------------------------------------

    static final class Command extends CoreCommand {
        private final ModerationGui gui;

        Command(PHUWMCCore plugin, ModerationGui gui) {
            super(plugin, "moderation", "Open the moderation menus", List.of("modmenu", "staffmenu"), "moderation", USE);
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
