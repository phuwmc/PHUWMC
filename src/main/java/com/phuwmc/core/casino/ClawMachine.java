package com.phuwmc.core.casino;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.cosmetics.CosmeticsModule;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Cosmetic;
import com.phuwmc.core.minigames.MinigamesModule;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /claw: a player spends a star (won in Party Games) to grab a cosmetic they don't have yet.
 * <p>
 * The prize is picked on the server from the cosmetics the player doesn't own, and the star and
 * the cosmetic change hands in one database transaction before anything moves. Then a belt of
 * cosmetics rolls past under the claw, slows down and stops with the prize beneath it. Closing
 * the menu or leaving during the roll changes nothing.
 */
final class ClawMachine {

    static final int STATUS = 4, CLAW = 13, PRIZE = 22, MARK = 31, AGAIN = 38, PULL = 40, CLOSE = 42;
    static final int[] BELT = {18, 19, 20, 21, 22, 23, 24, 25, 26};

    /** A grab being shown. The star and the cosmetic are already settled. */
    private static final class Grab {
        final UUID player;
        final String name;
        final Cosmetic prize;
        final List<Cosmetic> strip;
        final int[] steps;
        final Menu menu;
        int tick;
        int shown = -1;
        boolean done;

        Grab(UUID player, String name, Cosmetic prize, List<Cosmetic> strip, int[] steps, Menu menu) {
            this.player = player;
            this.name = name;
            this.prize = prize;
            this.strip = strip;
            this.steps = steps;
            this.menu = menu;
        }
    }

    private final PHUWMCCore plugin;
    private final CasinoModule casino;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Grab> grabs = new ConcurrentHashMap<>();

    ClawMachine(PHUWMCCore plugin, CasinoModule casino) {
        this.plugin = plugin;
        this.casino = casino;
    }

    private CasinoSettings.Claw settings() {
        return casino.settings().claw();
    }

    private CosmeticsModule cosmetics() {
        CosmeticsModule c = plugin.cosmetics();
        return c != null && c.isEnabled() ? c : null;
    }

    private MinigamesModule minigames() {
        MinigamesModule m = plugin.minigames();
        return m != null && m.isEnabled() ? m : null;
    }

    void clear() {
        grabs.clear();
    }

    /** /claw: only for players with a star, and with something left to win. */
    void open(Player p) {
        if (!settings().enabled() || cosmetics() == null || minigames() == null || plugin.database() == null) {
            plugin.messages().send(p, "claw.closed");
            return;
        }
        UUID id = p.getUniqueId();
        Grab going = grabs.get(id);
        if (going != null && !going.done) {
            going.menu.open(p);
            return;
        }
        // Read straight from the database: the counts kept for the sidebar may not be loaded yet.
        plugin.database().query(c -> stars(c, id)).whenComplete((stars, e) -> plugin.sync(() -> {
            if (!p.isOnline()) {
                return;
            }
            if (e != null) {
                plugin.messages().send(p, "claw.failed");
                return;
            }
            int cost = settings().cost();
            if (stars < cost) {
                plugin.messages().send(p, "claw.no-stars", Placeholder.unparsed("cost", String.valueOf(cost)),
                        Placeholder.unparsed("have", String.valueOf(stars)), Placeholder.unparsed("more", String.valueOf(cost - stars)));
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
                return;
            }
            if (cosmetics().notOwned(id).isEmpty()) {
                plugin.messages().send(p, "claw.own-everything");
                return;
            }
            Menu menu = machine(p, stars);
            menu.open(p);
            p.playSound(p.getLocation(), "minecraft:ui.loom.select_pattern", 1f, 1f);
        }));
    }

    static int stars(java.sql.Connection c, UUID id) throws java.sql.SQLException {
        try (var st = c.prepareStatement("SELECT captures FROM minigame_stats WHERE uuid = ? AND game = ?")) {
            st.setString(1, id.toString());
            st.setString(2, "party");
            try (var rs = st.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private ItemStack prizeItem(Player viewer, Cosmetic c, boolean glint, List<String> lore) {
        ItemStack stack = Items.item(c.icon(), "<gold><bold>" + Text.escape(c.name()), lore, plugin.packLoaded(viewer), TagResolver.empty());
        if (glint) {
            try {
                stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            } catch (RuntimeException ignored) {
                // No glint.
            }
        }
        return stack;
    }

    /**
     * Every prize the claw can give, like a crate's preview: the ones this player still could win,
     * and the ones they already have (never won twice). 45 a page.
     */
    void prizes(Player p, int page) {
        CosmeticsModule cos = cosmetics();
        if (cos == null) {
            plugin.messages().send(p, "claw.closed");
            return;
        }
        List<Cosmetic> all = cos.prizes();
        java.util.Set<String> open = new java.util.HashSet<>();
        cos.notOwned(p.getUniqueId()).forEach(c -> open.add(c.kind() + ":" + c.key()));
        int pages = Math.max(1, (all.size() + 44) / 45);
        int pg = Math.max(0, Math.min(pages - 1, page));
        Menu menu = new Menu(p, 6, Text.parse(settings().title() + " <dark_gray>· Prizes" + (pages > 1 ? " (" + (pg + 1) + "/" + pages + ")" : "")));
        for (int i = 0; i < 45 && pg * 45 + i < all.size(); i++) {
            Cosmetic c = all.get(pg * 45 + i);
            boolean can = open.contains(c.kind() + ":" + c.key());
            menu.set(i, prizeItem(p, c, false, List.of("<gray>" + CosmeticsModule.kindName(c.kind()), "",
                    can ? "<yellow>Can be won" : "<green>✔ You have this")), null);
        }
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> prizes(who, pg - 1));
        }
        menu.set(49, casino.iconItem(p, "star_gold", Material.NETHER_STAR, false, "<yellow><bold>Grab one",
                List.of("<gray>Costs <yellow>" + settings().cost() + " ★", "<gray>You can still win <white>" + open.size(), "",
                        "<yellow>» Click to open The Claw"), TagResolver.empty()), (who, click) -> open(who));
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of(), TagResolver.empty()), (who, click) -> prizes(who, pg + 1));
        }
        menu.fill(Items.filler(Material.BLACK_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private ItemStack beltItem(Player viewer, Cosmetic c) {
        return prizeItem(viewer, c, true, List.of("<gray>" + CosmeticsModule.kindName(c.kind())));
    }

    /** The machine before a grab: a belt of prizes, the claw, and the button. */
    private Menu machine(Player p, int stars) {
        Menu menu = new Menu(p, 5, Text.parse(settings().title()));
        List<Cosmetic> all = cosmetics().prizes();
        for (int i = 0; i < BELT.length && !all.isEmpty(); i++) {
            menu.set(BELT[i], beltItem(p, all.get(random.nextInt(all.size()))), null);
        }
        decorate(p, menu, stars);
        menu.set(PULL, pullButton(p, stars), (who, click) -> pull(who, menu));
        menu.fill(Items.filler(Material.BLACK_STAINED_GLASS_PANE));
        return menu;
    }

    private void decorate(Player p, Menu menu, int stars) {
        int left = cosmetics() == null ? 0 : cosmetics().notOwned(p.getUniqueId()).size();
        menu.set(STATUS, casino.iconItem(p, "star_gold", Material.NETHER_STAR, true, "<yellow><bold>Your stars: " + stars,
                List.of("<gray>Each grab costs <yellow>" + settings().cost() + " ★</yellow>.", "<gray>Prizes you don't have yet: <white>" + left,
                        "<gray>You never win one you already own."), TagResolver.empty()), null);
        menu.set(CLAW, casino.iconItem(p, "claw", Material.HOPPER, false, "<gold><bold>The Claw", List.of("<gray>It grabs whatever stops below."),
                TagResolver.empty()), null);
        menu.set(MARK, casino.iconItem(p, "arrow_up", Material.SPECTRAL_ARROW, false, "<gold>Your prize stops here", List.of(),
                TagResolver.empty()), null);
        if (!menu.themed()) {
            for (int slot : new int[]{9, 10, 11, 12, 14, 15, 16, 17, 27, 28, 29, 30, 32, 33, 34, 35}) {
                menu.set(slot, Items.filler(Material.YELLOW_STAINED_GLASS_PANE), null);
            }
        }
    }

    private ItemStack pullButton(Player p, int stars) {
        int cost = settings().cost();
        return casino.iconItem(p, "star_gold", Material.NETHER_STAR, stars >= cost, "<green><bold>Grab a prize",
                List.of("<gray>Costs <yellow>" + cost + " ★", "", stars >= cost ? "<yellow>» Click to grab" : "<red>You need a star."),
                TagResolver.empty());
    }

    /** A click on Grab. Everything is decided and settled here, on the server. */
    private void pull(Player p, Menu menu) {
        CosmeticsModule cos = cosmetics();
        MinigamesModule mg = minigames();
        if (cos == null || mg == null || plugin.database() == null || !settings().enabled()) {
            plugin.messages().send(p, "claw.closed");
            return;
        }
        UUID id = p.getUniqueId();
        if (!casino.claimBusy(id)) {
            plugin.messages().send(p, "casino.busy");
            return;
        }
        List<Cosmetic> options = cos.notOwned(id);
        if (options.isEmpty()) {
            casino.releaseBusy(id);
            plugin.messages().send(p, "claw.own-everything");
            return;
        }
        Cosmetic prize = options.get(random.nextInt(options.size()));
        int cost = settings().cost();
        String flag = CosmeticsModule.ownedFlag(prize);
        String name = p.getName();
        plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("UPDATE minigame_stats SET captures = captures - ? WHERE uuid = ? AND game = ? AND captures >= ?")) {
                st.setInt(1, cost);
                st.setString(2, id.toString());
                st.setString(3, "party");
                st.setInt(4, cost);
                if (st.executeUpdate() != 1) {
                    throw new IllegalStateException("no-stars");
                }
            }
            if (!RewardFlags.claim(c, id, flag)) {
                throw new IllegalStateException("owned");
            }
            return stars(c, id);
        }).whenComplete((left, error) -> plugin.sync(() -> {
            if (error != null) {
                casino.releaseBusy(id);
                String why = String.valueOf(error.getCause() != null ? error.getCause().getMessage() : error.getMessage());
                if (why.contains("no-stars")) {
                    plugin.messages().send(p, "claw.no-stars", Placeholder.unparsed("cost", String.valueOf(cost)));
                } else if (why.contains("owned")) {
                    cos.markOwned(id, prize);
                    plugin.messages().send(p, "claw.try-again");
                } else {
                    plugin.getLogger().warning("[Claw] A grab by " + name + " could not be settled: " + error);
                    plugin.messages().send(p, "claw.failed");
                }
                return;
            }
            cos.markOwned(id, prize);
            mg.refreshStars(id);
            plugin.getLogger().info("[Claw] " + name + " spent " + cost + " star(s) and won " + prize.kind().id + " " + prize.key() + ".");
            start(p, menu, prize, left);
        }));
    }

    private void start(Player p, Menu menu, Cosmetic prize, int starsLeft) {
        CasinoSettings.Claw s = settings();
        int[] steps = SlotSpin.stepTicks(s.durationTicks(), s.fastStep(), s.slowStep());
        int n = steps.length;
        List<Cosmetic> all = cosmetics().prizes();
        List<Cosmetic> strip = new ArrayList<>(n + BELT.length);
        for (int i = 0; i < n + BELT.length; i++) {
            Cosmetic c = all.get(random.nextInt(all.size()));
            if (all.size() > 1 && i > 0 && c.equals(strip.get(i - 1))) {
                c = all.get(random.nextInt(all.size()));
            }
            strip.add(c);
        }
        int center = n + BELT.length / 2;
        strip.set(center, prize);
        for (int k : new int[]{center - 1, center + 1}) {
            for (int tries = 0; tries < 10 && all.size() > 1 && strip.get(k).equals(prize); tries++) {
                strip.set(k, all.get(random.nextInt(all.size())));
            }
        }
        Grab g = new Grab(p.getUniqueId(), p.getName(), prize, strip, steps, menu);
        grabs.put(g.player, g);
        menu.set(PULL, casino.iconItem(p, "claw", Material.HOPPER, false, "<yellow><bold>Grabbing...", List.of(), TagResolver.empty()), null);
        menu.set(STATUS, casino.iconItem(p, "star_gold", Material.NETHER_STAR, true, "<yellow><bold>Your stars: " + starsLeft,
                List.of("<gray>The claw is choosing..."), TagResolver.empty()), null);
        draw(g, p);
        if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() != menu) {
            menu.open(p);
        }
    }

    private int stepsDone(Grab g) {
        int k = 0;
        while (k < g.steps.length && g.steps[k] <= g.tick) {
            k++;
        }
        return k;
    }

    private void draw(Grab g, Player viewer) {
        int s = stepsDone(g);
        if (s == g.shown) {
            return;
        }
        g.shown = s;
        for (int i = 0; i < BELT.length; i++) {
            g.menu.item(BELT[i], beltItem(viewer, g.strip.get(s + i)));
        }
    }

    /** Every tick, from the casino's ticker. */
    void tick() {
        if (grabs.isEmpty()) {
            return;
        }
        for (Grab g : new ArrayList<>(grabs.values())) {
            if (g.done) {
                continue;
            }
            Player p = plugin.getServer().getPlayer(g.player);
            g.tick++;
            int before = g.shown;
            if (p != null && p.isOnline()) {
                draw(g, p);
                if (before != g.shown && casino.settings().sounds() && p.getOpenInventory().getTopInventory().getHolder() == g.menu) {
                    float progress = g.shown / (float) Math.max(1, g.steps.length);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.35f, 1.8f - progress * 0.8f);
                }
            }
            if (g.tick >= g.steps[g.steps.length - 1] + 10) {
                finish(g, p);
            }
        }
    }

    private void finish(Grab g, Player p) {
        g.done = true;
        grabs.remove(g.player);
        casino.releaseBusy(g.player);
        String what = CosmeticsModule.kindName(g.prize.kind()) + ": " + g.prize.name();
        if (settings().announce()) {
            for (Player o : plugin.getServer().getOnlinePlayers()) {
                plugin.messages().send(o, "claw.announce", Placeholder.unparsed("player", g.name), Placeholder.unparsed("prize", what));
            }
            plugin.messages().send(plugin.getServer().getConsoleSender(), "claw.announce", Placeholder.unparsed("player", g.name),
                    Placeholder.unparsed("prize", what));
        }
        if (p == null || !p.isOnline()) {
            return;
        }
        plugin.messages().send(p, "claw.won", Placeholder.unparsed("prize", what));
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_CHAIN, 1f, 0.8f);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.3f);
        Menu m = g.menu;
        m.set(PRIZE, prizeItem(p, g.prize, true, List.of("<gray>" + CosmeticsModule.kindName(g.prize.kind()), "", "<green>It's yours!")), null);
        m.set(STATUS, prizeItem(p, g.prize, true, List.of("<green><bold>You won it!", "<gray>" + CosmeticsModule.kindName(g.prize.kind()),
                "<gray>Pick it in <white>/cosmetics</white>.")), null);
        UUID id = g.player;
        plugin.database().query(c -> stars(c, id)).whenComplete((stars, e) -> plugin.sync(() -> {
            if (!p.isOnline()) {
                return;
            }
            int have = e == null ? 0 : stars;
            boolean more = have >= settings().cost() && cosmetics() != null && !cosmetics().notOwned(id).isEmpty();
            m.set(AGAIN, more ? pullButton(p, have) : casino.iconItem(p, "star_gold", Material.NETHER_STAR, false, "<gray>No more grabs",
                    List.of(have < settings().cost() ? "<gray>Win a Party Games game for a star." : "<gray>You own every prize!"), TagResolver.empty()),
                    more ? (who, click) -> {
                        Menu fresh = machine(who, have);
                        fresh.open(who);
                        pull(who, fresh);
                    } : null);
            m.set(PULL, casino.iconItem(p, "cosmetics", Material.ARMOR_STAND, false, "<yellow>My cosmetics", List.of("<gray>Pick what you use."),
                    TagResolver.empty()), (who, click) -> {
                CosmeticsModule cos = cosmetics();
                if (cos != null) {
                    cos.openMain(who);
                }
            });
            m.set(CLOSE, casino.iconItem(p, "close", Material.BARRIER, false, "<red>Close", List.of(), TagResolver.empty()),
                    (who, click) -> who.closeInventory());
        }));
    }
}
