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

/** /hideplayers became Patron + Admin only: an existing ranks.yml is updated once, keeping the owner's edits. */
class HidePlayersUpgradeTest {

    @TempDir
    Path dir;

    @Test
    void patronAndAdminGetItModsAreDeniedOnce() throws Exception {
        Path f = dir.resolve("ranks.yml");
        Files.writeString(f, """
                ranks:
                  admin:
                    inherits: [mod]
                    permissions: [phuwmc.admin]
                  mod:
                    inherits: [patron]
                    permissions: [phuwmc.fly]
                  patron:
                    inherits: [guest]
                    permissions: []
                  guest:
                    permissions: []
                applied-upgrades: [2.0-staff-commands, 3.0-verification-levels, 3.1-antispam, 4.0-moderation-gui, 5.0-staff-teleport]
                """);
        RanksUpgrade.apply(new File(f.toString()), Logger.getAnonymousLogger());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f.toFile());
        assertTrue(y.getStringList("ranks.patron.permissions").contains("phuwmc.hideplayers"));
        assertTrue(y.getStringList("ranks.mod.permissions").contains("-phuwmc.hideplayers"));
        assertTrue(y.getStringList("ranks.admin.permissions").contains("phuwmc.hideplayers"));
        assertEquals(List.of(), y.getStringList("ranks.guest.permissions"));
        assertTrue(y.getStringList("applied-upgrades").contains("6.0-hideplayers-patron"));

        // The owner removes it from Patron afterwards: not added back.
        y.set("ranks.patron.permissions", List.of());
        y.save(f.toFile());
        RanksUpgrade.apply(new File(f.toString()), Logger.getAnonymousLogger());
        assertEquals(List.of(), YamlConfiguration.loadConfiguration(f.toFile()).getStringList("ranks.patron.permissions"));
    }

    @Test
    void anExistingChoiceIsKept() throws Exception {
        Path f = dir.resolve("ranks.yml");
        Files.writeString(f, """
                ranks:
                  mod:
                    permissions: [phuwmc.hideplayers]
                applied-upgrades: [2.0-staff-commands, 3.0-verification-levels, 3.1-antispam, 4.0-moderation-gui, 5.0-staff-teleport]
                """);
        RanksUpgrade.apply(new File(f.toString()), Logger.getAnonymousLogger());
        List<String> mod = YamlConfiguration.loadConfiguration(f.toFile()).getStringList("ranks.mod.permissions");
        assertTrue(mod.contains("phuwmc.hideplayers") && !mod.contains("-phuwmc.hideplayers"),
                "an owner who gave Mods /hideplayers on purpose keeps that: " + mod);
        assertEquals(List.of("phuwmc.hideplayers", "phuwmc.minigames.mod"), mod, "later upgrades only add their own nodes");
    }
}
