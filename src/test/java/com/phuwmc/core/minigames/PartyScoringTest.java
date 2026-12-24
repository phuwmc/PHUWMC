package com.phuwmc.core.minigames;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nano Games: places, points, the final order, stars and bets. */
class PartyScoringTest {

    private final UUID a = new UUID(0, 1), b = new UUID(0, 2), c = new UUID(0, 3), d = new UUID(0, 4);
    private static final List<Integer> TABLE = List.of(10, 7, 5, 3, 2, 1);

    @Test
    void placesPayTheTableAndNothingAfterIt() {
        assertEquals(10, PartyScoring.points(TABLE, 0, 1));
        assertEquals(1, PartyScoring.points(TABLE, 0, 6));
        assertEquals(0, PartyScoring.points(TABLE, 0, 7), "after the list: other-places");
        assertEquals(4, PartyScoring.points(TABLE, 4, 9));
        assertEquals(0, PartyScoring.points(TABLE, 4, 0), "no place (left the game), no points");
    }

    @Test
    void tiedPlayersShareAPlaceAndTheNextIsSkipped() {
        Map<UUID, Integer> places = PartyScoring.places(List.of(List.of(a, b), List.of(c), List.of(d)), false);
        assertEquals(Map.of(a, 1, b, 1, c, 3, d, 4), places);
    }

    @Test
    void theTwoSidesOfATeamGameAreFirstAndSecond() {
        Map<UUID, Integer> places = PartyScoring.places(List.of(List.of(a, b), List.of(c, d)), true);
        assertEquals(Map.of(a, 1, b, 1, c, 2, d, 2), places);
    }

    @Test
    void aPlayerIsOnlyPlacedOnce() {
        assertEquals(Map.of(a, 1, b, 2), PartyScoring.places(List.of(List.of(a), List.of(a, b)), false));
    }

    @Test
    void theFinalOrderIsByScoreThenByFirstPlaces() {
        Map<UUID, String> names = new LinkedHashMap<>();
        names.put(a, "Ace");
        names.put(b, "Bea");
        names.put(c, "Cy");
        names.put(d, "Dee");
        Map<UUID, Integer> totals = Map.of(a, 17, b, 17, c, 20, d, 17);
        Map<UUID, List<Integer>> places = new HashMap<>();
        places.put(a, List.of(2, 1));   // one win
        places.put(b, List.of(1, 2));   // one win, one second: level with Ace
        places.put(c, List.of(1, 1));
        places.put(d, List.of(2, 2));   // no win
        List<UUID> ranking = PartyScoring.ranking(Map.of(), totals, places, names);
        assertEquals(List.of(c, a, b, d), ranking);
        assertEquals(Map.of(c, 1, a, 2, b, 2, d, 4), PartyScoring.positions(ranking, Map.of(), totals, places),
                "players level in everything share a position, and the next one is skipped");
    }

    @Test
    void coinsDecideAndStarsBreakATie() {
        Map<UUID, String> names = new LinkedHashMap<>();
        names.put(a, "Ace");
        names.put(b, "Bea");
        Map<UUID, List<Integer>> places = Map.of(a, List.of(1), b, List.of(1));
        assertEquals(List.of(a, b), PartyScoring.ranking(Map.of(a, 0, b, 3), Map.of(a, 50, b, 40), places, names), "more coins beat more stars");
        assertEquals(List.of(b, a), PartyScoring.ranking(Map.of(a, 1, b, 2), Map.of(a, 30, b, 30), places, names), "level on coins: stars decide");
    }

    @Test
    void aWinningBetReturnsTheStakeTimesThePayout() {
        assertEquals(20, PartyScoring.winnings(10, 2.0));
        assertEquals(8, PartyScoring.winnings(5, 1.5), "7.5 rounds up");
        assertEquals(3, PartyScoring.winnings(3, 1.0), "never less than the stake");
    }

    @Test
    void ordinals() {
        assertEquals("1st", PartyScoring.ordinal(1));
        assertEquals("2nd", PartyScoring.ordinal(2));
        assertEquals("3rd", PartyScoring.ordinal(3));
        assertEquals("11th", PartyScoring.ordinal(11));
        assertEquals("22nd", PartyScoring.ordinal(22));
    }

    @Test
    void theSidebarKeepsToFifteenLines() {
        List<String> lines = new ArrayList<>(List.of("", "Nano Games", "Score"));
        for (int i = 0; i < 8; i++) {
            lines.add("line " + i);
            lines.add("");
        }
        List<String> fitted = PartyGames.fit(lines, 15);
        assertTrue(fitted.size() <= 15);
        assertEquals("", fitted.get(0), "the blank line at the top stays");
        assertTrue(fitted.contains("line 7"), "blank lines go before any text does: " + fitted);
    }

    @Test
    void theBetsLineIsAddedOnce() {
        assertEquals(List.of("a", "bet", "b"), PartyGames.withBet(List.of("a", "b"), "bet", 1));
        assertEquals(List.of("a"), PartyGames.withBet(List.of("a"), "", 1), "switched off");
        List<String> own = List.of("My bet: %mg_party_bet%");
        assertEquals(own, PartyGames.withBet(own, "bet", 1), "the owner's own line is not doubled");
    }

    @Test
    void disablingAGameRewritesOnlyThatLine() {
        String text = "# top\nname: x\ngames:\n  # the order\n  order: [a, b]\n  disabled: []\n  randomise: false\nplayers:\n  min: 2\n";
        String out = PartyGames.replaceDisabled(text, "  disabled: [sumo]");
        assertEquals(text.replace("  disabled: []", "  disabled: [sumo]"), out);
        // A list written over several lines is replaced whole.
        String multi = "games:\n  disabled:\n    - sumo\n    - ctw\n  randomise: false\n";
        assertEquals("games:\n  disabled: []\n  randomise: false\n", PartyGames.replaceDisabled(multi, "  disabled: []"));
        // No such line yet: it is added to the games section.
        assertEquals("games:\n  order: [a]\n  disabled: [a]\nplayers:\n  min: 2\n",
                PartyGames.replaceDisabled("games:\n  order: [a]\nplayers:\n  min: 2\n", "  disabled: [a]"));
        assertEquals("name: x\ngames:\n  disabled: [a]\n", PartyGames.replaceDisabled("name: x\n", "  disabled: [a]"));
    }

    @Test
    void theShippedFileNamesTheFiveGamesAndTheDefaultPoints() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new File("src/main/resources/party.yml"));
        assertEquals(List.of("turfwars", "buildbattle", "sumo", "ctw", "pillars"), y.getStringList("games.order").subList(0, 5), "the first five games come first");
        assertEquals(List.of(10, 7, 5, 3, 2, 1), y.getIntegerList("scoring.points"));
        YamlConfiguration games = new YamlConfiguration();
        games.load(new File("src/main/resources/minigames.yml"));
        for (String id : y.getStringList("games.order")) {
            assertTrue(games.contains("games." + id), id + " is a game in minigames.yml");
        }
        YamlConfiguration messages = new YamlConfiguration();
        messages.load(new File("src/main/resources/messages.yml"));
        for (String key : List.of("closed", "no-games", "starting", "game", "points", "next", "next-final", "skipped", "results",
                "results-line", "results-you", "reward", "bets-open", "bet-placed", "bet-won", "bet-lost", "star", "replay")) {
            assertTrue(messages.contains("minigames.party." + key), "messages.yml has minigames.party." + key);
        }
    }

    @Test
    void withStarsFirstTheMostStarsWinsAndCoinsBreakATie() {
        UUID rich = new UUID(0, 1), star = new UUID(0, 2), both = new UUID(0, 3);
        Map<UUID, String> names = new LinkedHashMap<>();
        names.put(rich, "Rich");
        names.put(star, "Star");
        names.put(both, "Both");
        Map<UUID, Integer> stars = Map.of(rich, 0, star, 2, both, 2), coins = Map.of(rich, 500, star, 40, both, 90);
        try {
            PartyScoring.starsFirst = true;
            assertEquals(List.of(both, star, rich), PartyScoring.ranking(stars, coins, new HashMap<>(), names));
            PartyScoring.starsFirst = false;
            assertEquals(List.of(rich, both, star), PartyScoring.ranking(stars, coins, new HashMap<>(), names));
        } finally {
            PartyScoring.starsFirst = false;
        }
    }
}
