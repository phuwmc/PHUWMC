package com.phuwmc.core.ranks;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Adds the permissions of new PHUWMC features to an existing ranks.yml, once.
 *
 * Only ranks with the standard ids (patron, mod, admin) are changed, only nodes that the rank
 * doesn't already list (granted or denied with "-") are added, and the upgrade is
 * recorded in applied-upgrades so removing a node later is respected.
 */
final class RanksUpgrade {

    /** upgrade id -> (rank id -> nodes). Ranks inherit, so Admin gets Mod's nodes via "inherits". */
    static final Map<String, Map<String, List<String>>> UPGRADES = new LinkedHashMap<>();

    static {
        UPGRADES.put("2.0-staff-commands", Map.of(
                "mod", List.of(
                        "phuwmc.gamemode.survival", "phuwmc.gamemode.creative", "phuwmc.gamemode.spectator",
                        "phuwmc.fly", "phuwmc.playtime.others", "phuwmc.coins.others",
                        "phuwmc.kick", "phuwmc.warn", "phuwmc.mute", "phuwmc.unmute", "phuwmc.ban", "phuwmc.unban",
                        "phuwmc.freeze", "phuwmc.unfreeze", "phuwmc.history",
                        "phuwmc.vanish", "phuwmc.vanish.see", "phuwmc.moderation.notify"),
                "admin", List.of(
                        "phuwmc.gamemode.others", "phuwmc.fly.others", "phuwmc.moderation.unlimited",
                        "phuwmc.banish", "phuwmc.coins.give")));
        UPGRADES.put("3.0-verification-levels", Map.of(
                "mod", List.of("phuwmc.verify.check", "phuwmc.level.others"),
                "admin", List.of("phuwmc.verify.reset", "phuwmc.level.admin")));
        UPGRADES.put("3.1-antispam", Map.of("mod", List.of("phuwmc.antispam.bypass")));
        UPGRADES.put("4.0-moderation-gui", Map.of("mod", List.of("phuwmc.moderation.gui")));
        // Minecraft's own /tp (and /teleport) for staff only: Mods, and Admins through inheriting.
        UPGRADES.put("5.0-staff-teleport", Map.of("mod", List.of("minecraft.command.teleport", "minecraft.command.tp")));
        // /hideplayers became a Patron perk (it used to be everyone's): Patrons get it, Mods (who inherit
        // Patron) are denied it, and Admins (who inherit Mod) get it back. A "-node" entry is a denial.
        UPGRADES.put("6.0-hideplayers-patron", Map.of(
                "patron", List.of("phuwmc.hideplayers"),
                "mod", List.of("-phuwmc.hideplayers"),
                "admin", List.of("phuwmc.hideplayers")));
        // Minigames and per-world inventories. Mods can see and watch matches; setup and stopping a match are for Admins, and only
        // Admins keep one inventory across world groups (never inside a game: games always clear).
        UPGRADES.put("7.0-minigames-inventories", Map.of(
                "mod", List.of("phuwmc.minigames.mod"),
                "admin", List.of("phuwmc.minigames.admin", "phuwmc.inventories.admin", "phuwmc.inventories.bypass")));
        // /gmc is refused in the lobby and in minigames without this: Admins have it, Mods don't.
        UPGRADES.put("8.0-creative-anywhere", Map.of("admin", List.of("phuwmc.gamemode.anywhere")));
        // /hideplayers is gone: its node (and its denial) is taken off the ranks. A "~node" entry removes it.
        UPGRADES.put("9.0-hideplayers-removed", Map.of(
                "patron", List.of("~phuwmc.hideplayers"),
                "mod", List.of("~phuwmc.hideplayers"),
                "admin", List.of("~phuwmc.hideplayers")));
        // Chat colours are for Patrons (asked for by the owner, 1 Jan 2027); the ranks above inherit it.
        UPGRADES.put("11.0-chat-colours-patron", Map.of("patron", List.of("phuwmc.cosmetics.chatcolours")));
    }

    private RanksUpgrade() {
    }

    private static final String PICTURES = "10.0-tag-pictures", BOOSTER = "10.1-booster-by-itself";

    /**
     * The owner's rank design (25 Dec 2026): the name has the colour of the rank's picture, and there is a tag for
     * event winners. Once; the colours can be changed again afterwards.
     */
    private static void pictures(YamlConfiguration yaml, Logger logger) {
        Map<String, String> colours = Map.of("manager", "#EE3F8E", "staff", "#BD42FF", "patron", "#F09A08", "guest", "#7C8494");
        ConfigurationSection ranks = yaml.getConfigurationSection("ranks");
        for (String id : ranks == null ? List.<String>of() : List.copyOf(ranks.getKeys(false))) {
            ConfigurationSection rank = ranks.getConfigurationSection(id);
            String colour = rank == null ? null : colours.get(String.valueOf(com.phuwmc.core.core.Pictures.rank(id,
                    com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(rank.getString("display-name", id))))));
            if (colour != null) {
                logger.info("ranks.yml: rank '" + id + "' and its players' names are now " + colour + " (were " + rank.getString("prefix-color", "-") + " and " + rank.getString("name-color", "-") + ").");
                rank.set("prefix-color", colour);
                rank.set("name-color", colour);
            }
        }
        List<String> have = new ArrayList<>();
        ConfigurationSection tags = yaml.getConfigurationSection("tags");
        if (tags == null) {
            return; // a file without tags has all of the shipped ones; writing one here would hide the others
        }
        for (String id : List.copyOf(tags.getKeys(false))) {
            have.add(String.valueOf(com.phuwmc.core.core.Pictures.tag(id, String.valueOf(tags.getString(id + ".name", id)))));
        }
        for (String[] t : new String[][]{{"event", "tag_event", "Event Winner", "<#F2A728>Event Winner"}}) {
            if (!have.contains(t[1])) {
                yaml.set("tags." + t[0] + ".name", t[2]);
                yaml.set("tags." + t[0] + ".display", t[3]);
                yaml.set("tags." + t[0] + ".permissions", List.of());
                logger.info("ranks.yml: added the tag " + t[2] + " (/rank tag add <player> " + t[0] + ").");
            }
        }
    }

    static void apply(File file, Logger logger) {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (Exception e) {
            return; // the normal loader reports broken YAML
        }
        List<String> applied = new ArrayList<>(yaml.getStringList("applied-upgrades"));
        boolean changed = false;
        for (Map.Entry<String, Map<String, List<String>>> upgrade : UPGRADES.entrySet()) {
            if (applied.contains(upgrade.getKey())) {
                continue;
            }
            for (Map.Entry<String, List<String>> e : upgrade.getValue().entrySet()) {
                ConfigurationSection rank = yaml.getConfigurationSection("ranks." + e.getKey());
                if (rank == null) {
                    continue;
                }
                List<String> perms = new ArrayList<>(rank.getStringList("permissions"));
                List<String> added = new ArrayList<>();
                List<String> removed = new ArrayList<>();
                for (String node : e.getValue()) {
                    if (node.startsWith("~")) {
                        String gone = node.substring(1);
                        if (perms.remove(gone) | perms.remove("-" + gone)) {
                            removed.add(gone);
                        }
                        continue;
                    }
                    String bare = node.startsWith("-") ? node.substring(1) : node;
                    if (!perms.contains(bare) && !perms.contains("-" + bare)) {
                        perms.add(node);
                        added.add(node);
                    }
                }
                if (!removed.isEmpty()) {
                    rank.set("permissions", perms);
                    logger.info("ranks.yml: took " + String.join(", ", removed) + " off rank '" + e.getKey()
                            + "' (the feature it was for no longer exists).");
                }
                if (!added.isEmpty()) {
                    rank.set("permissions", perms);
                    logger.info("ranks.yml: gave rank '" + e.getKey() + "' the new permissions " + String.join(", ", added)
                            + " (a - in front denies it). Remove any you don't want (or deny them with \"-node\").");
                }
            }
            applied.add(upgrade.getKey());
            changed = true;
        }
        if (!applied.contains(PICTURES)) {
            pictures(yaml, logger);
            applied.add(PICTURES);
            changed = true;
        }
        if (!applied.contains(BOOSTER)) {
            // 3.88 had Booster as a tag that staff give; now who boosts the Discord server gets it by itself.
            if ("Booster".equals(yaml.getString("tags.booster.name")) && yaml.getStringList("tags.booster.permissions").isEmpty()) {
                yaml.set("tags.booster", null);
                logger.info("ranks.yml: took out the tag Booster. Who boosts the Discord server with a linked account gets it by itself (cosmetics.yml).");
            }
            applied.add(BOOSTER);
            changed = true;
        }
        if (changed) {
            yaml.set("applied-upgrades", applied);
            yaml.setComments("applied-upgrades", List.of(
                    "Permission updates PHUWMC has already added to this file. Don't edit."));
            try {
                com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), yaml.saveToString());
            } catch (Exception e) {
                logger.warning("Could not add new permissions to ranks.yml: " + e.getMessage());
            }
        }
    }
}
