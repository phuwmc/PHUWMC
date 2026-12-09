package com.phuwmc.core.minigames.pillars;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * What the item timer hands out (pillars.yml "loot"). Categories have a weight; a category
 * is picked by weight, then one of its entries by the entry's own weight. An entry is
 * "ITEM", "ITEM 4" or "ITEM 2-6", optionally followed by "weight=3". The entry ANY means any
 * item in the game that isn't banned, which is the classic Pillars of Fortune surprise.
 * Item names are checked by the caller (this class doesn't touch the server).
 */
public final class LootTable {

    public record Entry(String item, int min, int max, int weight) {
    }

    public record Category(String name, int weight, List<Entry> entries) {
    }

    public record Roll(String category, String item, int amount) {
    }

    private final List<Category> categories;
    private final int total;

    public LootTable(List<Category> categories) {
        List<Category> usable = new ArrayList<>();
        int sum = 0;
        for (Category c : categories) {
            if (c.weight() > 0 && !c.entries().isEmpty()) {
                usable.add(c);
                sum += c.weight();
            }
        }
        this.categories = List.copyOf(usable);
        this.total = sum;
    }

    public List<Category> categories() {
        return categories;
    }

    public boolean isEmpty() {
        return total == 0;
    }

    /**
     * Reads one entry. Returns null, with the reason added to problems, when it can't be read.
     */
    public static Entry parse(String text, List<String> problems) {
        String[] parts = text.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            problems.add("an empty loot entry");
            return null;
        }
        String item = parts[0].toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
        int min = 1, max = 1, weight = 1;
        try {
            for (int i = 1; i < parts.length; i++) {
                String p = parts[i].toLowerCase(Locale.ROOT);
                if (p.startsWith("weight=")) {
                    weight = Integer.parseInt(p.substring(7));
                } else if (p.contains("-")) {
                    min = Integer.parseInt(p.substring(0, p.indexOf('-')));
                    max = Integer.parseInt(p.substring(p.indexOf('-') + 1));
                } else {
                    min = max = Integer.parseInt(p);
                }
            }
        } catch (NumberFormatException e) {
            problems.add("\"" + text + "\": amounts are a number (4) or a range (2-6), and weight=N");
            return null;
        }
        if (min < 1 || max < min || max > 6400 || weight < 1) {
            problems.add("\"" + text + "\": the amount must be 1 or more (and the range low-high), weight 1 or more");
            return null;
        }
        return new Entry(item, min, max, weight);
    }

    /** One random item. "ANY" entries come back as item "ANY" for the caller to fill in. */
    public Roll roll(Random random) {
        if (total == 0) {
            return null;
        }
        int pick = random.nextInt(total);
        Category chosen = categories.get(categories.size() - 1);
        for (Category c : categories) {
            if (pick < c.weight()) {
                chosen = c;
                break;
            }
            pick -= c.weight();
        }
        int sum = 0;
        for (Entry e : chosen.entries()) {
            sum += e.weight();
        }
        int p = random.nextInt(sum);
        Entry entry = chosen.entries().get(chosen.entries().size() - 1);
        for (Entry e : chosen.entries()) {
            if (p < e.weight()) {
                entry = e;
                break;
            }
            p -= e.weight();
        }
        int amount = entry.min() + (entry.max() > entry.min() ? random.nextInt(entry.max() - entry.min() + 1) : 0);
        return new Roll(chosen.name(), entry.item(), amount);
    }

    /** Whether an item name is one players must never get, whatever the table says. */
    public static boolean alwaysBanned(String item) {
        return ALWAYS_BANNED.contains(item) || item.endsWith("_SPAWN_EGG") || item.startsWith("INFESTED_")
                || item.contains("COMMAND_BLOCK");
    }

    private static final Set<String> ALWAYS_BANNED = Set.of("AIR", "CAVE_AIR", "VOID_AIR", "BARRIER", "BEDROCK", "STRUCTURE_BLOCK",
            "STRUCTURE_VOID", "JIGSAW", "LIGHT", "DEBUG_STICK", "KNOWLEDGE_BOOK", "COMMAND_BLOCK_MINECART", "SPAWNER",
            "TRIAL_SPAWNER", "VAULT", "END_PORTAL_FRAME", "REINFORCED_DEEPSLATE", "PETRIFIED_OAK_SLAB", "PLAYER_HEAD",
            "WRITTEN_BOOK", "FILLED_MAP", "BUNDLE", "TEST_BLOCK", "TEST_INSTANCE_BLOCK");
}
