package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioRulesTest {

    @Test
    void theFingerprintIsTheOneTheCoreUses() {
        // SHA-256 of "abc", the value SharedSettings.hash gives for the same bytes.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Publishing.hash("abc".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void onlySettingsFilesMayBePublished() {
        assertTrue(Publishing.validPath("ranks.yml"));
        assertTrue(Publishing.validPath("games/sabotage.yml"));
        assertFalse(Publishing.validPath("config.yml"), "config.yml is always per server");
        assertFalse(Publishing.validPath("../server.properties"));
        assertFalse(Publishing.validPath("games/../../ops.json"));
        assertFalse(Publishing.validPath("/etc/passwd.yml"));
        assertFalse(Publishing.validPath("data/phuwmc.db"));
        assertFalse(Publishing.validPath("Ranks.yml"));
        assertFalse(Publishing.validPath(null));
    }

    @Test
    void aFileWithAMistakeIsRefusedWithTheReason() {
        assertNull(Publishing.mistake("ranks:\n  patron:\n    prefix-color: \"#FF7AD9\"\n"));
        assertNotNull(Publishing.mistake("ranks:\n  patron:\n   prefix-color: [unclosed\n"));
        assertNotNull(Publishing.mistake(""));
        assertNotNull(Publishing.mistake("just a sentence"));
        assertNotNull(Publishing.mistake("a: " + "x".repeat(Publishing.MAX_BYTES)));
    }

    @Test
    void theStateIsNeverAppliedOnTheStudiosOwnSay() {
        assertEquals("applied", Publishing.state(true, true, false), "it had it, whatever happened since");
        assertEquals("waiting", Publishing.state(false, false, true));
        assertEquals("pending-offline", Publishing.state(false, false, false));
        assertEquals("replaced", Publishing.state(false, true, true), "it will never get this version: a newer one is out");
    }

    @Test
    void passwordsAreStoredOnlyAsASaltedHash() {
        String stored = Passwords.hash("correct horse battery", 1000);
        assertFalse(stored.contains("correct horse"));
        assertTrue(Passwords.matches("correct horse battery", stored));
        assertFalse(Passwords.matches("correct horse batterz", stored));
        assertNotEquals(stored, Passwords.hash("correct horse battery", 1000), "each hash has its own salt");
        assertFalse(Passwords.matches("anything", "not-a-hash"));
        assertFalse(Passwords.matches("anything", null));
    }

    @Test
    void weakPasswordsAreRefused() {
        assertNotNull(Passwords.weak("short", "owner"));
        assertNotNull(Passwords.weak("owner-owner-owner", "owner"));
        assertNotNull(Passwords.weak("aaaaaaaaaaaaaaaa", "owner"));
        assertNull(Passwords.weak("quiet-river-lamp-42", "owner"));
    }

    @Test
    void signInPausesAfterFiveWrongTries() {
        Limiter limiter = new Limiter(5, 900_000);
        for (int i = 0; i < 4; i++) {
            limiter.failed("1.2.3.4", 1000 + i);
        }
        assertEquals(0, limiter.blockedFor("1.2.3.4", 2000));
        limiter.failed("1.2.3.4", 2000);
        assertTrue(limiter.blockedFor("1.2.3.4", 3000) > 0);
        assertEquals(0, limiter.blockedFor("5.6.7.8", 3000), "another address is not affected");
        assertEquals(0, limiter.blockedFor("1.2.3.4", 1000 + 900_000 + 5), "the pause ends by itself");
        limiter.failed("9.9.9.9", 1);
        limiter.succeeded("9.9.9.9");
        assertEquals(0, limiter.blockedFor("9.9.9.9", 2));
    }

    @Test
    void aServersOwnVersionIsNamedByItsServer() {
        assertEquals("games", Publishing.owner("@games/games/sumo.yml"));
        assertEquals("games/sumo.yml", Publishing.plain("@games/games/sumo.yml"));
        assertEquals(null, Publishing.owner("games/sumo.yml"));
        assertTrue(Publishing.validPath("@games/afk.yml"));
        assertFalse(Publishing.validPath("@games/../afk.yml"));
        assertFalse(Publishing.validPath("@games/config.yml"));
        assertFalse(Publishing.validPath("@a/@b/afk.yml"));
    }
}
