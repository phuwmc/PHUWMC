package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MomentsTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    private static YamlConfiguration shipped() {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/moments.yml"));
    }

    private static Map<String, Moments.Moment> read(String own, List<String> warnings) throws Exception {
        return Moments.from(new Cfg("moments.yml", yaml(own), shipped(), warnings::add));
    }

    /** Every moment the code names is in the file, and every one in the file is used: nothing in the Studio does nothing. */
    @Test
    void theCodeAndTheFileNameTheSameMoments() throws Exception {
        StringBuilder code = new StringBuilder();
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                code.append(Files.readString(p));
            }
        }
        Set<String> there = read("", new ArrayList<>()).keySet();
        Set<String> areas = new TreeSet<>();
        there.forEach(k -> areas.add(k.substring(0, k.indexOf('.'))));
        for (String key : there) {
            assertTrue(code.indexOf('"' + key + '"') >= 0, key + " is in moments.yml, and nothing plays it");
        }
        // The calls: every string in them that looks like a moment is one.
        var call = Pattern.compile("Moments\\.(?:play|brief|step|rising|timer|at|times)\\(([^;]*);").matcher(code);
        int seen = 0;
        while (call.find()) {
            var key = Pattern.compile("\"([a-z]+\\.[a-z-]+)\"").matcher(call.group(1));
            while (key.find()) {
                seen++;
                assertTrue(there.contains(key.group(1)), key.group(1) + " is played, and is not in moments.yml");
            }
        }
        assertTrue(seen > 150, "found " + seen);
        assertTrue(areas.contains("sumo"));
    }

    @Test
    void theShippedFileHasNoMistakesAndItsMessagesExist() throws Exception {
        List<String> warnings = new ArrayList<>();
        Map<String, Moments.Moment> all = read("", warnings);
        assertEquals(List.of(), warnings);
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        all.forEach((key, m) -> {
            assertTrue(m.message().isEmpty() || messages.isSet(m.message()), key + ": " + m.message());
            assertFalse(m.messageIsTitle() && m.message().isEmpty(), key);
        });
    }

    @Test
    void whatTheOwnerDoesNotSayIsAsShipped() throws Exception {
        List<String> warnings = new ArrayList<>();
        Map<String, Moments.Moment> all = read("""
                sumo:
                  win: {title: "<gold>Champion!", stay: 6}
                  fight: {sound: block.note_block.bell}
                  lose: {sound: ""}
                  out: {stay: a lot}
                ctw:
                  kill: {pitch: 0.7}
                """, warnings);
        Moments.Moment win = all.get("sumo.win");
        assertEquals("<gold>Champion!", win.title());
        assertEquals("<gray>Winner: <white><winner>", win.small());
        assertEquals(6000, win.times().stay().toMillis());
        assertEquals(150, win.times().fadeIn().toMillis());
        assertEquals("minecraft:ui.toast.challenge_complete", win.notes().get(0).key().asString());
        // A sound of one's own comes without the pitch of the shipped one.
        assertEquals(1f, all.get("sumo.fight").notes().get(0).pitch());
        assertTrue(all.get("sumo.lose").notes().isEmpty());
        assertEquals(0.7f, all.get("ctw.kill").notes().get(0).pitch());
        assertEquals("minecraft:entity.experience_orb.pickup", all.get("ctw.kill").notes().get(0).key().asString());
        assertEquals(1, warnings.size(), warnings.toString());
        assertEquals(2500, all.get("sumo.out").times().stay().toMillis());
    }

    @Test
    void aTimerGoesUpToItsLastPitch() throws Exception {
        Moments.Moment m = Moments.read(yaml("{sound: block.note_block.hat, pitch: 1, last-pitch: 2, rise-seconds: 5, by-second: {3: block.note_block.bell}}"), null, w -> { });
        assertEquals(1, Moments.climb(m, 10), 1e-9);
        assertEquals(1, Moments.climb(m, 5), 1e-9);
        assertEquals(1.5, Moments.climb(m, 3), 1e-9);
        assertEquals(2, Moments.climb(m, 1), 1e-9);
        assertEquals("minecraft:block.note_block.bell", m.own().get(3).get(0).key().asString());
        assertEquals(1, Moments.climb(Moments.read(yaml("{sound: block.note_block.hat}"), null, w -> { }), 1), 1e-9);
    }

    @Test
    void severalSoundsAndAWrongParticle() throws Exception {
        List<String> warnings = new ArrayList<>();
        Moments.Moment m = Moments.read(yaml("""
                sound:
                  - {sound: nanogames:stalker.scream, volume: 2, pitch: 0.5, delay-ticks: 6}
                  - ui.button.click
                particle: nothing_like_it
                """), null, warnings::add);
        assertEquals(2, m.notes().size());
        assertEquals("nanogames:stalker.scream", m.notes().get(0).key().asString());
        assertEquals(6, m.notes().get(0).delayTicks());
        assertEquals(1, warnings.size());
    }

    /** What the Studio offers to choose from is known to the server, and needs nothing more than its name. */
    @Test
    void theStudiosParticlesWork() throws Exception {
        String list = Files.readString(Path.of("studio-web/src/lib/moment-particles.json"));
        var name = Pattern.compile("\"([a-z_]+)\"").matcher(list);
        int seen = 0;
        while (name.find()) {
            seen++;
            List<String> warnings = new ArrayList<>();
            Moments.Moment m = Moments.read(yaml("{particle: " + name.group(1) + "}"), null, warnings::add);
            assertTrue(warnings.isEmpty() && m.particle() != null && m.particle().getDataType() == Void.class, name.group(1) + " can't be shown: " + warnings);
        }
        assertTrue(seen > 20);
    }
}
