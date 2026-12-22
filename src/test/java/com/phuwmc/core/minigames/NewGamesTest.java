package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.blockparty.BlockPartyGame;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The games added with Nano Games: each has its settings file, is in the session's order, and is for 2 to 16 players. */
class NewGamesTest {

    private static final List<String> NEW = List.of("tag", "blockparty", "ladder", "sniper", "murder", "hunters", "hide", "colourrun", "territory", "trivia", "trytodeath", "slimewalls", "snowdown");

    @Test
    void eachIsSetUpForTwoToSixteenPlayers() {
        YamlConfiguration games = YamlConfiguration.loadConfiguration(new File("src/main/resources/minigames.yml"));
        YamlConfiguration party = YamlConfiguration.loadConfiguration(new File("src/main/resources/party.yml"));
        for (String id : NEW) {
            YamlConfiguration own = YamlConfiguration.loadConfiguration(new File("src/main/resources/games/" + id + ".yml"));
            assertEquals(16, own.getInt("max-players"), id + ".yml max-players");
            assertEquals(2, games.getInt("games." + id + ".min-players"), id + " min-players in minigames.yml");
            assertTrue(games.getBoolean("games." + id + ".enabled"), id + " is switched on");
            assertTrue(party.getStringList("games.order").contains(id), id + " is in party.yml's order");
            assertTrue(own.isList("scoreboard.lines"), id + ".yml has a sidebar");
        }
        assertEquals(19, party.getStringList("games.order").size(), "all nineteen games are in a session by default");
        assertEquals(5, games.getInt("games.sabotage.min-players"), "Sabotage needs five players");
    }

    @Test
    void blockPartyGetsFasterDownToItsShortest() {
        BlockPartyGame.Settings s = new BlockPartyGame.Settings(5, 600, 16, List.of(Material.RED_CONCRETE, Material.BLUE_CONCRETE), 3,
                8, 1, 2, 3, 3, 0, true, List.of(), List.of());
        assertEquals(8, s.findSeconds(1));
        assertEquals(8, s.findSeconds(2));
        assertEquals(7, s.findSeconds(3));
        assertEquals(6, s.findSeconds(5));
        assertEquals(3, s.findSeconds(50), "never shorter than the least");
    }
}
