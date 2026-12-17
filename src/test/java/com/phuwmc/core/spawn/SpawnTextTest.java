package com.phuwmc.core.spawn;

import com.phuwmc.core.core.Messages;
import com.phuwmc.core.core.MessagesTest;
import com.phuwmc.core.core.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpawnTextTest {

    @Test
    void welcomeLinesResolveThePrefix() throws Exception {
        Messages messages = MessagesTest.load("""
                prefix: "<red>Admin</red> "
                """, new ArrayList<>());
        String welcome = Text.plain(SpawnModule.renderSpawnText("<prefix>Welcome back", false, messages.prefixTag()));
        assertFalse(welcome.contains("<prefix>"), welcome);
        assertTrue(welcome.contains("Admin Welcome back"), welcome);
        String title = Text.plain(SpawnModule.renderSpawnText("<prefix>Title", true, messages.prefixTag()));
        assertTrue(title.contains("Admin Title"), title);
    }
}
