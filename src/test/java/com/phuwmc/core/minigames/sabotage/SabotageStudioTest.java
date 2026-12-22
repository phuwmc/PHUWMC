package com.phuwmc.core.minigames.sabotage;

import com.google.gson.Gson;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The Studio's Sabotage page starts from the plugin's own defaults: the two must say the same. */
class SabotageStudioTest {

    private static void flatten(String prefix, Map<?, ?> in, Map<String, String> out) {
        for (Map.Entry<?, ?> e : in.entrySet()) {
            String key = prefix + e.getKey();
            if (e.getValue() instanceof Map<?, ?> m) {
                flatten(key + ".", m, out);
            } else {
                out.put(key, text(e.getValue()));
            }
        }
    }

    private static String text(Object v) {
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
            return String.valueOf(n.longValue());
        }
        if (v instanceof List<?> l) {
            List<String> parts = new ArrayList<>();
            l.forEach(x -> parts.add(text(x)));
            return parts.toString();
        }
        return String.valueOf(v);
    }

    @Test
    void theStudiosDefaultsAreTheBundledFile() throws Exception {
        String js = Files.readString(new File("studio/sabotage/defaults.js").toPath());
        String json = js.substring(js.indexOf("= {") + 2, js.lastIndexOf('}') + 1);
        Map<String, String> studio = new TreeMap<>();
        flatten("", new Gson().fromJson(json, Map.class), studio);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/games/sabotage.yml"));
        Map<String, String> bundled = new TreeMap<>();
        for (String key : y.getKeys(true)) {
            if (!y.isConfigurationSection(key)) {
                bundled.put(key, text(y.get(key)));
            }
        }
        assertFalse(bundled.isEmpty());
        assertEquals(bundled, studio, "studio/sabotage/defaults.js is out of date: make it again from games/sabotage.yml");
    }
}
