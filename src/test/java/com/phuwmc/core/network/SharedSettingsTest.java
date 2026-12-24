package com.phuwmc.core.network;

import com.phuwmc.core.network.SharedSettings.Action;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedSettingsTest {

    @Test
    void theStudioSwitchesItOnAndLeavesTheRestOfConfigAlone() {
        String config = "storage:\n  type: mysql\nnetwork:\n  enabled: true\n  # Shared\n  shared-settings:\n    enabled: false # my note\n    per-server: [spawn.yml]\n  share-arenas: false\nother:\n  enabled: false\n";
        assertEquals(config.replace("enabled: false # my note", "enabled: true # my note"), SharedSettings.switchedOn(config));
        assertNull(SharedSettings.switchedOn("network:\n  enabled: false\nmodules:\n  enabled: false\n"));
    }

    private static final Set<String> OWN = Set.of("config.yml", "spawn.yml", "holograms.yml");

    @Test
    void everyYmlInTheFolderAndInGamesIsSharedExceptThePerServerOnes() {
        assertTrue(SharedSettings.isShared("ranks.yml", OWN));
        assertTrue(SharedSettings.isShared("games/sumo.yml", OWN));
        assertTrue(SharedSettings.isShared("Chat.yml", OWN));
        assertFalse(SharedSettings.isShared("config.yml", OWN));
        assertFalse(SharedSettings.isShared("spawn.yml", OWN));
        assertFalse(SharedSettings.isShared("data/players.yml", OWN), "player data is never a settings file");
        assertFalse(SharedSettings.isShared("minigames/locations.yml", OWN), "arenas and places belong to one server's worlds");
        assertFalse(SharedSettings.isShared("minigames/arenas/sumo1.yml", OWN));
        assertFalse(SharedSettings.isShared("games/old/sumo.yml", OWN));
        assertFalse(SharedSettings.isShared("holograms/how.json", OWN));
        assertFalse(SharedSettings.isShared("icons/server-icon.png", OWN));
    }

    @Test
    void aFileIsTakenWhenTheNetworkHasANewerOne() {
        assertEquals(Action.NOTHING, SharedSettings.decide("a", "a", "a"), "in step");
        assertEquals(Action.NOTHING, SharedSettings.decide("a", "a", null), "nobody sent it yet");
        assertEquals(Action.TAKE, SharedSettings.decide("a", "a", "b"), "changed elsewhere");
        assertEquals(Action.TAKE, SharedSettings.decide(null, "a", "b"), "deleted here, changed elsewhere");
        assertEquals(Action.NOTHING, SharedSettings.decide("mine", "a", "a"), "edited here, waiting for a reload");
        assertEquals(Action.TAKE_OVER_EDIT, SharedSettings.decide("mine", "a", "b"), "edited here and changed elsewhere");
        assertEquals(Action.TAKE_FIRST, SharedSettings.decide("mine", null, "b"), "this server's first time");
        assertEquals(Action.TAKE_FIRST, SharedSettings.decide(null, null, "b"));
        assertEquals(Action.MARK, SharedSettings.decide("b", null, "b"), "already the same: only remembered");
        assertEquals(Action.MARK, SharedSettings.decide("b", "a", "b"));
    }

    @Test
    void aReloadedFileIsSentUnlessSomeoneElseChangedItFirst() {
        assertTrue(SharedSettings.sends("mine", "a", "a", false, true), "edited and reloaded here");
        assertFalse(SharedSettings.sends("a", "a", "a", true, true), "nothing changed");
        assertFalse(SharedSettings.sends("mine", "a", "b", true, true), "changed elsewhere too: theirs is taken first");
        assertFalse(SharedSettings.sends("b", "a", "b", true, true), "already what the network has");
        assertFalse(SharedSettings.sends(null, "a", "a", true, true));
        // The starting point: the lobby's files, once. A game server never fills an empty network.
        assertTrue(SharedSettings.sends("mine", null, null, true, false));
        assertFalse(SharedSettings.sends("mine", null, null, false, false));
        assertTrue(SharedSettings.sends("new-file", null, null, false, true), "a new file on a network that is set up");
    }

    @Test
    void eachFileReloadsItsModule() {
        assertEquals("ranks", SharedSettings.moduleOf("ranks.yml"));
        assertEquals("verification", SharedSettings.moduleOf("rules.yml"));
        assertEquals("levels", SharedSettings.moduleOf("level-rewards.yml"));
        assertEquals("hubitems", SharedSettings.moduleOf("hub-items.yml"));
        assertEquals("minigames", SharedSettings.moduleOf("games/sumo.yml"));
        assertEquals("minigames", SharedSettings.moduleOf("party.yml"));
        assertEquals("back", SharedSettings.moduleOf("back.yml"));
        assertNull(SharedSettings.moduleOf("messages.yml"), "read by everything: everything reloads");
        assertNull(SharedSettings.moduleOf("commands.yml"));
        assertNull(SharedSettings.moduleOf("something-new.yml"));
    }

    @Test
    void aFileWithAMistakeIsNamedWithItsLine() {
        assertNull(SharedSettings.mistake("percentage: 25\nworlds: []\n".getBytes(StandardCharsets.UTF_8)));
        String why = SharedSettings.mistake("percentage: 25\nworlds: [unclosed\n".getBytes(StandardCharsets.UTF_8));
        assertNotNull(why);
        assertTrue(why.contains("line"), why);
        assertEquals(64, SharedSettings.hash("x".getBytes(StandardCharsets.UTF_8)).length());
        assertEquals(SharedSettings.hash("x".getBytes(StandardCharsets.UTF_8)), SharedSettings.hash("x".getBytes(StandardCharsets.UTF_8)));
    }
}
