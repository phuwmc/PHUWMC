package com.phuwmc.core.meta;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every version has patch notes: the newest heading of CHANGELOG.md is the version in build.gradle.kts. */
class ChangelogTest {

    @Test
    void newestPatchNotesAreForThisVersion() throws Exception {
        String gradle = Files.readString(Path.of("build.gradle.kts"));
        Matcher v = Pattern.compile("(?m)^version = \"([^\"]+)\"").matcher(gradle);
        assertTrue(v.find(), "build.gradle.kts has a version line");
        String log = Files.readString(Path.of("CHANGELOG.md"));
        Matcher h = Pattern.compile("(?m)^## (\\S+)").matcher(log);
        assertTrue(h.find(), "CHANGELOG.md has a version heading");
        assertEquals(v.group(1), h.group(1), "Add patch notes for the new version at the top of CHANGELOG.md (see CLAUDE.md)");
        int next = log.indexOf("\n## ", h.end());
        String notes = log.substring(h.end(), next < 0 ? log.length() : next);
        assertTrue(notes.contains("\n- "), "The newest version's patch notes list at least one change");
    }
}
