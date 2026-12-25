package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesignTest {

    @Test
    void theDaysOfAThemeMayGoOverNewYear() {
        assertTrue(Design.within("12-01", "12-31", "12-25"));
        assertFalse(Design.within("12-01", "12-31", "11-30"));
        assertTrue(Design.within("12-20", "01-05", "01-01"));
        assertTrue(Design.within("12-20", "01-05", "12-20"));
        assertFalse(Design.within("12-20", "01-05", "06-01"));
        assertFalse(Design.within("", "", "06-01"));
    }

    @Test
    void aThemeIsNoServer() {
        assertTrue(Design.isTheme("@theme-3/tab.yml"));
        assertFalse(Design.isTheme("@games/tab.yml"));
        assertFalse(Design.isTheme("tab.yml"));
        assertTrue(Publishing.validPath("@theme-3/tab.yml"));
    }
}
