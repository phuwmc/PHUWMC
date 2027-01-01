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
    void playtimeIsPaidOnceAndNotForTimeAway() throws Exception {
        QuestSettings s = bundled(new ArrayList<>());
        assertEquals(21, s.playtime().size());
        assertEquals(1, s.playtime().get(0).hours());
        UUID id = UUID.randomUUID();
        Database db = open();
        try {
            List<Object> got = db.transaction(c -> {
                try (var st = c.createStatement()) {
                    // Six hours on the server, of which two and a half AFK: three and a half count, so 1, 2 and 3 hours.
                    st.executeUpdate("INSERT INTO playtime(uuid, total_ms, afk_ms) VALUES('" + id + "', 21600000, 9000000)");
                }
                List<Object> out = new ArrayList<>();
                out.add(QuestStore.claimPlaytime(c, id, 5, s, CTX));
                out.add(QuestStore.claimPlaytime(c, id, 2, s, CTX).coins());
                out.add(QuestStore.claimPlaytime(c, id, 2, s, CTX));
                out.add(QuestStore.claimPlaytime(c, id, 0, s, CTX).coins());
                out.add(QuestStore.claimPlaytime(c, id, 0, s, CTX));
                out.add(new java.util.TreeSet<>(QuestStore.claimedHours(c, id)));
                return out;
            }).get();
            assertEquals(java.util.Arrays.asList(null, 15L, null, 30L, null, new java.util.TreeSet<>(Set.of(1, 2, 3))), got);
            assertEquals(45, coins(db, id));
        } finally {
            db.close();
        }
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
            QuestStore.Visit v = db.transaction(c -> QuestStore.visit(c, id, day, s)).get();
            assertTrue(v.first());
            assertEquals(i, v.streak().days());
            assertFalse(db.transaction(c -> QuestStore.visit(c, id, day, s)).get().first());
            want += s.streakPay(i);
            if (i == 2 || i == 7) { // nothing is paid before it is claimed, and days that wait are claimed together
                assertEquals(i == 2 ? Set.of(1, 2) : Set.of(3, 4, 5, 6, 7), db.query(c -> QuestStore.ready(c, id, day)).get());
                assertTrue(coins(db, id) < want);
                assertTrue(db.transaction(c -> QuestStore.claimDays(c, id, day, s, CTX)).get().coins() > 0);
                assertEquals(want, coins(db, id));
                assertEquals(null, db.transaction(c -> QuestStore.claimDays(c, id, day, s, CTX)).get());
                assertEquals(Set.of(), db.query(c -> QuestStore.ready(c, id, day)).get());
            }
        }
        assertEquals(want, coins(db, id));
        assertEquals(new QuestStore.Streak(7, 7), db.query(c -> QuestStore.streak(c, id, "2027-01-04")).get());
        assertEquals(new QuestStore.Streak(0, 7), db.query(c -> QuestStore.streak(c, id, "2027-01-05")).get());
        QuestStore.Visit back = db.transaction(c -> QuestStore.visit(c, id, "2027-01-05", s)).get();
        assertEquals(new QuestStore.Streak(1, 7), back.streak());
        assertEquals(null, back.gift());
        // A server whose clock is behind does not take a day back.
        assertFalse(db.transaction(c -> QuestStore.visit(c, id, "2027-01-03", s)).get().first());
        db.close();
    }

    @Test
    void aRewardThatWasNotClaimedWaitsForItsWeekOnly() throws Exception {
        Database db = open();
        QuestSettings s = bundled(new ArrayList<>());
        UUID id = UUID.randomUUID();
        LocalDate start = LocalDate.of(2027, 1, 1);
        for (int i = 0; i < 9; i++) {
            String day = start.plusDays(i).toString();
            db.transaction(c -> QuestStore.visit(c, id, day, s)).get();
        }
        // Day 9: the first week is over; days 8 and 9 wait. The day after, before they come online, they still do.
        assertEquals(Set.of(8, 9), db.query(c -> QuestStore.ready(c, id, "2027-01-09")).get());
        assertEquals(Set.of(8, 9), db.query(c -> QuestStore.ready(c, id, "2027-01-10")).get());
        // The streak ended: they are gone, and only the new first day waits.
        assertEquals(Set.of(), db.query(c -> QuestStore.ready(c, id, "2027-01-11")).get());
        assertEquals(null, db.transaction(c -> QuestStore.claimDays(c, id, "2027-01-11", s, CTX)).get());
        db.transaction(c -> QuestStore.visit(c, id, "2027-01-11", s)).get();
        assertEquals(Set.of(1), db.query(c -> QuestStore.ready(c, id, "2027-01-11")).get());
        db.transaction(c -> QuestStore.claimDays(c, id, "2027-01-11", s, CTX)).get();
        assertEquals(s.streakPay(1), coins(db, id));
        db.close();
    }

    @Test
    void whoWasAwayForLongFindsAGift() throws Exception {
        Database db = open();
        QuestSettings s = bundled(new ArrayList<>());
        assertEquals(null, s.gift(13));
        assertEquals(14, s.gift(29).days());
        assertEquals(90, s.gift(400).days());
        UUID id = UUID.randomUUID(), old = UUID.randomUUID();
        assertEquals(null, db.transaction(c -> QuestStore.visit(c, id, "2027-01-01", s)).get().gift());
        assertEquals(null, db.transaction(c -> QuestStore.visit(c, id, "2027-01-14", s)).get().gift());
        QuestStore.Visit back = db.transaction(c -> QuestStore.visit(c, id, "2027-02-15", s)).get();
        assertEquals(32, back.away());
        assertEquals(30, back.gift().days());
        // It waits for as long as they like, and is there once.
        db.transaction(c -> QuestStore.visit(c, id, "2027-02-16", s)).get();
        assertEquals(List.of("30"), db.query(c -> QuestStore.waiting(c, id, QuestStore.BACK)).get());
        assertEquals(s.gift(30).coins(), db.transaction(c -> QuestStore.claimGift(c, id, s, CTX)).get().coins());
        assertEquals(null, db.transaction(c -> QuestStore.claimGift(c, id, s, CTX)).get());
        assertEquals(s.gift(30).coins(), coins(db, id));
        // Last here before streaks were counted: the last coins they got tell when.
        long then = LocalDate.of(2026, 12, 12).atTime(20, 0).atZone(s.zone()).toInstant().toEpochMilli();
        db.transaction(c -> {
            try (var st = c.createStatement()) {
                st.executeUpdate("INSERT INTO coin_log (time, kind, to_uuid, amount, actor) VALUES (" + then + ", 'x', '" + old + "', 5, 'CONSOLE')");
            }
            return null;
        }).get();
        QuestStore.Visit first = db.transaction(c -> QuestStore.visit(c, old, "2026-12-27", s)).get();
        assertEquals(15, first.away());
        assertEquals(14, first.gift().days());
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
