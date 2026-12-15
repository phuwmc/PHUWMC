package com.phuwmc.core.commands;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** /blockcmd sparkles <style>: names, on, off and unknown ones. */
class BlockSparklesTest {

    @Test
    void stylesByName() {
        assertEquals("sparkles", BlockSparkles.parse("on"));
        assertEquals("sparkles", BlockSparkles.parse(""));
        assertEquals("", BlockSparkles.parse("off"));
        assertEquals("", BlockSparkles.parse("none"));
        assertEquals("flame", BlockSparkles.parse("Flame"));
        assertEquals("gold", BlockSparkles.parse(" gold "));
        assertNull(BlockSparkles.parse("lasers"));
        assertTrue(BlockSparkles.STYLES.size() >= 20);
        assertEquals("sparkles", BlockSparkles.STYLES.keySet().iterator().next(), "the original look comes first");
    }
}
