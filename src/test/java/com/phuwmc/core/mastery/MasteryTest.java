package com.phuwmc.core.mastery;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MasteryTest {

    private static MasterySettings from(YamlConfiguration own, List<String> warnings) {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/mastery.yml"));
        return MasterySettings.from(new Cfg("mastery.yml", own == null ? bundled : own, bundled, warnings::add));
    }

    @Test
    void playingAndWinningGiveLevels() {
        List<String> warnings = new ArrayList<>();
        MasterySettings s = from(null, warnings);
        assertEquals(List.of(), warnings);
        assertEquals(0, s.level(s.points(4, 0)));
        assertEquals(1, s.level(s.points(2, 1)), "two games and a win: 5 points");
        assertEquals(4, s.level(99));
        assertEquals(5, s.level(100));
        assertEquals(s.top(), s.level(5000));
    }

    @Test
    void theTagsColourFollowsTheLevel() {
        MasterySettings s = from(null, new ArrayList<>());
        assertEquals(java.util.Arrays.asList(null, null, "bronze", "silver", "gold", "diamond"), java.util.stream.IntStream.rangeClosed(0, 5).mapToObj(s::tier).toList());
        assertEquals("Gold Sumo", s.tag("sumo", "Sumo", 4));
        assertEquals("Diamond Pillars", s.tag("pillars", "Pillars of Fortune", 5));
        assertEquals("", s.tag("sumo", "Sumo", 1));
        // Two levels: the last one is still diamond.
        YamlConfiguration own = new YamlConfiguration();
        own.set("levels", List.of("1", "4"));
        assertEquals("gold", from(own, new ArrayList<>()).tier(1));
        assertEquals("diamond", from(own, new ArrayList<>()).tier(2));
    }

    @Test
    void badLevelsAreLeftOutAndNoneMeansTheUsualOnes() {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration own = new YamlConfiguration();
        own.set("levels", List.of("30", "ten", "10", "-4"));
        assertEquals(List.of(10, 30), from(own, warnings).levels());
        own.set("levels", List.of("none"));
        assertEquals(5, from(own, warnings).top());
        assertEquals(3, warnings.size());
    }
}
