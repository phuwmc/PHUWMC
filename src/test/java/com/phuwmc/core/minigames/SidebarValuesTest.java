package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every %mg_...% in a game's file must be one the plugin fills in: one it doesn't know stands on the sidebar as it is written. */
class SidebarValuesTest {

    @Test
    void everyValueInTheFilesIsFilledIn() throws IOException {
        Set<String> unknown = new TreeSet<>();
        int seen = 0;
        File[] games = new File("src/main/resources/games").listFiles((d, n) -> n.endsWith(".yml"));
        for (File f : games) {
            Matcher m = Pattern.compile("%mg_([a-z_0-9]+)%").matcher(Files.readString(f.toPath()));
            while (m.find()) {
                seen++;
                if (!MinigamesModule.VALUES.contains(m.group(1)) && !m.group(1).startsWith("now_")) {
                    unknown.add(f.getName() + ": " + m.group());
                }
            }
        }
        assertTrue(seen > 50);
        assertEquals(Set.of(), unknown);
    }
}
