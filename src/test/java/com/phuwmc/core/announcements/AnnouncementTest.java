package com.phuwmc.core.announcements;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Durations;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnnouncementTest {

    @Test
    void intervalsUseMinutesForM() {
        assertEquals(10 * Durations.MINUTE, Durations.parseInterval("10m"));
        assertEquals(10 * Durations.MINUTE, Durations.parseInterval("10min"));
        assertEquals(90 * Durations.MINUTE, Durations.parseInterval("1h30m"));
        assertEquals(30 * Durations.SECOND, Durations.parseInterval("30s"));
        assertNull(Durations.parseInterval("perm"));
        assertNull(Durations.parseInterval("soon"));
        // moderation keeps m = months
        assertEquals(Durations.MONTH, Durations.parse("1m"));
    }

    @Test
    void cleanKeepsInnerBlankLines() {
        assertEquals("a\n\nb", Announcement.clean("\n  \na\n\nb\n\n"));
        assertEquals("", Announcement.clean("  \n "));
    }

    @Test
    void bundledFileIsValid() {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/announcements.yml"));
        List<String> warnings = new ArrayList<>();
        List<Announcement> list = Announcement.readAll(new Cfg("announcements.yml", bundled, bundled, warnings::add),
                Map.of("announcement", true, "default", true));
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(List.of("discord", "rules", "tips"), list.stream().map(Announcement::id).toList());
        Announcement discord = list.get(0);
        assertEquals(10 * Durations.MINUTE, discord.intervalMs());
        assertEquals(2, discord.messages().size());
        assertTrue(discord.messages().get(0).startsWith("<brand>"), "no blank first line");
        assertTrue(discord.messages().get(0).contains("\n"), "keeps its lines");
        assertEquals(Announcement.Mode.FIXED, list.get(1).mode());
        assertEquals(Boolean.FALSE, list.get(2).spacing());
    }

    @Test
    void brokenEntriesAreSkippedWithAReason() throws Exception {
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                announcements:
                  ok:
                    interval: 5s
                    mode: sideways
                    style: nope
                    messages: ["hi"]
                  nointerval:
                    messages: ["x"]
                  nomessages:
                    interval: 1m
                  "bad name!":
                    interval: 1m
                    messages: ["x"]
                """);
        List<String> warnings = new ArrayList<>();
        List<Announcement> list = Announcement.readAll(new Cfg("announcements.yml", user, user, warnings::add),
                Map.of("announcement", true));
        assertEquals(1, list.size());
        Announcement ok = list.get(0);
        assertEquals(Announcement.MIN_INTERVAL, ok.intervalMs());
        assertEquals(Announcement.Mode.ROTATE, ok.mode());
        assertNull(ok.style());
        assertEquals(6, warnings.size(), warnings.toString());
    }

    @Test
    void toggleChangesOnlyTheEnabledLine() {
        List<String> file = List.of(
                "# top comment",
                "style: announcement",
                "announcements:",
                "  discord:",
                "    enabled: true   # keep me",
                "    interval: 10m",
                "    messages:",
                "      - |",
                "        enabled: not this one",
                "  tips:",
                "    interval: 20m",
                "    messages: [\"x\"]",
                "other: 1");
        List<String> off = AnnouncementsModule.setEnabled(new ArrayList<>(file), "discord", false);
        assertEquals("    enabled: false  # keep me", off.get(4));
        assertEquals("        enabled: not this one", off.get(8));
        assertEquals(file.size(), off.size());
        List<String> tips = AnnouncementsModule.setEnabled(new ArrayList<>(file), "tips", false);
        assertEquals("    enabled: false", tips.get(10));
        assertEquals("    interval: 20m", tips.get(11));
        assertNull(AnnouncementsModule.setEnabled(new ArrayList<>(file), "missing", true));
        assertNull(AnnouncementsModule.setEnabled(new ArrayList<>(List.of("x: 1")), "discord", true));
    }
}
