package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PlanningVisitTest {
    @Test void aVisitWorksForwardAsLongAsCatchingUpTook() {
        long[] now = {100}; var visit = new FrontierV3PlanningVisit(() -> now[0]);
        now[0] = 1_100;
        assertTrue(visit.getAsBoolean());
        now[0] = 2_099; assertTrue(visit.getAsBoolean());
        now[0] = 2_100; assertFalse(visit.getAsBoolean());
    }
    @Test void aLongReturnDoesNotHoldTheWorkerPastTheCap() {
        long[] now = {0}; var visit = new FrontierV3PlanningVisit(() -> now[0]);
        now[0] = 1_000_000_000;
        assertTrue(visit.getAsBoolean());
        now[0] += FrontierV3PlanningVisit.MAX_FORWARD_NANOS; assertFalse(visit.getAsBoolean());
    }
}
