package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdatesTest {

    private static final String HASH = "a".repeat(64);

    @Test
    void onlyAVersionAndAFingerprintAreAccepted() {
        assertNotNull(Updates.Wanted.parse("3.76.0:" + HASH));
        assertNull(Updates.Wanted.parse("../../evil:" + HASH));
        assertNull(Updates.Wanted.parse("3.76.0/../x:" + HASH));
        assertNull(Updates.Wanted.parse("3.76.0:abc"));
        assertNull(Updates.Wanted.parse("3.76.0:" + HASH + ":https://example.com"));
        assertNull(Updates.Wanted.parse(null));
        assertTrue(Updates.RELEASES.startsWith("https://github.com/phuwmc/PHUWMC/releases/"));
    }

    @Test
    void versionsAreComparedAsNumbers() {
        assertTrue(Updates.compare("3.100.0", "3.76.0") > 0);
        assertTrue(Updates.compare("3.9.1", "3.10.0") < 0);
        assertEquals(0, Updates.compare("3.76.0", "3.76.0"));
    }

    @Test
    void aWaitingUpdateIsRecognisedByWhatIsInside(@TempDir Path dir) throws Exception {
        assertNull(Updates.waiting(dir));
        Path jar = dir.resolve("phuwmc-core-9.9.9.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("plugin.yml"));
            out.write("name: PHUWMC\nversion: '9.9.9'\n".getBytes(StandardCharsets.UTF_8));
        }
        assertArrayEquals(new String[]{"PHUWMC", "9.9.9"}, Updates.nameAndVersion(jar));
        assertEquals("9.9.9", Updates.waiting(dir));
        Files.writeString(jar, "not a jar");
        assertNull(Updates.waiting(dir));
    }

    @Test
    void aPluginIsTakenOffByItsNameAndComesBack(@TempDir Path dir) throws Exception {
        Path plugins = Files.createDirectories(dir.resolve("plugins")), removed = dir.resolve("plugins/removed");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(plugins.resolve("Some-Bridge-1.0.jar")))) {
            out.putNextEntry(new JarEntry("plugin.yml"));
            out.write("name: SomeBridge\nversion: 1.0\n".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("none", PluginShelf.move(plugins, removed, "../SomeBridge", "none"));
        assertNull(PluginShelf.move(plugins, removed, "SomeBridge", "none"));
        assertNull(PluginShelf.jarOf(plugins, "SomeBridge"));
        assertTrue(Files.isRegularFile(removed.resolve("Some-Bridge-1.0.jar")));
        assertNull(PluginShelf.move(removed, plugins, "SomeBridge", "none"));
        assertNotNull(PluginShelf.jarOf(plugins, "SomeBridge"));
    }
}
