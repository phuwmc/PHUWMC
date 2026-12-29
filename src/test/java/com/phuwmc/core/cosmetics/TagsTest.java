package com.phuwmc.core.cosmetics;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.core.RewardFlags;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TagsTest {

    @TempDir
    Path dir;

    @Test
    void theTwoThatWereChosenShowInTheirOrder() {
        List<String> special = List.of("bt", "booster", "vip");
        assertEquals(List.of("special-bt", "special-booster"), Tags.shown(null, special, k -> true, 2), "who never chose shows what staff gave");
        assertEquals(List.of("mastery-sumo", "special-bt"), Tags.shown(List.of("special-bt", "mastery-sumo"), special, k -> true, 2), "staff tags stand next to the rank");
        assertEquals(List.of("event-og"), Tags.shown(List.of("special-gone", "made-3", "event-og"), special, k -> k.equals("event-og"), 2), "a tag they no longer have does not show");
        assertEquals(List.of(), Tags.shown(List.of(Tags.NONE), special, k -> false, 2));
        assertEquals(1, Tags.shown(List.of("event-og", "made-3"), special, k -> true, 1).size());
    }

    private static List<EventTag> read(YamlConfiguration own, List<String> warnings) {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/cosmetics.yml"));
        return EventTag.readAll(new Cfg("cosmetics.yml", own == null ? bundled : own, bundled, warnings::add));
    }

    private static long at(String utc) {
        return Instant.parse(utc).toEpochMilli();
    }

    @Test
    void theShippedOnesAreRight() {
        List<String> warnings = new ArrayList<>();
        java.util.Map<String, EventTag> all = new java.util.LinkedHashMap<>();
        read(new YamlConfiguration(), warnings).forEach(t -> all.put(t.id(), t)); // an owner's file from before there were any
        assertEquals(List.of(), warnings);
        assertEquals(List.of("og", "beta", "year-26", "year-27", "christmas", "summer", "easter", "halloween", "streak", "champion", "booster"), List.copyOf(all.keySet()));
        assertEquals(150, all.get("og").first());
        assertEquals(Long.MAX_VALUE, all.get("beta").window(at("2027-05-01T00:00:00Z"))[1], "the beta has no end yet");
        assertEquals("tag_year_26", all.get("year-26").made().picture());
        assertFalse(all.get("year-26").canBeLost());
        assertTrue(all.get("streak").canBeLost() && all.get("champion").canBeLost() && all.get("booster").canBeLost());
        // Every year, by the clock in Brisbane.
        EventTag christmas = all.get("christmas");
        assertTrue(christmas.open(at("2026-12-31T13:59:00Z")));
        assertFalse(christmas.open(at("2026-12-31T14:00:00Z")));
        assertTrue(christmas.open(at("2029-12-25T00:00:00Z")));
        assertTrue(all.get("summer").open(at("2027-02-28T13:00:00Z")));
        assertFalse(all.get("summer").open(at("2027-02-28T14:00:00Z")));
        // Easter Sunday is 28 March 2027 and 16 April 2028.
        assertTrue(all.get("easter").open(at("2027-03-28T02:00:00Z")));
        assertFalse(all.get("easter").open(at("2027-04-16T02:00:00Z")));
        assertTrue(all.get("easter").open(at("2028-04-16T02:00:00Z")));
    }

    @Test
    void aSeasonCanGoOverNewYear() {
        EventTag t = days(EventTag.Day.parse("12-20"), EventTag.Day.parse("01-05"));
        assertTrue(t.open(at("2026-12-25T00:00:00Z")) && t.open(at("2027-01-05T10:00:00Z")));
        assertFalse(t.open(at("2027-01-06T00:00:00Z")) || t.open(at("2026-12-19T00:00:00Z")));
    }

    @Test
    void whatMakesNoSenseIsLeftOut() {
        YamlConfiguration own = new YamlConfiguration();
        own.set("tags.earned.a.played-from", "2026-12-31");
        own.set("tags.earned.a.played-until", "2026-12-01");
        own.set("tags.earned.b.name", "Nothing to earn it with");
        own.set("tags.earned.c.played-from", "Christmas");
        own.set("tags.earned.d.played-from", "12-01"); // every year, without an end
        own.set("tags.earned.e.played-from", "13-45");
        List<String> warnings = new ArrayList<>();
        assertEquals(List.of(), read(own, warnings));
        assertEquals(5, warnings.size());
    }

    private static EventTag tag(String id, int first, int streak, int champion) {
        return new EventTag(id, id, "", id, "#FFFFFF", "", "", java.time.ZoneOffset.UTC, first, null, null, streak, champion, false);
    }

    private static EventTag days(EventTag.Day from, EventTag.Day until) {
        return new EventTag("time", "T", "", "T", "#FFFFFF", "", "", java.time.ZoneId.of("Australia/Brisbane"), 0, from, until, 0, 0, false);
    }

    private static void run(Connection c, String sql) throws SQLException {
        try (var s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private static void joined(Connection c, UUID id, long first, long last) throws SQLException {
        run(c, "INSERT INTO reward_flags(uuid, reward, time) VALUES('" + id + "', 'first-join', " + first + ")");
        run(c, "INSERT INTO players(uuid, name, name_lower, last_seen) VALUES('" + id + "', 'x', 'x', " + last + ")");
    }

    private Database open() {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("t.db"));
        assertTrue(db.open());
        return db;
    }

    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), LATE = new UUID(0, 3), NOW = new UUID(0, 4);

    @Test
    void theFirstPlayersAndWhoWasThereGetThemOnce() throws Exception {
        Database db = open();
        long day = 86_400_000L, start = at("2026-12-10T14:00:00Z");
        EventTag og = tag("og", 2, 0, 0), time = days(EventTag.Day.parse("2026-12-11"), EventTag.Day.parse("2026-12-20"));
        List<String> have = db.transaction(c -> {
            joined(c, LATE, start, start + 5 * day);
            joined(c, A, start - 9 * day, start - day);
            Tags.give(c, List.of(og, time), Set.of(), start + 30 * day);
            // Both places are taken: the next is too late, however early they were.
            joined(c, B, start - 5 * day, start + 25 * day);
            Tags.give(c, List.of(og, time), Set.of(NOW), start + 9 * day);
            List<String> out = new ArrayList<>();
            for (UUID id : List.of(A, B, LATE, NOW)) {
                out.add((RewardFlags.has(c, id, og.flag()) ? "og" : "") + (RewardFlags.has(c, id, time.flag()) ? "+time" : ""));
            }
            return out;
        }).get(5, TimeUnit.SECONDS);
        db.close();
        assertEquals(List.of("og", "", "og+time", "+time"), have);
    }

    @Test
    void theCollectionSaysHowToGetThem() {
        List<EventTag> all = read(null, new ArrayList<>());
        java.util.function.Function<String, EventTag> of = id -> all.stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
        long now = at("2026-12-27T02:00:00Z");
        assertEquals("Be one of the first 150 players", of.apply("og").when(now));
        assertEquals("Come online 30 days in a row", of.apply("streak").when(now));
        assertEquals("Play on the server now", of.apply("beta").when(now));
        assertEquals("Play from 1 January 2026 to 31 December 2026", of.apply("year-26").when(now));
        assertEquals("Play from 1 December to 31 December", of.apply("christmas").when(now));
        assertEquals("Play from 1 January to 28 February", of.apply("summer").when(now));
        assertEquals("Play from 19 March to 29 March", of.apply("easter").when(now));
        assertEquals("Play from 1 October to 31 October", of.apply("halloween").when(now));
        assertFalse(of.apply("year-26").over(now));
        assertTrue(of.apply("year-26").over(at("2027-01-05T00:00:00Z")));
        assertFalse(of.apply("year-27").over(now));
        assertFalse(of.apply("christmas").over(at("2027-01-05T00:00:00Z")));
    }

    @Test
    void whatWasDecidedByHandStays() throws Exception {
        Database db = open();
        EventTag og = tag("og", 2, 0, 0), champion = tag("best", 0, 0, 5);
        assertEquals("cosmetic-given:tag:event-og", Tags.mark(true, og), "the Studio writes this (Tagging)");
        assertEquals("cosmetic-taken:tag:event-og", Tags.mark(false, og));
        List<String> have = db.transaction(c -> {
            List<String> out = new ArrayList<>();
            joined(c, A, 1000, 2000);
            joined(c, B, 1100, 2000);
            joined(c, LATE, 1200, 2000);
            // Given by hand: nobody's place is used up, so the first two still get theirs. And a champion without a win stays one.
            RewardFlags.claim(c, NOW, og.flag());
            RewardFlags.claim(c, NOW, Tags.mark(true, og));
            RewardFlags.claim(c, NOW, Tags.mark(true, champion));
            Tags.Given g = Tags.give(c, List.of(og, champion), Set.of(A, B, LATE, NOW), 3000);
            for (UUID id : List.of(A, B, LATE, NOW)) {
                out.add(String.join("+", new java.util.TreeSet<>(g.have().get(id))));
            }
            // Taken from someone who earned it: it does not come back, and the place does not go to the next one.
            run(c, "DELETE FROM reward_flags WHERE reward = '" + og.flag() + "' AND uuid = '" + A + "'");
            RewardFlags.claim(c, A, Tags.mark(false, og));
            g = Tags.give(c, List.of(og, champion), Set.of(A, B, LATE), 4000);
            for (UUID id : List.of(A, B, LATE)) {
                out.add(String.join("+", g.have().get(id)));
            }
            return out;
        }).get(5, TimeUnit.SECONDS);
        db.close();
        assertEquals(List.of("event-og", "event-og", "", "event-best+event-og", "", "event-og", ""), have);
    }

    @Test
    void theBotGivesAndTakesTheBoosterTag() throws Exception {
        Database db = open();
        EventTag booster = new EventTag("booster", "B", "", "B", "#FFFFFF", "", "", java.time.ZoneOffset.UTC, 0, null, null, 0, 0, true);
        assertEquals("cosmetic:tag:event-booster", booster.flag(), "the bot writes this (studio-server Discord.BOOSTER)");
        List<Boolean> has = db.transaction(c -> {
            RewardFlags.claim(c, A, booster.flag());
            return List.of(Tags.give(c, List.of(booster), Set.of(A, B), 1).have().get(A).contains("event-booster"), Tags.give(c, List.of(booster), Set.of(A, B), 1).have().get(B).isEmpty());
        }).get(5, TimeUnit.SECONDS);
        db.close();
        assertEquals(List.of(true, true), has, "the plugin only reads it");
    }

    @Test
    void aStreakAndAFirstPlaceAreLostAgain() throws Exception {
        Database db = open();
        EventTag streak = tag("streak", 0, 30, 0), champion = tag("champion", 0, 0, 5);
        long now = at("2027-01-10T12:00:00Z");
        List<String> steps = db.transaction(c -> {
            List<String> out = new ArrayList<>();
            run(c, "INSERT INTO login_streaks(uuid, last_day, streak, best) VALUES('" + A + "', '2027-01-09', 30, 30), ('" + B + "', '2027-01-10', 29, 40)");
            // Both have 12 wins, and B needed fewer games. Whole sessions don't count, or A would have 32.
            run(c, "INSERT INTO minigame_stats(uuid, game, played, wins) VALUES('" + A + "', 'sumo', 20, 8), ('" + A + "', 'tag', 4, 4), ('" + A + "', 'party', 30, 20), ('" + B + "', 'sumo', 10, 7), ('" + B + "', 'pillars', 5, 5)");
            Tags.Given g = Tags.give(c, List.of(streak, champion), Set.of(A, B), now);
            out.add(g.have().get(A) + " " + g.have().get(B) + " " + g.best());
            // A day later A has not come back, and has one win more.
            run(c, "UPDATE minigame_stats SET wins = 9 WHERE game = 'sumo' AND uuid = '" + A + "'");
            g = Tags.give(c, List.of(streak, champion), Set.of(A, B), now + 2 * 86_400_000L);
            out.add(g.have().get(A) + " " + g.have().get(B) + " " + g.best());
            run(c, "INSERT INTO punishments(uuid, name, type, reason, actor_name, created) VALUES('" + A + "', 'x', 'ban', 'r', 'x', 1)");
            g = Tags.give(c, List.of(champion), Set.of(A, B), now);
            out.add(g.have().get(A) + " " + g.best());
            g = Tags.give(c, List.of(tag("champion", 0, 0, 13)), Set.of(A, B), now);
            out.add(g.have().get(B) + " " + g.best());
            return out;
        }).get(5, TimeUnit.SECONDS);
        db.close();
        assertEquals("[event-streak] [event-champion] {" + B + "=12}", steps.get(0), "yesterday still counts; one champion, and level on wins fewer games is better");
        assertEquals("[event-champion] [] {" + A + "=13}", steps.get(1), "passed: the tag moves, and a streak that ended is gone");
        assertEquals("[] {" + B + "=12}", steps.get(2), "nobody who is banned");
        assertEquals("[] {}", steps.get(3), "too few wins: nobody");
    }
}
