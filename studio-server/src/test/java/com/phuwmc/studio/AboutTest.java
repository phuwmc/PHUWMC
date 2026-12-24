package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AboutTest {

    private static final Map<String, Object> FILE = Map.of("newgame", Map.of("name", "<gold><bold>Lava Rush</bold>", "description", List.of("Run up.", "Don't look down.")));

    private static String text(List<Map<String, Object>> embeds) {
        return embeds.stream().map(e -> e.get("title") + "\n" + e.get("description")).collect(Collectors.joining("\n"));
    }

    @Test
    void whatTheServerSaysIsWhatIsShown() {
        String list = "sumo:ready,tag:no-arena,hide:off,trivia:left-out,ladder:no-arena,newgame:ready", maps = "sumo|A|on|ready|;sumo|B|on|playing|;sumo|C|off|off|;tag|D|on|unfinished|x;ladder|E|on|playing|";
        List<About.Game> games = About.games(list, maps, FILE, new JsonObject(), true);
        assertEquals(List.of("ladder", "newgame", "sumo", "tag"), games.stream().map(About.Game::id).sorted().toList());
        String shown = text(About.embeds(games, About.defaults(), true));
        assertTrue(shown.contains("**Sumo**\n> Bare hands on one platform. Knock everyone off.\n> Status: 🟢 Online · 2 maps"), shown);
        assertTrue(shown.contains("> Status: 🔴 Offline"));
        // Its only map is being played: that is not offline.
        assertTrue(games.stream().filter(g -> g.id().equals("ladder")).findFirst().orElseThrow().online());
        // A game the Studio has never heard of is there too, with the words of minigames.yml.
        assertTrue(shown.contains("More Games\n**Lava Rush**\n> Run up. Don't look down."), shown);
        assertTrue(shown.contains("3 of 4 games"));
        // With the server off nothing can be played.
        assertFalse(text(About.embeds(About.games(list, maps, FILE, new JsonObject(), false), About.defaults(), false)).contains("🟢 Online"));
    }

    @Test
    void theOwnersWordsCountAndTheRestIsRefused() {
        JsonObject in = About.defaults();
        in.add("games", JsonParser.parseString("{\"sumo\":{\"text\":\" Push  them\",\"kind\":\"race\"},\"tag\":{\"hidden\":true},\"murder\":{\"kind\":\"nothing\"},\"BAD ID\":{\"text\":\"x\"}}"));
        JsonObject cfg = About.clean(in);
        assertEquals("{\"sumo\":{\"text\":\"Push them\",\"kind\":\"race\"},\"tag\":{\"hidden\":true}}", cfg.get("games").toString());
        String shown = text(About.embeds(About.games("sumo:ready,tag:ready", "", Map.of(), cfg.getAsJsonObject("games"), true), cfg, true));
        assertTrue(shown.contains("Race and Score\n**Sumo**\n> Push them"));
        assertFalse(shown.contains("Tag"));
        in.addProperty("ip", "play.example.com` @everyone");
        assertThrows(StudioServer.Refused.class, () -> About.clean(in));
    }

    @Test
    void itAlwaysFitsInOneMessage() {
        String list = IntStream.range(0, 45).mapToObj(i -> "game" + i + ":ready").collect(Collectors.joining(","));
        Map<String, Object> file = IntStream.range(0, 45).boxed().collect(Collectors.toMap(i -> "game" + i, i -> Map.of("name", "Game " + i, "description", List.of("word ".repeat(60)))));
        List<Map<String, Object>> embeds = About.embeds(About.games(list, "", file, new JsonObject(), true), About.defaults(), true);
        assertTrue(text(embeds).length() < 5800 && embeds.stream().allMatch(e -> String.valueOf(e.get("description")).length() <= 4096), "" + text(embeds).length());
        assertTrue(text(embeds).contains("Game 44"));
    }
}
