package com.phuwmc.core.music;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MusicModuleTest {

    @Test
    void aTrackIsNamedWithoutItsEndingInSmallLetters() {
        assertEquals("lobby_theme", MusicModule.trackName("Lobby_Theme.ogg"));
        assertEquals("waiting2", MusicModule.trackName(" waiting2 "));
    }

    @Test
    void aNameMinecraftCantUseIsRefused() {
        assertNull(MusicModule.trackName("my song.ogg"));
        assertNull(MusicModule.trackName("theme.mp3"));
        assertNull(MusicModule.trackName(""));
    }

    @Test
    void soundsJsonNamesEachTrackAsAStreamedSound() {
        assertEquals("{\"a\":{\"sounds\":[{\"name\":\"phuwmc_music:a\",\"stream\":true}]},\"b\":{\"sounds\":[{\"name\":\"phuwmc_music:b\",\"stream\":true}]}}",
                MusicModule.soundsJson(List.of("a", "b")));
        assertEquals("assets/phuwmc_music/sounds/a.ogg", MusicModule.oggPath("a"));
    }

    @Test
    void minecraftsOwnMusicIsLeftWithNothingToPlay() {
        String json = MusicModule.silenceJson();
        org.junit.jupiter.api.Assertions.assertTrue(json.startsWith("{\"music.game\":{\"replace\":true,\"sounds\":[]},"), json);
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\"music.creative\":{\"replace\":true,\"sounds\":[]}"));
        org.junit.jupiter.api.Assertions.assertTrue(json.endsWith("}}"));
    }
}
