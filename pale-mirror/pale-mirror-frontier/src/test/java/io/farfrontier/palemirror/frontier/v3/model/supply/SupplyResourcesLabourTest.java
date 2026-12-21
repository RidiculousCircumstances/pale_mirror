package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupplyResourcesLabourTest {
    @Test void ordinaryJobsShareOneWindowInsideTheFlexibleWorkerBudget() {
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 10, 1, Map.of("p", 4L));
        var timber = new SupplyPlanner.Process("forest", "wood", 1, Map.of(), 0, Map.of(), 0, 1, 1, 10, 1, Map.of("p", 4L));
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of(), 0, Map.of(), 0, 1, 1, 10, 1, Map.of("p", 10L));
        var quote = new SupplyResources(Map.of(), List.of(field, timber, bake), Map.of(), Map.of(), Map.of());
        assertEquals(4, quote.labourBatches(field, 0));
        quote.allocateLabour(bake, 5, 0);
        assertEquals(4, quote.labourBatches(field, 0), "the flexible work can move outside ordinary hours");
        quote.allocateLabour(field, 3, 0);
        assertEquals(1, quote.labourBatches(timber, 0));
        assertEquals(2, quote.labourBatches(bake, 5), "a worker has only ten ticks in total");
    }
    private static SupplyPlanner.Process finiteProcess(String id, FiniteProductionCapacity finite) {
        return new SupplyPlanner.Process(id, id, 1, Map.of(), 0, Map.of(), 0, 1, 1, 1, 0, Map.of(),
                1, List.of(), Optional.of(finite), List.of());
    }
    @Test void conjunctiveCapacityRollsBackFailureAndCanMoveAnEarlierAssignmentToAnotherEligibleTool() {
        var one = List.of(new FiniteProductionCapacity.Limit(1, 1));
        var both = Map.of("pick", 1L, "shovel", 1L);
        var mixed = finiteProcess("mixed", new FiniteProductionCapacity(List.of(
                new FiniteProductionCapacity.Requirement(both, one),
                new FiniteProductionCapacity.Requirement(Map.of("pick", 1L), one))));
        var matching = new FiniteProductionCapacity.Budget(List.of(mixed));
        assertTrue(matching.permits(mixed, 0, 1), "the broad use must move to the shovel so the pick-only use can fit");
        matching.consume(mixed, 0, 1);

        var failed = finiteProcess("failed", new FiniteProductionCapacity(List.of(
                new FiniteProductionCapacity.Requirement(Map.of("pick", 1L), one),
                new FiniteProductionCapacity.Requirement(Map.of("shovel", 1L), List.of(new FiniteProductionCapacity.Limit(1, 2))))));
        var independent = finiteProcess("independent", new FiniteProductionCapacity(Map.of("pick", 1L), one));
        var budget = new FiniteProductionCapacity.Budget(List.of(failed, independent));
        assertFalse(budget.permits(failed, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> budget.consume(failed, 0, 1));
        assertTrue(budget.permits(independent, 0, 1), "the failed second requirement must not retain the first requirement's wear");
    }
    private static SupplyPlanner.Process visits(long budget) {
        return new SupplyPlanner.Process("visits", "wood", 1, Map.of(), 0, Map.of(), 0,
                100, 100, 10, 100, Map.of("worker", budget), 1,
                List.of(new SupplyPlanner.OutputRelease(100, 5), new SupplyPlanner.OutputRelease(500, 10)), Optional.empty(),
                List.of(new FiniteProductionCapacity.Limit(5, 100), new FiniteProductionCapacity.Limit(10, 500)));
    }
    @Test void publishingAnExhaustedAlternativeDoesNotCreateWorkOrEraseEarlierWork() {
        var process = visits(550);
        var resources = new SupplyResources(Map.of(), List.of(process), Map.of(), Map.of(), Map.of());
        resources.commit(process, 0, 0, 0);
        assertTrue(resources.plannedProcesses().isEmpty(), "zero planned batches cannot become a physical station order");
        resources.commit(process, 1, 0, 0);
        resources.commit(process, 0, 0, 1);
        assertEquals(1, resources.plannedProcesses().size());
        assertEquals(1, resources.plannedProcesses().getFirst().batches(), "a later exhausted request retains the existing positive commitment");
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
