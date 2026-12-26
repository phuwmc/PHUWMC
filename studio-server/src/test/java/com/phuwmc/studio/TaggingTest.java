package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TaggingTest {

    @Test
    void whatShowsIsWhatThePluginShows() {
        // Never chosen: only what staff gave. Chosen: what they still have. "none" shows nothing.
        assertEquals(List.of("special-bt"), Tagging.shown(List.of(), List.of("bt"), List.of("event-og"), Set.of(), 2));
        assertEquals(List.of("event-og", "made-3"), Tagging.shown(List.of("event-gone", "event-og", "made-3", "special-x"), List.of("bt"), List.of("event-og"), Set.of("made-3"), 2));
        assertEquals(List.of(), Tagging.shown(List.of("none"), List.of("bt"), List.of("event-og"), Set.of(), 2));
        assertEquals(List.of("event-a", "event-b"), Tagging.shown(List.of("event-a", "event-b", "event-c"), List.of(), List.of("event-a", "event-b", "event-c"), Set.of(), 2));
    }
}
