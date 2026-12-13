package com.phuwmc.core.npcanim;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NpcAnimationsTest {

    private static final Path MODEL = Path.of("src/main/resources", NpcAnimInfo.MODEL_RESOURCE);

    private static NpcAnimInfo info() throws IOException {
        return NpcAnimInfo.load(new FileInputStream("src/main/resources/" + NpcAnimInfo.RESOURCE));
    }

    private static JsonObject model() throws IOException {
        return JsonParser.parseString(Files.readString(MODEL)).getAsJsonObject();
    }

    @Test
    void everyAnimationFromTheMockupIsThere() throws IOException {
        NpcAnimInfo info = info();
        assertEquals("phuwmc_npc", info.model());
        assertEquals(List.of("guard", "think"), info.names(true));
        assertEquals(List.of("scout", "salute", "aha", "explode", "rebuild", "levitate", "leaves", "wave", "nod", "point",
                "celebrate", "jump", "flip"), info.names(false));
        assertEquals(10.0, info.get("guard").length());
        assertTrue(info.get("guard").loop());
        // The sword slash was removed (13 Dec): it is in neither the list nor the model.
        assertNull(info.get("slash"));
        assertEquals(2.3, info.get("salute").length());
        assertTrue(info.get("salute").sword() && !info.get("wave").sword());
        // Particles: the hand spin plants a hand in the middle, the jump lands on both feet.
        NpcAnimInfo.Hit hand = info.get("scout").hits().get(0);
        assertEquals(1, hand.points().size());
        assertEquals(0, hand.points().get(0)[0], 0.05);
        assertEquals(0, hand.points().get(0)[2], 0.05);
        assertEquals(2, info.get("jump").hits().get(0).points().size());
        assertNotNull(info.get("levitate").aura());
        assertNotNull(info.get("leaves").leaves());
        assertEquals(0.72, info.get("rebuild").rebuildGone());
    }

    @Test
    void theModelHasTheSameAnimationsAndOnlyItsOwnBones() throws IOException {
        NpcAnimInfo info = info();
        JsonObject model = model();
        assertEquals("5.0", model.getAsJsonObject("meta").get("format_version").getAsString());
        Map<String, String> groups = new HashMap<>();
        for (JsonElement g : model.getAsJsonArray("groups")) {
            groups.put(g.getAsJsonObject().get("uuid").getAsString(), g.getAsJsonObject().get("name").getAsString());
        }
        assertTrue(groups.containsValue("pra_right_arm") && groups.containsValue("prfl_right_foreleg") && groups.containsValue("sword"));
        assertFalse(groups.containsValue("tag_name"), "no name tag bone: the FancyNpcs NPC has the name");
        Set<String> names = new HashSet<>();
        for (JsonElement e : model.getAsJsonArray("animations")) {
            JsonObject a = e.getAsJsonObject();
            String name = a.get("name").getAsString();
            names.add(name);
            NpcAnimInfo.Anim anim = info.get(name);
            assertNotNull(anim, name);
            assertEquals(anim.length(), a.get("length").getAsDouble(), 1e-9, name);
            assertEquals(anim.loop() ? "loop" : "once", a.get("loop").getAsString(), name);
            boolean swordScale = false;
            for (Map.Entry<String, JsonElement> an : a.getAsJsonObject("animators").entrySet()) {
                assertTrue(groups.containsKey(an.getKey()), name + ": animator for a bone the model has");
                for (JsonElement k : an.getValue().getAsJsonObject().getAsJsonArray("keyframes")) {
                    JsonObject kf = k.getAsJsonObject();
                    double t = kf.get("time").getAsDouble();
                    assertTrue(t >= 0 && t <= anim.length() + 1e-9, name + " key at " + t);
                    JsonObject p = kf.getAsJsonArray("data_points").get(0).getAsJsonObject();
                    for (String axis : List.of("x", "y", "z")) {
                        assertTrue(Double.isFinite(Double.parseDouble(p.get(axis).getAsString())), name);
                    }
                    if (groups.get(an.getKey()).equals("sword") && kf.get("channel").getAsString().equals("scale")) {
                        swordScale = true;
                        assertEquals(anim.sword() ? 1.0 : 0.0, Double.parseDouble(p.get("x").getAsString()), name + ": sword only in sword animations");
                    }
                }
            }
            assertTrue(swordScale, name + " sets whether the sword shows");
        }
        assertEquals(info.all().keySet(), names);
    }

    @Test
    void theIdleLoopsEndWhereTheyStart() throws IOException {
        for (JsonElement e : model().getAsJsonArray("animations")) {
            JsonObject a = e.getAsJsonObject();
            if (!a.get("loop").getAsString().equals("loop")) {
                continue;
            }
            for (Map.Entry<String, JsonElement> an : a.getAsJsonObject("animators").entrySet()) {
                Map<String, List<JsonObject>> byChannel = new HashMap<>();
                for (JsonElement k : an.getValue().getAsJsonObject().getAsJsonArray("keyframes")) {
                    byChannel.computeIfAbsent(k.getAsJsonObject().get("channel").getAsString(), c -> new ArrayList<>()).add(k.getAsJsonObject());
                }
                for (List<JsonObject> keys : byChannel.values()) {
                    keys.sort((x, y) -> Double.compare(x.get("time").getAsDouble(), y.get("time").getAsDouble()));
                    JsonObject first = keys.get(0).getAsJsonArray("data_points").get(0).getAsJsonObject();
                    JsonObject last = keys.get(keys.size() - 1).getAsJsonArray("data_points").get(0).getAsJsonObject();
                    for (String axis : List.of("x", "y", "z")) {
                        assertEquals(Double.parseDouble(first.get(axis).getAsString()), Double.parseDouble(last.get(axis).getAsString()), 0.05,
                                a.get("name").getAsString() + " " + an.getValue().getAsJsonObject().get("name").getAsString());
                    }
                }
            }
        }
    }

    private static NpcAnimSettings settings(String yaml, List<String> warnings) throws IOException, InvalidConfigurationException {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/npc-animations.yml"));
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString(yaml);
        return NpcAnimSettings.from(new Cfg("npc-animations.yml", user, bundled, warnings::add), info());
    }

    @Test
    void theBundledFileLoadsWithTheMockupsTimings() throws Exception {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/npc-animations.yml"));
        List<String> warnings = new ArrayList<>();
        NpcAnimSettings s = NpcAnimSettings.from(new Cfg("npc-animations.yml", bundled, bundled, warnings::add), info());
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(s.enabled());
        assertEquals(3.0, s.reach());
        assertEquals(0.25, s.lookTime());
        assertEquals(10.0, s.cooldown());
        assertTrue(s.cooldownPerNpc() && s.lookAway());
        assertTrue(s.npcs().isEmpty());
    }

    @Test
    void whoSeesAGreetingFollowsTheSettingAndBetterModelsVersion() throws Exception {
        List<String> warnings = new ArrayList<>();
        NpcAnimSettings auto = settings("{}", warnings);
        assertEquals("auto", auto.greetingsFor());
        // Before 3.9 a greeting for one player is jerky, so everyone sees it.
        assertTrue(auto.greetEveryone("3.8.0"));
        assertTrue(auto.greetEveryone("3.8.0-SNAPSHOT-550"));
        assertTrue(auto.greetEveryone(null));
        assertTrue(auto.greetEveryone("dev"));
        assertFalse(auto.greetEveryone("3.9.0-SNAPSHOT-561"));
        assertFalse(auto.greetEveryone("3.10.1"));
        assertFalse(auto.greetEveryone("4.0.0"));
        assertFalse(settings("greetings-for: looker", warnings).greetEveryone("3.8.0"));
        assertTrue(settings("greetings-for: everyone", warnings).greetEveryone("3.9.0"));
        assertTrue(warnings.isEmpty(), warnings.toString());
        settings("greetings-for: nobody", warnings);
        assertEquals(1, warnings.size(), warnings.toString());
    }

    @Test
    void npcsGreetingsAndSpeeds() throws Exception {
        List<String> warnings = new ArrayList<>();
        NpcAnimSettings s = settings("""
                speed: 1.2
                cooldown-per: player
                animations:
                  wave:
                    speed: 0.5
                  nope:
                    speed: 1
                npcs:
                  Pillars:
                    idle: think
                    greeting: salute
                    speed: 2
                  sumo:
                    greeting: [wave, nod, bogus]
                  still:
                    idle: none
                    greeting: none
                  everything:
                    idle: sleep
                    greeting: random
                """, warnings);
        assertFalse(s.cooldownPerNpc());
        assertEquals(3, warnings.size(), warnings.toString());
        NpcAnimSettings.NpcConf pillars = s.npcs().get("pillars");
        assertEquals("think", pillars.idle());
        assertEquals(List.of("salute"), pillars.greetings());
        NpcAnimSettings.NpcConf sumo = s.npcs().get("sumo");
        assertEquals("guard", sumo.idle());
        assertEquals(List.of("wave", "nod"), sumo.greetings());
        assertNull(s.npcs().get("still").idle());
        assertTrue(s.npcs().get("still").greetings().isEmpty());
        assertEquals("guard", s.npcs().get("everything").idle());
        assertEquals(13, s.npcs().get("everything").greetings().size());
        // The action's speed, then the NPC's, then the animation's, then the global one.
        assertEquals(3.0, s.speedFor("salute", pillars, 3.0));
        assertEquals(2.0, s.speedFor("salute", pillars, null));
        assertEquals(0.5, s.speedFor("wave", sumo, null));
        assertEquals(1.2, s.speedFor("nod", sumo, null));
        assertEquals(1.2, s.speedFor("nod", null, 99.0), "an action speed out of range is ignored");
    }

    @Test
    void lookingAtTheBox() {
        // Standing 2 blocks in front of an NPC at the origin, eyes at 1.62, looking straight at it.
        double t = NpcLook.ray(0, 1.62, -2, 0, 0, 1, -0.3, 0, -0.3, 0.3, 1.8, 0.3);
        assertEquals(1.7, t, 1e-9);
        // Looking over its head misses; looking away misses.
        assertEquals(-1, NpcLook.ray(0, 1.62, -2, 0, 0.6, 0.8, -0.3, 0, -0.3, 0.3, 1.8, 0.3));
        assertEquals(-1, NpcLook.ray(0, 1.62, -2, 0, 0, -1, -0.3, 0, -0.3, 0.3, 1.8, 0.3));
    }
}
