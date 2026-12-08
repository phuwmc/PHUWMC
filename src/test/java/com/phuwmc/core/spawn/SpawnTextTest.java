package com.phuwmc.core.spawn;

import com.phuwmc.core.core.Glyphs;
import com.phuwmc.core.core.Messages;
import com.phuwmc.core.core.MessagesTest;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpawnTextTest {

    @Test
    void welcomeLinesResolvePrefixWithThePlayersPackState() throws Exception {
        Messages messages = MessagesTest.load("""
                prefix: "<white>:admin:</white> "
                """, new ArrayList<>());
        Glyphs.update(Map.of("admin", "\uE000"), Key.key("phuwmc", "ranks"));
        Glyphs.updateSymbols(Map.of());
        String welcome = Text.plain(SpawnModule.renderSpawnText("<prefix>Welcome back", false, messages.prefixTag()));
        assertFalse(welcome.contains("<prefix>"), welcome);
        assertTrue(welcome.contains("Welcome back"), welcome);
        assertFalse(welcome.contains("\uE000"), welcome);
        assertFalse(welcome.contains(":admin:"), welcome);
        String title = Text.plain(SpawnModule.renderSpawnText("<prefix>Title", true, messages.prefixTag()));
        assertFalse(title.contains("<prefix>"), title);
        assertTrue(title.contains("Title"), title);
        assertTrue(title.contains("\uE000"), title);
    }
}
