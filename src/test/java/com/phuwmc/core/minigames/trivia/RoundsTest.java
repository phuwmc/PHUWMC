package com.phuwmc.core.minigames.trivia;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundsTest {

    private static final List<Material> POOL = List.of(Material.STONE, Material.DIRT, Material.SAND, Material.GLASS,
            Material.OBSIDIAN, Material.TNT, Material.CLAY);

    @Test
    void fiveDifferentBlocksWithTheAnswerAlwaysAmongThem() {
        TriviaGame.Question q = new TriviaGame.Question("Portal?", Material.OBSIDIAN, List.of(Material.CRYING_OBSIDIAN));
        Random r = new Random(1);
        for (int i = 0; i < 200; i++) {
            List<Material> c = Rounds.choices(q, POOL, r);
            assertEquals(5, c.size());
            assertEquals(5, new HashSet<>(c).size());
            assertTrue(c.contains(Material.OBSIDIAN));
            assertTrue(c.contains(Material.CRYING_OBSIDIAN), "its own wrong blocks come first");
        }
    }

    @Test
    void everyQuestionComesOnceBeforeAnyComesAgain() {
        List<TriviaGame.Question> all = List.of(new TriviaGame.Question("a", Material.STONE, List.of()),
                new TriviaGame.Question("b", Material.DIRT, List.of()), new TriviaGame.Question("c", Material.SAND, List.of()));
        Rounds rounds = new Rounds(all, new Random(2));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            seen.add(rounds.next().text());
        }
        assertEquals(3, seen.size());
    }

    @Test
    void theTimeToAnswerShrinksToTheFastest() {
        assertEquals(12, Rounds.answerSeconds(12, 6, 1));
        assertEquals(12, Rounds.answerSeconds(12, 6, 2));
        assertEquals(11, Rounds.answerSeconds(12, 6, 3));
        assertEquals(6, Rounds.answerSeconds(12, 6, 40));
    }

    @Test
    void everyBundledQuestionHasABlockAnswerAndWrongOnes() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/games/trivia.yml"));
        List<Map<?, ?>> qs = y.getMapList("questions");
        assertTrue(qs.size() >= 50, "a good bank to start with: " + qs.size());
        for (Map<?, ?> q : qs) {
            String text = String.valueOf(q.get("question"));
            Material answer = Material.matchMaterial(String.valueOf(q.get("answer")));
            assertNotNull(answer, text);
            for (Object w : (List<?>) q.get("wrong")) {
                Material m = Material.matchMaterial(String.valueOf(w));
                assertNotNull(m, text + ": " + w);
                assertTrue(m != answer, text + ": " + w);
            }
        }
    }
}
