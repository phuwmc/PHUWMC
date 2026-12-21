package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsMenuTest {

    @Test
    void switchingAModuleChangesItsLineAndNothingElse() throws Exception {
        String config = Files.readString(new File("src/main/resources/config.yml").toPath());
        for (String id : CoreSettings.MODULE_IDS) {
            boolean now = YamlConfiguration.loadConfiguration(new StringReader(config)).getBoolean("modules." + id);
            String after = SettingsMenu.switched(config, id, !now);
            assertTrue(after != null, id + " has a line under modules:");
            assertEquals(!now, YamlConfiguration.loadConfiguration(new StringReader(after)).getBoolean("modules." + id), id);
            String[] a = config.split("\n", -1), b = after.split("\n", -1);
            assertEquals(a.length, b.length);
            int changed = 0;
            for (int i = 0; i < a.length; i++) {
                changed += a[i].equals(b[i]) ? 0 : 1;
            }
            assertEquals(1, changed, id + ": one line changed");
            assertEquals(config, SettingsMenu.switched(after, id, now), "and back again gives the same file");
        }
        assertNull(SettingsMenu.switched(config, "nosuchmodule", true));
        // A setting of the same name elsewhere in the file is never touched: backups: keep, network: enabled...
        String tricky = "modules:\n  chat: true # mine\n\nnetwork:\n  chat: true\n";
        assertEquals("modules:\n  chat: false # mine\n\nnetwork:\n  chat: true\n", SettingsMenu.switched(tricky, "chat", false));
        assertEquals("modules:\r\n  chat: false\r\n", SettingsMenu.switched("modules:\r\n  chat: true\r\n", "chat", false), "Windows line ends are kept");
    }

    @Test
    void eachModuleIsDescribedByTheCommentAboveItsLine() throws Exception {
        Map<String, String> about = SettingsMenu.descriptions(Files.readString(new File("src/main/resources/config.yml").toPath()));
        assertEquals(CoreSettings.MODULE_IDS.size(), about.size(), "every module has a line");
        assertTrue(about.get("economy").contains("/coins"), about.get("economy"));
        assertTrue(about.get("casino").toLowerCase().contains("slot machine"));
        assertFalse(about.containsKey("server-name"));
    }

    @org.junit.jupiter.api.Test
    void aNetworkSwitchChangesOnlyItsOwnLine() {
        String config = "modules:\n  chat: true\n\nnetwork:\n  enabled: true\n  return-after-session: true # mine\n  shared-chat: true\n\nother:\n  return-after-session: true\n";
        String after = SettingsMenu.switched(config, "network", "return-after-session", false);
        org.junit.jupiter.api.Assertions.assertEquals(config.replace("return-after-session: true # mine", "return-after-session: false # mine"), after);
        org.junit.jupiter.api.Assertions.assertEquals(config, SettingsMenu.switched(after, "network", "return-after-session", true));
        org.junit.jupiter.api.Assertions.assertNull(SettingsMenu.switched(config, "network", "no-such-key", true));
        org.junit.jupiter.api.Assertions.assertNull(SettingsMenu.switched("modules:\n  chat: true\n", "network", "return-after-session", true));
    }
}
