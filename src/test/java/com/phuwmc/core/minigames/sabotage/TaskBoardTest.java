package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskBoardTest {

    private static Map<TaskBoard.Kind, List<Integer>> map() {
        Map<TaskBoard.Kind, List<Integer>> m = new EnumMap<>(TaskBoard.Kind.class);
        m.put(TaskBoard.Kind.POWER, List.of(1, 2, 3, 4));
        m.put(TaskBoard.Kind.DATA, List.of(1, 2, 3));
        m.put(TaskBoard.Kind.WIRING, List.of(1, 2));
        m.put(TaskBoard.Kind.CODE, List.of(1));
        m.put(TaskBoard.Kind.VALVE, List.of(1, 2));
        m.put(TaskBoard.Kind.REACTOR, List.of(1));
        return m;
    }

    @Test
    void fiveJobsAreFiveDifferentKinds() {
        for (int seed = 0; seed < 30; seed++) {
            List<TaskBoard.Job> jobs = TaskBoard.deal(map(), 5, new Random(seed));
            assertEquals(5, jobs.size());
            Set<TaskBoard.Kind> kinds = new HashSet<>();
            jobs.forEach(j -> kinds.add(j.kind()));
            assertEquals(5, kinds.size(), "seed " + seed);
        }
    }

    @Test
    void aPowerRouteVisitsThreeDifferentGeneratorsAndADriveGoesBetweenTwoTerminals() {
        for (int seed = 0; seed < 30; seed++) {
            for (TaskBoard.Job j : TaskBoard.deal(map(), 6, new Random(seed))) {
                assertEquals(j.places().size(), new HashSet<>(j.places()).size(), "a place twice in " + j);
                switch (j.kind()) {
                    case POWER -> assertEquals(3, j.places().size());
                    case DATA -> assertEquals(2, j.places().size());
                    default -> assertEquals(1, j.places().size());
                }
            }
        }
    }

    @Test
    void aKindWithoutEnoughPlacesIsNeverGiven() {
        Map<TaskBoard.Kind, List<Integer>> m = new EnumMap<>(TaskBoard.Kind.class);
        m.put(TaskBoard.Kind.POWER, List.of(1));     // one generator is not a route
        m.put(TaskBoard.Kind.DATA, List.of(1));      // one terminal has nowhere to carry to
        m.put(TaskBoard.Kind.WIRING, List.of(1));
        List<TaskBoard.Job> jobs = TaskBoard.deal(m, 3, new Random(1));
        assertEquals(3, jobs.size());
        assertTrue(jobs.stream().allMatch(j -> j.kind() == TaskBoard.Kind.WIRING));
        assertTrue(TaskBoard.deal(new EnumMap<>(TaskBoard.Kind.class), 5, new Random(1)).isEmpty(), "a map with no places gives no work");
    }

    @Test
    void theWorkWinsOnlyWhenThereIsSomeAndAllOfItIsDone() {
        assertFalse(TaskBoard.allDone(0, 0));
        assertFalse(TaskBoard.allDone(11, 12));
        assertTrue(TaskBoard.allDone(12, 12));
        assertEquals(0.5f, TaskBoard.progress(6, 12));
        assertEquals(0f, TaskBoard.progress(0, 0));
    }

    @Test
    void saidInWords() {
        assertEquals("Restore Power (generators 3, 1, 2, in that order)", TaskBoard.describe(new TaskBoard.Job(TaskBoard.Kind.POWER, List.of(3, 1, 2))));
        assertEquals("Data Transfer (terminal 2 to terminal 1)", TaskBoard.describe(new TaskBoard.Job(TaskBoard.Kind.DATA, List.of(2, 1))));
        assertEquals("Electrical Repair (console 1)", TaskBoard.describe(new TaskBoard.Job(TaskBoard.Kind.WIRING, List.of(1))));
    }
}
