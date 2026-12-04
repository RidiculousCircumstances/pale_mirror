package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupplyResourcesLabourTest {
    private static SupplyPlanner.Process visits(long budget) {
        return new SupplyPlanner.Process("visits", "wood", 1, Map.of(), 0, Map.of(), 0,
                100, 100, 10, 100, Map.of("worker", budget), 1,
                List.of(new SupplyPlanner.OutputRelease(100, 5), new SupplyPlanner.OutputRelease(500, 10)), Optional.empty(),
                List.of(new FiniteProductionCapacity.Limit(5, 100), new FiniteProductionCapacity.Limit(10, 500)));
    }
    @Test void partialRequestsShareThePaidVisitButCannotReuseItsPriceForTheNextVisit() {
        var process = visits(550);
        var peer = new SupplyPlanner.Process("peer", "stone", 1, Map.of(), 0, Map.of(), 0,
                100, 1, 100, 100, Map.of("worker", 550L));
        var resources = new SupplyResources(Map.of(), List.of(process, peer), Map.of(), Map.of(), Map.of());
        resources.allocateLabour(process, 5, 0);
        assertEquals(5, resources.labourBatches(process, 5));
        resources.allocateLabour(process, 5, 5);
        assertEquals(0, resources.labourBatches(peer, 0), "both visits consumed 500 of 550 ticks; no 100-tick peer job fits");
    }
    @Test void theRestOfAnAlreadyPaidVisitNeedsNoAdditionalWorkerTime() {
        var process = visits(100);
        var resources = new SupplyResources(Map.of(), List.of(process), Map.of(), Map.of(), Map.of());
        resources.allocateLabour(process, 1, 0);
        assertEquals(4, resources.labourBatches(process, 1));
        resources.allocateLabour(process, 4, 1);
        assertEquals(0, resources.labourBatches(process, 5));
    }
}
