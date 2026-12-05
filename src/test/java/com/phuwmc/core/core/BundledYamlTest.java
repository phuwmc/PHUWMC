package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BundledYamlTest {

    /**
     * YAML reads unquoted on/off/yes/no keys as true/false, so a message under "on:" can
     * never be found (that broke the /fly messages). No bundled file may have such a key.
     */
    @Test
    void noKeyIsReadAsABoolean() {
        List<String> bad = new ArrayList<>();
        File[] files = new File("src/main/resources").listFiles((d, n) -> n.endsWith(".yml"));
        for (File f : files) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.load(f);
            } catch (Exception e) {
                bad.add(f.getName() + " doesn't load: " + e.getMessage());
                continue;
            }
            for (String key : y.getKeys(true)) {
                for (String part : key.split("\\.")) {
                    if (part.equals("true") || part.equals("false")) {
                        bad.add(f.getName() + ": " + key);
                    }
                }
            }
        }
        assertEquals(List.of(), bad);
    }
}
