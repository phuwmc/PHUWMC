package com.phuwmc.core.cosmetics;

import com.phuwmc.core.core.Cfg;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** cosmetics.yml: the win effects, kill effects, cages and trails, their names, icons and prices. */
public record CosmeticsSettings(String menuTitle, Map<String, Cosmetic> winEffects, Map<String, Cosmetic> killEffects, Map<String, Cosmetic> cages,
                                Map<String, Cosmetic> trails, Map<String, Cosmetic> arrowTrails, Map<String, Cosmetic> chatColors,
                                TrailOptions trailOptions, ChatRental chatRental, Map<String, Cosmetic> hats, Map<String, Cosmetic> pets,
                                Map<String, List<HatPart>> hatParts, Map<String, PetSpec> petSpecs, WearOptions wear,
                                Set<Kind> comingSoon, Map<String, Cosmetic> tags, Map<String, Made> made, String chatPermission,
                                Map<String, String> hatModels) {

    /**
     * One piece of a hat: a block or item, shown above the wearer's head. offset is in blocks from the top
     * of the head (y up, z forward), scale its size (1 = a whole block), rotation in degrees (x, y, z).
     * A block is centred on its offset; its bottom sits at the offset's height.
     */
    public record HatPart(Material material, boolean block, float[] offset, float[] scale, float[] rotation) {
    }

    /**
     * A pet: the mob, and whether it is a baby. model: one of the resource pack (models/pets.json); the mob then does the
     * walking, unseen. Null for a mob that is seen as it is.
     */
    public record PetSpec(org.bukkit.entity.EntityType type, boolean baby, String model) {
    }

    /**
     * cosmetics.yml's wear-options: where hats and pets show. Never in a match (it would give hiders and
     * the Murderer away) unless in-games is on; pets keep this close and are brought back past teleport-distance.
     */
    public record WearOptions(boolean hatsInGames, boolean petsInGames, double petFollow, double petTeleport, boolean seeOwnHat, boolean onlyWithPack) {
    }

    /**
     * cosmetics.yml's trail-options: whether trails show inside games (off: never inside a match, so
     * nobody is given away), how far away other players see them, and how often they are drawn.
     */
    public record TrailOptions(boolean inGames, int range, int everyTicks) {
    }

    /** cosmetics.yml's chat-color-rental: a chat colour for a few days for a small price (days 0 = off: buy only). */
    public record ChatRental(long price, int days) {
        public boolean on() {
            return days > 0;
        }
    }

    /** The kinds of cosmetic. The id is used in the saved flags ("cosmetic:win:lightning"). */
    public enum Kind {
        WIN("win", "win-effects"), KILL("kill", "kill-effects"), CAGE("cage", "cages"), TRAIL("trail", "trails"),
        ARROW("arrow", "arrow-trails"), CHAT("chat", "chat-colors"), HAT("hat", "hats"), PET("pet", "pets"),
        /** A short text with the name, only made in the Network Studio. */
        TAG("tag", "tags");

        public final String id;
        public final String section;

        Kind(String id, String section) {
            this.id = id;
            this.section = section;
        }
    }

    /** One cosmetic. For cages {@code block} is what the cage is made of; for win effects it is null. */
    public record Cosmetic(Kind kind, String key, String name, Material icon, Material block, long price, List<String> description) {
    }

    /** The win effects PHUWMC knows how to play. */
    public static final Set<String> EFFECTS = Set.of("fireworks", "lightning", "firework-show", "totem", "helix", "dragon");

    /** The particle trails PHUWMC knows how to draw (none: no trail). See {@link Trails}. */
    public static final Set<String> TRAILS = Set.of("none", "flame", "hearts", "notes", "snow", "emerald", "crit", "clouds", "bubbles",
            "soul", "cherry", "runes", "magic", "ender", "smoke", "water", "spores", "steps", "rainbow", "stardust", "electric", "lava",
            "sculk", "witch", "helix", "halo", "totem", "dragon", "galaxy", "firework", "gold");

    /** The kill effects PHUWMC knows how to play (none: nothing). */
    public static final Set<String> KILL_EFFECTS = Set.of("none", "blood", "hearts", "flames", "souls", "confetti", "lightning", "explosion", "ender");

    public Map<String, Cosmetic> of(Kind kind) {
        return switch (kind) {
            case WIN -> winEffects;
            case KILL -> killEffects;
            case CAGE -> cages;
            case TRAIL -> trails;
            case ARROW -> arrowTrails;
            case CHAT -> chatColors;
            case HAT -> hats;
            case PET -> pets;
            case TAG -> tags;
        };
    }

    /** What a player has before picking anything: the first of the list. */
    public Cosmetic first(Kind kind) {
        Map<String, Cosmetic> all = of(kind);
        return all.isEmpty() ? null : all.values().iterator().next();
    }

    public static CosmeticsSettings from(Cfg c) {
        return from(c, m -> m.isBlock() && !m.isAir(), Material::isItem);
    }

    /** With the block and item checks given (tests have no server to ask). */
    static CosmeticsSettings from(Cfg c, java.util.function.Predicate<Material> isBlock, java.util.function.Predicate<Material> isItem) {
        return new CosmeticsSettings(c.string("menu-title"), read(c, Kind.WIN, isBlock, isItem), read(c, Kind.KILL, isBlock, isItem),
                read(c, Kind.CAGE, isBlock, isItem), read(c, Kind.TRAIL, isBlock, isItem), read(c, Kind.ARROW, isBlock, isItem), read(c, Kind.CHAT, isBlock, isItem),
                new TrailOptions(c.bool("trail-options.in-games"), c.integer("trail-options.range", 8, 128),
                        c.integer("trail-options.every-ticks", 1, 20)),
                new ChatRental(c.integer("chat-color-rental.price", 0, 1_000_000_000), c.integer("chat-color-rental.days", 0, 3650)),
                read(c, Kind.HAT, isBlock, isItem), read(c, Kind.PET, isBlock, isItem), hatParts(c, isBlock, isItem), petSpecs(c),
                new WearOptions(c.bool("wear-options.hats-in-games"), c.bool("wear-options.pets-in-games"),
                        c.decimal("wear-options.pet-follow-distance", 1.0, 16.0), c.decimal("wear-options.pet-teleport-distance", 4.0, 64.0),
                        c.bool("wear-options.see-own-hat"), c.bool("wear-options.only-with-pack")),
                comingSoon(c), Map.of(), Map.of(), c.string("chat-color-permission").strip(), hatModels(c));
    }

    /** The same settings with the cosmetics made in the Network Studio after those of the file. */
    CosmeticsSettings withMade(List<Made> list, java.util.function.Predicate<Material> isItem) {
        Map<Kind, Map<String, Cosmetic>> all = new java.util.EnumMap<>(Kind.class);
        Map<String, Made> byKey = new LinkedHashMap<>();
        for (Made m : list) {
            for (Kind kind : Kind.values()) {
                if (kind.id.equals(m.kind())) {
                    Map<String, Cosmetic> into = all.computeIfAbsent(kind, k -> new LinkedHashMap<>(of(k)));
                    if (kind == Kind.TAG && into.isEmpty()) {
                        into.put("none", new Cosmetic(kind, "none", "None", Material.GRAY_DYE, null, 0, List.of("No tag.")));
                    }
                    Material icon = m.icon() == null ? null : Material.matchMaterial(m.icon());
                    into.put(m.key(), new Cosmetic(kind, m.key(), m.name(), icon == null || !isItem.test(icon) ? Material.PAPER : icon, null, m.shopPrice(),
                            m.about() == null ? List.of() : List.copyOf(m.about())));
                    byKey.put(kind.id + ":" + m.key(), m);
                }
            }
        }
        return new CosmeticsSettings(menuTitle, all.getOrDefault(Kind.WIN, winEffects), all.getOrDefault(Kind.KILL, killEffects), cages, all.getOrDefault(Kind.TRAIL, trails),
                all.getOrDefault(Kind.ARROW, arrowTrails), chatColors, trailOptions, chatRental, hats, pets, hatParts, petSpecs, wear, comingSoon,
                all.getOrDefault(Kind.TAG, Map.of()), byKey, chatPermission, hatModels);
    }

    /** The one made in the Network Studio, or null when it is from the file. */
    public Made made(Cosmetic c) {
        return c == null ? null : made.get(c.kind().id + ":" + c.key());
    }

    /** Not sold and not won: only staff give it. */
    public boolean giftOnly(Cosmetic c) {
        Made m = made(c);
        return m != null && m.giftOnly();
    }

    /** coming-soon: the kinds that are switched off for now, by their section name (chat-colours is accepted too). */
    private static Set<Kind> comingSoon(Cfg c) {
        Set<Kind> out = java.util.EnumSet.noneOf(Kind.class);
        for (String name : c.lines("coming-soon")) {
            String wanted = name.trim().toLowerCase(java.util.Locale.ROOT).replace("colours", "colors").replace(' ', '-').replace('_', '-');
            Kind found = null;
            for (Kind k : Kind.values()) {
                if (k.section.equals(wanted)) {
                    found = k;
                }
            }
            if (found == null) {
                c.warn("coming-soon: " + name + " is not a kind of cosmetic (win-effects, kill-effects, cages, trails, arrow-trails,"
                        + " chat-colors, hats, pets). Skipped.");
            } else {
                out.add(found);
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    /** Whether this kind is switched off for now (cosmetics.yml coming-soon). */
    public boolean soon(Kind kind) {
        return comingSoon.contains(kind);
    }

    /** hats: <key>: model: the hats of the resource pack (pack/cosmetics/hats.py), by their name there. */
    private static Map<String, String> hatModels(Cfg c) {
        ConfigurationSection section = c.section(Kind.HAT.section);
        if (section == null) {
            section = c.bundled().getConfigurationSection(Kind.HAT.section);
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : section == null ? Set.<String>of() : section.getKeys(false)) {
            String model = section.getString(key + ".model", "").trim().toLowerCase(Locale.ROOT);
            if (model.matches("[a-z0-9_]+")) {
                out.put(key.toLowerCase(Locale.ROOT), model);
            } else if (!model.isEmpty()) {
                c.warn("hats." + key + ".model: \"" + model + "\" is not the name of a hat in the resource pack. It shows nothing.");
            }
        }
        return out;
    }

    /** What is drawn of this hat or pet in a menu with the resource pack ("hat/crown"), or null. */
    public String picture(Cosmetic c) {
        if (c.kind() == Kind.HAT && hatModels.containsKey(c.key())) {
            return "hat/" + hatModels.get(c.key());
        }
        PetSpec pet = c.kind() == Kind.PET ? petSpecs.get(c.key()) : null;
        return pet == null || pet.model() == null ? null : "pet/" + pet.model();
    }

    /** hats: <key>: parts: each hat's pieces. "none" has none. A hat with no valid piece is left out (with a warning). */
    private static Map<String, List<HatPart>> hatParts(Cfg c, java.util.function.Predicate<Material> isBlock, java.util.function.Predicate<Material> isItem) {
        ConfigurationSection section = c.section(Kind.HAT.section);
        if (section == null) {
            section = c.bundled().getConfigurationSection(Kind.HAT.section);
        }
        Map<String, List<HatPart>> out = new LinkedHashMap<>();
        if (section == null) {
            return out;
        }
        for (String key : section.getKeys(false)) {
            List<HatPart> parts = new ArrayList<>();
            List<java.util.Map<?, ?>> raw = section.getMapList(key + ".parts");
            int n = 0;
            for (java.util.Map<?, ?> m : raw) {
                n++;
                String where = "hats." + key + ".parts " + n;
                Object b = m.get("block"), i = m.get("item");
                String name = String.valueOf(b != null ? b : i);
                Material mat = Material.matchMaterial(name);
                boolean block = b != null;
                if (mat == null || (block ? !isBlock.test(mat) : !isItem.test(mat))) {
                    c.warn(where + ": \"" + name + "\" is not a Minecraft " + (block ? "block" : "item") + ". That piece is left out.");
                    continue;
                }
                parts.add(new HatPart(mat, block, floats(m.get("offset"), 0f), floats(m.get("scale"), 1f), floats(m.get("rotation"), 0f)));
            }
            out.put(key.toLowerCase(Locale.ROOT), List.copyOf(parts));
        }
        return out;
    }

    /** [x, y, z], or one number for all three. */
    static float[] floats(Object v, float fallback) {
        if (v instanceof Number num) {
            return new float[]{num.floatValue(), num.floatValue(), num.floatValue()};
        }
        float[] out = {fallback, fallback, fallback};
        if (v instanceof List<?> l) {
            for (int k = 0; k < Math.min(3, l.size()); k++) {
                if (l.get(k) instanceof Number num) {
                    out[k] = num.floatValue();
                }
            }
        }
        return out;
    }

    /** pets: <key>: mob, baby. "none" is no pet. */
    private static Map<String, PetSpec> petSpecs(Cfg c) {
        ConfigurationSection section = c.section(Kind.PET.section);
        if (section == null) {
            section = c.bundled().getConfigurationSection(Kind.PET.section);
        }
        Map<String, PetSpec> out = new LinkedHashMap<>();
        if (section == null) {
            return out;
        }
        for (String key : section.getKeys(false)) {
            if (key.equalsIgnoreCase("none")) {
                continue;
            }
            String model = section.getString(key + ".model", "").trim().toLowerCase(Locale.ROOT);
            if (!model.isEmpty()) {
                if (PetRig.all().containsKey(model)) {
                    out.put(key.toLowerCase(Locale.ROOT), new PetSpec(org.bukkit.entity.EntityType.PIG, true, model));
                } else {
                    c.warn("pets." + key + ".model: \"" + model + "\" is not a pet of the resource pack (" + String.join(", ", PetRig.all().keySet()) + "). Left out.");
                }
                continue;
            }
            String mob = section.getString(key + ".mob", "");
            org.bukkit.entity.EntityType type = null;
            try {
                type = org.bukkit.entity.EntityType.valueOf(mob.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // reported below
            }
            if (type == null || !type.isAlive() || !type.isSpawnable() || type == org.bukkit.entity.EntityType.PLAYER) {
                c.warn("pets." + key + ".mob: \"" + mob + "\" is not a mob that can be a pet. Left out.");
                continue;
            }
            out.put(key.toLowerCase(Locale.ROOT), new PetSpec(type, section.getBoolean(key + ".baby", false), null));
        }
        return out;
    }

    private static Map<String, Cosmetic> read(Cfg c, Kind kind, java.util.function.Predicate<Material> isBlock, java.util.function.Predicate<Material> isItem) {
        ConfigurationSection section = c.section(kind.section);
        if (section == null) {
            section = c.bundled().getConfigurationSection(kind.section);
        }
        Map<String, Cosmetic> out = new LinkedHashMap<>();
        if (section == null) {
            return out;
        }
        for (String key : section.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            ConfigurationSection s = section.getConfigurationSection(key);
            String where = kind.section + "." + key;
            if (s == null) {
                c.warn(where + " should be a section with a name and a price. Skipped.");
                continue;
            }
            if (kind == Kind.WIN && !EFFECTS.contains(id)) {
                c.warn(where + " is not a win effect PHUWMC has (" + String.join(", ", sorted(EFFECTS)) + "). Skipped.");
                continue;
            }
            if (kind == Kind.TRAIL && !TRAILS.contains(id)) {
                c.warn(where + " is not a trail PHUWMC has (" + String.join(", ", sorted(TRAILS)) + "). Skipped.");
                continue;
            }
            if (kind == Kind.ARROW && !id.equals("none") && !ArrowTrails.STYLES.containsKey(id)) {
                c.warn(where + " is not an arrow trail PHUWMC has (" + String.join(", ", sorted(ArrowTrails.STYLES.keySet())) + "). Skipped.");
                continue;
            }
            if (kind == Kind.CHAT && !id.equals("none") && net.kyori.adventure.text.format.NamedTextColor.NAMES.value(id) == null) {
                c.warn(where + " is not a Minecraft chat colour (" + String.join(", ", sorted(net.kyori.adventure.text.format.NamedTextColor.NAMES.keys()))
                        + ", or none). Skipped.");
                continue;
            }
            if (kind == Kind.KILL && !KILL_EFFECTS.contains(id)) {
                c.warn(where + " is not a kill effect PHUWMC has (" + String.join(", ", sorted(KILL_EFFECTS)) + "). Skipped.");
                continue;
            }
            Material block = null;
            if (kind == Kind.CAGE) {
                block = Material.matchMaterial(s.getString("block", ""));
                if (block == null || !isBlock.test(block)) {
                    c.warn(where + ".block: \"" + s.getString("block", "") + "\" is not a block. Skipped.");
                    continue;
                }
            }
            Material icon = block;
            if (s.isSet("icon") || icon == null) {
                Material m = Material.matchMaterial(s.getString("icon", ""));
                if (m != null && isItem.test(m)) {
                    icon = m;
                } else if (icon == null) {
                    c.warn(where + ".icon: \"" + s.getString("icon", "") + "\" is not an item. Using PAPER.");
                    icon = Material.PAPER;
                }
            }
            long price = s.getLong("price", 0);
            if (price < 0) {
                c.warn(where + ".price can't be below 0. Using 0.");
                price = 0;
            }
            out.put(id, new Cosmetic(kind, id, s.getString("name", key), icon, block, price, List.copyOf(Cfg.linesFrom(s, "description") == null
                    ? List.of() : Cfg.linesFrom(s, "description"))));
        }
        if (out.isEmpty()) {
            c.warn(kind.section + " has nothing in it, so that page is empty.");
        }
        return Collections.unmodifiableMap(out);
    }

    private static List<String> sorted(Set<String> set) {
        List<String> list = new ArrayList<>(set);
        Collections.sort(list);
        return list;
    }

    /** For tests: the settings from a file's text. */
    static CosmeticsSettings parse(YamlConfiguration user, YamlConfiguration bundled, List<String> warnings) {
        return from(new Cfg("cosmetics.yml", user, bundled, warnings::add), m -> m != Material.AIR, m -> m != Material.AIR);
    }
}
