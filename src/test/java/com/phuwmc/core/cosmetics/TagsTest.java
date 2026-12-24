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

    @Test
    void theShippedOnesAreRight() {
        List<String> warnings = new ArrayList<>();
        List<EventTag> all = read(new YamlConfiguration(), warnings); // an owner's file from before there were any
        assertEquals(List.of(), warnings);
        assertEquals(List.of("og", "beta", "christmas-2026"), all.stream().map(EventTag::id).toList());
        assertEquals(150, all.get(0).first());
        assertEquals(Long.MAX_VALUE, all.get(1).until(), "the beta has no end yet");
        assertTrue(all.get(2).open(Instant.parse("2026-12-31T13:59:00Z").toEpochMilli()), "until midnight in Brisbane");
        assertFalse(all.get(2).open(Instant.parse("2026-12-31T14:00:00Z").toEpochMilli()));
        assertEquals("tag_christmas_2026", all.get(2).made().picture());
    }

    @Test
    void whatMakesNoSenseIsLeftOut() {
        YamlConfiguration own = new YamlConfiguration();
        own.set("tags.earned.a.played-from", "2026-12-31");
        own.set("tags.earned.a.played-until", "2026-12-01");
        own.set("tags.earned.b.name", "Nothing to earn it with");
        own.set("tags.earned.c.played-from", "Christmas");
        List<String> warnings = new ArrayList<>();
        assertEquals(List.of(), read(own, warnings));
        assertTrue(warnings.size() >= 3);
    }

    private static void joined(Connection c, UUID id, long first, long last) throws SQLException {
        try (var s = c.prepareStatement("INSERT INTO reward_flags(uuid, reward, time) VALUES(?, 'first-join', ?)")) {
            s.setString(1, id.toString());
            s.setLong(2, first);
            s.executeUpdate();
        }
        try (var s = c.prepareStatement("INSERT INTO players(uuid, name, name_lower, last_seen) VALUES(?, 'x', 'x', ?)")) {
            s.setString(1, id.toString());
            s.setLong(2, last);
            s.executeUpdate();
        }
    }

    @Test
    void theFirstPlayersAndWhoWasThereGetThemOnce() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("t.db"));
        assertTrue(db.open());
        UUID a = new UUID(0, 1), b = new UUID(0, 2), late = new UUID(0, 3), now = new UUID(0, 4);
        EventTag og = new EventTag("og", "OG", "OG", "#FFFFFF", "", "", 2, 0, Long.MAX_VALUE), time = new EventTag("time", "T", "T", "#FFFFFF", "", "", 0, 1000, 2000);
        List<String> have = db.transaction(c -> {
            joined(c, late, 300, 1500);
            joined(c, a, 100, 900);
            Tags.give(c, List.of(og, time), Set.of(), 3000);
            // One place was left (a and late have it): the next to join is too late, however early they are.
            joined(c, b, 200, 2500);
            Tags.give(c, List.of(og, time), Set.of(now), 1999);
            List<String> out = new ArrayList<>();
            for (UUID id : List.of(a, b, late, now)) {
                out.add((RewardFlags.has(c, id, og.flag()) ? "og" : "") + (RewardFlags.has(c, id, time.flag()) ? "+time" : ""));
            }
            return out;
        }).get(5, TimeUnit.SECONDS);
        db.close();
        assertEquals(List.of("og", "", "og+time", "+time"), have);
    }
}
