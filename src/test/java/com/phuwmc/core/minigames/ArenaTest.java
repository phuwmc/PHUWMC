package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.ArenaStore;
import com.phuwmc.core.minigames.framework.GameRegistry;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.pillars.PillarsGame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaTest {

    private static final GameType PILLARS = new PillarsGame();

    private static Pos at(double x, double y, double z) {
        return new Pos("arenas", x, y, z, 0f, 0f);
    }

    private static Arena complete(int pillars) {
        Arena a = new Arena("Sky", "pillars");
        a.corner1(at(-20, 40, -20));
        a.corner2(at(20, 100, 20));
        for (int i = 1; i <= pillars; i++) {
            a.point("pillar", i, at(i + 0.5, 70, 0.5));
        }
        return a;
    }

    @Test
    void anEmptyArenaSaysWhatIsMissing() {
        Arena a = new Arena("Sky", "pillars");
        List<String> problems = a.problems(PILLARS.requirements(), PILLARS.maxPlayers());
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("box isn't set"));
        assertTrue(problems.get(1).contains("0 pillar point(s) and needs at least 2"));
        assertNull(a.world());
    }

    @Test
    void aCompleteArenaIsReadyAndHoldsItsPillars() {
        Arena eight = complete(8);
        assertEquals(List.of(), eight.problems(PILLARS.requirements(), 8));
        assertEquals(8, eight.capacity(PILLARS.requirements(), 8));
        assertEquals(41L * 61 * 41, eight.volume());
        assertEquals("arenas", eight.world());
        // Cages are optional: none set is fine, and a smaller arena simply holds fewer players.
        Arena four = complete(4);
        assertEquals(List.of(), four.problems(PILLARS.requirements(), 8));
        assertEquals(4, four.capacity(PILLARS.requirements(), 8));
    }

    @Test
    void pointsOutsideTheBoxGapsAndMismatchesAreReported() {
        Arena a = complete(3);
        a.point("pillar", 2, at(300.5, 70, 0.5));
        assertTrue(a.problems(PILLARS.requirements(), 8).stream().anyMatch(p -> p.contains("pillar 2") && p.contains("outside the arena's box")));
        Arena gap = complete(2);
        gap.point("pillar", 4, at(4.5, 70, 0.5));
        assertTrue(gap.problems(PILLARS.requirements(), 8).stream().anyMatch(p -> p.contains("no gaps; 3 is missing")));
        Arena cages = complete(4);
        cages.point("cage", 1, at(1.5, 75, 0.5));
        cages.point("cage", 2, at(2.5, 75, 0.5));
        assertTrue(cages.problems(PILLARS.requirements(), 8).stream().anyMatch(p -> p.contains("4 pillar point(s) but 2 cage point(s)")));
        Arena worlds = complete(2);
        worlds.corner2(new Pos("other", 20, 100, 20, 0f, 0f));
        assertTrue(worlds.problems(PILLARS.requirements(), 8).stream().anyMatch(p -> p.contains("different worlds")));
    }

    @Test
    void aViewingRoomMayBeOverTheArena() {
        ArenaRequirements view = new ArenaRequirements(List.of(new ArenaRequirements.Group(Arena.VIEW, 0, false, true)), true);
        Arena a = complete(2);
        a.point(Arena.VIEW, 1, at(0.5, a.maxY() + 20, 0.5));
        assertEquals(List.of(), a.problems(view, 8));
        a.point(Arena.VIEW, 1, at(300.5, a.maxY() + 20, 0.5));
        assertEquals(1, a.problems(view, 8).size());
    }

    @Test
    void boundsIncludeTheWholeCornerBlocks() {
        Arena a = complete(2);
        assertTrue(a.contains("arenas", 20.99, 100.99, -20.0));
        assertFalse(a.contains("arenas", 21.0, 70, 0));
        assertFalse(a.contains("other", 0, 70, 0));
    }

    @Test
    void arenasSurviveSavingAndLoading(@TempDir Path dir) throws Exception {
        ArenaStore store = new ArenaStore(new File(dir.toFile(), "arenas"));
        Arena a = store.create("Sky", "pillars");
        a.corner1(at(-20, 40, -20));
        a.corner2(at(20, 100, 20));
        a.point("pillar", 1, new Pos("arenas", 1.5, 70, 0.5, 90f, 0f));
        a.point("pillar", 2, at(2.5, 70, 0.5));
        a.enabled(true);
        store.save(a);
        java.nio.file.Files.writeString(dir.resolve("arenas/Bad.yml"), "enabled: true\n");
        ArenaStore again = new ArenaStore(new File(dir.toFile(), "arenas"));
        List<String> problems = again.load();
        assertEquals(1, problems.size(), "the file without a game is reported: " + problems);
        Arena back = again.get("sky");
        assertNotNull(back, "names are found whatever their case");
        assertTrue(back.enabled());
        assertEquals(new Pos("arenas", 1.5, 70, 0.5, 90f, 0f), back.points("pillar").get(1));
        assertEquals(2, back.points("pillar").size());
        assertEquals(List.of(), back.problems(PILLARS.requirements(), 8));
        assertEquals(1, again.of("pillars").size());
        assertTrue(again.delete("Sky"));
        assertNull(again.get("Sky"));
        assertFalse(new File(dir.toFile(), "arenas/Sky.yml").exists());
    }

    @Test
    void gamesRegisterOnceAndRequirementsAreGeneric() {
        GameRegistry r = new GameRegistry();
        r.register(PILLARS);
        assertThrows(IllegalStateException.class, () -> r.register(new PillarsGame()));
        assertEquals(PILLARS, r.get("PILLARS"));
        assertNull(r.get("bedwars"));
        ArenaRequirements req = PILLARS.requirements();
        assertNotNull(req.group("pillar"));
        assertTrue(req.group("cage").optional());
        assertTrue(Arena.validName("Sky-1") && !Arena.validName("bad name") && !Arena.validName(""));
    }

    @Test
    void pointsSetInTheSameBlockAreReportedOnce() {
        Arena a = new Arena("Isles", "ctw");
        a.point("redmonument", 1, new Pos("w", 10.5, 64, 10.5, 0, 0));
        a.point("redmonument", 2, new Pos("w", 10.2, 64.0, 10.9, 90, 0));
        a.point("redmonument", 3, new Pos("w", 11.5, 64, 10.5, 0, 0));
        java.util.List<String> shared = a.sharedBlocks("redmonument");
        org.junit.jupiter.api.Assertions.assertEquals(1, shared.size());
        org.junit.jupiter.api.Assertions.assertTrue(shared.get(0).startsWith("redmonument 2 is in the same block as redmonument 1"), shared.get(0));
        org.junit.jupiter.api.Assertions.assertTrue(a.sharedBlocks("bluemonument").isEmpty());
    }
}
