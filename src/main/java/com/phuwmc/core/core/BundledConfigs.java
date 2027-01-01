package com.phuwmc.core.core;

import java.util.List;

/**
 * YAML copied out of the jar into plugins/PHUWMC/ on startup, whether or not that module is on.
 * plugin.yml is the plugin descriptor and is not one of these files.
 */
public final class BundledConfigs {

    public static final List<String> FILES = List.of(
            "config.yml", "messages.yml", "ranks.yml", "chat.yml", "tab.yml",
            "motd.yml", "holograms.yml", "spawn.yml", "nametags.yml", "afk.yml",
            "commands.yml", "economy.yml", "playtime.yml", "moderation.yml", "branding.yml", "calm.yml", "moments.yml",
            "levels.yml", "level-rewards.yml", "antispam.yml", "community-rewards.yml", "first-join.yml",
            "moderation-gui.yml", "announcements.yml", "challenges.yml", "quests.yml", "mastery.yml", "teams.yml", "ambient-sounds.yml",
            "hud.yml",
            "back.yml", "graves.yml", "homes.yml", "portals.yml", "rules.yml", "sleep.yml", "launchpads.yml", "cosmetics.yml", "casino.yml", "weather-time.yml", "arrows.yml", "teleport-fade.yml", "hub-items.yml", "coinparty.yml", "boards.yml", "parkour.yml", "particle-areas.yml", "music.yml", "worlds.yml", "tpa.yml", "death-messages.yml",
            "verification.yml", "menus.yml", "minigames.yml", "inventories.yml", "pillars.yml", "sumo.yml", "buildbattle.yml", "turfwars.yml", "ctw.yml", "party.yml", "tag.yml", "sabotage.yml", "snowdown.yml", "slimewalls.yml", "trytodeath.yml", "trivia.yml", "territory.yml", "colourrun.yml", "hide.yml", "hunters.yml", "murder.yml", "sniper.yml", "ladder.yml", "blockparty.yml");

    private BundledConfigs() {
    }
}
