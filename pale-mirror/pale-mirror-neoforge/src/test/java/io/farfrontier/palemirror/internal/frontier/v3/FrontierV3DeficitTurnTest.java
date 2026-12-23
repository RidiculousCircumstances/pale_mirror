package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3DeficitTurnTest {
    @Test void oneGrantPerAreaAndActualCostDebtAcrossRepeatedCalls() {
        var turn = new FrontierV3DeficitTurn<>(List.of("expensive", "a", "b"), 10);
        turn.activate("expensive"); turn.activate("a"); turn.activate("b");
        assertEquals(Optional.of("expensive"), turn.next());
        assertEquals(Optional.of("expensive"), turn.next(), "budget exhaustion must retain the selected head");
        assertEquals(10, turn.credit("expensive"));
        turn.complete("expensive", 36, true);
        assertEquals(-26, turn.credit("expensive"));
        for (int cycle = 0; cycle < 3; cycle++) {
            assertEquals(Optional.of("a"), turn.next()); turn.complete("a", 10, true);
            assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 10, true);
        }
        assertEquals(Optional.of("expensive"), turn.next());
        assertEquals(4, turn.credit("expensive"));
    }

    @Test void boundedExpensiveNeighbourReentersByTheCalculatedRoundUnderContinuousLoad() {
        long quantum = 10, maximumCost = 39;
        var areas = new ArrayList<Integer>();
        for (int area = 0; area < 10; area++) areas.add(area);
        var turn = new FrontierV3DeficitTurn<>(areas, quantum);
        areas.forEach(turn::activate);
        assertEquals(0, turn.next().orElseThrow());
        long firstRound = turn.round();
        turn.complete(0, maximumCost, true);
        var served = new HashSet<Integer>();
        long attempts = 0;
        while (turn.next().orElseThrow() != 0) {
            int area = turn.next().orElseThrow();
            served.add(area); attempts++;
            turn.complete(area, quantum, true);
            assertTrue(attempts <= (areas.size()-1) * Math.ceilDiv(maximumCost, quantum));
        }
        assertEquals(9, served.size());
        assertTrue(turn.round() - firstRound <= Math.ceilDiv(maximumCost, quantum));
        assertEquals(maximumCost, turn.chargedNanos(0));
        assertEquals(1, turn.attempts(0));
        assertEquals(attempts * quantum, areas.stream().filter(area -> area != 0).mapToLong(turn::chargedNanos).sum());
    }

    @Test void idleAreaCannotAccumulateCreditOrReceiveASecondQuantumOnSameRoundWake() {
        var turn = new FrontierV3DeficitTurn<>(List.of("a", "b"), 10);
        turn.activate("a"); turn.activate("b");
        assertEquals(Optional.of("a"), turn.next()); turn.complete("a", 1, false);
        assertEquals(0, turn.credit("a"));
        turn.activate("a"); turn.activate("a");
        for (int i = 0; i < 10; i++) { assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 1, true); }
        assertEquals(Optional.of("a"), turn.next()); assertEquals(10, turn.credit("a"));
        turn.complete("a", 20, false);
        for (int i = 0; i < 10; i++) { assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 1, true); }
        assertEquals(-10, turn.credit("a"));
        assertTrue(turn.credit("b") <= 20);
    }

    @Test void cheapCallbacksCanSpendTheirOneGrantWithoutOvertakingTheOtherArea() {
        var turn = new FrontierV3DeficitTurn<>(List.of("a", "b"), 10);
        turn.activate("a"); turn.activate("b");
        assertEquals(Optional.of("a"), turn.next()); turn.complete("a", 1, true);
        assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 10, true);
        for (int i = 0; i < 9; i++) {
            assertEquals(1, turn.round());
            assertEquals(Optional.of("a"), turn.next()); turn.complete("a", 1, true);
        }
        assertEquals(0, turn.credit("a")); assertEquals(0, turn.credit("b"));
        assertEquals(Optional.of("b"), turn.next()); assertEquals(2, turn.round());
    }

    @Test void skipsOnlyRoundsInWhichEveryActiveAreaHasDebt() {
        var turn = new FrontierV3DeficitTurn<>(List.of("a", "b"), 10);
        turn.activate("a"); turn.activate("b");
        assertEquals(Optional.of("a"), turn.next()); turn.complete("a", 100, true);
        assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 70, true);
        assertEquals(Optional.of("b"), turn.next()); assertEquals(8, turn.round());
        assertEquals(-20, turn.credit("a")); assertEquals(10, turn.credit("b"));
    }

    @Test void phaseIneligibilityRetainsGrantWithoutCreatingAnotherAndEmptyRingIsSafe() {
        var turn = new FrontierV3DeficitTurn<>(List.of("a", "b"), 10);
        assertEquals(Optional.empty(), turn.next()); turn.activate("a"); turn.activate("b");
        assertEquals(Optional.of("a"), turn.next());
        turn.deactivate("a", false); turn.activate("a");
        assertEquals(Optional.of("b"), turn.next()); turn.complete("b", 1, false);
        assertEquals(Optional.of("a"), turn.next()); assertEquals(10, turn.credit("a"));
        turn.complete("a", 10, false); assertEquals(Optional.empty(), turn.next());
        assertThrows(IllegalArgumentException.class, () -> turn.activate("foreign"));
    }
}
