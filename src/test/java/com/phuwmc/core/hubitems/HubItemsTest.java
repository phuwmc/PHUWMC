package com.phuwmc.core.hubitems;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HubItemsTest {

    @Test
    void theBundledItemsAreCosmeticsTheProfileTheMenuCompassAndTheLobbyBed() {
        List<String> warnings = new ArrayList<>();
        HubItemsModule.Settings s = HubItemsModule.parse(YamlConfiguration.loadConfiguration(new File("src/main/resources/hub-items.yml")), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(s.enabled());
        assertEquals(List.of("cosmetics", "profile", "games", "lobby"), s.items().stream().map(HubItemsModule.Entry::id).toList());
        assertEquals(List.of(0, 1, 4, 8), s.items().stream().map(HubItemsModule.Entry::slot).toList(), "far left, middle, far right");
        assertEquals(List.of("cosmetics", "menu profile", "menu", "lobby"), s.items().stream().map(HubItemsModule.Entry::command).toList());
        assertEquals(List.of(false, false, false, true), s.items().stream().map(HubItemsModule.Entry::awayOnly).toList(), "the bed is not given on the lobby");
        assertEquals(List.of("", "", "", ""), s.items().stream().map(HubItemsModule.Entry::icon).toList(), "no resource pack icons since 3.0");
    }

    @Test
    void anOlderFileIsPutInTheNewLayoutOnceAndItsOwnTextsAreKept() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("items.vote.slot", 3);
        y.set("items.vote.material", "DIAMOND");
        y.set("items.vote.command", "vote");
        y.set("items.games.slot", 5);
        y.set("items.games.material", "COMPASS");
        y.set("items.games.name", "<gold>My games");
        y.set("items.games.command", "mg");
        y.set("items.cosmetics.slot", 7);
        y.set("items.cosmetics.material", "SLIME_BALL");
        y.set("items.cosmetics.command", "cosmetics");
        y.set("items.mine.slot", 9);
        y.set("items.mine.material", "BOOK");
        y.set("items.mine.command", "rules");
        assertTrue(com.phuwmc.core.core.DefaultsUpgrade.hotbar(y) > 0);
        assertFalse(y.contains("items.vote"), "the diamond is gone");
        assertEquals("menu", y.getString("items.games.command"));
        assertEquals("<gold>My games", y.getString("items.games.name"), "a name someone wrote stays");
        assertEquals(5, y.getInt("items.games.slot"));
        assertEquals(1, y.getInt("items.cosmetics.slot"));
        assertEquals(9, y.getInt("items.lobby.slot"));
        assertTrue(y.getBoolean("items.lobby.only-away-from-lobby"));
        assertEquals(2, y.getInt("items.mine.slot"), "an item of the owner's own in the bed's slot moves to a free one");
        List<String> warnings = new ArrayList<>();
        assertEquals(4, HubItemsModule.parse(y, warnings).items().size());
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(0, com.phuwmc.core.core.DefaultsUpgrade.hotbar(y), "a second time changes nothing");
    }

    @Test
    void theHeadIsAddedOnceBesideWhatTheOwnerHas() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("items.cosmetics.slot", 1);
        y.set("items.mine.slot", 2);
        assertTrue(com.phuwmc.core.core.DefaultsUpgrade.profileHead(y));
        assertEquals(8, y.getInt("items.profile.slot"));
        assertFalse(com.phuwmc.core.core.DefaultsUpgrade.profileHead(y));
        List<String> warnings = new ArrayList<>();
        assertEquals(org.bukkit.Material.PLAYER_HEAD, HubItemsModule.parse(y, warnings).items().get(2).material());
    }

    @Test
    void aSlotOutOfTheHotbarOrUsedTwiceIsSkipped() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("items.a.slot", 3);
        y.set("items.b.slot", 3);
        y.set("items.c.slot", 12);
        y.set("items.d.slot", 9);
        y.set("items.d.command", "/menu");
        List<String> warnings = new ArrayList<>();
        HubItemsModule.Settings s = HubItemsModule.parse(y, warnings);
        assertEquals(List.of("a", "d"), s.items().stream().map(HubItemsModule.Entry::id).toList());
        assertEquals(2, warnings.size());
        assertEquals("menu", s.items().get(1).command(), "a leading slash is dropped");
    }
}
