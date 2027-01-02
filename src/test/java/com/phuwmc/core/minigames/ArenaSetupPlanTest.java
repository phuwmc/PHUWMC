package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.ArenaRequirements;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSetupPlanTest {

    private static final ArenaRequirements SUMO = new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 2, true, false)), true);
    private static final ArenaRequirements CTW = new ArenaRequirements(List.of(
            new ArenaRequirements.Group("red", 1, false, false), new ArenaRequirements.Group("blue", 1, false, false),
            new ArenaRequirements.Group("redwool", 1, false, false), new ArenaRequirements.Group("bluewool", 1, false, false),
            new ArenaRequirements.Group("redmonument", 1, false, false), new ArenaRequirements.Group("bluemonument", 1, false, false)), true);
    private static final ArenaRequirements MURDER = new ArenaRequirements(List.of(
            new ArenaRequirements.Group("spawn", 1, false, false), new ArenaRequirements.Group("gold", 1, false, true)), true);
    private static final ArenaRequirements BUILD = new ArenaRequirements(List.of(new ArenaRequirements.Group("plot", 2, true, false),
            new ArenaRequirements.Group("floorfrom", 0, false, true), new ArenaRequirements.Group("floorto", 0, false, true)), true);

    private final Map<String, Set<Integer>> points = new HashMap<>();

    private Set<Integer> of(String group) {
        return points.computeIfAbsent(group, g -> new TreeSet<>());
    }

    @Test
    void cornersComeFirstThenEachPointThenTheFinish() {
        ArenaSetupPlan.Step s = ArenaSetupPlan.step("sumo", SUMO, 10, false, false, 0, this::of);
        assertEquals(ArenaSetupPlan.Kind.CORNER1, s.kind());
        assertEquals(1, s.index());
        assertEquals(4, s.of());
        assertEquals(ArenaSetupPlan.Kind.CORNER2, ArenaSetupPlan.step("sumo", SUMO, 10, true, false, 0, this::of).kind());

        s = ArenaSetupPlan.step("sumo", SUMO, 10, true, true, 0, this::of);
        assertEquals(ArenaSetupPlan.Kind.POINT, s.kind());
        assertEquals("spawn", s.group());
        assertEquals(1, s.number());
        assertEquals(2, s.need());
        assertEquals(10, s.most());
        assertFalse(s.mayGoOn(), "Sumo needs two spawns before the guide goes on");
        assertTrue(s.text().contains("player 1"));

        of("spawn").addAll(List.of(1, 2));
        s = ArenaSetupPlan.step("sumo", SUMO, 10, true, true, 0, this::of);
        assertEquals(3, s.number());
        assertTrue(s.mayGoOn(), "with two set it may go on, and still takes more");

        // One per player: with as many as the game holds, there is nothing more to ask.
        for (int i = 3; i <= 10; i++) {
            of("spawn").add(i);
        }
        assertEquals(ArenaSetupPlan.Kind.FINISH, ArenaSetupPlan.step("sumo", SUMO, 10, true, true, 0, this::of).kind());
    }

    @Test
    void aGapIsFilledBeforeANewNumber() {
        of("spawn").addAll(List.of(1, 3));
        assertEquals(2, ArenaSetupPlan.step("sumo", SUMO, 10, true, true, 0, this::of).number());
    }

    @Test
    void kindsWithAFixedNumberMoveOnByThemselves() {
        of("red").add(1);
        of("blue").add(1);
        // The admin has gone on from red and blue (index 2): the wool spots take exactly one each.
        ArenaSetupPlan.Step s = ArenaSetupPlan.step("ctw", CTW, 16, true, true, 2, this::of);
        assertEquals("redwool", s.group());
        of("redwool").add(1);
        assertEquals("bluewool", ArenaSetupPlan.step("ctw", CTW, 16, true, true, 2, this::of).group());
        of("bluewool").add(1);
        s = ArenaSetupPlan.step("ctw", CTW, 16, true, true, 2, this::of);
        assertEquals("redmonument", s.group());
        assertEquals(3, s.most());
        assertTrue(s.text().contains("spot 1 of the three"));
        of("redmonument").addAll(List.of(1, 2, 3));
        assertEquals("bluemonument", ArenaSetupPlan.step("ctw", CTW, 16, true, true, 2, this::of).group());
        of("bluemonument").addAll(List.of(1, 2, 3));
        assertEquals(ArenaSetupPlan.Kind.FINISH, ArenaSetupPlan.step("ctw", CTW, 16, true, true, 2, this::of).kind());
        assertEquals(9, ArenaSetupPlan.step("ctw", CTW, 16, false, false, 0, this::of).of());
    }

    @Test
    void anOptionalKindCanBeSkippedStraightAway() {
        of("spawn").add(1);
        ArenaSetupPlan.Step s = ArenaSetupPlan.step("murder", MURDER, 16, true, true, 1, this::of);
        assertEquals("gold", s.group());
        assertTrue(s.optional());
        assertTrue(s.mayGoOn());
        assertEquals(ArenaSetupPlan.Kind.FINISH, ArenaSetupPlan.step("murder", MURDER, 16, true, true, 2, this::of).kind());
    }

    @Test
    void buildBattleAsksForPlotsOnly() {
        assertEquals(1, ArenaSetupPlan.groups(BUILD).size());
        ArenaSetupPlan.Step s = ArenaSetupPlan.step("buildbattle", BUILD, 16, true, true, 0, this::of);
        assertEquals("plot", s.group());
        assertTrue(s.text().contains("WorldEdit wand"));
        assertEquals(4, s.of());
    }

    @Test
    void anUnfinishedArenaIsPickedUpWhereItNeedsSomething() {
        assertEquals(0, ArenaSetupPlan.resumeAt("ctw", CTW, false, this::of));
        of("red").add(1);
        of("blue").add(1);
        assertEquals(2, ArenaSetupPlan.resumeAt("ctw", CTW, false, this::of));
        of("spawn").add(1);
        assertEquals(2, ArenaSetupPlan.resumeAt("murder", MURDER, true, this::of), "open and nothing needed: the end");
        assertEquals(0, ArenaSetupPlan.resumeAt("murder", MURDER, false, this::of), "never finished: back at what was being marked");
        of("gold").add(1);
        assertEquals(1, ArenaSetupPlan.resumeAt("murder", MURDER, false, this::of), "the last kind that has one");
        assertEquals(1, ArenaSetupPlan.indexOf(MURDER, "gold"));
        assertEquals(-1, ArenaSetupPlan.indexOf(BUILD, "floorfrom"));
        assertNull(ArenaSetupPlan.step("murder", MURDER, 16, true, true, 2, this::of).group());
    }

    @Test
    void anyKindOfPointHasWords() {
        assertTrue(ArenaSetupPlan.hint("tag", "spawn").text().contains("player starts"));
        assertTrue(ArenaSetupPlan.hint("newgame", "generator").text().contains("generator <n>"));
    }
}
