package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PHUWMC does not receive votes. CustomVoting and NuVotifier do. These checks lock that:
 * no vote command, no vote port, the old {@code votes} table is unused, and a leftover
 * {@code modules.votes} line is only a warning.
 */
class VoteCoexistenceTest {

    @Test
    void retiredVotesKeyIsNotAModule() {
        assertFalse(CoreSettings.MODULE_IDS.contains("votes"));
        assertTrue(CoreSettings.RETIRED.containsKey("votes"));
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());
        YamlConfiguration user = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());
        user.set("modules.votes", true);
        List<String> warnings = new ArrayList<>();
        CoreSettings settings = CoreSettings.from(new Cfg("config.yml", user, bundled, warnings::add));
        assertFalse(settings.modules().containsKey("votes"));
        assertFalse(settings.moduleEnabled("votes"));
        assertTrue(settings.moduleEnabled("chat"));
        assertEquals(1, warnings.size());
        assertTrue(warnings.getFirst().startsWith("modules.votes:"));
        assertTrue(warnings.getFirst().contains("removed from PHUWMC"));
        assertFalse(warnings.getFirst().contains("8192"));
    }

    @Test
    void votesTableIsCreatedAndNeverRead() throws Exception {
        boolean created = false;
        for (String[] migration : Database.MIGRATIONS) {
            for (String sql : migration) {
                String lower = sql.toLowerCase();
                assertFalse(lower.contains("drop table votes"), sql);
                assertFalse(lower.contains("from votes") || lower.contains("into votes") || lower.contains("update votes"), sql);
                if (sql.contains("CREATE TABLE votes")) {
                    created = true;
                }
            }
        }
        assertTrue(created, "schema 6 still creates the votes table");
        try (var walk = Files.walk(Path.of("src/main/java"))) {
            for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                String lower = source.toLowerCase();
                assertFalse(lower.contains("from votes") || lower.contains("into votes") || lower.contains("update votes"),
                        file.toString());
                assertFalse(source.contains("\"vote\""), file.toString());
                assertFalse(source.contains("8192") || source.contains("ServerSocket") || source.contains("VotifierEvent"),
                        file.toString());
            }
        }
    }

    @Test
    void pluginAndRanksDoNotClaimVotePermissions() throws Exception {
        List<String> plugin = Files.readAllLines(Path.of("src/main/resources/plugin.yml"));
        assertTrue(plugin.stream().anyMatch(l -> l.startsWith("softdepend:")));
        assertTrue(plugin.stream().noneMatch(l -> l.startsWith("depend:")));
        assertTrue(plugin.stream().noneMatch(l -> l.strip().equals("vote:") || l.strip().startsWith("vote:")));
        String ranks = Files.readString(Path.of("src/main/resources/ranks.yml"));
        assertFalse(ranks.contains("votifier"));
        assertFalse(ranks.contains("customvoting"));
        assertFalse(ranks.contains("phuwmc.vote"));
        assertFalse(Files.exists(Path.of("src/main/resources/votes.yml")));
    }

    @Test
    void allowlistUpgradeAddsPlayerVoteCommandsAndKeepsEdits() throws Exception {
        Path oldFile = Path.of("src/main/resources/upgrades/vote-allowlist/commands.yml");
        Path freshFile = Path.of("src/main/resources/commands.yml");
        YamlConfiguration old = YamlConfiguration.loadConfiguration(oldFile.toFile());
        YamlConfiguration fresh = YamlConfiguration.loadConfiguration(freshFile.toFile());
        assertEquals(List.of("trigger"), old.getStringList("command-visibility.allowed"));
        assertEquals(List.of("trigger", "vote", "votes", "votetop"), fresh.getStringList("command-visibility.allowed"));

        YamlConfiguration user = YamlConfiguration.loadConfiguration(oldFile.toFile());
        assertEquals(1, DefaultsUpgrade.upgrade(user, old, fresh));
        assertEquals(List.of("trigger", "vote", "votes", "votetop"), user.getStringList("command-visibility.allowed"));

        YamlConfiguration custom = YamlConfiguration.loadConfiguration(oldFile.toFile());
        custom.set("command-visibility.allowed", List.of("trigger", "shop"));
        assertEquals(0, DefaultsUpgrade.upgrade(custom, old, fresh));
        assertEquals(List.of("trigger", "shop"), custom.getStringList("command-visibility.allowed"));
    }
}
