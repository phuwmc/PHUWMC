package com.phuwmc.core.holograms.animated;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The plugin's animator must match the Hologram Animator's preview exactly.
 * animation-cases.json is generated from studio/shared/holo-anim.js (the editor's code).
 */
class HoloAnimatorTest {

    private static JsonObject read(String path) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(path))).getAsJsonObject();
    }

    @Test
    void matchesTheEditorPreview() throws Exception {
        JsonObject root = read("studio/spec/animation-cases.json");
        Map<String, HoloModel.Element> elements = new HashMap<>();
        for (JsonElement e : root.getAsJsonArray("elements")) {
            HoloModel.Element el = HoloModel.parseElement(e.getAsJsonObject(), w -> { });
            elements.put(el.id(), el);
        }
        List<String> mismatches = new ArrayList<>();
        int count = 0;
        for (JsonElement c : root.getAsJsonArray("cases")) {
            JsonObject k = c.getAsJsonObject();
            Map<Integer, Long> triggers = new HashMap<>();
            if (k.has("triggers") && k.get("triggers").isJsonObject()) {
                k.getAsJsonObject("triggers").entrySet().forEach(t -> triggers.put(Integer.parseInt(t.getKey()), t.getValue().getAsLong()));
            }
            HoloModel.Element el = elements.get(k.get("element").getAsString());
            HoloAnimator.State s = HoloAnimator.evaluate(el, k.get("tick").getAsDouble(), triggers);
            JsonObject exp = k.getAsJsonObject("expected");
            String got = snap(s);
            String want = exp.getAsJsonArray("offset") + "|" + exp.getAsJsonArray("rotation") + "|" + exp.getAsJsonArray("scale")
                    + "|" + exp.get("opacity").getAsString() + "|" + (exp.get("text").isJsonNull() ? "null" : exp.get("text").getAsString());
            if (!got.equals(want)) {
                mismatches.add(el.id() + " @" + k.get("tick") + " " + k.get("triggers") + "\n  want " + want + "\n  got  " + got);
            }
            count++;
        }
        assertTrue(count > 300, "expected the full case list, got " + count);
        assertTrue(mismatches.isEmpty(), mismatches.size() + " of " + count + " cases differ:\n" + String.join("\n", mismatches.subList(0, Math.min(10, mismatches.size()))));
    }

    private static String arr(double[] v) {
        return "[\"" + HoloAnimator.fmt(v[0]) + "\",\"" + HoloAnimator.fmt(v[1]) + "\",\"" + HoloAnimator.fmt(v[2]) + "\"]";
    }

    private static String snap(HoloAnimator.State s) {
        return arr(s.offset()) + "|" + arr(s.rotation()) + "|" + arr(s.scale()) + "|" + HoloAnimator.fmt(s.opacity()) + "|" + s.text();
    }

    @Test
    void readsTheExampleHologram() throws Exception {
        List<String> warnings = new ArrayList<>();
        HoloModel.Hologram h = HoloModel.parse(read("studio/spec/example-hologram.json"), "example", warnings::add);
        assertTrue(warnings.isEmpty(), "warnings: " + warnings);
        assertEquals(4, h.elements().size());
        assertEquals("text", h.elements().get(0).type());
        assertTrue(h.elements().stream().anyMatch(e -> e.click().enabled()));
    }

    /** Every file the editor's templates export must load in the plugin without warnings. */
    @Test
    void readsEveryEditorTemplate() throws Exception {
        List<Path> files;
        try (var list = Files.list(Path.of("studio/spec/templates"))) {
            files = list.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(files.size() >= 5, "templates: " + files);
        for (Path f : files) {
            List<String> warnings = new ArrayList<>();
            HoloModel.Hologram h = HoloModel.parse(read(f.toString()), "t", warnings::add);
            assertTrue(warnings.isEmpty(), f + " warnings: " + warnings);
            JsonObject raw = read(f.toString());
            assertEquals(raw.getAsJsonArray("elements").size(), h.elements().size(), f + ": every element is read");
            for (HoloModel.Element e : h.elements()) {
                // Evaluating any tick must work (no exceptions, sane values).
                for (int tick : new int[]{0, 7, 40, 1000}) {
                    HoloAnimator.State st = HoloAnimator.evaluate(e, tick, Map.of());
                    assertTrue(st.opacity() >= 0 && st.opacity() <= 1, f + " opacity");
                    for (double v : st.scale()) assertTrue(Double.isFinite(v), f + " scale");
                }
            }
        }
    }

    @Test
    void typewriterKeepsTags() {
        assertEquals("<bold><red>Wel</red></bold>", HoloAnimator.reveal("<bold><red>Welcome</red></bold>", 3));
        assertEquals(6, HoloAnimator.visibleLength("<b>ab</b> <glyph:x>cd"));
    }
}
