package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigCleanupTest {

    @Test
    void theOldCoinNameIsReplacedAndNothingElse() {
        assertEquals("icon: coin_gold\ntext: ':coin_gold: 5'\nother: icon_coin_silver\nmine: my_icon_coin_gold_2\n",
                ConfigCleanup.coinGlyph("icon: icon_coin_gold\ntext: ':icon_coin_gold: 5'\nother: icon_coin_silver\nmine: my_icon_coin_gold_2\n"));
        assertEquals("coin_gold", ConfigCleanup.coinGlyph("coin_gold"));
    }

    @Test
    void theHotbarHudSectionIsCutOutOfHudYml() {
        String hud = "update-interval-ticks: 20\naction-bar:\n  enabled: false\n\n# ====\n#  Hotbar HUD\n# ====\nhotbar-hud:\n  enabled: true\n  layouts:\n    classic:\n      coins:\n        icon: x\n";
        String out = ConfigCleanup.withoutHotbarHud(hud);
        assertEquals("update-interval-ticks: 20\naction-bar:\n  enabled: false\n", out);
        assertEquals(out, ConfigCleanup.withoutHotbarHud(out));
        String middle = "a: 1\nhotbar-hud:\n  enabled: true\n\n# about b\nb: 2\n";
        assertEquals("a: 1\n\n# about b\nb: 2\n", ConfigCleanup.withoutHotbarHud(middle));
    }

    @Test
    void theHotbarButtonLeavesTheSettingsMenu() {
        String menus = "menus:\n  settings:\n    items:\n      hotbar:\n        slot: 10\n        click: [\"run hud hotbar\"]\n      sidebar:\n        slot: 11\n        click: [\"run hud sidebar\"]\n";
        String out = ConfigCleanup.withoutHotbarButton(menus);
        assertFalse(out.contains("hotbar"));
        assertTrue(out.contains("      sidebar:\n        slot: 11"));
        assertTrue(out.startsWith("menus:\n  settings:\n    items:\n"));
        assertEquals(out, ConfigCleanup.withoutHotbarButton(out));
    }

    @Test
    void packGlyphNamesBecomePlainSymbols() {
        String in = "# :check: in a comment stays\n"
                + "ok: \"<white>:check:</white> Done :coin_gold: 5 :star_gold:\"\n"
                + "join: \":dot_green: %player%\"\n"
                + "prefix: \":admin:\"\n"
                + "click: \"<click:run_command:'/rules'>:unknown:</click>\"\n"
                + "title: \"%logo_hud%\"\n"
                + "sound: phuwmc_music:levelup\n";
        String out = ConfigCleanup.noPack(in);
        assertEquals("# :check: in a comment stays\n"
                + "ok: \"<green>✔</green> Done <gold>⛃</gold> 5 <gold>⭐</gold>\"\n"
                + "join: \"<green>+</green> %player%\"\n"
                + "prefix: \"Admin\"\n"
                + "click: \"<click:run_command:'/rules'>:unknown:</click>\"\n"
                + "title: \"<primary><bold>Nano Games\"\n"
                + "sound: minecraft:entity.player.levelup\n", out);
        assertEquals(out, ConfigCleanup.noPack(out));
    }
}
