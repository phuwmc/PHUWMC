package com.phuwmc.core.commands;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockTitleTest {

    @Test
    void aTitleWithAPlaceholderIsDrawnForEachViewer() {
        assertTrue(BlockCommands.personalTitle(List.of("<gold>Casino", "<red>%casino_cooldown%")));
    }

    @Test
    void plainTextAndALonePercentSignAreNot() {
        assertFalse(BlockCommands.personalTitle(List.of("<gold>Casino", "Right-click")));
        assertFalse(BlockCommands.personalTitle(List.of("50% off", "100%% luck")));
    }
}
