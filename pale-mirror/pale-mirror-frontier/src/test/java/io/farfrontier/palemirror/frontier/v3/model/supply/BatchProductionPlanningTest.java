package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BatchProductionPlanningTest {
    @Test void equalCostParallelStationsReleaseTheLastUnitEarlier() {
        var a = new SupplyPlanner.Process("a", "x", 1, Map.of("in", 1), 0, Map.of(), 0, 5, 5, 4);
        var b = new SupplyPlanner.Process("b", "x", 1, Map.of("in", 1), 0, Map.of(), 0, 5, 5, 4);
        var stock = Map.of("in", 4L, "x", 0L);
        var plan = new ProductionChainAllocation(List.of(a,b), stock, Map.of(), Map.of(), Map.of(), stock,
                Map.of("a", new ProductionChainAllocation.ProcessStock("left", Map.of(), Map.of(), 0),
                        "b", new ProductionChainAllocation.ProcessStock("right", Map.of(), Map.of(), 0)));
        var chosen = plan.allocate("x", 4, 30, Set.of("a", "b"));
        assertEquals(4, chosen.quantity());
        var witness = chosen.next().materialWitness().orElseThrow();
        assertEquals(4, witness.balance().stockDraw().get("in"));
        assertEquals(10, witness.events().stream().mapToLong(ProductionMaterialWitness.Event::releasedAt).max().orElseThrow());
    }

    @Test void localFuelClearsBeforeAnotherKindCanEnterTheSameSlot() {
        var bake = new SupplyPlanner.Process("bake", "x", 1, Map.of(), 5, Map.of("a", 5L, "b", 5L), 0, 5, 5, 2);
        var stock = Map.of("x", 0L, "a", 0L, "b", 1L);
        var plan = new ProductionChainAllocation(List.of(bake), stock, Map.of(), Map.of(), Map.of(), stock,
                Map.of("bake", new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of("a", 1L), 0)));
        var chosen = plan.allocate("x", 2, 20, Set.of("bake"));
        assertEquals(2, chosen.quantity());
        var releases = chosen.next().releases();
        assertEquals(2, releases.size());
        assertEquals(Map.of("a", 1L), releases.getFirst().fuels());
        assertEquals(Map.of("b", 1L), releases.getLast().fuels());
        assertTrue(releases.getFirst().releasedAt() <= releases.getLast().startsAt());
    }

    @Test void budgetBeforeFirstResultIsUnknownAndAfterFirstResultKeepsItsMaterialProgramme() {
        var a = new SupplyPlanner.Process("a", "a", 1, Map.of("input", 1), 0, Map.of(), 0, 1, 1, 1);
        var b = new SupplyPlanner.Process("b", "b", 1, Map.of("input", 1), 0, Map.of(), 0, 1, 1, 1);
        var stock = Map.of("input", 1L, "a", 0L, "b", 0L);
        var basis = new ProductionChainAllocation.Basis(List.of(a, b), stock, Map.of(), Map.of(), Map.of(), stock, Map.of());
        var query = new BatchProductionPlanning.Query(basis, List.of(), List.of(
                new ProductionChainAllocation.Goal("a", 1, 10, Set.of("a"), false),
                new ProductionChainAllocation.Goal("b", 1, 10, Set.of("b"), false)), List.of(0, 0), Map.of(), Map.of(), false);
        var failure = assertThrows(ProductionPlanningIncomplete.class, () -> BatchProductionPlanning.calculate(query, 0));
        assertEquals(ProductionPlanningIncomplete.Reason.WORK_LIMIT, failure.reason());
        var unknown = BatchProductionPlanning.calculate(query, 8);
        assertEquals(0, unknown.quantities().getOrDefault("a", 0L));
        assertFalse(unknown.outcome().requestedCoverageComplete());
        assertEquals(ProductionSearchStatus.WORK_LIMIT, unknown.outcome().status());
        var prefix = BatchProductionPlanning.calculate(query, 32);
        assertEquals(ProductionSearchStatus.WORK_LIMIT, prefix.outcome().status());
        assertEquals(1, prefix.quantities().get("a"));
        assertEquals(0, prefix.quantities().getOrDefault("b", 0L));
        assertFalse(prefix.outcome().requestedCoverageComplete());
        assertEquals(1, prefix.outcome().materialWitness().orElseThrow().balance().stockDraw().get("input"));
    }
    @Test void aLaterBiologicalWaveKeepsItsActualAvailabilityRatherThanTheNominalOperationTime() {
        var p = new SupplyPlanner.Process("source", "x", 1, Map.of(), 0, Map.of(), 0, 10, 1, 2, 0, Map.of(), 1,
                List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(1000, 2)));
        var plan = new ProductionChainAllocation(List.of(p), Map.of("x", 0L), Map.of(), Map.of(), Map.of(), Map.of("x", 1L));
        var result = plan.allocateNewOutput("x", 2, 1000, Set.of("source"));
        assertEquals(2, result.quantity());
        assertEquals(1000, result.next().materialWitness().orElseThrow().events().getLast().releasedAt());
    }
    @Test void cyclicMachinePredecessorsWaitWithoutRecursingForever() {
        var a=new SupplyPlanner.Process("a","a",1,Map.of(),0,Map.of(),0,1,1,1);
        var b=new SupplyPlanner.Process("b","b",1,Map.of(),0,Map.of(),0,1,1,1);
        var machine=new ProductionChainAllocation.ProcessStock("machine",Map.of(),Map.of(),0,10,Set.of("a","b"));
        var plan=new ProductionChainAllocation(List.of(a,b),Map.of("a",0L,"b",0L),Map.of(),Map.of(),Map.of(),Map.of("a",1L,"b",1L),Map.of("a",machine,"b",machine));
        assertEquals(0,plan.allocate("a",1,10,Set.of("a")).quantity());
    }
    @Test void onePhysicalServiceCompletionCannotBeReplayedByAnotherProcessAlternative() {
        var a=new SupplyPlanner.Process("a","service:one",1,Map.of(),0,Map.of(),0,1,1,1);
        var b=new SupplyPlanner.Process("b","service:one",1,Map.of(),0,Map.of(),0,1,1,1);
        var stock=Map.of("service:one",0L);
        var basis=new ProductionChainAllocation.Basis(List.of(a,b),stock,Map.of(),Map.of(),Map.of(),Map.of("service:one",1L),Map.of(),Map.of(),Optional.empty(),Map.of(),Map.of("service:one",1L));
        var accepted=new ProductionChainAllocation.Goal("service:one",1,10,Set.of("a"),false);
        var request=new ProductionChainAllocation.Goal("service:one",1,20,Set.of("b"),false);
        var result=BatchProductionPlanning.calculate(new BatchProductionPlanning.Query(basis,List.of(accepted),List.of(request),List.of(0),Map.of(),Map.of(),false),BatchProductionPlanning.WORK_LIMIT);
        assertEquals(0,result.quantities().get("service:one"));
        assertEquals(1,result.outcome().planned().stream().mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum());
    }
    @Test void aCheckedEarlyScheduleSurvivesAFailedRemainderRebuildInAnotherOrder() {
        var a=new SupplyPlanner.Process("a","a",1,Map.of(),0,Map.of(),0,1,1,1);
        var b=new SupplyPlanner.Process("b","b",1,Map.of(),0,Map.of(),0,1,1,1);
        var machine=new ProductionChainAllocation.ProcessStock("machine",Map.of(),Map.of(),0,10);
        var plan=new ProductionChainAllocation(List.of(a,b),Map.of("a",0L,"b",0L),Map.of(),Map.of(),Map.of(),Map.of("a",1L,"b",1L),Map.of("a",machine,"b",machine))
                .costing(new ProductionChainAllocation.Costing(1,Map.of()));
        var requests=List.of(new ProductionChainAllocation.Request("a",1,10,Set.of("a"),0),new ProductionChainAllocation.Request("b",1,10,Set.of("b"),0));
        var alternative=new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(requests,List.of()),Map.of(),Map.of("a",1L,"b",1L),0,
                Map.of("a",1L,"b",1L),List.of(),0,0,Map.of("a",new ProductionRequirement(1,10),"b",new ProductionRequirement(1,1)),Map.of());
        var result=ProductionPortfolioChoice.optimize(alternative,Map.of("a",10L,"b",10L));
        assertTrue(result.commonWitness());var chosen=result.alternatives().getFirst().allocation();
        assertEquals(Map.of("a",1L,"b",1L),chosen.quantities());
        assertEquals(Map.of("a",1L,"b",1L),chosen.nearTerm());
        var witness=chosen.next().materialWitness().orElseThrow();assertEquals(2,witness.events().size());
        assertTrue(witness.events().stream().filter(e->e.product().equals("b")).allMatch(e->e.releasedAt()<=1));
    }

    @Test void oversizedHaulDoesNotStallRepeatedSearchAfterSmallDeliveries() {
        var depot = new LocalHaul.Point(0, 0, 0);
        var haul = new LocalHaul(depot, Map.of("oven", new LocalHaul.Point(8, 0, 0)),
                Map.of("grain", List.of(new LocalHaul.Lot("store", depot, 274))),
                Map.of("worker", new LocalHaul.Courier(depot, 0, 1, 60000)), Map.of("grain", 1));
        var p = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 5, 5, 274);
        var stock = Map.of("grain", 274L, "bread", 0L);
        var port = new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 10000);
        var basis = new ProductionChainAllocation.Basis(List.of(p), stock, Map.of(), Map.of("worker", 60000L),
                Map.of(), stock, Map.of("bake", port), Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty(), Optional.of(haul));
        var query = new BatchProductionPlanning.Query(basis, List.of(), List.of(
                new ProductionChainAllocation.Goal("bread", 274, 10000, Set.of("bake"), false)), List.of(0), Map.of(), Map.of(), false);

        ProductionPlanningContinuation.Tail previous = null;
        for (int round = 0; round < 4; round++) {
            var search = new BatchProductionPlanning.Search(query, 200);
            search.resume(previous);
            while (!search.advance()) {}
            long delivered = search.result().quantities().get("bread");
            assertTrue(delivered >= 16, "lost checked delivery of 16, got " + delivered);
            if (delivered > 16) return;
            assertNotNull(search.tail());
            assertNotEquals(previous, search.tail());
            previous = search.tail();
        }
        fail("No larger shipment checked after repeated attempts");
    }

    @Test void resumingADeliveryBranchPreservesBothWitnessAndRemainingBudget() {
        var depot = new LocalHaul.Point(0, 0, 0);
        var haul = new LocalHaul(depot, Map.of("oven", new LocalHaul.Point(8, 0, 0)),
                Map.of("grain", List.of(new LocalHaul.Lot("store", depot, 3))),
                Map.of("worker", new LocalHaul.Courier(depot, 0, 1, 60)), Map.of("grain", 1));
        var p = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 5, 5, 3);
        var stock = Map.of("grain", 3L, "bread", 0L);
        var port = new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 100);
        var basis = new ProductionChainAllocation.Basis(List.of(p), stock, Map.of(), Map.of("worker", 60L),
                Map.of(), stock, Map.of("bake", port), Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty(), Optional.of(haul));
        var query = new BatchProductionPlanning.Query(basis, List.of(), List.of(
                new ProductionChainAllocation.Goal("bread", 3, 100, Set.of("bake"), false)), List.of(0), Map.of(), Map.of(), false);
        var normal = BatchProductionPlanning.calculate(query, 12000);
        var sliced = new BatchProductionPlanning.Search(query, 12000);
        while (!sliced.complete()) sliced.advance();
        var proof = normal.outcome().materialWitness().orElseThrow();
        var resumed = sliced.result().outcome().materialWitness().orElseThrow();
        assertEquals(proof, new ProductionMaterialWitness(proof.invocation(), resumed.events(), resumed.supplies(),
                resumed.requirements(), resumed.transfers(), resumed.heat()));
        assertEquals(normal.outcome().workUnits(), sliced.result().outcome().workUnits());
        assertEquals(46, normal.outcome().footprint().orElseThrow().workerTicks().get("worker"));
    }
    @Test void oneProductionReleaseCannotBeCapturedAsTwoFullSupplies() {
        var event = new ProductionMaterialWitness.Event("make", "recipe", Optional.empty(), Optional.empty(), "ore", 1, 2, 0, 1, 2);
        var output = new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.PRODUCTION, "ore", 2, 2, Optional.of(event.id()), Optional.empty());
        var need = new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.CONSUMER, "ore", 2, 2, Optional.empty(), Optional.empty());
        var uses = List.of(new ProductionMaterialWitness.Transfer(0, 0, 2), new ProductionMaterialWitness.Transfer(1, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> new ProductionMaterialWitness("duplicate-release", List.of(event),
                List.of(output, output), List.of(need, need), uses, List.of()));
        var half = new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.PRODUCTION, "ore", 1, 2, Optional.of(event.id()), Optional.empty());
        var one = new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.CONSUMER, "ore", 1, 2, Optional.empty(), Optional.empty());
        assertDoesNotThrow(() -> new ProductionMaterialWitness("split-release", List.of(event), List.of(half, half), List.of(one, one),
                List.of(new ProductionMaterialWitness.Transfer(0, 0, 1), new ProductionMaterialWitness.Transfer(1, 1, 1)), List.of()));
    }

}
