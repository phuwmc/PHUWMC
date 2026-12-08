package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** plugin.yml stays a soft-depend list of the plugins the code actually looks up. */
class PluginMetadataTest {

    private static final Pattern LOOKUP = Pattern.compile(
            "(?:getPlugin|isPluginEnabled)\\(\"([^\"]+)\"\\)");

    @Test
    void softDependsMatchThePluginsTheCodeLooksUp() throws Exception {
        YamlConfiguration plugin = new YamlConfiguration();
        plugin.load(new File("src/main/resources/plugin.yml"));
        assertFalse(plugin.contains("depend"), "PHUWMC has no hard depend");

        List<String> soft = plugin.getStringList("softdepend");
        assertEquals(soft.size(), new TreeSet<>(soft).size(), "softdepend lists a plugin twice");

        TreeSet<String> lookedUp = new TreeSet<>();
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = LOOKUP.matcher(Files.readString(p));
                while (m.find()) {
                    lookedUp.add(m.group(1));
                }
            }
        }
        assertEquals(lookedUp, new TreeSet<>(soft));
    }
}
