package com.phuwmc.core.menus;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class PauseButtonTest {

    @TempDir
    Path dir;

    private static PauseButton.Settings settings(boolean on) {
        return new PauseButton.Settings(on, "<red>PHUWMC", "<bold>PHUWMC", 2,
                List.of(new String[]{"Menu", "menu"}, new String[]{"Stats", "stats"}));
    }

    @Test
    void theDataPackHasADialogWithCommandButtonsInThePauseScreenTag() {
        Map<String, String> files = PauseButton.files(settings(true), 88);
        JsonObject meta = JsonParser.parseString(files.get("pack.mcmeta")).getAsJsonObject().getAsJsonObject("pack");
        assertEquals(88, meta.get("min_format").getAsInt());
        assertEquals(88, meta.get("max_format").getAsInt());
        JsonObject d = JsonParser.parseString(files.get("data/phuwmc/dialog/pause.json")).getAsJsonObject();
        assertEquals("minecraft:multi_action", d.get("type").getAsString());
        assertTrue(d.get("external_title").toString().contains("PHUWMC"));
        assertEquals(2, d.getAsJsonArray("actions").size());
        JsonObject first = d.getAsJsonArray("actions").get(0).getAsJsonObject().getAsJsonObject("action");
        assertEquals("run_command", first.get("type").getAsString());
        assertEquals("menu", first.get("command").getAsString());
        assertTrue(files.get("data/minecraft/tags/dialog/pause_screen_additions.json").contains("phuwmc:pause"));
    }

    @Test
    void writingTellsWhetherARestartIsNeededAndOffRemovesThePack() throws Exception {
        Logger log = Logger.getAnonymousLogger();
        assertTrue(PauseButton.write(dir, settings(true), 88, log), "new: restart to see it");
        assertFalse(PauseButton.write(dir, settings(true), 88, log), "unchanged: nothing to do");
        assertTrue(Files.exists(dir.resolve("phuwmc/data/phuwmc/dialog/pause.json")));
        assertTrue(PauseButton.write(dir, settings(false), 88, log));
        assertFalse(Files.exists(dir.resolve("phuwmc")));
        assertFalse(PauseButton.write(dir, settings(false), 88, log));
    }

    @Test
    void theDataFormatComesFromVersionJson() {
        assertEquals(88, PauseButton.dataFormat("{\"pack_version\":{\"resource_major\":69,\"resource_minor\":0,\"data_major\":88,\"data_minor\":0}}"));
        assertEquals(71, PauseButton.dataFormat("{\"pack_version\":{\"resource\":55,\"data\":71}}"));
        assertEquals(-1, PauseButton.dataFormat("{\"name\":\"x\"}"));
    }
}
