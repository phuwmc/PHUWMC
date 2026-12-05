package com.phuwmc.core.antispam;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpamFilterTest {

    /** The defaults from antispam.yml. */
    static final SpamFilter.Rules R = new SpamFilter.Rules(true, true, 30_000, 1, true, 5, 8_000,
            true, 5, true, true, 8, 70, true, true, 8);

    SpamFilter.Verdict say(SpamFilter.History h, String msg, long t) {
        return SpamFilter.check(h, msg, t, 1500, R);
    }

    @Test
    void normalConversationPasses() {
        SpamFilter.History h = new SpamFilter.History();
        long t = 0;
        for (String m : new String[]{"hi everyone", "how's it going?", "ok", "ok", "lol", "lol", "nice build!",
                "I have 1000000 coins", "noooo way", "GG", "brb", "back"}) {
            t += 2000;
            SpamFilter.Verdict v = say(h, m, t);
            assertTrue(v.allowed(), m + " was blocked as " + v.blocked());
            assertEquals(m, v.message(), "unchanged: " + m);
        }
    }

    @Test
    void cooldownBlocksFastMessages() {
        SpamFilter.History h = new SpamFilter.History();
        assertTrue(say(h, "one", 10_000).allowed());
        SpamFilter.Verdict v = say(h, "two", 10_500);
        assertEquals(SpamFilter.Kind.COOLDOWN, v.blocked());
        assertEquals(1000, v.waitMs());
        assertTrue(say(h, "two", 11_600).allowed());
    }

    @Test
    void duplicatesIgnoreCasePunctuationAndStretching() {
        SpamFilter.History h = new SpamFilter.History();
        assertTrue(say(h, "Join my server!", 0).allowed());
        assertEquals(SpamFilter.Kind.DUPLICATE, say(h, "join my server", 2000).blocked());
        assertEquals(SpamFilter.Kind.DUPLICATE, say(h, "JOIN MY SERVERRRR!!!", 4000).blocked());
        assertTrue(say(h, "join my server", 40_000).allowed(), "allowed again after the window");
        assertEquals(SpamFilter.normalize("Hello!!"), SpamFilter.normalize("HELLOOOO"));
    }

    @Test
    void floodBlocksManyDifferentMessages() {
        SpamFilter.History h = new SpamFilter.History();
        for (int i = 0; i < 5; i++) {
            assertTrue(say(h, "message number " + (char) ('a' + i), i * 1600L).allowed());
        }
        assertEquals(SpamFilter.Kind.FLOOD, say(h, "message number f", 5 * 1600L).blocked());
        assertTrue(say(h, "message number g", 20_000).allowed());
    }

    @Test
    void repeatedCharactersAreShortenedAndCapsLowered() {
        SpamFilter.History h = new SpamFilter.History();
        SpamFilter.Verdict v = say(h, "heyyyyyyyyyyy!!!!!!!!", 0);
        assertTrue(v.allowed());
        assertEquals("heyyyyy!!!!!", v.message());
        SpamFilter.Verdict caps = say(h, "WHY IS EVERYONE SO LOUD", 5000);
        assertTrue(caps.allowed());
        assertEquals("why is everyone so loud", caps.message());
        assertEquals("I LOVE IT", say(h, "I LOVE IT", 10_000).message(), "short shouting is fine");
    }

    @Test
    void blockingModesAndFormatting() {
        SpamFilter.Rules strict = new SpamFilter.Rules(false, false, 0, 1, false, 5, 1, true, 3, false,
                true, 4, 50, false, true, 2);
        SpamFilter.History h = new SpamFilter.History();
        assertEquals(SpamFilter.Kind.REPEATED_CHARACTERS, SpamFilter.check(h, "sooooo", 0, 0, strict).blocked());
        assertEquals(SpamFilter.Kind.CAPS, SpamFilter.check(h, "STOP THAT", 0, 0, strict).blocked());
        assertEquals(SpamFilter.Kind.FORMATTING, SpamFilter.check(h, "&c&lhi &a<bold>x", 0, 0, strict).blocked());
    }

    @Test
    void autoMuteCountsBlocksInTheWindow() {
        SpamFilter.History h = new SpamFilter.History();
        assertEquals(1, SpamFilter.recordBlock(h, 0, 60_000));
        assertEquals(2, SpamFilter.recordBlock(h, 1000, 60_000));
        assertEquals(1, SpamFilter.recordBlock(h, 100_000, 60_000));
    }
}
