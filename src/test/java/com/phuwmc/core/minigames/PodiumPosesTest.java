package com.phuwmc.core.minigames;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PodiumPosesTest {

    private static final List<String> KNOWN = List.of("standing", "arms-crossed", "cheering", "dab", "waving");

    @Test
    void noTwoFiguresShareAPose() {
        // Every place asks for the same two poses: the third gets one nobody has.
        List<List<String>> wanted = List.of(List.of("cheering", "dab"), List.of("cheering", "dab"), List.of("cheering", "dab"));
        for (int seed = 0; seed < 200; seed++) {
            List<String> got = Podium.choosePoses(wanted, KNOWN, 3, new Random(seed));
            assertEquals(3, got.size());
            assertEquals(3, new HashSet<>(got).size(), "all different: " + got);
            assertTrue(List.of("cheering", "dab").contains(got.get(0)));
            assertTrue(List.of("cheering", "dab").contains(got.get(1)));
            assertTrue(KNOWN.contains(got.get(2)));
        }
    }

    @Test
    void placesPickFromTheirOwnList() {
        List<List<String>> wanted = List.of(List.of("Cheering"), List.of("waving"), List.of("arms-crossed"));
        assertEquals(List.of("cheering", "waving", "arms-crossed"), Podium.choosePoses(wanted, KNOWN, 3, new Random(1)));
        assertEquals(List.of("cheering"), Podium.choosePoses(wanted, KNOWN, 1, new Random(1)), "one player, one figure");
    }

    @Test
    void noneMeansAPlainFigureAndUnknownNamesFallBack() {
        List<String> got = Podium.choosePoses(List.of(List.of("none"), List.of("nosuchpose"), List.of()), KNOWN, 3, new Random(2));
        assertNull(got.get(0));
        assertTrue(KNOWN.contains(got.get(1)));
        assertTrue(KNOWN.contains(got.get(2)));
        assertTrue(!got.get(1).equals(got.get(2)));
    }

    @Test
    void theShippedSettingsNameOnlyPosesTheModelHas() throws Exception {
        List<String> poses = PodiumModelFile.poses(getClass().getClassLoader().getResourceAsStream(PodiumModelFile.INFO_RESOURCE));
        assertEquals(13, poses.size(), "the 13 poses of the mockup (without sitting): " + poses);
        assertTrue(getClass().getClassLoader().getResource(PodiumModelFile.MODEL_RESOURCE) != null, "the model is in the jar");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getClassLoader().getResourceAsStream("minigames.yml"), StandardCharsets.UTF_8));
        for (String place : List.of("first", "second", "third")) {
            List<String> list = yml.getStringList("results.poses." + place);
            assertTrue(!list.isEmpty(), place);
            for (String p : list) {
                assertTrue(poses.contains(p), "results.poses." + place + ": " + p + " is a pose of the model");
            }
        }
    }
}
