package com.phuwmc.core.quests;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.levels.LevelCurve;
import com.phuwmc.core.levels.Progression;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestsTest {

    private static final Progression.Context CTX = new Progression.Context(true, 1_000_000_000L, true, LevelCurve.defaults(), 0, 0, false, Map.of());
    private static final Map<String, String> GAMES = Map.of("sumo", "Sumo", "pillars", "Pillars of Fortune", "tag", "Tag");

    @TempDir
    Path dir;

    private static QuestSettings bundled(List<String> warnings) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/quests.yml"));
        return QuestSettings.from(new Cfg("quests.yml", y, y, warnings::add));
    }

    private Database open() {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("q.db"));
        assertTrue(db.open());
        return db;
    }

    private static long coins(Database db, UUID id) throws Exception {
        return db.query(c -> CoinLedger.balance(c, id)).get();
    }

    @Test
    void theFileThatShipsIsRight() {
        List<String> warnings = new ArrayList<>();
        QuestSettings s = bundled(warnings);
        assertEquals(List.of(), warnings);
        assertEquals("Australia/Brisbane", s.zone().getId());
        QuestSettings.SIZES.forEach(size -> assertTrue(s.daily().get(size).size() >= 3, size));
        assertEquals(3, s.tiers().size());
        assertEquals(5, s.streakPay(1));
        assertEquals(35 + 50, s.streakPay(7));
        assertEquals(35, s.streakPay(8));
        assertEquals(35 + 50, s.streakPay(14));
        List<Goals.Goal> goals = Goals.all(s, GAMES);
        assertEquals(s.achievements().size() + 27, goals.size());
        assertEquals(goals.size(), goals.stream().map(Goals.Goal::id).collect(Collectors.toSet()).size());
        assertTrue(goals.stream().noneMatch(g -> g.name().contains("<")));
        // Before any server has said which games there are, "every game" is not one that is reached with none.
        assertTrue(Goals.all(s, Map.of()).stream().noneMatch(g -> g.id().equals("every-game")));
    }

    @Test
    void aDayHasOneOfEachSizeAndNoneOfYesterday() {
        QuestSettings s = bundled(new ArrayList<>());
        Set<String> yesterday = Set.of(), all = new HashSet<>();
        for (int i = 0; i < 60; i++) {
            String day = LocalDate.of(2026, 12, 24).plusDays(i).toString();
            List<QuestStore.Daily> picked = QuestStore.pick(s, day, yesterday, GAMES);
            assertEquals(picked, QuestStore.pick(s, day, yesterday, GAMES));
            assertEquals(3, picked.size());
            Set<String> ids = picked.stream().map(QuestStore.Daily::id).collect(Collectors.toSet());
            assertTrue(yesterday.stream().noneMatch(ids::contains), day);
            assertEquals(3, picked.stream().map(QuestStore.Daily::type).distinct().count(), day);
            picked.forEach(q -> assertFalse(q.text().contains("<")));
            assertTrue(QuestStore.pick(s, day, yesterday, Map.of()).stream().noneMatch(q -> q.type().equals("play-game")));
            all.addAll(ids);
            yesterday = ids;
        }
        assertTrue(all.size() >= 9, all.toString());
    }

    @Test
    void theFirstServerPicksForAll() throws Exception {
        Database db = open();
        QuestStore.Day one = new QuestStore.Day(List.of(new QuestStore.Daily("a", "win", "", 1, 5, 0, "Win")), List.of("sumo")), two = new QuestStore.Day(List.of(), List.of());
        assertEquals(one, db.transaction(c -> QuestStore.begin(c, "2026-12-24", one)).get());
        assertEquals(one, db.transaction(c -> QuestStore.begin(c, "2026-12-24", two)).get());
        assertEquals(two, db.transaction(c -> QuestStore.begin(c, "2026-12-25", two)).get());
        assertEquals(List.of("sumo"), db.query(QuestStore::lastGames).get());
        db.close();
    }

    @Test
    void questsAreCountedAndPaidOnce() throws Exception {
        Database db = open();
        QuestSettings s = bundled(new ArrayList<>());
        UUID id = UUID.randomUUID();
        List<QuestStore.Daily> quests = List.of(new QuestStore.Daily("a", "play-game", "sumo", 1, 10, 0, "Play Sumo"), new QuestStore.Daily("b", "different", "", 2, 20, 0, "Two"),
                new QuestStore.Daily("c", "minutes", "", 2, 40, 0, "Minutes"));
        String day = "2026-12-24";
        Map<String, Integer> did = Map.of("play", 1, "win", 1, "minutes", 45);
        assertEquals(List.of(), db.transaction(c -> QuestStore.count(c, id, day, quests, did, "tag", s, CTX)).get());
        assertEquals(List.of(), db.transaction(c -> QuestStore.count(c, id, day, quests, did, "tag", s, CTX)).get());
        assertEquals(List.of(new QuestStore.Step(0, false), new QuestStore.Step(1, false), new QuestStore.Step(90, false)), db.query(c -> QuestStore.steps(c, id, day, 3)).get());
        List<QuestStore.Done> done = db.transaction(c -> QuestStore.count(c, id, day, quests, did, "sumo", s, CTX)).get();
        assertEquals(List.of(0, 1, 2, -1), done.stream().map(QuestStore.Done::quest).toList());
        assertTrue(done.get(3).all());
        assertEquals(10 + 20 + 40 + 25, coins(db, id));
        assertEquals(List.of(), db.transaction(c -> QuestStore.count(c, id, day, quests, did, "sumo", s, CTX)).get());
        // Someone who left did not play it.
        UUID left = UUID.randomUUID();
        assertEquals(List.of(), db.transaction(c -> QuestStore.count(c, left, day, quests, Map.of("play", 0), "sumo", s, CTX)).get());
        assertEquals(0, coins(db, left));
        db.close();
    }

    @Test
    void aStreakGrowsADayAtATimeAndEndsWithAMissedOne() throws Exception {
        Database db = open();
        QuestSettings s = bundled(new ArrayList<>());
        UUID id = UUID.randomUUID();
        long want = 0;
        for (int i = 1; i <= 7; i++) {
            String day = LocalDate.of(2026, 12, 27).plusDays(i).toString();
            QuestStore.Visit v = db.transaction(c -> QuestStore.visit(c, id, day, s, CTX)).get();
            assertTrue(v.first());
            assertEquals(i, v.streak().days());
            want += s.streakPay(i);
            assertFalse(db.transaction(c -> QuestStore.visit(c, id, day, s, CTX)).get().first());
        }
        assertEquals(want, coins(db, id));
        assertEquals(new QuestStore.Streak(7, 7), db.query(c -> QuestStore.streak(c, id, "2027-01-04")).get());
        assertEquals(new QuestStore.Streak(0, 7), db.query(c -> QuestStore.streak(c, id, "2027-01-05")).get());
        QuestStore.Visit back = db.transaction(c -> QuestStore.visit(c, id, "2027-01-05", s, CTX)).get();
        assertEquals(new QuestStore.Streak(1, 7), back.streak());
        // A server whose clock is behind does not take a day back.
        assertFalse(db.transaction(c -> QuestStore.visit(c, id, "2027-01-03", s, CTX)).get().first());
        db.close();
    }

    @Test
    void whatWasDoneBeforeCountsAndIsPaidOnce() throws Exception {
        Database db = open();
        QuestSettings s = bundled(new ArrayList<>());
        UUID id = UUID.randomUUID();
        db.transaction(c -> {
            try (var st = c.createStatement()) {
                for (String game : List.of("sumo", "pillars", "party")) {
                    st.executeUpdate("INSERT INTO minigame_stats (uuid, game, played, wins, kills, play_ms) VALUES ('" + id + "', '" + game + "', 9, 1, 3, 3700000)");
                }
            }
            return null;
        }).get();
        List<Goals.Goal> goals = Goals.all(s, GAMES);
        Set<String> ids = db.transaction(c -> QuestStore.achieve(c, id, goals, GAMES.keySet(), s, CTX)).get().stream().map(d -> d.goal().id()).collect(Collectors.toSet());
        assertEquals(Set.of("games-10", "wins-1", "session-win", "game:sumo:hours:1", "game:pillars:hours:1"), ids);
        long paid = coins(db, id);
        assertTrue(paid > 0);
        assertEquals(List.of(), db.transaction(c -> QuestStore.achieve(c, id, goals, GAMES.keySet(), s, CTX)).get());
        assertEquals(paid, coins(db, id));
        db.transaction(c -> {
            try (var st = c.createStatement()) {
                st.executeUpdate("INSERT INTO minigame_stats (uuid, game, played) VALUES ('" + id + "', 'tag', 1)");
            }
            return null;
        }).get();
        assertEquals(List.of("every-game"), db.transaction(c -> QuestStore.achieve(c, id, goals, GAMES.keySet(), s, CTX)).get().stream().map(d -> d.goal().id()).toList());
        db.close();
    }
}
