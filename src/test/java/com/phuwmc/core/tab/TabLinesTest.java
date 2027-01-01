package com.phuwmc.core.tab;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The lines round the names in the tab list. */
class TabLinesTest {

    @Test
    void aGameAddsItsLineAndAnAddressNobodyFilledInIsLeftOut() {
        List<String> header = List.of("cube", "name"), footer = List.of("", "commands", "<bold>%server_address%");
        assertEquals(List.of("cube", "name"), TabModule.lines(header, null, ""));
        assertEquals(List.of("cube", "name", "round"), TabModule.lines(header, "round", ""));
        assertEquals(List.of("cube", "name"), TabModule.lines(header, "", "play.example.com"));
        assertEquals(List.of("", "commands"), TabModule.lines(footer, null, ""));
        assertEquals(footer, TabModule.lines(footer, null, "play.example.com"));
    }
}
