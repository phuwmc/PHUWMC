package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Pictures;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Cosmetic;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import com.phuwmc.core.mastery.MasteryModule;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The tag collection (/collection): every tag there is, which ones the player has, and how to get the others. A tag made
 * in the Studio that is only given stays hidden from who does not have it, as in the shop.
 */
final class TagCollection {

    /** The inside of a six-row menu: four rows of seven. */
    private static final int[] INSIDE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    private static final long COUNT_AGAIN = 60_000;

    /** One tag. look: as it stands before a name. how: lines on getting it, for who does not have it. */
    private record Entry(String key, String name, Material icon, String look, String group, List<String> about, List<String> how, boolean has, Cosmetic buy) {
    }

    private final PHUWMCCore plugin;
    private final CosmeticsModule module;
    private final Tags tags;
    /** How many players have each tag. */
    private volatile Map<String, Integer> owners = Map.of();
    private volatile long counted;

    TagCollection(PHUWMCCore plugin, CosmeticsModule module, Tags tags) {
        this.plugin = plugin;
        this.module = module;
        this.tags = tags;
    }

    void open(Player p, int page) {
        if (System.currentTimeMillis() - counted < COUNT_AGAIN || plugin.database() == null || !plugin.database().isOpen()) {
            show(p, page);
            return;
        }
        plugin.database().query(c -> {
            Map<String, Integer> out = new HashMap<>();
            try (PreparedStatement s = c.prepareStatement("SELECT reward, COUNT(*) FROM reward_flags WHERE reward LIKE 'cosmetic:tag:%' GROUP BY reward"); ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1).substring("cosmetic:tag:".length()), rs.getInt(2));
                }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT tags FROM player_ranks WHERE tags IS NOT NULL"); ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    for (String t : rs.getString(1).split(",")) {
                        out.merge(Tags.SPECIAL + t.strip(), 1, Integer::sum);
                    }
                }
            }
            return out;
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e == null) {
                owners = r;
                counted = System.currentTimeMillis();
            }
            if (p.isOnline() && module.isEnabled()) {
                show(p, page);
            }
        }));
    }

    private List<Entry> all(Player p) {
        UUID id = p.getUniqueId();
        List<Entry> out = new ArrayList<>();
        Map<String, Cosmetic> known = module.settings().of(Kind.TAG);
        long now = System.currentTimeMillis();
        for (EventTag t : tags.events()) {
            String key = EventTag.KEY + t.id();
            Cosmetic c = known.get(key);
            if (c == null) {
                continue;
            }
            List<String> how = new ArrayList<>(List.of("<gray>" + Text.escape(t.when(now))));
            if (t.streak() > 0 && plugin.quests() != null && plugin.quests().isEnabled()) {
                int days = Math.min(t.streak(), plugin.quests().streakOf(id));
                how.add(bar(days, t.streak()) + " <white>" + days + "<gray>/" + t.streak());
            } else if (t.from() != null) {
                how.add(t.open(now) ? "<green>Can be earned now" : t.over(now) ? "<red>Can't be earned any more" : "<gray>Not right now");
            }
            Made m = module.settings().made(c);
            out.add(new Entry(key, c.name(), c.icon(), Pictures.row(List.of(m.part()), false), t.group(), c.description(), how, module.owns(id, c), null));
        }
        if (plugin.ranks() != null && plugin.ranks().isEnabled()) {
            List<String> mine = tags.special(id);
            plugin.ranks().tags().forEach((tag, t) -> out.add(new Entry(Tags.SPECIAL + tag, t.name(), Material.NAME_TAG, t.display(), "Special", List.of(), List.of("<gray>Given by staff"), mine.contains(tag), null)));
        }
        for (Cosmetic c : known.values()) {
            Made m = module.settings().made(c);
            if (!c.key().startsWith("made-") || m == null || m.giftOnly() && !module.owns(id, c)) {
                continue;
            }
            out.add(new Entry(c.key(), c.name(), c.icon(), Text.serialize(m.shown()), "", c.description(),
                    List.of("<gray>Costs <gold>" + (plugin.economy() != null ? plugin.economy().amount(c.price()) : c.price() + " coins")), module.owns(id, c), c));
        }
        MasteryModule mastery = plugin.mastery();
        if (mastery != null && mastery.isEnabled()) {
            for (MasteryModule.Progress g : mastery.progress(id)) {
                Cosmetic c = known.get("mastery-" + g.game());
                if (c == null) {
                    continue;
                }
                List<String> how = new ArrayList<>(List.of("<gray>Level <white>" + g.level() + "<gray> of " + g.top()));
                if (g.need() > 0) {
                    how.add(bar(g.points(), g.need()) + " <white>" + g.points() + "<gray>/" + g.need());
                    how.add("<gray>Next: " + g.next());
                }
                out.add(new Entry(c.key(), g.name() + " mastery", c.icon(), g.look(), "Mastery", List.of(), how, module.owns(id, c), null));
            }
        }
        return out;
    }

    private void show(Player p, int page) {
        List<Entry> all = all(p);
        List<String> showing = tags.shown(p.getUniqueId());
        int have = (int) all.stream().filter(Entry::has).count(), pages = Math.max(1, (all.size() + INSIDE.length - 1) / INSIDE.length), pg = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(p, 6, Text.parse("<primary>Tag collection" + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        menu.set(4, Items.item(Material.BOOKSHELF, "<primary><bold>" + have + " of " + all.size() + " collected", List.of(bar(have, all.size()), "", "<gray>Point at a tag to see how to get it."), TagResolver.empty()), (who, click) -> { });
        for (int i = 0; i < INSIDE.length && pg * INSIDE.length + i < all.size(); i++) {
            Entry t = all.get(pg * INSIDE.length + i);
            boolean on = showing.contains(t.key());
            List<String> lore = new ArrayList<>();
            lore.add("<white>" + t.look());
            if (!t.group().isEmpty()) {
                lore.add("<dark_gray>" + Text.escape(t.group()));
            }
            t.about().forEach(l -> lore.add("<gray>" + Text.escape(l)));
            // A mastery tag goes on growing after it is there.
            if (!t.has() || t.group().equals("Mastery")) {
                lore.add("");
                lore.addAll(t.how());
            }
            int n = owners.getOrDefault(t.key(), 0);
            lore.add("");
            lore.add(n == 0 ? "<dark_gray>Nobody has it yet" : "<dark_gray>" + n + (n == 1 ? " player has it" : " players have it"));
            lore.add(!t.has() ? t.buy() != null ? "<highlight>» Click to buy it" : "<gray>Not collected yet" : on ? "<green>✔ Shown <gray>(click to take it off)" : "<green>✔ Yours</green> <highlight>» Click to show it");
            ItemStack item = Items.item(t.has() ? t.icon() : Material.GRAY_DYE, (t.has() ? "<green><bold>" : "<gray><bold>") + Text.escape(t.name()), lore, TagResolver.empty());
            item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, on);
            menu.set(INSIDE[i], item, (who, click) -> {
                if (t.has()) {
                    tags.click(who, t.key(), on);
                    show(who, pg);
                } else if (t.buy() != null) {
                    module.pick(who, t.buy());
                } else {
                    who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
                }
            });
        }
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> show(who, pg - 1));
        }
        menu.set(49, Items.item(Material.NAME_TAG, "<yellow><bold>Your tags", List.of("<gray>Choose which ones show.", "", "<highlight>» Click to open"), TagResolver.empty()), (who, click) -> tags.open(who, 0));
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of(), TagResolver.empty()), (who, click) -> show(who, pg + 1));
        }
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private static String bar(int have, int need) {
        int full = need <= 0 ? 10 : Math.max(0, Math.min(10, have * 10 / need));
        return "<green>" + "■".repeat(full) + "<dark_gray>" + "■".repeat(10 - full);
    }
}
