package com.phuwmc.core.hubitems;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HubItemsTest {

    @Test
    void theBundledItemsAreVoteGamesAndCosmeticsInSlots3And5And7() {
        List<String> warnings = new ArrayList<>();
        HubItemsModule.Settings s = HubItemsModule.parse(YamlConfiguration.loadConfiguration(new File("src/main/resources/hub-items.yml")), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(s.enabled());
        assertEquals(List.of("vote", "games", "cosmetics"), s.items().stream().map(HubItemsModule.Entry::id).toList());
        assertEquals(List.of(2, 4, 6), s.items().stream().map(HubItemsModule.Entry::slot).toList(), "slots 3, 5 and 7, counted from 0");
        assertEquals(List.of("vote", "menu minigames", "cosmetics"), s.items().stream().map(HubItemsModule.Entry::command).toList());
        assertEquals(List.of("", "", ""), s.items().stream().map(HubItemsModule.Entry::icon).toList(), "no resource pack icons since 3.0");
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
