package com.phuwmc.core.ranks;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** /hideplayers was removed: its node (and its denial) comes off every rank once; nothing else changes. */
class HidePlayersUpgradeTest {

    @TempDir
    Path dir;

    @Test
    void theNodeAndItsDenialComeOffOnce() throws Exception {
        Path f = dir.resolve("ranks.yml");
        Files.writeString(f, """
                ranks:
                  admin:
                    inherits: [mod]
                    permissions: [phuwmc.admin, phuwmc.hideplayers]
                  mod:
                    inherits: [patron]
                    permissions: [phuwmc.fly, -phuwmc.hideplayers]
                  patron:
                    inherits: [guest]
                    permissions: [phuwmc.hideplayers, phuwmc.flyspeed]
                  guest:
                    permissions: []
                applied-upgrades: [2.0-staff-commands, 3.0-verification-levels, 3.1-antispam, 4.0-moderation-gui, 5.0-staff-teleport, 6.0-hideplayers-patron, 7.0-minigames-inventories, 8.0-creative-anywhere]
                """);
        RanksUpgrade.apply(new File(f.toString()), Logger.getAnonymousLogger());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f.toFile());
        assertEquals(List.of("phuwmc.flyspeed", "phuwmc.cosmetics.chatcolours"), y.getStringList("ranks.patron.permissions"));
        assertEquals(List.of("phuwmc.fly"), y.getStringList("ranks.mod.permissions"));
        assertEquals(List.of("phuwmc.admin"), y.getStringList("ranks.admin.permissions"));
        assertEquals(List.of(), y.getStringList("ranks.guest.permissions"));
        assertTrue(y.getStringList("applied-upgrades").contains("9.0-hideplayers-removed"));
    }

    @Test
    void anOldFileEndsUpWithoutItEvenThoughAnEarlierUpgradeAddedIt() throws Exception {
        Path f = dir.resolve("ranks.yml");
        Files.writeString(f, """
                ranks:
                  mod:
                    permissions: [phuwmc.fly]
                  patron:
                    permissions: []
                applied-upgrades: [2.0-staff-commands, 3.0-verification-levels, 3.1-antispam, 4.0-moderation-gui, 5.0-staff-teleport]
                """);
        RanksUpgrade.apply(new File(f.toString()), Logger.getAnonymousLogger());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f.toFile());
        assertEquals(List.of("phuwmc.fly", "phuwmc.minigames.mod"), y.getStringList("ranks.mod.permissions"));
        assertEquals(List.of("phuwmc.cosmetics.chatcolours"), y.getStringList("ranks.patron.permissions"), "chat colours are for Patrons");
    }
}
