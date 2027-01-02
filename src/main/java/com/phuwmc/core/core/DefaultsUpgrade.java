package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Brings existing config files up to date when PHUWMC changes a default text, once.
 *
 * For each value, the server's file is compared with the default the previous version
 * shipped (kept in the jar under upgrades/&lt;id&gt;/). Only values still exactly equal to
 * that old default are replaced with the new default; anything an owner edited is left
 * alone. Applied upgrades are listed in data/applied-upgrades.yml.
 */
public final class DefaultsUpgrade {

    /** upgrade id -> files it covers. Old defaults live in upgrades/&lt;id&gt;/&lt;file&gt; inside the jar. */
    private static final List<Upgrade> UPGRADES = List.of(
            new Upgrade("branding", List.of("messages.yml", "config.yml", "tab.yml", "moderation.yml", "motd.yml",
                    "spawn.yml")),
            // The verified check and level in chat and the tab list.
            new Upgrade("chat-tags", List.of("chat.yml", "tab.yml")),
            // The PHUWMC server-list MOTDs (red branding, version line).
            new Upgrade("motd-2", List.of("motd.yml")),
            // Players see their own rank tag in third-person view.
            new Upgrade("own-nametag", List.of("nametags.yml")),
            // The verified mark uses the :check: glyph.
            new Upgrade("check-glyph", List.of("verification.yml", "rules.yml", "messages.yml")),
            // Coin rewards show the coin symbol and name from economy.yml (<coins_amount>).
            new Upgrade("coin-glyph", List.of("community-rewards.yml", "first-join.yml", "verification.yml",
                    "level-rewards.yml", "moderation-gui.yml")),
            // The real PHUWMC Discord invite, used everywhere through %discord_link%.
            new Upgrade("discord-link", List.of("commands.yml", "announcements.yml")),
            // The moderation menus' duration slider presets (1 minute to 30 days, permanent).
            new Upgrade("duration-picker", List.of("moderation-gui.yml")),
            // The server logo above PHUWMC in the tab list header.
            new Upgrade("tab-logo", List.of("tab.yml")),
            // The player's name under the rank tags on nametags (the vanilla name is hidden), sitting lower.
            new Upgrade("nametag-name", List.of("nametags.yml")),
            // A little blank space above the logo in the tab list header.
            new Upgrade("tab-logo-space", List.of("tab.yml")),
            // The new round PHUWMC logo, and the sidebar showing the rank's tag (glyph) instead of its name.
            new Upgrade("hud-logo", List.of("hud.yml")),
            // The round PHUWMC logo as the server icon too (the logo is now made from the server icon).
            new Upgrade("round-logo", List.of()),
            // hosting.mode: auto, so a host that sends the pack itself (Minehut's Resource Packs) is used.
            new Upgrade("pack-auto", List.of()),
            // CustomVoting's player commands stay visible. PHUWMC does not register /vote.
            new Upgrade("vote-allowlist", List.of("commands.yml")),
            // Private messages are off: clicking a name in chat offers their profile, not /msg.
            new Upgrade("chat-profile-click", List.of("chat.yml")),
            // /level, /leveltop, /playtimetop, /hud, /challenge and /serverinfo are gone: the texts that named them.
            new Upgrade("commands-cleanup", List.of("messages.yml", "announcements.yml", "levels.yml")),
            // /hideplayers is gone: the help line that named it.
            new Upgrade("hideplayers-removed", List.of("messages.yml")),
            // The tab list overhaul: footer with /discord, AFK as a small mark, more tips.
            new Upgrade("tab-overhaul", List.of("tab.yml", "afk.yml", "config.yml")),
            // The owner's new rules (11 Dec 2026); a rules list someone has edited is kept.
            new Upgrade("rules-2", List.of("rules.yml")),
            // Each minigame has its own icon (icon_pillars, icon_sumo, icon_turfwars, icon_buildbattle).
            new Upgrade("minigame-icons", List.of("minigames.yml")),
            // The Sumo logo's letters are green (#44f23a), not red; a sumo.png the owner replaced is kept.
            new Upgrade("sumo-logo-green", List.of()),
            // The sidebar shows the player's stars (:star_gold:) under their coins.
            new Upgrade("hud-stars", List.of("hud.yml")),
            // The casino's wait between gambles is 5 minutes, not 1 second.
            new Upgrade("casino-cooldown", List.of("casino.yml")),
            // A Turf Wars kill pays 5 more coins (2 -> 7).
            new Upgrade("turf-kill-coins", List.of("minigames.yml")),
            // Turf Wars: a kill takes 3 lines (was 1), and the sidebar shows lives, shares and players left.
            // Two ids because a turfwars.yml can be from before or after the killstreak line was added.
            new Upgrade("turf-lives-0", List.of("turfwars.yml")),
            new Upgrade("turf-lives", List.of("turfwars.yml")),
            // Shorter game descriptions in the minigames menu (two lines each).
            new Upgrade("short-descriptions", List.of("minigames.yml")),
            // Everyone arrives at spawn every time they join (admins keep their place).
            new Upgrade("always-spawn", List.of("spawn.yml")),
            // The join notice has a clickable [Join Here].
            new Upgrade("join-here", List.of("messages.yml")),
            // Capture the Wool's kit is a wooden axe and 64 steak (players craft the rest from the map).
            new Upgrade("ctw-axe-kit", List.of("ctw.yml")),
            // ...and a flint and steel.
            new Upgrade("ctw-flint", List.of("ctw.yml")),
            // ...and 64 planks to build with.
            new Upgrade("ctw-blocks", List.of("ctw.yml")),
            // Nano Games: every place after the sixth pays 1 (was 0).
            new Upgrade("party-other-places", List.of("party.yml")),
            // Turf Wars: 5 lives (was 3).
            new Upgrade("turf-lives-5", List.of("turfwars.yml")),
            // Coming back to Nano Games puts you straight back in the game being played (not "from the next game").
            new Upgrade("rejoin-texts", List.of("messages.yml")),
            // The casino and the claw wait until the rules are accepted, like /pay.
            new Upgrade("verify-casino", List.of("verification.yml")),
            // The claw costs 3 stars (was 1), so cosmetics aren't won too quickly.
            new Upgrade("claw-cost-3", List.of("casino.yml", "messages.yml")),
            // A kill pays the owner's new amounts (Turf Wars 11, Pillars 15, Sumo 5, Capture the Wool 5, Sniper 17, Hunters 25).
            new Upgrade("kill-coins-2", List.of("minigames.yml")),
            // The claw says how many more stars are needed.
            new Upgrade("claw-more-stars", List.of("messages.yml")),
            // /profile, /stats and /options are in /menu: a click on a name in chat opens /menu profile <player>.
            new Upgrade("menu-only", List.of("chat.yml", "menus.yml", "config.yml", "messages.yml")),
            // Build Battle: 2 minutes to build, 10 seconds a plot. Capture the Wool: 5 minutes, one capture wins.
            new Upgrade("quick-games", List.of("buildbattle.yml", "ctw.yml", "messages.yml")),
            // Teams are called parties: /party, /topparties, and every text that said "team" for them.
            new Upgrade("party-rename", List.of("messages.yml", "menus.yml", "boards.yml", "chat.yml", "moderation-gui.yml")),
            // Shared chat has no server name in front (asked for by the owner, 23 Dec 2026).
            new Upgrade("no-chat-tag", List.of("config.yml")),
            // Fewer repeating messages, and game descriptions that are true whatever the numbers in the games' files.
            new Upgrade("calmer", List.of("announcements.yml", "verification.yml", "minigames.yml")),
            // The gold ingot for bets is called Betting Menu (it opens it, now that the menu doesn't open by itself).
            new Upgrade("betting-item", List.of("messages.yml")),
            new Upgrade("guests-apply", List.of("commands.yml")),
            // One Champion at a time, the #1 of the leaderboard (asked for by the owner, 29 Dec 2026).
            new Upgrade("one-champion", List.of("cosmetics.yml")),
            // The Stalker can be outrun and lost (asked for by the owner, 1 Jan 2027).
            new Upgrade("fair-stalker", List.of("hunters.yml")),
            // The spawn pad is 3x3 (asked for by the owner, 2 Jan 2027).
            new Upgrade("spawn-pad-3", List.of("spawn.yml")),
            // Taking back a friend request says so in plain words.
            new Upgrade("friend-request", List.of("messages.yml")),
            // Sabotage: the Saboteurs get their sword after a minute (asked for by the owner, 2 Jan 2027).
            new Upgrade("shiv-later", List.of("sabotage.yml")),
            // Sabotage: the two reactor panels must be pressed at the same time (asked for by the owner, 2 Jan 2027).
            new Upgrade("meltdown-together", List.of("sabotage.yml")));

    private record Upgrade(String id, List<String> files) {
    }

    private DefaultsUpgrade() {
    }

    /** Run before the files are loaded. */
    public static void apply(JavaPlugin plugin) {
        File record = new File(plugin.getDataFolder(), "data/applied-upgrades.yml");
        YamlConfiguration applied = YamlConfiguration.loadConfiguration(record);
        List<String> done = new ArrayList<>(applied.getStringList("applied"));
        boolean changed = false;
        for (Upgrade upgrade : UPGRADES) {
            if (done.contains(upgrade.id())) {
                continue;
            }
            for (String name : upgrade.files()) {
                File file = new File(plugin.getDataFolder(), GameFiles.path(name));
                if (file.exists()) {
                    int n = upgradeFile(plugin, file, "upgrades/" + upgrade.id() + "/" + name, GameFiles.path(name));
                    if (n > 0) {
                        plugin.getLogger().info(name + ": updated " + n + " default text(s) to the new PHUWMC "
                                + upgrade.id() + ". Text you had changed was kept.");
                    }
                }
            }
            // (The server icon is looked after by the MOTD module: an old PHUWMC logo becomes the Nano Games cube.)
            done.add(upgrade.id());
            changed = true;
        }
        // A sidebar someone has edited doesn't match the old default, so "hud-stars" left it as it was: the
        // stars line is put under its coins line instead (once; taking it out again afterwards sticks).
        if (!done.contains("hud-stars-line")) {
            File hud = new File(plugin.getDataFolder(), "hud.yml");
            if (hud.exists()) {
                YamlConfiguration user = new YamlConfiguration();
                try {
                    user.load(hud);
                    int n = insertStarsLine(user);
                    if (n > 0) {
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(hud.toPath(), user.saveToString());
                        plugin.getLogger().info("hud.yml: added the stars line (⭐) under the coins line of " + n + " sidebar(s).");
                    }
                } catch (Exception e) {
                    plugin.getLogger().warning("Could not add the stars line to hud.yml: " + e.getMessage());
                }
            }
            done.add("hud-stars-line");
            changed = true;
        }
        // 3.62.0, asked for by the owner: the hotbar is Cosmetics (left), the compass opening /menu (middle) and a
        // Lobby bed (right); Vote is gone; menus are filled with gray glass, not black. Once; later edits stick.
        if (!done.contains("hotbar-3")) {
            File hub = new File(plugin.getDataFolder(), "hub-items.yml");
            File menus = new File(plugin.getDataFolder(), "menus.yml");
            try {
                if (hub.exists()) {
                    YamlConfiguration user = new YamlConfiguration();
                    user.load(hub);
                    if (hotbar(user) > 0) {
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(hub.toPath(), user.saveToString());
                        plugin.getLogger().info("hub-items.yml: the hotbar is now Cosmetics, the menu compass and the Lobby bed.");
                    }
                }
                if (menus.exists()) {
                    YamlConfiguration user = new YamlConfiguration();
                    user.load(menus);
                    if ("BLACK_STAINED_GLASS_PANE".equalsIgnoreCase(user.getString("theme.filler"))) {
                        user.set("theme.filler", "GRAY_STAINED_GLASS_PANE");
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(menus.toPath(), user.saveToString());
                        plugin.getLogger().info("menus.yml: menus are filled with gray glass (theme: filler).");
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not update the hotbar and menu filler: " + e.getMessage());
            }
            done.add("hotbar-3");
            changed = true;
        }
        // 3.93.0, asked for by the owner: new players do everything without accepting the rules, apart from the casino and the
        // claw. Once; later edits stick.
        if (!done.contains("rules-only-casino")) {
            File verification = new File(plugin.getDataFolder(), "verification.yml");
            List<String> only = List.of("casino", "claw");
            try {
                if (verification.exists()) {
                    YamlConfiguration user = new YamlConfiguration();
                    user.load(verification);
                    if (user.isList("blocked-commands") && !user.getStringList("blocked-commands").equals(only)) {
                        plugin.getLogger().info("verification.yml: only the casino and the claw need the rules now (blocked-commands was " + user.getStringList("blocked-commands") + ").");
                        user.set("blocked-commands", only);
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(verification.toPath(), user.saveToString());
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not update blocked-commands in verification.yml: " + e.getMessage());
            }
            done.add("rules-only-casino");
            changed = true;
        }
        // 3.94.0, asked for by the owner: 6 games a session in a new order each time, no AFK Pool, and the BET menu no longer
        // opens by itself. Once; later edits stick.
        if (!done.contains("short-sessions")) {
            setOnce(plugin, "party.yml", java.util.Map.of("games.per-session", 6, "games.randomise", true, "betting.open-menu", false),
                    "a session is 6 games in a new order each time, and the BET menu no longer opens by itself");
            setOnce(plugin, "afk.yml", java.util.Map.of("pool.enabled", false), "the AFK Pool is off");
            done.add("short-sessions");
            changed = true;
        }
        // 3.95.0, asked for by the owner: the player's own head in the hotbar opens their profile. Once; a removed one stays away.
        if (!done.contains("profile-head")) {
            File hub = new File(plugin.getDataFolder(), GameFiles.path("hub-items.yml"));
            try {
                if (hub.exists()) {
                    YamlConfiguration user = new YamlConfiguration();
                    user.load(hub);
                    if (profileHead(user)) {
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(hub.toPath(), user.saveToString());
                        plugin.getLogger().info("hub-items.yml: the player's own head is in the hotbar and opens their profile.");
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not update hub-items.yml: " + e.getMessage());
            }
            done.add("profile-head");
            changed = true;
        }
        // 3.101.0, asked for by the owner: picture scoreboards, level tags and 500 levels.
        if (!done.contains("new-look")) {
            NewLook.run(plugin, "new-look");
            done.add("new-look");
            changed = true;
        }
        // 3.102.0, asked for by the owner: the level stands right against the tags after it.
        if (!done.contains("level-gap")) {
            NewLook.run(plugin, "level-gap");
            done.add("level-gap");
            changed = true;
        }
        // 4.0.0, asked for by the owner: hats and pets from the resource pack in place of the mobs, and both switched on.
        if (!done.contains("custom-hats")) {
            File cosmetics = new File(plugin.getDataFolder(), "cosmetics.yml");
            try {
                if (cosmetics.exists()) {
                    YamlConfiguration user = new YamlConfiguration();
                    user.load(cosmetics);
                    if (customHats(user)) {
                        com.phuwmc.core.core.AsyncWriter.atomicWrite(cosmetics.toPath(), user.saveToString());
                        plugin.getLogger().info("cosmetics.yml: hats and pets are on, with the new ones from the resource pack in place of the mobs.");
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not update the hats and pets in cosmetics.yml: " + e.getMessage());
            }
            done.add("custom-hats");
            changed = true;
        }
        if (changed) {
            applied.set("applied", done);
            applied.setComments("applied", List.of("Default-text updates PHUWMC has already applied. Don't edit."));
            try {
                record.getParentFile().mkdirs();
                com.phuwmc.core.core.AsyncWriter.atomicWrite(record.toPath(), applied.saveToString());
            } catch (Exception e) {
                plugin.getLogger().warning("Could not save data/applied-upgrades.yml: " + e.getMessage());
            }
        }
    }

    /** The mobs that were the pets up to 3.x go (one with another mob or price stays), and hats and pets are not "coming soon" any more. */
    public static boolean customHats(YamlConfiguration cosmetics) {
        boolean any = false;
        java.util.Map<String, Integer> old = java.util.Map.ofEntries(java.util.Map.entry("sheep", 300), java.util.Map.entry("chicken", 300), java.util.Map.entry("rabbit", 300),
                java.util.Map.entry("cat", 500), java.util.Map.entry("fox", 500), java.util.Map.entry("wolf", 500), java.util.Map.entry("turtle", 800), java.util.Map.entry("frog", 800),
                java.util.Map.entry("panda", 800), java.util.Map.entry("axolotl", 1000), java.util.Map.entry("bee", 1000), java.util.Map.entry("parrot", 1000),
                java.util.Map.entry("allay", 1500), java.util.Map.entry("camel", 1500), java.util.Map.entry("goat", 1500));
        for (var e : old.entrySet()) {
            String at = "pets." + e.getKey();
            if (e.getKey().equalsIgnoreCase(cosmetics.getString(at + ".mob")) && cosmetics.getInt(at + ".price") == e.getValue()) {
                cosmetics.set(at, null);
                any = true;
            }
        }
        List<String> soon = new ArrayList<>(cosmetics.getStringList("coming-soon"));
        if (soon.removeAll(List.of("hats", "pets"))) {
            cosmetics.set("coming-soon", soon);
            any = true;
        }
        if (cosmetics.isBoolean("wear-options.see-own-hat") && !cosmetics.getBoolean("wear-options.see-own-hat")) {
            cosmetics.set("wear-options.see-own-hat", true);
            any = true;
        }
        return any;
    }

    /** Adds the head that opens the profile, in the first free slot from the second on; false when there is one, or no room. */
    public static boolean profileHead(YamlConfiguration hub) {
        var items = hub.getConfigurationSection("items");
        if (items == null) {
            return false;
        }
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (String id : items.getKeys(false)) {
            taken.add(items.getInt(id + ".slot"));
            if (id.equals("profile") || items.getString(id + ".command", "").replace("/", "").strip().equalsIgnoreCase("menu profile")) {
                return false;
            }
        }
        for (int slot : new int[]{2, 8, 6, 4, 3, 7}) {
            if (!taken.contains(slot)) {
                var head = items.createSection("profile");
                head.set("slot", slot);
                head.set("material", "HEAD");
                head.set("name", "<primary><bold>Your profile");
                head.set("lore", List.of("<gray>Your level, wins, quests", "<gray>and friends.", "", "<highlight>» Click to open"));
                head.set("command", "menu profile");
                return true;
            }
        }
        return false;
    }

    /** Changes these values in a file the server has (a file or a setting it doesn't have gets the new defaults anyway). */
    private static void setOnce(JavaPlugin plugin, String name, java.util.Map<String, Object> values, String what) {
        File file = new File(plugin.getDataFolder(), GameFiles.path(name));
        if (!file.exists()) {
            return;
        }
        try {
            YamlConfiguration user = new YamlConfiguration();
            user.load(file);
            boolean any = false;
            for (var e : values.entrySet()) {
                if (user.isSet(e.getKey()) && !e.getValue().equals(user.get(e.getKey()))) {
                    user.set(e.getKey(), e.getValue());
                    any = true;
                }
            }
            if (any) {
                com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), user.saveToString());
                plugin.getLogger().info(name + ": " + what + ".");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not update " + name + ": " + e.getMessage());
        }
    }

    /**
     * hub-items.yml as the owner asked for it on 22 Dec 2026. Names, lore and materials someone wrote are kept.
     * Visible for tests. @return how many things changed
     */
    public static int hotbar(YamlConfiguration hub) {
        var items = hub.getConfigurationSection("items");
        if (items == null) {
            return 0;
        }
        int changed = 0;
        String compass = null, slime = null;
        for (String id : new ArrayList<>(items.getKeys(false))) {
            var item = items.getConfigurationSection(id);
            if (item == null) {
                continue;
            }
            String material = item.getString("material", "").toUpperCase(java.util.Locale.ROOT);
            String command = item.getString("command", "").trim().toLowerCase(java.util.Locale.ROOT);
            if (command.startsWith("/")) {
                command = command.substring(1);
            }
            if (material.equals("DIAMOND") || material.equals("EMERALD")) {
                items.set(id, null);
                changed++;
            } else if (material.equals("COMPASS") && compass == null) {
                compass = id;
                if (List.of("mg", "minigames", "menu minigames", "minigames menu", "mg menu", "game").contains(command)) {
                    item.set("command", "menu");
                    changed++;
                }
            } else if (material.equals("SLIME_BALL") && slime == null) {
                slime = id;
            }
        }
        // Slots: free 1, 5 and 9 of anything else first, then put the three in them.
        java.util.Map<String, Integer> want = new java.util.LinkedHashMap<>();
        if (slime != null) {
            want.put(slime, 1);
        }
        if (compass != null) {
            want.put(compass, 5);
        }
        boolean bed = items.getKeys(false).stream().anyMatch(id -> "lobby".equalsIgnoreCase(items.getString(id + ".command", "").replace("/", "").trim()));
        java.util.Set<Integer> taken = new java.util.HashSet<>(want.values());
        if (!bed) {
            taken.add(9);
        }
        for (String id : items.getKeys(false)) {
            if (want.containsKey(id) || !items.isConfigurationSection(id)) {
                continue;
            }
            int slot = items.getInt(id + ".slot", 0);
            if (taken.contains(slot)) {
                for (int free = 2; free <= 8; free++) {
                    int f = free;
                    if (!taken.contains(f) && items.getKeys(false).stream().noneMatch(o -> !o.equals(id) && items.getInt(o + ".slot", 0) == f)) {
                        items.set(id + ".slot", f);
                        changed++;
                        break;
                    }
                }
            }
            taken.add(items.getInt(id + ".slot", 0));
        }
        for (var e : want.entrySet()) {
            if (items.getInt(e.getKey() + ".slot", 0) != e.getValue()) {
                items.set(e.getKey() + ".slot", e.getValue());
                changed++;
            }
        }
        if (!bed) {
            items.set("lobby.slot", 9);
            items.set("lobby.material", "RED_BED");
            items.set("lobby.name", "<primary><bold>Lobby");
            items.set("lobby.lore", List.of("<gray>Back to the lobby.", "", "<highlight>» Click to leave"));
            items.set("lobby.command", "lobby");
            items.set("lobby.only-away-from-lobby", true);
            changed++;
        }
        return changed;
    }

    static final String STARS_LINE = "<gold>⭐</gold> <accent>%minigame_party_stars%";

    /**
     * Every sidebar in hud.yml that shows %coins% but no stars gets the stars line right under its coins line.
     * Visible for tests. @return how many sidebars changed
     */
    public static int insertStarsLine(YamlConfiguration hud) {
        var sidebars = hud.getConfigurationSection("sidebars");
        if (sidebars == null) {
            return 0;
        }
        int changed = 0;
        for (String id : sidebars.getKeys(false)) {
            String path = id + ".lines";
            if (!sidebars.isList(path)) {
                continue;
            }
            List<String> lines = new ArrayList<>(sidebars.getStringList(path));
            if (lines.stream().anyMatch(l -> l.contains("minigame_party_stars"))) {
                continue;
            }
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains("%coins%")) {
                    lines.add(i + 1, STARS_LINE);
                    sidebars.set(path, lines);
                    changed++;
                    break;
                }
            }
        }
        return changed;
    }

    /** @return how many values were replaced */
    static int upgradeFile(JavaPlugin plugin, File file, String oldResource, String newResource) {
        YamlConfiguration user = new YamlConfiguration();
        try {
            user.load(file);
        } catch (Exception e) {
            return 0; // the normal loader reports broken YAML
        }
        YamlConfiguration oldDefaults = resource(plugin, oldResource);
        YamlConfiguration newDefaults = resource(plugin, newResource);
        if (oldDefaults == null || newDefaults == null) {
            return 0;
        }
        int replaced = upgrade(user, oldDefaults, newDefaults);
        if (replaced > 0) {
            try {
                com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), user.saveToString());
            } catch (Exception e) {
                plugin.getLogger().warning("Could not update " + file.getName() + ": " + e.getMessage());
                return 0;
            }
        }
        return replaced;
    }

    /** Replaces values equal to the old default with the new default. Visible for tests. */
    public static int upgrade(YamlConfiguration user, YamlConfiguration oldDefaults, YamlConfiguration newDefaults) {
        int replaced = 0;
        for (String key : oldDefaults.getKeys(true)) {
            if (oldDefaults.isConfigurationSection(key) || !user.contains(key) || !newDefaults.contains(key)
                    || newDefaults.isConfigurationSection(key)) {
                continue;
            }
            Object current = user.get(key);
            Object old = oldDefaults.get(key);
            Object fresh = newDefaults.get(key);
            if (Objects.equals(current, old) && !Objects.equals(old, fresh)) {
                user.set(key, fresh);
                replaced++;
            }
        }
        return replaced;
    }

    /** Replaces a bundled image (e.g. the server icon) only if the server still has the old default. */
    private static void upgradeBinary(JavaPlugin plugin, String path, String newResource, String oldResource) {
        File file = new File(plugin.getDataFolder(), path);
        try (InputStream old = plugin.getResource(oldResource); InputStream fresh = plugin.getResource(newResource)) {
            if (old == null || fresh == null || !file.exists()) {
                return;
            }
            if (java.util.Arrays.equals(old.readAllBytes(), java.nio.file.Files.readAllBytes(file.toPath()))) {
                java.nio.file.Files.write(file.toPath(), fresh.readAllBytes());
                plugin.getLogger().info(path + ": replaced the old default with the new PHUWMC one.");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not update " + path + ": " + e.getMessage());
        }
    }

    static YamlConfiguration resource(JavaPlugin plugin, String path) {
        try (InputStream in = plugin.getResource(path)) {
            if (in == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }
}
