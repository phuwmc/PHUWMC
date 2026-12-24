package com.phuwmc.core.cosmetics;

import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MadeTest {

    private static final String TRAIL = "{\"kind\":\"trail\",\"key\":\"made-1\",\"name\":\"Storm\",\"icon\":\"GOLD_INGOT\",\"get\":\"buy\",\"price\":500,\"about\":[\"Gold.\"],"
            + "\"layers\":[{\"particle\":\"DUST\",\"motion\":\"ORBIT\",\"colours\":[\"#FFAA00\"],\"amount\":2,\"size\":1.1}]}";
    private static final String TAG = "{\"kind\":\"tag\",\"key\":\"made-2\",\"name\":\"Champion\",\"icon\":\"NOT_A_THING\",\"get\":\"gift\",\"price\":0,\"about\":[],"
            + "\"text\":\"Champion\",\"where\":\"chat\",\"bold\":true,\"colours\":[\"#FFAA00\",\"#FFE14D\"]}";

    private static List<Made> read(String... list) {
        return Made.parse("{\"rev\":7,\"list\":[" + String.join(",", list) + "]}").list();
    }

    private static CosmeticsSettings bundled() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/cosmetics.yml"));
        return CosmeticsSettings.parse(y, y, new ArrayList<>());
    }

    @Test
    void whatMakesNoSenseIsLeftOutAndTheRestStays() {
        assertEquals(7, Made.parse("{\"rev\":7,\"list\":[" + TRAIL + "]}").rev());
        assertEquals(List.of("made-1", "made-2"), read(TRAIL, TAG, TRAIL).stream().map(Made::key).toList());
        String other = TAG.replace("made-2", "made-3");
        for (String bad : List.of(TRAIL.replace("DUST", "ELDER_GUARDIAN"), TRAIL.replace("ORBIT", "RING"), TRAIL.replace("\"amount\":2", "\"amount\":900"), TRAIL.replace("#FFAA00", "red"),
                TRAIL.replace("Storm", "<red>Storm"), TRAIL.replace("made-1", "flame"), TRAIL.replace("\"price\":500", "\"price\":-5"),
                TAG.replace("\"text\":\"Champion\"", "\"text\":\"<b>\""), "null", "{}")) {
            assertEquals(List.of("made-3"), read(bad, other).stream().map(Made::key).toList(), bad);
        }
        for (String none : new String[]{null, "", "oops", "{\"list\":5}", "{}"}) {
            assertTrue(Made.parse(none).list().isEmpty());
        }
    }

    @Test
    void theyComeAfterThoseOfTheFile() {
        CosmeticsSettings file = bundled(), all = file.withMade(read(TRAIL, TAG), m -> true);
        assertEquals(file.trails().size() + 1, all.trails().size());
        assertEquals("none", all.first(Kind.TRAIL).key());
        assertEquals(500, all.trails().get("made-1").price());
        assertEquals(List.of("none", "made-2"), List.copyOf(all.tags().keySet()));
        assertEquals(Material.PAPER, all.tags().get("made-2").icon());
        // One that is only given has a price, because what costs nothing is everyone's.
        assertTrue(all.giftOnly(all.tags().get("made-2")) && all.tags().get("made-2").price() > 0);
        assertFalse(all.giftOnly(all.trails().get("made-1")) || all.giftOnly(all.trails().get("flame")));
        assertTrue(file.withMade(List.of(), m -> true).tags().isEmpty());
        assertNull(file.made(file.trails().get("flame")));
    }

    @Test
    void aTagIsOnlyText() {
        Made tag = read(TAG).get(0);
        assertEquals("Champion", PlainTextComponentSerializer.plainText().serialize(tag.shown()));
        assertTrue(tag.inChat());
        assertFalse(tag.overHead());
        assertEquals("a\\b", PlainTextComponentSerializer.plainText().serialize(read(TAG.replace("\"text\":\"Champion\"", "\"text\":\"a\\\\b\"").replace(",\"#FFE14D\"", "")).get(0).shown()));
    }

    @Test
    void everyMotionDrawsSomethingNearThePlayer() {
        for (String motion : Made.MOTIONS.get("win")) {
            int n = 0, most = 0;
            for (int t = 0; t < 60; t++) {
                List<double[]> now = Shapes.at(motion, t, 5, () -> 0.5);
                most = Math.max(most, now.size());
                n += now.size();
                assertTrue(now.stream().allMatch(o -> Math.abs(o[0]) < 4 && Math.abs(o[2]) < 4 && o[1] > -2 && o[1] < 5), motion);
            }
            assertTrue(n > 60 && most <= 40, motion + " " + n + " " + most);
        }
        Made.MOTIONS.get("trail").forEach(Trails.Mode::valueOf);
    }

    /** The Studio offers and previews the same particles and movements as the plugin draws. */
    @Test
    void theStudioKnowsTheSameOnes() throws IOException {
        String preview = Files.readString(Path.of("studio-web/src/lib/particles.ts")), backend = Files.readString(Path.of("studio-server/src/main/java/com/phuwmc/studio/Cosmetics.java"));
        for (String p : Made.PARTICLES) {
            assertTrue(preview.contains("\n  " + p + ": {"), p);
            assertTrue(backend.contains("\"" + p + "\""), p);
        }
        assertEquals(Made.PARTICLES.size(), preview.split("\\{ label: \"").length - 1);
        for (Set<String> motions : Made.MOTIONS.values()) {
            for (String m : motions) {
                assertTrue(preview.contains("[\"" + m + "\", ") && backend.contains("\"" + m + "\""), m);
            }
        }
    }
}
