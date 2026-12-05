package com.phuwmc.core.core;

import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadsTest {

    @Test
    void headTagBecomesAPlayerObjectComponent() {
        String json = GsonComponentSerializer.gson().serialize(Text.parse("<head:Phuw> Phuw"));
        System.out.println("<head:Phuw> serializes to: " + json);
        assertTrue(json.contains("\"player\"") && json.contains("Phuw"), json);
        // Adventure writes a player-head object component in its short form: {"hat":true,"player":"Phuw"}.
        assertTrue(json.contains("\"player\":\"Phuw\"") && json.contains("\"hat\":true"), "a player-head component: " + json);
    }

    @Test
    void badNamesGiveNothing() {
        assertTrue(Text.plain(Text.parse("<head:'<red>x'>ok")).equals("ok"));
    }
}
