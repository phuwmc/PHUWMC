package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Pictures;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Cosmetic;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import com.phuwmc.core.ranks.RankTag;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The tags a player shows with their rank: a few of all they have, chosen in /tags. There are tags staff give
 * (ranks.yml), tags for mastering a game, tags for having been there ({@link EventTag}) and tags made in the Studio.
 * Not showing a tag takes nothing away: what a staff tag allows does not depend on it.
 */
public final class Tags {

    /** What stands before the id of a tag that staff give. */
    static final String SPECIAL = "special-";
    /** The choice "no tags at all". */
    static final String NONE = "none";
    private static final int[] INSIDE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    private final PHUWMCCore plugin;
    private final CosmeticsModule module;
    private final TagCollection collection;
    private volatile int most = 2;
    private volatile List<EventTag> events = List.of();
    /** What each player online has chosen. Not in here: they never chose, so the tags staff gave them show. */
    private final Map<UUID, List<String>> chosen = new ConcurrentHashMap<>();

    Tags(PHUWMCCore plugin, CosmeticsModule module) {
        this.plugin = plugin;
        this.module = module;
        this.collection = new TagCollection(plugin, module, this);
    }

    List<EventTag> events() {
        return events;
    }

    /** Every tag there is, and how to get the ones a player does not have. */
    public void openAll(Player p, int page) {
        collection.open(p, page);
    }

    void read(Cfg c) {
        most = c.integer("tags.most-at-once", 1, 5);
        events = EventTag.readAll(c);
    }

    List<Made> made() {
        return events.stream().map(EventTag::made).toList();
    }

    void loaded(UUID id, List<String> picks) {
        if (picks.isEmpty()) {
            chosen.remove(id);
        } else {
            chosen.put(id, List.copyOf(picks));
        }
    }

    void forget(UUID id) {
        chosen.remove(id);
    }

    // ---- Which ones show --------------------------------------------------------------------------

    /** The order in a row: a mastered game, having been there, one made in the Studio, then what staff gave (next to the rank). */
    static int place(String key) {
        return key.startsWith("mastery-") ? 0 : key.startsWith(EventTag.KEY) ? 1 : key.startsWith(SPECIAL) ? 3 : 2;
    }

    /** The first so many of these that the player has, in the order of the row. picks null: they never chose. */
    static List<String> shown(List<String> picks, List<String> special, java.util.function.Predicate<String> has, int most) {
        List<String> from = picks == null ? special.stream().map(s -> SPECIAL + s).toList() : picks.stream().filter(k -> k.startsWith(SPECIAL) ? special.contains(k.substring(SPECIAL.length())) : has.test(k)).toList();
        return from.stream().limit(most).sorted(Comparator.comparingInt(Tags::place)).toList();
    }

    List<String> special(UUID id) {
        var ranks = plugin.ranks();
        // (Not one that is no longer in ranks.yml: it would take a place and show nothing.)
        return ranks == null || !ranks.isEnabled() ? List.of() : ranks.tagsOf(id).stream().filter(ranks.tags()::containsKey).toList();
    }

    /** The keys of the tags this player shows. Any thread. */
    List<String> shown(UUID id) {
        return shown(chosen.get(id), special(id), key -> {
            Cosmetic c = module.settings().of(Kind.TAG).get(key);
            return c != null && !key.equals(NONE) && module.owns(id, c);
        }, most);
    }

    /** They show in front of a name. Any thread. */
    public List<Pictures.Part> parts(UUID id, PHUWMCCore.Tags where) {
        List<Pictures.Part> out = new ArrayList<>();
        // Over a head in a game only what staff gave shows, as it always has.
        boolean playing = where == PHUWMCCore.Tags.TEXT && plugin.minigames() != null && plugin.minigames().gameOf(id) != null;
        for (String key : shown(id)) {
            if (key.startsWith(SPECIAL)) {
                RankTag t = plugin.ranks().tags().get(key.substring(SPECIAL.length()));
                if (t != null) {
                    out.add(t.part());
                }
                continue;
            }
            Made m = module.settings().made(module.settings().of(Kind.TAG).get(key));
            if (m == null || playing || !(where == PHUWMCCore.Tags.TEXT ? m.overHead() : m.inChat())) {
                continue;
            }
            Pictures.Part look = look(id, key, m);
            // In the tab list only pictures, and only for who has the pack: it would be full of words.
            if (look != null && where != PHUWMCCore.Tags.TAB) {
                out.add(look);
            } else if (look != null && look.picture() != null) {
                out.add(new Pictures.Part(look.picture(), "", ""));
            }
        }
        return out;
    }

    // ---- Choosing ---------------------------------------------------------------------------------

    /** Shows a tag that isn't, or stops showing one that is. False when there is no room for it. */
    boolean toggle(UUID id, String key) {
        List<String> now = new ArrayList<>(shown(id));
        if (!now.remove(key)) {
            if (now.size() >= most) {
                return false;
            }
            now.add(key);
        }
        save(id, now);
        return true;
    }

    /** Just bought: it shows if there is room. */
    void bought(UUID id, String key) {
        if (!shown(id).contains(key)) {
            toggle(id, key);
        }
    }

    private void save(UUID id, List<String> keys) {
        List<String> rows = keys.isEmpty() ? List.of(NONE) : List.copyOf(keys);
        chosen.put(id, rows);
        Player p = plugin.getServer().getPlayer(id);
        if (p != null) {
            plugin.refreshNametag(p);
        }
        if (plugin.database() == null) {
            return;
        }
        String prefix = CosmeticsModule.chosenPrefix(Kind.TAG);
        plugin.database().transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward LIKE ?")) {
                s.setString(1, id.toString());
                s.setString(2, prefix + "%");
                s.executeUpdate();
            }
            for (String key : rows) {
                RewardFlags.claim(c, id, prefix + key);
            }
            return true;
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Cosmetics] Could not save the tags " + id + " shows: " + e);
            return false;
        });
    }

    // ---- Tags players earn by themselves ---------------------------------------------------------------

    /** Who online has which of these tags, and how many wins the champion has. */
    record Given(Map<UUID, Set<String>> have, Map<UUID, Long> best) {
    }

    /** Gives these tags to everyone who has earned them, online or not, and takes back what is lost. online: who is on now. */
    static Given give(Connection c, List<EventTag> events, Set<UUID> online, long now) throws SQLException {
        Map<UUID, Long> best = new java.util.HashMap<>();
        for (EventTag t : events) {
            if (t.first() > 0) {
                first(c, t);
            } else if (t.from() != null) {
                long[] days = t.window(now);
                try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO reward_flags(uuid, reward, time) SELECT uuid, ?, ? FROM players WHERE last_seen >= ? AND last_seen < ?")) {
                    s.setString(1, t.flag());
                    s.setLong(2, now);
                    s.setLong(3, days[0]);
                    s.setLong(4, days[1]);
                    s.executeUpdate();
                }
                for (UUID id : t.open(now) ? online : Set.<UUID>of()) {
                    RewardFlags.claim(c, id, t.flag());
                }
            } else if (t.streak() > 0) {
                // Someone who has not been on yet today still has theirs.
                String yesterday = java.time.LocalDate.ofInstant(java.time.Instant.ofEpochMilli(now), t.zone()).minusDays(1).toString();
                Set<UUID> who = new HashSet<>();
                try (PreparedStatement s = c.prepareStatement("SELECT uuid FROM login_streaks WHERE streak >= ? AND last_day >= ?")) {
                    s.setInt(1, t.streak());
                    s.setString(2, yesterday);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            who.add(UUID.fromString(rs.getString(1)));
                        }
                    }
                }
                only(c, t, who);
            } else if (t.champion() > 0) {
                Champion top = champion(c, t.champion(), now);
                only(c, t, top == null ? Set.of() : Set.of(top.id()));
                if (top != null) {
                    best.put(top.id(), top.wins());
                }
            }
        }
        for (EventTag t : events) {
            byHand(c, t);
        }
        Map<UUID, Set<String>> have = new java.util.HashMap<>();
        for (UUID id : online) {
            have.put(id, new HashSet<>());
            for (EventTag t : events) {
                if (RewardFlags.has(c, id, t.flag())) {
                    have.get(id).add(EventTag.KEY + t.id());
                }
            }
        }
        return new Given(have, best);
    }

    /**
     * What was decided for one player in the Studio counts more than the rule of a tag. "cosmetic-given:tag:event-og": they
     * have it; "cosmetic-taken:tag:event-og": they don't. The time of such a row is 0 when it changes nothing about how many
     * of the first players' places are taken (see the Studio's class Tagging).
     */
    static String mark(boolean given, EventTag t) {
        return (given ? "cosmetic-given:" : "cosmetic-taken:") + t.flag().substring("cosmetic:".length());
    }

    private static void byHand(Connection c, EventTag t) throws SQLException {
        for (String id : holders(c, mark(false, t))) {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward = ?")) {
                s.setString(1, id);
                s.setString(2, t.flag());
                s.executeUpdate();
            }
        }
        for (String id : holders(c, mark(true, t))) {
            RewardFlags.claim(c, UUID.fromString(id), t.flag());
        }
    }

    private static List<String> holders(Connection c, String flag) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT uuid FROM reward_flags WHERE reward = ?")) {
            s.setString(1, flag);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    /** Exactly these players have the tag. */
    private static void only(Connection c, EventTag t, Set<UUID> who) throws SQLException {
        for (String id : holders(c, t.flag())) {
            if (!who.contains(UUID.fromString(id))) {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward = ?")) {
                    s.setString(1, id);
                    s.setString(2, t.flag());
                    s.executeUpdate();
                }
            }
        }
        for (UUID id : who) {
            RewardFlags.claim(c, id, t.flag());
        }
    }

    /** The one player at the top of the leaderboard, and their wins. */
    record Champion(UUID id, long wins) {
    }

    /**
     * Who has the most wins in all games together, with at least so many: the same number and order as the leaderboards in
     * the game and on Discord (whole sessions, "party", are not counted twice). Level: who needed fewer games. Not someone
     * who is banned. Null: nobody yet.
     */
    static Champion champion(Connection c, int least, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT s.uuid, SUM(s.wins) AS w FROM minigame_stats s LEFT JOIN players p ON p.uuid = s.uuid WHERE s.game <> 'party' AND NOT EXISTS (SELECT 1 FROM punishments b"
                + " WHERE b.uuid = s.uuid AND b.type = 'ban' AND b.ended IS NULL AND (b.expires IS NULL OR b.expires > ?)) GROUP BY s.uuid HAVING SUM(s.wins) >= ? ORDER BY w DESC, SUM(s.played), MAX(p.name) LIMIT 1")) {
            s.setLong(1, now);
            s.setInt(2, least);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Champion(UUID.fromString(rs.getString(1)), rs.getLong(2)) : null;
            }
        }
    }

    /** Every minute: when someone else is at the top, the tag moves at once and not with the next round of all tags. */
    void watchChampion() {
        EventTag t = events.stream().filter(e -> e.champion() > 0).findFirst().orElse(null);
        if (t == null || plugin.database() == null || !plugin.database().isOpen()) {
            return;
        }
        plugin.database().transaction(c -> java.util.Optional.ofNullable(champion(c, t.champion(), System.currentTimeMillis()))).thenAccept(top -> plugin.sync(() -> {
            if (!best.keySet().equals(top.map(Champion::id).map(Set::of).orElse(Set.of()))) {
                giveNow();
            }
        }));
    }

    /**
     * The first so many players, in the order they first joined: the first thing the server wrote down about each. Never
     * more than that many, and who has it keeps it.
     */
    private static void first(Connection c, EventTag t) throws SQLException {
        int left = t.first();
        // Who was given it by hand takes nobody's place, and a place stays taken when it is taken from who earned it.
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM reward_flags f WHERE (f.reward = ? AND NOT EXISTS (SELECT 1 FROM reward_flags g WHERE g.uuid = f.uuid AND g.reward = ? AND g.time > 0))"
                + " OR (f.reward = ? AND f.time > 0)")) {
            s.setString(1, t.flag());
            s.setString(2, mark(true, t));
            s.setString(3, mark(false, t));
            try (ResultSet rs = s.executeQuery()) {
                left -= rs.next() ? rs.getInt(1) : 0;
            }
        }
        if (left <= 0) {
            return;
        }
        List<UUID> next = new ArrayList<>();
        // (Not counting these tags themselves: they are also given to people who are not online.)
        try (PreparedStatement s = c.prepareStatement("SELECT f.uuid, MIN(f.t) AS joined FROM (SELECT uuid, time AS t FROM reward_flags WHERE reward NOT LIKE 'cosmetic:tag:event-%'"
                + " UNION ALL SELECT uuid, last_seen AS t FROM players) f WHERE f.uuid NOT IN (SELECT uuid FROM reward_flags WHERE reward = ? OR reward = ?) GROUP BY f.uuid ORDER BY joined, f.uuid LIMIT ?")) {
            s.setString(1, t.flag());
            s.setString(2, mark(false, t));
            s.setInt(3, left);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    next.add(UUID.fromString(rs.getString(1)));
                }
            }
        }
        for (UUID id : next) {
            RewardFlags.claim(c, id, t.flag());
        }
    }

    /** Every few minutes, and a moment after someone joins. */
    public void giveNow() {
        List<EventTag> now = events;
        Set<UUID> online = new HashSet<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (module.isLoaded(p.getUniqueId())) {
                online.add(p.getUniqueId());
            }
        }
        if (now.isEmpty() || plugin.database() == null || !plugin.database().isOpen()) {
            return;
        }
        plugin.database().transaction(c -> give(c, now, online, System.currentTimeMillis())).whenComplete((given, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Cosmetics] Could not give the tags players earn: " + e.getMessage());
                return;
            }
            best.clear();
            given.best().forEach((id, wins) -> best.put(id, "#1 on the leaderboard: " + wins + " wins"));
            given.have().forEach((id, keys) -> {
                Player p = plugin.getServer().getPlayer(id);
                for (EventTag t : now) {
                    String key = EventTag.KEY + t.id();
                    Cosmetic c = p == null ? null : module.settings().of(Kind.TAG).get(key);
                    if (c == null || module.owns(id, c) == keys.contains(key)) {
                        continue;
                    }
                    if (keys.contains(key)) {
                        module.markOwned(id, c);
                        plugin.messages().send(p, "tags.earned", Placeholder.unparsed("name", c.name()), Placeholder.unparsed("about", t.champion() > 0 ? best.getOrDefault(id, t.about()) : t.about()));
                        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1f);
                    } else if (t.canBeLost()) {
                        module.lost(id, c);
                        plugin.messages().send(p, t.streak() > 0 ? "tags.lost-streak" : t.booster() ? "tags.lost-booster" : "tags.lost-champion", Placeholder.unparsed("name", c.name()));
                    }
                    plugin.refreshNametag(p);
                }
            });
        }));
    }

    /** The champion, with "#1 on the leaderboard: 42 wins". */
    private final Map<UUID, String> best = new ConcurrentHashMap<>();

    private EventTag event(String key) {
        return key.startsWith(EventTag.KEY) ? events.stream().filter(t -> key.equals(EventTag.KEY + t.id())).findFirst().orElse(null) : null;
    }

    /** How a tag looks on this player: a mastery tag has the colour of their level, and the champion's says how many wins. Null: not at all. */
    private Pictures.Part look(UUID id, String key, Made m) {
        if (key.startsWith("mastery-")) {
            return plugin.mastery() == null ? null : plugin.mastery().part(id, key.substring("mastery-".length()));
        }
        EventTag t = event(key);
        Pictures.Part p = m.part();
        return t != null && t.champion() > 0 && best.containsKey(id) ? new Pictures.Part(p.picture(), p.words(), "<" + t.colour() + ">" + Text.escape(t.name()) + "</" + t.colour() + "><newline><gray>" + Text.escape(best.get(id))) : p;
    }

    // ---- The menu -----------------------------------------------------------------------------------

    /** Whether there is anything to see in the menu: tags the player has, or can buy. */
    boolean any(UUID id) {
        return !special(id).isEmpty() || module.settings().of(Kind.TAG).values().stream().anyMatch(c -> !c.key().equals(NONE) && (!module.settings().giftOnly(c) || module.owns(id, c)));
    }

    void open(Player p, int page) {
        UUID id = p.getUniqueId();
        List<String> showing = shown(id);
        List<String> special = special(id);
        List<Cosmetic> mine = module.settings().of(Kind.TAG).values().stream().filter(c -> !c.key().equals(NONE) && module.owns(id, c))
                .sorted(Comparator.comparingInt(c -> place(c.key()))).toList();
        List<Cosmetic> shop = module.settings().of(Kind.TAG).values().stream().filter(c -> !c.key().equals(NONE) && !module.owns(id, c) && !module.settings().giftOnly(c)).toList();
        int all = special.size() + mine.size() + shop.size(), pages = Math.max(1, (all + INSIDE.length - 1) / INSIDE.length), pg = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(p, 6, Text.parse("<primary>Tags" + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        String name = plugin.nameColor(plugin.rankOf(id)).wrap(Text.escape(p.getName()));
        menu.set(48, Items.item(Material.NAME_TAG, "<primary><bold>" + showing.size() + " of " + most + " shown", List.of("<white>" + plugin.tagRow(id, PHUWMCCore.Tags.CHAT, true) + name, "",
                "<gray>Up to " + most + " stand in front of your rank.", "<gray>You keep the others, and what they allow."), TagResolver.empty()), (who, click) -> { });
        int at = 0;
        for (String tag : special) {
            RankTag t = plugin.ranks().tags().get(tag);
            if (t != null) {
                put(menu, at++ - pg * INSIDE.length, SPECIAL + tag, Text.escape(t.name()), Material.NAME_TAG, t.display(), List.of("<dark_gray>Special", "<gray>Given by staff. What it allows works", "<gray>whether you show it or not."), showing, pg);
            }
        }
        for (Cosmetic c : mine) {
            Made m = module.settings().made(c);
            Pictures.Part look = m == null ? null : look(id, c.key(), m);
            EventTag t = event(c.key());
            List<String> about = new ArrayList<>();
            if (c.key().startsWith("mastery-") || t != null && !t.group().isEmpty()) {
                about.add("<dark_gray>" + Text.escape(t == null ? "Mastery" : t.group()));
            }
            c.description().forEach(l -> about.add("<gray>" + Text.escape(l)));
            if (t != null && t.champion() > 0 && best.containsKey(id)) {
                about.add("<white>" + Text.escape(best.get(id)));
            }
            if (c.key().startsWith("mastery-")) {
                about.add("<gray>Its colour changes as you level up: /mastery");
            }
            put(menu, at++ - pg * INSIDE.length, c.key(), Text.escape(c.name()), c.icon(), look == null ? "" : Pictures.row(List.of(look), false), about, showing, pg);
        }
        for (Cosmetic c : shop) {
            int slot = at++ - pg * INSIDE.length;
            if (slot < 0 || slot >= INSIDE.length) {
                continue;
            }
            Made m = module.settings().made(c);
            List<String> lore = new ArrayList<>();
            lore.add("<white>" + (m == null ? "" : Text.serialize(m.shown())));
            c.description().forEach(l -> lore.add("<gray>" + Text.escape(l)));
            lore.add("");
            lore.add("<gray>Costs <gold>" + (plugin.economy() != null ? plugin.economy().amount(c.price()) : c.price() + " coins"));
            lore.add("<highlight>» Click to buy it");
            menu.set(INSIDE[slot], Items.item(c.icon(), "<gray><bold>" + Text.escape(c.name()), lore, TagResolver.empty()), (who, click) -> module.pick(who, c));
        }
        if (all == 0) {
            menu.set(22, Items.item(Material.GRAY_DYE, "<gray><bold>No tags yet", List.of("<gray>The collection below shows how to get one."), TagResolver.empty()), (who, click) -> { });
        }
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> open(who, pg - 1));
        }
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> module.openMain(who));
        menu.set(50, Items.item(Material.BOOKSHELF, "<yellow><bold>Collection", List.of("<gray>Every tag, and how to get it.", "", "<highlight>» Click to open"), TagResolver.empty()), (who, click) -> openAll(who, 0));
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of(), TagResolver.empty()), (who, click) -> open(who, pg + 1));
        }
        module.tabs(menu, p, Kind.TAG);
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private void put(Menu menu, int slot, String key, String name, Material icon, String look, List<String> about, List<String> showing, int page) {
        if (slot < 0 || slot >= INSIDE.length) {
            return;
        }
        boolean on = showing.contains(key);
        List<String> lore = new ArrayList<>();
        lore.add("<white>" + look);
        lore.addAll(about);
        lore.add("");
        lore.add(on ? "<green>✔ Shown <gray>(click to take it off)" : "<highlight>» Click to show it");
        ItemStack item = Items.item(icon, (on ? "<green><bold>" : "<white><bold>") + name, lore, TagResolver.empty());
        item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, on);
        menu.set(INSIDE[slot], item, (who, click) -> {
            click(who, key, on);
            open(who, page);
        });
    }

    /** A click on a tag the player has: shows it or takes it off. */
    void click(Player who, String key, boolean on) {
        if (toggle(who.getUniqueId(), key)) {
            who.playSound(who.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, on ? 0.9f : 1.3f);
        } else {
            plugin.messages().send(who, "tags.full", Placeholder.unparsed("most", String.valueOf(most)));
            who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
        }
    }
}
