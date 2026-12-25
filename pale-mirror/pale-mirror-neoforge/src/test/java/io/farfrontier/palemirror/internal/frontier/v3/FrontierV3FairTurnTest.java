package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FairTurnTest {
    @Test
    void completionAfterTheOrdinaryCursorGetsTheWakeWithoutStarvingOtherSubjects() {
        var turns = new FrontierV3FairTurn<String>();
        var all = List.of("a", "b", "c", "d");
        assertEquals("a", turns.next(all, Function.identity()).orElseThrow());
        assertEquals("d", turns.nextReady(all, Function.identity(), "d"::equals).orElseThrow());
        var ordinary = new ArrayList<String>();
        for (int i = 0; i < 8; i++) {
            var chosen = turns.nextReady(all, Function.identity(), "d"::equals).orElseThrow();
            if (i % 2 == 0) ordinary.add(chosen);
            else assertEquals("d", chosen);
        }
        assertEquals(List.of("b", "c", "d", "a"), ordinary,
                "a continuous completion stream must not reset the discovery cursor");
    }

    @Test
    void aCompletionCohortDoesNotPayAnIdlePollBetweenEveryReadyWorker() {
        var turns = new FrontierV3FairTurn<String>();
        var all = List.of("a-idle", "b-ready", "c-ready", "d-ready");
        var serviced = new java.util.HashSet<String>();
        for (int i = 0; i < 3; i++) serviced.add(turns.nextReady(all, Function.identity(), value -> !value.equals("a-idle")).orElseThrow());
        assertEquals(java.util.Set.of("b-ready", "c-ready", "d-ready"), serviced);
        assertEquals("a-idle", turns.nextReady(all, Function.identity(), value -> !value.equals("a-idle")).orElseThrow(),
                "repeated completion wakes cannot hide ordinary dependency discovery");
    }

    @Test
    void workerReplacementAndContinuousCompletionsCannotResetSharedDiscovery() {
        var home = new FrontierV3FairTurn<String>();
        var requests = List.of("input", "fuel", "output");
        var attempted = new java.util.HashSet<String>();
        for (int replacement = 0; replacement < 4; replacement++) {
            var worker = new FrontierV3FairTurn<String>();
            for (int turn = 0; turn < 4; turn++) {
                worker.nextReady(requests, Function.identity(), ignored -> true, () -> {
                    var next = home.next(requests, Function.identity());
                    next.ifPresent(attempted::add); return next;
                }).orElseThrow();
            }
        }
        assertEquals(java.util.Set.copyOf(requests), attempted,
                "short completed work and replacement workers must still let every pending delivery be discovered");
    }

    @Test
    void withdrawnCompletionAndRemovedSubjectCannotReceiveAnInventedTurn() {
        var turns = new FrontierV3FairTurn<String>();
        assertEquals("c", turns.nextReady(List.of("a", "c"), Function.identity(), "c"::equals).orElseThrow());
        assertEquals("a", turns.nextReady(List.of("a"), Function.identity(), "c"::equals).orElseThrow());
        assertTrue(turns.nextReady(List.<String>of(), Function.identity(), ignored -> true).isEmpty());
        assertEquals("b", turns.nextReady(List.of("b"), Function.identity(), ignored -> false).orElseThrow());
    }
    @Test
    void waitingFirstItemCannotMonopolizeTurnsAndInventoryOrderDoesNotMatter() {
        var turns = new FrontierV3FairTurn<String>();
        var visits = new ArrayList<String>();
        for (int tick = 0; tick < 6; tick++) {
            turns.next(List.of("c", "a", "b"), Function.identity()).ifPresent(visits::add);
        }
        assertEquals(List.of("a", "b", "c", "a", "b", "c"), visits);
    }

    @Test
    void removedCursorAndNewEarlierCandidatesDoNotStallOrResetService() {
        var turns = new FrontierV3FairTurn<String>();
        assertEquals("b", turns.next(List.of("b", "d"), Function.identity()).orElseThrow());
        assertEquals("c", turns.next(List.of("a", "c", "d"), Function.identity()).orElseThrow());
        assertEquals("d", turns.next(List.of("a", "d"), Function.identity()).orElseThrow());
        assertTrue(turns.next(List.<String>of(), Function.identity()).isEmpty());
        assertEquals("a", turns.next(List.of("a", "d"), Function.identity()).orElseThrow());
    }

    @Test
    void admissionAndExistingWorkAlternateEvenWhenEveryAttemptWaits() {
        var turns = new FrontierV3FairTurn<String>();
        var admissions = new FrontierV3FairTurn<String>();
        var visits = new ArrayList<String>();
        for (int tick = 0; tick < 8; tick++) {
            int before = visits.size();
            assertTrue(turns.run(List.of("active:a", "active:b"), Function.identity(), visits::add, () -> {
                visits.add(admissions.next(List.of("candidate:a", "candidate:b"), Function.identity()).orElseThrow());
                return true;
            }));
            assertEquals(before + 1, visits.size(), "one bounded attempt, never all active scenes per tick");
        }
        assertEquals(List.of("active:a", "candidate:a", "active:b", "candidate:b",
                "active:a", "candidate:a", "active:b", "candidate:b"), visits);
    }

    @Test
    void noAdmissionDoesNotWasteAlternateActiveTurnsAndEmptyActiveStillAdmits() {
        var turns = new FrontierV3FairTurn<String>();
        var visits = new ArrayList<String>();
        for (int tick = 0; tick < 4; tick++) {
            assertTrue(turns.run(List.of("a", "b"), Function.identity(), visits::add, () -> false));
        }
        assertEquals(List.of("a", "b", "a", "b"), visits);
        assertFalse(turns.run(List.<String>of(), Function.identity(), visits::add, () -> false));
        assertTrue(turns.run(List.<String>of(), Function.identity(), visits::add, () -> true));
    }
}
