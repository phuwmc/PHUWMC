package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BundledYamlTest {

    /**
     * YAML reads unquoted on/off/yes/no keys as true/false, so a message under "on:" can
     * never be found (that broke the /fly messages). No bundled file may have such a key.
     */
    @Test
    void noKeyIsReadAsABoolean() {
        List<String> bad = new ArrayList<>();
        List<File> files = new ArrayList<>(List.of(new File("src/main/resources").listFiles((d, n) -> n.endsWith(".yml"))));
        files.addAll(List.of(new File("src/main/resources/" + GameFiles.FOLDER).listFiles((d, n) -> n.endsWith(".yml"))));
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

    /** Every config YAML in the jar is copied on startup. plugin.yml is the plugin descriptor, not a config. */
    @Test
    void everyBundledConfigIsSavedOnStartup() {
        TreeSet<String> onDisk = new TreeSet<>();
        File[] files = new File("src/main/resources").listFiles((d, n) -> n.endsWith(".yml") && !n.equals("plugin.yml"));
        for (File f : files) {
            onDisk.add(f.getName());
        }
        // The game files are in games/ (GameFiles), and BundledConfigs names them like the others.
        for (File f : new File("src/main/resources/" + GameFiles.FOLDER).listFiles((d, n) -> n.endsWith(".yml"))) {
            onDisk.add(f.getName());
        }
        assertEquals(new TreeSet<>(GameFiles.NAMES), new TreeSet<>(List.of(new File("src/main/resources/" + GameFiles.FOLDER).list())),
                "games/ holds exactly the game files GameFiles knows");
        assertEquals(onDisk.size(), BundledConfigs.FILES.size());
        assertEquals(onDisk, new TreeSet<>(BundledConfigs.FILES));
    }
}
