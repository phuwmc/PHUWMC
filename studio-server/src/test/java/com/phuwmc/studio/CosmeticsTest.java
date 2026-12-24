package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CosmeticsTest {

    private static final String KILL = "{\"kind\":\"kill\",\"name\":\" Souls \",\"icon\":\"SCULK\",\"get\":\"buy\",\"price\":900,\"about\":\"One\\n\\nTwo\",\"sound\":\"souls\",\"evil\":\"x\","
            + "\"layers\":[{\"particle\":\"DUST\",\"motion\":\"SPIRAL\",\"colours\":[\"#ffaa00\"],\"amount\":2,\"size\":12,\"evil\":1},{\"particle\":\"FLAME\",\"motion\":\"RAIN\",\"colours\":[\"#ffaa00\"],\"amount\":1,\"size\":11}]}";

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void onlyWhatACosmeticIsMadeOfIsKept() {
        JsonObject o = Cosmetics.clean(json(KILL));
        assertEquals("Souls", o.get("name").getAsString());
        assertEquals("[\"One\",\"Two\"]", o.get("about").toString());
        assertEquals("{\"particle\":\"DUST\",\"motion\":\"SPIRAL\",\"amount\":2,\"size\":1.2,\"colours\":[\"#FFAA00\"]}", o.getAsJsonArray("layers").get(0).toString());
        assertEquals("[]", o.getAsJsonArray("layers").get(1).getAsJsonObject().get("colours").toString());
        assertFalse(o.toString().contains("evil"));
        // What was saved without a sound can be saved again.
        assertFalse(Cosmetics.clean(json(KILL.replace("\"sound\":\"souls\",", ""))).has("sound"));
    }

    @Test
    void whatThePluginWouldLeaveOutIsRefused() {
        for (String bad : List.of(KILL.replace("\"kill\"", "\"hat\""), KILL.replace("Souls", "<b>Souls"), KILL.replace(" Souls ", " "), KILL.replace("FLAME", "ELDER_GUARDIAN"), KILL.replace("RAIN", "HALO"),
                KILL.replace("\"amount\":1", "\"amount\":6"), KILL.replace("#ffaa00", "red"), KILL.replace("900", "0"), KILL.replace("souls", "scream"), KILL.replace("SCULK", "a b"),
                KILL.replace("\\n\\nTwo", "\\nTwo\\nThree\\nFour"))) {
            assertThrows(StudioServer.Refused.class, () -> Cosmetics.clean(json(bad)), bad);
        }
    }
}
