package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3EconomicPreparationRecoveryTest {
    @Test void rejectedPrefixReleasesOnlyItsOwnSlotAndCannotWakeOrReplaceItsSuccessor() {
        var home = new FrontierV3OwnedProductionAllocation.Home(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:test"));
        var wakes = new java.util.concurrent.atomic.AtomicInteger();
        var old = preparation(1, true, wakes); var tail = preparation(2, false, wakes);
        home.localRenewal = old;
        home.preparations.put(OwnedProductionDemand.Purpose.DOMESTIC, tail);
        home.rejected(old);
        assertNull(home.localRenewal, "a refused prefix must not retain the renewal lane until its optional tail finishes");
        assertSame(tail, home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC), "retiring renewal does not cancel a different search");
        assertTrue(old.future().isCancelled()); assertFalse(old.completion().active());
        assertFalse(old.future().complete(null)); assertEquals(0, wakes.get());
        var successor = preparation(3, true, wakes); home.localRenewal = successor;
        home.rejected(old);
        assertSame(successor, home.localRenewal, "a late refusal is fenced by invocation identity");
        home.rejected(tail);
        assertFalse(home.preparations.containsKey(OwnedProductionDemand.Purpose.DOMESTIC));
        assertFalse(successor.future().isDone());
    }
    private static FrontierV3OwnedProductionAllocation.Preparation preparation(long sequence, boolean local,
            java.util.concurrent.atomic.AtomicInteger wakes) {
        var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:test"));
        var identity = new OwnerCalculationDependency("test:renewal", sequence, owner, Optional.empty());
        var completion = new FrontierV3PreparationContinuation();
        var result = new FrontierV3OwnedProductionAllocation.Preparation(null, OwnedProductionDemand.Purpose.DOMESTIC,
                new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation(),
                new FrontierV3CalculationFuture<>(identity), new java.util.concurrent.atomic.AtomicReference<>(),
                new java.util.concurrent.atomic.AtomicReference<>(), new java.util.concurrent.atomic.AtomicLong(7), false, local,
                local ? FrontierV3OwnedProductionAllocation.PreparationScope.LOCAL_RENEWAL : FrontierV3OwnedProductionAllocation.PreparationScope.DOMESTIC, completion);
        completion.submitted(result.future(), "ECONOMIC", 10, wakes::incrementAndGet);
        return result;
    }
    private static FrontierV3OwnedProductionAllocation.Basis basis(Object resources, Object field) {
        return basis(resources, field, Map.of());
    }
    private static FrontierV3OwnedProductionAllocation.Basis basis(Object resources, Object field,
            Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, String> occupied) {
        var empty = Map.of();
        return new FrontierV3OwnedProductionAllocation.Basis(resources, empty, empty, field, empty, empty,
                List.of(), new ProductionSourceCatalog(Map.of(), Map.of(), Map.of(), Map.of()), empty, 0, empty, 0, Set.of(),
                List.of(), List.of(), List.of(), List.of(), empty, empty, List.of(), List.of(), Map.of(),
                new HouseholdFoodDemand.Demand(0, 0, 0, 0, SupplyReservePlanner.Rate.ZERO, 0), List.of(), List.of(), occupied);
    }
    @Test void aChangedSourceOccupationMakesFreshAdviceDueWithoutRewritingOwnerWork() {
        var resources = new Object(); var field = new Object();
        var worker = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:miner");
        var busy = basis(resources, field, Map.of(worker, "mining-work:1/mining:coal"));
        var same = basis(resources, field, Map.of(worker, "mining-work:1/mining:coal"));
        var available = basis(resources, field);
        assertTrue(busy.same(same));
        assertFalse(available.same(busy));
        assertFalse(available.sameExecution(busy));
        assertFalse(available.sameRenewalInputs(busy));
        assertEquals(Set.of("SOURCE_WORKER_OCCUPANCY"), available.changesFrom(busy));
    }
    @Test void changedInputsCanRecoverWithoutAnAlreadyAcceptedReplacementButAnUnchangedFailureDoesNotSpin() {
        var resources = new Object(); var field = new Object(); var before = basis(resources, field);
        var failure = new FrontierV3PreparationContinuation.Failure(null, "FAILED", "foreign continued material source", false);
        var fault = new FrontierV3OwnedProductionAllocation.PreparationFault(7, 10, before, failure);
        assertTrue(fault.blocks(7, before));
        assertTrue(fault.blocks(7, basis(resources, field)), "a new capture alone is not a changed input");
        assertFalse(fault.blocks(7, basis(new Object(), field)), "stock changes can wake preparation without a new accepted plan");
        assertFalse(fault.blocks(7, basis(resources, new Object())), "source progress can recover its renewal");
        assertFalse(fault.blocks(8, before));
        var linkage = new FrontierV3OwnedProductionAllocation.PreparationFault(7, 10, before,
                new FrontierV3PreparationContinuation.Failure(null, "FAILED", "LinkageError", true));
        assertTrue(linkage.blocks(8, basis(new Object(), new Object())), "a broken runtime cannot be retried by gameplay changes");
    }

    @Test void missedWakeupAndRepeatedEmptyDecisionsHaveAFiniteDeadlinePerPurpose() {
        var home = new FrontierV3OwnedProductionAllocation.Home(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:test"));
        var resources = new Object(); var field = new Object();
        var domestic = OwnedProductionDemand.Purpose.DOMESTIC;
        var forecast = OwnedProductionDemand.Purpose.PORTFOLIO;
        home.defer(domestic, basis(resources, field), "WORK_LIMIT", 10, 400);
        home.defer(domestic, basis(resources, field), "WORK_LIMIT", 409, 400);
        assertTrue(home.waiting(domestic, basis(resources, field), 409));
        assertFalse(home.waiting(forecast, basis(resources, field), 409));
        assertFalse(home.waiting(domestic, basis(new Object(), field), 409));
        assertFalse(home.waiting(domestic, basis(resources, field), 410));
        // A refused dispatcher submission creates no completed attempt.
        assertFalse(home.waiting(domestic, basis(resources, field), 411));
        long tick = 411;
        for (int i = 0; i < 20; i++) {
            home.defer(domestic, basis(resources, field), "WORK_LIMIT", tick, 400);
            assertTrue(home.waiting(domestic, basis(resources, field), tick + 399));
            tick = home.reviews.get(domestic).due();
            assertFalse(home.waiting(domestic, basis(resources, field), tick));
            assertTrue(home.reviews.get(domestic).repeats() <= 2);
        }
        assertEquals(411 + 800 + 19 * 1600, tick);
    }
    @Test void workerCostIncludesUnfinishedAndFailedSlicesWithoutMixingPreparationScopes() {
        var home = new FrontierV3OwnedProductionAllocation.Home(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:cost"));
        var domestic = FrontierV3OwnedProductionAllocation.PreparationScope.DOMESTIC;
        var local = FrontierV3OwnedProductionAllocation.PreparationScope.LOCAL_RENEWAL;
        var portfolio = FrontierV3OwnedProductionAllocation.PreparationScope.PORTFOLIO;
        assertTrue(home.profiledSlices(domestic, java.util.Optional::empty, true).get().isEmpty());
        assertThrows(IllegalStateException.class, home.profiledSlices(local, () -> { throw new IllegalStateException("test"); }, true)::get);
        assertTrue(home.profiledSlices(portfolio, java.util.Optional::empty, false).get().isEmpty());
        var costs = home.preparationWorkerCost();
        assertEquals(1L, costs.get(domestic.name()).get("slices"));
        assertEquals(1L, costs.get(local.name()).get("slices"));
        assertEquals(0L, costs.get(portfolio.name()).get("slices"));
        assertTrue(costs.get(domestic.name()).get("cpuNanos") >= 0);
        assertEquals(costs.get(local.name()).get("cpuNanos"), costs.get(local.name()).get("maximumSliceNanos"));
    }
}
