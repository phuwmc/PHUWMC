package com.phuwmc.core.minigames.turfwars;

import com.phuwmc.core.core.DefaultsUpgrade;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A server's turfwars.yml from before lives and faster capture is brought up to date, once. */
class TurfSettingsUpgradeTest {

    private static YamlConfiguration yml(String path) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + path));
    }

    @Test
    void theShippedSettingsAreThreeLinesAKillFiveLivesAndThirtySecondsToGetBack() {
        YamlConfiguration now = yml("games/turfwars.yml");
        assertEquals(3, now.getInt("lines-per-kill.first-round"));
        assertEquals(1, now.getInt("lines-per-kill.more-each-round"));
        assertEquals(5, now.getInt("lives"));
        assertEquals(30, now.getInt("return-to-turf.seconds"));
        assertTrue(now.getStringList("scoreboard.lines").stream().anyMatch(l -> l.contains("%mg_lives_bar%")));
    }

    @Test
    void anUntouchedOlderFileGetsTheFasterCaptureAndTheNewSidebar() {
        for (String old : new String[]{"upgrades/turf-lives-0/turfwars.yml", "upgrades/turf-lives/turfwars.yml"}) {
            YamlConfiguration user = yml(old);
            assertEquals(1, user.getInt("lines-per-kill.first-round"), old);
            int changed = DefaultsUpgrade.upgrade(user, yml(old), yml("games/turfwars.yml"));
            assertTrue(changed >= 2, old + ": " + changed);
            assertEquals(3, user.getInt("lines-per-kill.first-round"), old);
            assertEquals(yml("games/turfwars.yml").getStringList("scoreboard.lines"), user.getStringList("scoreboard.lines"), old);
        }
    }

    @Test
    void aFileStillOnThreeLivesGetsFiveAndOneTheOwnerSetKeepsIt() {
        YamlConfiguration user = yml("upgrades/turf-lives-5/turfwars.yml");
        assertEquals(3, user.getInt("lives"));
        DefaultsUpgrade.upgrade(user, yml("upgrades/turf-lives-5/turfwars.yml"), yml("games/turfwars.yml"));
        assertEquals(5, user.getInt("lives"));
        YamlConfiguration own = yml("upgrades/turf-lives-5/turfwars.yml");
        own.set("lives", 4);
        DefaultsUpgrade.upgrade(own, yml("upgrades/turf-lives-5/turfwars.yml"), yml("games/turfwars.yml"));
        assertEquals(4, own.getInt("lives"));
    }

    @Test
    void whatTheOwnerChangedIsKept() {
        YamlConfiguration user = yml("upgrades/turf-lives/turfwars.yml");
        user.set("lines-per-kill.first-round", 2);
        user.set("combat-seconds", 45);
        DefaultsUpgrade.upgrade(user, yml("upgrades/turf-lives/turfwars.yml"), yml("games/turfwars.yml"));
        assertEquals(2, user.getInt("lines-per-kill.first-round"));
        assertEquals(45, user.getInt("combat-seconds"));
    }
}
