package com.phuwmc.core.moderation;

import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModerationGuiTest {

    @Test
    void durationLabels() {
        assertEquals("1 minute", ModerationGui.durationLabel(Durations.MINUTE));
        assertEquals("30 minutes", ModerationGui.durationLabel(30 * Durations.MINUTE));
        assertEquals("6 hours", ModerationGui.durationLabel(6 * Durations.HOUR));
        assertEquals("14 days", ModerationGui.durationLabel(14 * Durations.DAY));
        assertEquals("Permanent", ModerationGui.durationLabel(Durations.PERMANENT));
        assertEquals("2d 12h 0m", ModerationGui.durationLabel(2 * Durations.DAY + 12 * Durations.HOUR));
    }

    @Test
    void reasonPlaceholderIsFilledIn() {
        assertEquals("Spamming", Text.plain(Text.parse("<white><choice>", Placeholder.unparsed("choice", "Spamming"))));
        // Records what "<text>" does as a placeholder name (it rendered empty in the menus).
        System.out.println("<text> placeholder renders as: '"
                + Text.plain(Text.parse("<white><text>", Placeholder.unparsed("text", "Spamming"))) + "'");
    }
}
