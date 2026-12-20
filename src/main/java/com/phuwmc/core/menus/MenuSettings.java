package com.phuwmc.core.menus;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.gui.Items;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** menus.yml, checked. Plain data. */
public record MenuSettings(Theme theme, Map<String, MenuDef> menus, ProfileClick.Settings playerClick, PauseButton.Settings pause) {

    /** Every kind of list a menu can fill slots with. */
    public static final Set<String> CONTENT = Set.of("top-coins", "top-levels", "top-playtime", "top-afk", "top-teams", "team-members", "modules", "other-players", "minigame-stats", "homes", "ranks",
            "rules", "players", "minigames", "matches");

    /**
     * The look shared by every menu.
     *
     * @param background draw PHUWMC's own window for players who have the interface art
     * @param filler     the glass frame for everyone else (AIR = none)
     * @param title      title format: {@code <icon>} the menu's glyph, {@code <title>} its name
     */
    /** theme.hide-inventory: window (with PHUWMC's own window), always or never. */
    private static String hideMode(Cfg c) {
        String mode = c.string("theme.hide-inventory").trim().toLowerCase(java.util.Locale.ROOT);
        if (!List.of("window", "always", "never").contains(mode)) {
            c.warn("theme.hide-inventory: \"" + mode + "\" is not window, always or never. Using window.");
            return "window";
        }
        return mode;
    }

    public record Theme(boolean background, String hideInventory, Material filler, String title, int refreshTicks, List<Sounds.Entry> click,
                        List<Sounds.Entry> open, ItemDef back, ItemDef close, ItemDef previous, ItemDef next, boolean center) {
    }

    /**
     * One button.
     *
     * @param icon     a PHUWMC icon (icon_home...) shown as the item for players with the interface art
     * @param material the Minecraft item for everyone else; HEAD = the player's own head
     * @param who      any, self (only on your own profile) or other (only on someone else's)
     */
    public record ItemDef(String key, List<Integer> slots, String icon, String material, String name, List<String> lore,
                          List<String> click, List<String> rightClick, String permission, String module, String showIf,
                          String hideIf, String who, boolean glow) {
    }

    /** A list that fills slots (a leaderboard, your homes...). item is the template for each entry. */
    public record ContentDef(String type, List<Integer> slots, ItemDef item, ItemDef empty) {
    }

    public record MenuDef(String id, String title, String glyph, int rows, String permission, String module, boolean nav,
                          List<ItemDef> items, ContentDef content, boolean center) {
    }

    static MenuSettings from(Cfg c) {
        Material filler = c.string("theme.filler").equalsIgnoreCase("AIR") ? Material.AIR
                : Items.material(c.string("theme.filler"), Material.BLACK_STAINED_GLASS_PANE);
        if (filler != Material.AIR && Material.matchMaterial(c.string("theme.filler").trim()) == null) {
            c.warn("theme.filler: \"" + c.string("theme.filler") + "\" is not an item. Using BLACK_STAINED_GLASS_PANE.");
        }
        Theme theme = new Theme(c.bool("theme.background"), hideMode(c), filler, c.string("theme.title"),
                (int) Math.round(c.decimal("theme.refresh-seconds", 0, 60) * 20),
                Sounds.parse(c, "theme.click-sound"), Sounds.parse(c, "theme.open-sound"),
                button(c, "back"), button(c, "close"), button(c, "previous"), button(c, "next"), c.bool("theme.center-icons"));

        // Every built-in menu, replaced by the server's version of it where menus.yml has one,
        // plus the server's own extra menus. So a newer plugin's new menus appear by themselves.
        Map<String, MenuDef> menus = new LinkedHashMap<>();
        ConfigurationSection bundled = c.bundled().getConfigurationSection("menus");
        ConfigurationSection user = c.user().getConfigurationSection("menus");
        List<String> ids = new ArrayList<>();
        if (bundled != null) {
            ids.addAll(bundled.getKeys(false));
        }
        if (user != null) {
            user.getKeys(false).stream().filter(k -> !ids.contains(k)).forEach(ids::add);
        }
        // Every game gets its statistics and leaderboard pages: a game without its own in menus.yml gets
        // Sumo's, with its name, icon and placeholders (the Statistics menu links to them for every game).
        Map<String, ConfigurationSection> made = new LinkedHashMap<>();
        for (String file : com.phuwmc.core.core.GameFiles.NAMES) {
            String game = file.substring(0, file.length() - 4);
            for (String template : List.of("minigame-stats-sumo", "sumo-top-wins", "sumo-top-kills")) {
                String wanted = template.replace("sumo", game);
                if (ids.contains(wanted)) {
                    continue;
                }
                ConfigurationSection t = user != null && user.isConfigurationSection(template) ? user.getConfigurationSection(template)
                        : bundled == null ? null : bundled.getConfigurationSection(template);
                ConfigurationSection copy = t == null ? null : forGame(t, game);
                if (copy != null) {
                    made.put(wanted, copy);
                    ids.add(wanted);
                }
            }
        }
        for (String rawId : ids) {
            String id = rawId.toLowerCase(Locale.ROOT);
            ConfigurationSection s = made.containsKey(rawId) ? made.get(rawId)
                    : user != null && user.isConfigurationSection(rawId) ? user.getConfigurationSection(rawId)
                    : bundled == null ? null : bundled.getConfigurationSection(rawId);
            if (s == null) {
                continue;
            }
            if (!id.matches("[a-z0-9_-]{1,32}")) {
                c.warn("menus." + rawId + ": menu names use a-z, 0-9, - and _. Skipped.");
                continue;
            }
            if (s.isBoolean("enabled") && !s.getBoolean("enabled")) {
                continue;
            }
            int rows = s.getInt("rows", 6);
            if (rows < 1 || rows > 6) {
                c.warn("menus." + rawId + ".rows should be 1 to 6. Using 6.");
                rows = 6;
            }
            String where = "menus." + rawId;
            List<ItemDef> items = new ArrayList<>();
            ConfigurationSection is = s.getConfigurationSection("items");
            if (is != null) {
                for (String key : is.getKeys(false)) {
                    ConfigurationSection i = is.getConfigurationSection(key);
                    if (i != null) {
                        items.add(item(c, where + ".items." + key, key, i, rows * 9));
                    }
                }
            }
            ContentDef content = null;
            ConfigurationSection cs = s.getConfigurationSection("content");
            if (cs != null) {
                String type = cs.getString("type", "").toLowerCase(Locale.ROOT);
                // minigame-top-wins-<game> and minigame-top-kills-<game>: one list per game.
                if (!CONTENT.contains(type) && !type.matches("minigame-(top-(wins|kills|longest-hit|killstreak|captures)|arenas)-[a-z0-9_]+")) {
                    c.warn(where + ".content.type \"" + type + "\" is not one of " + String.join(", ", new java.util.TreeSet<>(CONTENT)) + ". The list is left out.");
                } else {
                    List<Integer> slots = slots(c, where + ".content", cs, rows * 9);
                    ConfigurationSection it = cs.getConfigurationSection("item");
                    ConfigurationSection em = cs.getConfigurationSection("empty");
                    content = new ContentDef(type, slots, it == null ? null : item(c, where + ".content.item", "entry", it, -1),
                            em == null ? null : item(c, where + ".content.empty", "empty", em, rows * 9));
                }
            }
            menus.put(id, new MenuDef(id, s.getString("title", id), s.getString("glyph", ""), rows, s.getString("permission", ""),
                    s.getString("module", ""), s.getBoolean("nav", true), List.copyOf(items), content, s.getBoolean("center", true)));
        }
        // A button that opens a menu which doesn't exist would do nothing: say so once, at load.
        for (MenuDef m : menus.values()) {
            for (ItemDef i : m.items()) {
                for (String a : i.click()) {
                    String[] parts = a.trim().split("\\s+", 2);
                    if (parts[0].equalsIgnoreCase("menu") && parts.length == 2 && !menus.containsKey(parts[1].toLowerCase(Locale.ROOT))) {
                        c.warn("menus." + m.id() + ".items." + i.key() + " opens the menu \"" + parts[1] + "\", which doesn't exist.");
                    }
                }
            }
        }
        String when = c.string("player-click.when").trim().toLowerCase(Locale.ROOT).replace('_', '-');
        ProfileClick.When mode = switch (when) {
            case "no-damage", "" -> ProfileClick.When.NO_DAMAGE;
            case "sneaking", "sneak" -> ProfileClick.When.SNEAKING;
            case "always" -> ProfileClick.When.ALWAYS;
            default -> {
                c.warn("player-click.when should be no-damage, sneaking or always. Using no-damage.");
                yield ProfileClick.When.NO_DAMAGE;
            }
        };
        String button = c.string("player-click.click").trim().toLowerCase(Locale.ROOT);
        if (!button.equals("right") && !button.equals("left")) {
            c.warn("player-click.click should be right or left. Using right.");
        }
        boolean right = !button.equals("left");
        String target = c.string("player-click.menu").trim().toLowerCase(Locale.ROOT);
        if (!menus.containsKey(target)) {
            c.warn("player-click.menu \"" + target + "\" is not a menu. Using profile.");
            target = "profile";
        }
        return new MenuSettings(theme, java.util.Collections.unmodifiableMap(menus),
                new ProfileClick.Settings(c.bool("player-click.enabled"), right, mode, target), PauseButton.Settings.from(c));
    }

    /** Each game's menu icon (minigames.yml games: <id> material), set by the menus module before loading. */
    static volatile Map<String, String> gameIcons = Map.of();

    /** A copy of one of Sumo's pages for another game: its id, name (placeholder), icon and "kills" for "knock-outs". */
    static ConfigurationSection forGame(ConfigurationSection sumoPage, String game) {
        org.bukkit.configuration.file.YamlConfiguration out = new org.bukkit.configuration.file.YamlConfiguration();
        copy(sumoPage, out.createSection("page"), game);
        return out.getConfigurationSection("page");
    }

    private static void copy(ConfigurationSection from, ConfigurationSection to, String game) {
        for (String key : from.getKeys(false)) {
            Object v = from.get(key);
            if (v instanceof ConfigurationSection sub) {
                copy(sub, to.createSection(key), game);
            } else if (v instanceof String text) {
                to.set(key, swap(text, game));
            } else if (v instanceof List<?> list) {
                List<Object> out = new ArrayList<>();
                for (Object o : list) {
                    out.add(o instanceof String t ? swap(t, game) : o);
                }
                to.set(key, out);
            } else {
                to.set(key, v);
            }
        }
    }

    private static String swap(String text, String game) {
        return text.replace("Knock-outs", "Kills").replace("knock-outs", "kills")
                .replace("SLIME_BALL", gameIcons.getOrDefault(game, "PAPER"))
                .replace("Sumo", "%minigame_" + game + "_name%")
                .replace("sumo", game);
    }

    private static ItemDef button(Cfg c, String name) {
        String path = "theme.buttons." + name;
        ConfigurationSection s = c.user().isConfigurationSection(path) ? c.user().getConfigurationSection(path)
                : c.bundled().getConfigurationSection(path);
        return s == null ? new ItemDef(name, List.of(), "", "PAPER", name, List.of(), List.of(), List.of(), "", "", "", "", "any", false)
                : item(c, path, name, s, -1);
    }

    private static ItemDef item(Cfg c, String where, String key, ConfigurationSection s, int size) {
        String material = s.getString("material", "PAPER").trim();
        if (!material.equalsIgnoreCase("HEAD") && Material.matchMaterial(material) == null) {
            c.warn(where + ".material: \"" + material + "\" is not an item. Using PAPER.");
            material = "PAPER";
        }
        String who = s.getString("who", "any").toLowerCase(Locale.ROOT);
        if (!Set.of("any", "self", "other").contains(who)) {
            c.warn(where + ".who should be any, self or other. Using any.");
            who = "any";
        }
        return new ItemDef(key, size < 0 ? List.of() : slots(c, where, s, size), s.getString("icon", "").trim().toLowerCase(Locale.ROOT),
                material, s.getString("name", ""), lines(s, "lore"), lines(s, "click"), lines(s, "right-click"),
                s.getString("permission", ""), s.getString("module", ""), s.getString("show-if", ""), s.getString("hide-if", ""),
                who, s.getBoolean("glow", false));
    }

    private static List<String> lines(ConfigurationSection s, String path) {
        List<String> got = Cfg.linesFrom(s, path);
        return got == null ? List.of() : List.copyOf(got);
    }

    /** slot: 13, or slots: [10, 11, "19-25"]. Slots outside the menu are dropped with a warning. */
    private static List<Integer> slots(Cfg c, String where, ConfigurationSection s, int size) {
        List<Integer> out = new ArrayList<>();
        List<Object> raw = new ArrayList<>();
        if (s.isList("slots")) {
            raw.addAll(s.getList("slots", List.of()));
        } else if (s.isSet("slots")) {
            raw.add(s.get("slots"));
        }
        if (s.isSet("slot")) {
            raw.add(s.get("slot"));
        }
        for (Object o : raw) {
            String text = String.valueOf(o).trim();
            try {
                int from, to;
                if (text.matches("\\d+\\s*-\\s*\\d+")) {
                    String[] p = text.split("-");
                    from = Integer.parseInt(p[0].trim());
                    to = Integer.parseInt(p[1].trim());
                } else {
                    from = to = Integer.parseInt(text);
                }
                for (int i = from; i <= to; i++) {
                    if (i < 0 || i >= size) {
                        c.warn(where + ": slot " + i + " is outside the menu (0 to " + (size - 1) + "). Skipped.");
                    } else if (!out.contains(i)) {
                        out.add(i);
                    }
                }
            } catch (NumberFormatException e) {
                c.warn(where + ": \"" + text + "\" is not a slot number or a range like 10-16. Skipped.");
            }
        }
        return List.copyOf(out);
    }
}
