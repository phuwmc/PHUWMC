package com.phuwmc.core.casino;

import com.phuwmc.core.core.Cfg;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** casino.yml. */
record CasinoSettings(String menuTitle, String spinTitle, double winChance, List<Bet> bets, List<Symbol> symbols,
                      SlotSpin.Timing timing, boolean sounds, double cooldownSeconds, boolean announce, long announceFrom,
                      String readyText, boolean winEffects, boolean loseSound, Claw claw) {

    /** /claw: a star for a random cosmetic the player doesn't have. */
    record Claw(boolean enabled, String title, int cost, int durationTicks, int fastStep, int slowStep, boolean announce) {
    }

    /** A bet button: how many coins, and its picture (a PHUWMC Icon, or the Minecraft item without the pack). */
    record Bet(String id, long amount, String icon, Material item, String name) {
    }

    /** A reel symbol. */
    record Symbol(String icon, Material item) {
    }

    static CasinoSettings from(Cfg c) {
        return from(c, m -> m.isItem() && !m.isAir());
    }

    static CasinoSettings from(Cfg c, Predicate<Material> isItem) {
        double chance = c.decimal("win-chance", 0, 1);
        List<Bet> bets = new ArrayList<>();
        ConfigurationSection section = c.section("bets");
        if (section == null) {
            section = c.bundled().getConfigurationSection("bets");
        }
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(key);
                if (s == null) {
                    c.warn("bets." + key + " should be a section with an amount. Skipped.");
                    continue;
                }
                long amount = s.getLong("amount", 0);
                if (amount <= 0) {
                    c.warn("bets." + key + ".amount must be more than 0. Skipped.");
                    continue;
                }
                bets.add(new Bet(key.toLowerCase(Locale.ROOT), amount, s.getString("icon", "coin_gold"),
                        item(c, "bets." + key + ".item", s.getString("item", "GOLD_NUGGET"), isItem),
                        s.getString("name", "<gold><bold>" + amount + " coins")));
            }
        }
        if (bets.size() > 7) {
            c.warn("bets: at most 7 fit in the menu. Only the first 7 are used.");
            bets = new ArrayList<>(bets.subList(0, 7));
        }
        List<Symbol> symbols = new ArrayList<>();
        List<?> list = c.user().isList("symbols") ? c.user().getList("symbols") : c.bundled().getList("symbols");
        if (list != null) {
            int i = 0;
            for (Object o : list) {
                i++;
                if (o instanceof Map<?, ?> m) {
                    Object icon = m.get("icon"), item = m.get("item");
                    symbols.add(new Symbol(icon == null ? "coin_gold" : icon.toString(),
                            item(c, "symbols #" + i + " item", item == null ? "GOLD_NUGGET" : item.toString(), isItem)));
                } else {
                    c.warn("symbols #" + i + " should have an icon and an item. Skipped.");
                }
            }
        }
        if (symbols.size() < 2) {
            c.warn("symbols: a slot machine needs at least 2 symbols. Using gold coins and gold bars.");
            symbols = List.of(new Symbol("coin_gold", Material.GOLD_NUGGET), new Symbol("gold_bar", Material.GOLD_INGOT));
        }
        int perSecond = 20;
        SlotSpin.Timing timing = new SlotSpin.Timing(
                (int) Math.round(c.decimal("animation.first-reel-seconds", 0.5, 20) * perSecond),
                (int) Math.round(c.decimal("animation.next-reel-seconds", 0, 10) * perSecond),
                c.integer("animation.fastest-step-ticks", 1, 20),
                c.integer("animation.slowest-step-ticks", 1, 40));
        return new CasinoSettings(c.string("menu-title"), c.string("spin-title"), chance, List.copyOf(bets), List.copyOf(symbols), timing,
                c.bool("animation.sounds"), c.decimal("cooldown-seconds", 0, 86400), c.bool("announce.enabled"),
                (long) c.integer("announce.from", 0, Integer.MAX_VALUE), c.string("cooldown-ready"),
                c.bool("effects.win"), c.bool("effects.lose-sound"),
                new Claw(c.bool("claw.enabled"), c.string("claw.title"), c.integer("claw.cost", 1, 1000),
                        (int) Math.round(c.decimal("claw.spin-seconds", 1, 20) * 20), c.integer("claw.fastest-step-ticks", 1, 20),
                        c.integer("claw.slowest-step-ticks", 1, 40), c.bool("claw.announce")));
    }

    private static Material item(Cfg c, String where, String name, Predicate<Material> isItem) {
        Material m = Material.matchMaterial(name == null ? "" : name.trim());
        if (m == null || !isItem.test(m)) {
            c.warn(where + ": \"" + name + "\" is not an item. Using GOLD_NUGGET.");
            return Material.GOLD_NUGGET;
        }
        return m;
    }

    Bet bet(String id) {
        for (Bet b : bets) {
            if (b.id().equals(id)) {
                return b;
            }
        }
        return null;
    }
}
