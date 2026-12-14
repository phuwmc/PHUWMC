package com.phuwmc.core.ranks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OpCommandsTest {

    @Test
    void readsOpAndDeopInEveryForm() {
        assertArrayEquals(new String[]{"op", "Steve"}, OpCommands.parse("/op Steve"));
        assertArrayEquals(new String[]{"op", "Steve"}, OpCommands.parse("op Steve"));
        assertArrayEquals(new String[]{"op", "Steve"}, OpCommands.parse("/minecraft:op Steve"));
        assertArrayEquals(new String[]{"deop", "Alex"}, OpCommands.parse("/DEOP Alex extra"));
    }

    @Test
    void ignoresOtherCommands() {
        assertNull(OpCommands.parse("/op"));
        assertNull(OpCommands.parse("/opme Steve"));
        assertNull(OpCommands.parse("/msg Steve op"));
        assertNull(OpCommands.parse(""));
        assertNull(OpCommands.parse(null));
    }
}
