package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Dates and shared budgets across real successor batches, independently of the optimizer's layout. */
class ProductionBatchSchedulingTest {
    private static SupplyPlanner.Process process(String id, String product, int output, Map<String, Integer> inputs,
            long heat, Map<String, Long> fuels, long duration, int maximum, int group) {
        return new SupplyPlanner.Process(id, product, output, inputs, heat, fuels, 0, duration, duration, maximum, 0, Map.of(), group);
    }
    private static ProductionChainAllocation plan(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, ProductionChainAllocation.ProcessStock> local) {
        var prices = new TreeMap<String, Long>(); stock.keySet().forEach(item -> prices.put(item, 1L));
        return new ProductionChainAllocation(processes, stock, Map.of(), Map.of(), Map.of(), prices, local);
    }
    @Test void aLateInputCannotJoinAnOperationWhichAlreadyConsumedItsOtherRecipes() {
        var p = process("p", "x", 1, Map.of("input", 1), 0, Map.of(), 10, 4, 2);
        var draft = new ProductionChainAllocation(List.of(p), Map.of("x", 0L, "input", 0L), Map.of("p", 1L),
                Map.of(), Map.of(), Map.of("x", 1L, "input", 1L))
                .withArrivals(Map.of("input", List.of(new SupplyPlanner.Arrival(1, 15))));
        assertEquals(0, draft.allocate("x", 1, 15, Set.of("p")).quantity());
        assertEquals(1, draft.allocate("x", 1, 25, Set.of("p")).quantity());
    }
    @Test void anAttendedBatchCannotSpendHeatThatExpiresBeforeItsWorkerIsAvailable() {
        var labour = Map.of("smith", 149L);
        var repair = new SupplyPlanner.Process("repair", "restored", 1, Map.of("metal", 1), 149,
                Map.of("coal", 160L), 0, 149, 149, 1, 149, labour);
        var port = new ProductionChainAllocation.ProcessStock("forge", Map.of(), Map.of(), 239, 149);
        var stock = Map.of("metal", 0L, "restored", 0L, "coal", 0L);
        var draft = new ProductionChainAllocation(List.of(repair), stock, Map.of(), labour, Map.of(),
                Map.of("metal", 1L, "restored", 1L, "coal", 1L), Map.of("repair", port))
                .withArrivals(Map.of("metal", List.of(new SupplyPlanner.Arrival(1, 90))));
        assertEquals(1, draft.allocate("restored", 1, 259, Set.of("repair")).quantity());
        var delayed = draft.excludingLabour(Map.of("smith", List.of(new ProductionChainAllocation.Absence(0, 110))));
        assertEquals(0, delayed.allocate("restored", 1, 259, Set.of("repair")).quantity(),
                "only 129 ticks of heat remain when the worker can first attend");
    }

    @Test void aRepairNeedsTheIntersectionOfTheForgeSlotDeliveryAndWorkerCalendar() {
        var prior = process("earlier", "part", 1, Map.of(), 0, Map.of(), 80, 1, 1);
        var labour = Map.of("smith", 149L);
        var successor = new SupplyPlanner.Process("repair", "restored", 1, Map.of("metal", 1), 0,
                Map.of(), 0, 149, 149, 1, 149, labour);
        var forge = new ProductionChainAllocation.ProcessStock("forge", Map.of(), Map.of(), 0, 80 + 149);
        var stock = Map.of("part", 0L, "metal", 0L, "restored", 0L);
        var draft = new ProductionChainAllocation(List.of(prior, successor), stock, Map.of(), labour, Map.of(),
                Map.of("part", 1L, "metal", 1L, "restored", 1L), Map.of("earlier", forge, "repair", forge))
                .withArrivals(Map.of("metal", List.of(new SupplyPlanner.Arrival(1, 90))))
                .excludingLabour(Map.of("smith", List.of(new ProductionChainAllocation.Absence(0, 110))));
        var first = draft.allocate("part", 1, 80, Set.of("earlier"));
        assertEquals(1, first.quantity());
        var remaining = first.next();
        assertEquals(0, remaining.allocate("restored", 1, 110 + 148, Set.of("repair")).quantity());
        var feasible = remaining.allocate("restored", 1, 110 + 149, Set.of("repair"));
        assertEquals(1, feasible.quantity());
        var witness = feasible.next().releases().stream().filter(event -> event.process().equals("repair")).findFirst().orElseThrow();
        assertEquals(110, witness.startsAt());
        assertEquals(259, witness.releasedAt());
    }

    @Test void aShiftBoundaryCanMoveAnAttendedStartIntoASecondAbsence() {
        var labour = Map.of("smith", 149L);
        var repair = new SupplyPlanner.Process("repair", "restored", 1, Map.of(), 0,
                Map.of(), 0, 149, 149, 1, 149, labour);
        var port = new ProductionChainAllocation.ProcessStock("forge", Map.of(), Map.of(), 0, 149);
        var schedule = io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.initial();
        var calendar = LabourCalendar.at(schedule, schedule.workTicksPerDay());
        long opening = schedule.dayTicks() - schedule.workTicksPerDay();
        var draft = new ProductionChainAllocation(List.of(repair), Map.of("restored", 0L), Map.of(), labour,
                Map.of(), Map.of("restored", 1L), Map.of("repair", port))
                .withLabourCalendar(Optional.of(calendar))
                .excludingLabour(Map.of("smith", List.of(new ProductionChainAllocation.Absence(opening, opening + 10))));
        var plan = draft.allocate("restored", 1, opening + 159, Set.of("repair"));
        assertEquals(1, plan.quantity());
        assertEquals(opening + 10, plan.next().releases().getFirst().startsAt());
    }
    @Test void residualHeatFeedsTheNextStationRecipeButExpiresDuringARealGap() {
        var a = process("a", "x", 1, Map.of(), 1, Map.of("coal", 2L), 1, 1, 1);
        var b = process("b", "y", 1, Map.of("input", 1), 1, Map.of("coal", 2L), 1, 1, 1);
        var port = new ProductionChainAllocation.ProcessStock("station", Map.of(), Map.of(), 0, 30);
        var draft = plan(List.of(a, b), Map.of("x", 0L, "y", 0L, "coal", 1L, "input", 1L), Map.of("a", port, "b", port));
        var first = draft.allocate("x", 1, 1, Set.of("a"));
        assertEquals(1, first.next().allocate("y", 1, 2, Set.of("b")).quantity());
        var delayed = plan(List.of(a, b), Map.of("x", 0L, "y", 0L, "coal", 1L, "input", 0L), Map.of("a", port, "b", port))
                .withArrivals(Map.of("input", List.of(new SupplyPlanner.Arrival(1, 10))));
        assertEquals(0, delayed.allocate("x", 1, 1, Set.of("a")).next().allocate("y", 1, 20, Set.of("b")).quantity());
    }
    @Test void localFuelCanBeCompletedByOneExternalKind() {
        var p = process("p", "x", 1, Map.of(), 10, Map.of("coal", 5L, "wood", 5L), 1, 1, 1);
        var port = new ProductionChainAllocation.ProcessStock("station", Map.of(), Map.of("coal", 1L), 0, 10);
        assertEquals(1, plan(List.of(p), Map.of("x", 0L, "coal", 0L, "wood", 1L), Map.of("p", port))
                .allocate("x", 1, 10, Set.of("p")).quantity());
    }
    @Test void residualHeatCannotCrossToAnotherStationEvenWhenItsProductCan() {
        var a = process("a", "x", 1, Map.of(), 1, Map.of("coal", 2L), 1, 1, 1);
        var b = process("b", "y", 1, Map.of("x", 1), 1, Map.of("coal", 2L), 1, 1, 1);
        var station = new ProductionChainAllocation.ProcessStock("station", Map.of(), Map.of(), 0, 10);
        var other = new ProductionChainAllocation.ProcessStock("other", Map.of(), Map.of(), 0, 10);
        var stock = Map.of("x", 0L, "y", 0L, "coal", 1L);
        var shared = plan(List.of(a, b), stock, Map.of("a", station, "b", station)).allocate("y", 1, 2, Set.of("b"));
        assertEquals(1, shared.quantity());
        var transfer = shared.next().materialWitness().orElseThrow().heat().getFirst();
        assertEquals(Optional.of("a#0"), transfer.predecessor());
        assertEquals("b#0", transfer.consumer()); assertEquals("station", transfer.scope());
        assertEquals(0, plan(List.of(a, b), stock, Map.of("a", station, "b", other)).allocate("y", 1, 2, Set.of("b")).quantity(),
                "material can move between stations, residual furnace heat cannot");
    }
    @Test void aBufferedSurplusRetainsItsOriginWithoutBecomingFreeNewProduction() {
        var a = process("a", "x", 2, Map.of("input", 1), 0, Map.of(), 1, 1, 1);
        var b = process("b", "x", 1, Map.of("ore", 1), 0, Map.of(), 1, 1, 1);
        var first = plan(List.of(a, b), Map.of("x", 0L, "input", 1L, "ore", 0L), Map.of()).allocate("x", 1, 1, Set.of("a"));
        var remainder = first.next().allocate("x", 3, 2, Set.of("b"));
        assertEquals(1, remainder.quantity());
        assertEquals(0, remainder.next().allocate("x", 1, 3, Set.of("b")).quantity());
        assertEquals(Map.of("x", 1L), first.next().allocateAll(List.of(
                new ProductionChainAllocation.Request("x", 3, 2, Set.of("b"), 0))).quantities());
    }
    @Test void successiveWavesCanReuseAProcessAndStockSeededConversionCanReturnToIt() {
        var p = process("p", "x", 1, Map.of(), 0, Map.of(), 1, 2, 1);
        var other = process("other", "y", 1, Map.of(), 0, Map.of(), 1, 1, 1);
        var first = plan(List.of(p, other), Map.of("x", 0L, "y", 0L), Map.of()).allocate("x", 1, 1, Set.of("p"));
        var second = first.next().allocate("x", 1, 2, Set.of("p"));
        assertEquals(1, second.quantity());
        assertEquals(0, second.next().allocate("x", 1, 3, Set.of("p")).quantity(), "fully consumed early waves remain feasible when another query starts");
        assertEquals(1, second.next().allocate("y", 1, 3, Set.of("other")).quantity());
        var a = process("a", "a", 2, Map.of("b", 1), 0, Map.of(), 1, 3, 1);
        var b = process("b", "b", 2, Map.of("a", 1), 0, Map.of(), 1, 3, 1);
        var one = plan(List.of(a, b), Map.of("a", 1L, "b", 0L), Map.of()).allocate("b", 1, 10, Set.of("b"));
        var two = one.next().allocateNewOutput("a", 1, 20, Set.of("a"));
        assertEquals(1, two.quantity());
        assertEquals(2, two.next().allocate("b", 2, 30, Set.of("b")).quantity());
        var self = process("self", "a", 2, Map.of("a", 1), 0, Map.of(), 1, 2, 1);
        var seeded = plan(List.of(self), Map.of("a", 1L), Map.of());
        assertEquals(3, seeded.allocate("a", 3, 10, Set.of("self")).quantity());
        assertEquals(0, plan(List.of(self), Map.of("a", 0L), Map.of()).allocate("a", 3, 10, Set.of("self")).quantity());
    }
    @Test void oneRequestCanNeedTwoUpstreamWavesEvenWithoutAProductionCycle() {
        var a = process("a", "a", 1, Map.of("input", 1), 0, Map.of(), 1, 2, 1);
        var p = process("p", "p", 1, Map.of("a", 1), 0, Map.of(), 10, 1, 1);
        var q = process("q", "q", 1, Map.of("a", 1), 0, Map.of(), 1, 1, 1);
        var z = process("z", "z", 1, Map.of("p", 1, "q", 1), 0, Map.of(), 1, 1, 1);
        var draft = plan(List.of(a, p, q, z), Map.of("input", 1L, "a", 0L, "p", 0L, "q", 0L, "z", 0L), Map.of())
                .withArrivals(Map.of("input", List.of(new SupplyPlanner.Arrival(1, 10))));
        assertEquals(1, draft.allocate("z", 1, 13, Set.of("z")).quantity());
    }
    @Test void separatedPartialGroupsRequireTwoRealWorkerOperations() {
        for (long labour : List.of(10L, 20L)) {
            var crew = Map.of("worker", labour);
            var p = new SupplyPlanner.Process("p", "x", 1, Map.of("input", 1), 0, Map.of(), 0, 10, 10, 2, 10, crew, 2);
            var draft = new ProductionChainAllocation(List.of(p), Map.of("input", 1L, "x", 0L), Map.of(), crew, Map.of(), Map.of("input", 1L, "x", 1L))
                    .withArrivals(Map.of("input", List.of(new SupplyPlanner.Arrival(1, 20))));
            var first = draft.allocate("x", 1, 10, Set.of("p"));
            assertEquals(1, first.quantity());
            assertEquals(labour == 10 ? 0 : 1, first.next().allocate("x", 1, 30, Set.of("p")).quantity());
        }
    }
    @Test void aSharedMachineCanFinishOneBatchOnBothSidesOfAnotherRecipe() {
        var a = process("a", "a", 1, Map.of(), 0, Map.of(), 1, 3, 1);
        var b = process("b", "b", 1, Map.of("input", 1), 0, Map.of(), 14, 1, 1);
        var port = new ProductionChainAllocation.ProcessStock("station", Map.of(), Map.of(), 0, 17);
        var draft = plan(List.of(a, b), Map.of("a", 0L, "b", 0L, "input", 0L), Map.of("a", port, "b", port))
                .withArrivals(Map.of("input", List.of(new SupplyPlanner.Arrival(1, 2))));
        var result = draft.allocateAll(List.of(new ProductionChainAllocation.Request("a", 3, 17, Set.of("a"), 0),
                new ProductionChainAllocation.Request("b", 1, 16, Set.of("b"), 0)));
        assertEquals(Map.of("a", 3L, "b", 1L), result.quantities());
        assertTrue(result.requestedCoverageComplete());
    }
    @Test void residualHeatRetainsTheStationCapacityAcrossDifferentRecipeFuelCatalogs() {
        var a = process("a", "a", 1, Map.of(), 1, Map.of("coal", 10L), 1, 1, 1);
        var b = process("b", "b", 1, Map.of(), 1, Map.of("wood", 1L), 1, 1, 1);
        var c = process("c", "c", 1, Map.of(), 8, Map.of("wood", 1L), 8, 1, 1);
        var port = new ProductionChainAllocation.ProcessStock("station", Map.of(), Map.of(), 0, 10);
        var draft = plan(List.of(a, b, c), Map.of("a", 0L, "b", 0L, "c", 0L, "coal", 1L, "wood", 0L), Map.of("a", port, "b", port, "c", port));
        var first = draft.allocate("a", 1, 1, Set.of("a"));
        var second = first.next().allocate("b", 1, 2, Set.of("b"));
        assertEquals(1, second.quantity());
        assertEquals(1, second.next().allocate("c", 1, 10, Set.of("c")).quantity());
    }

    @Test void warehouseDeliveryAndBakingShareTheSameClock() {
        var depot = new LocalHaul.Point(0, 0, 0);
        var oven = new LocalHaul.Point(398, 0, 0);
        var p = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 298, Map.of("board", 300L),
                0, 298, 298, 1, 298, Map.of("baker", 298L), 1);
        for (long free : List.of(0L, 200L)) for (boolean local : List.of(false, true)) {
            var haul = new LocalHaul(depot, Map.of("oven", oven),
                    Map.of("grain", List.of(new LocalHaul.Lot("store", depot, 1))),
                    Map.of("porter", new LocalHaul.Courier(depot, free, 1, 400)), Map.of("grain", 1));
            var port = new ProductionChainAllocation.ProcessStock("oven", local ? Map.of("grain", 1L) : Map.of(),
                    Map.of("board", 1L), 0, 1000);
            var stock = Map.of("bread", 0L, "grain", local ? 0L : 1L, "board", 0L);
            var draft = new ProductionChainAllocation(List.of(p), stock, Map.of(), Map.of("baker", 298L),
                    Map.of(), stock, Map.of("bake", port)).withHaul(Optional.of(haul));
            long expected = local ? 298 : free + 698;
            assertEquals(0, draft.allocate("bread", 1, expected - 1, Set.of("bake")).quantity());
            var proof = draft.allocate("bread", 1, expected, Set.of("bake")).next().materialWitness().orElseThrow();
            assertEquals(expected - 298, proof.events().getFirst().startsAt());
            assertEquals(expected, proof.events().getFirst().releasedAt());
        }
    }

    @Test void aSplitInputNeedsBothTripsAndHeatAtArrival() {
        var a = new LocalHaul.Point(0, 0, 0);
        var b = new LocalHaul.Point(8, 0, 0);
        var haul = new LocalHaul(a, Map.of("oven", b),
                Map.of("grain", List.of(new LocalHaul.Lot("a", a, 1), new LocalHaul.Lot("b", a, 1))),
                Map.of("worker", new LocalHaul.Courier(a, 0, 1, 28)), Map.of("grain", 1));
        var bake = process("bake", "bread", 1, Map.of("grain", 2), 10, Map.of("board", 10L), 10, 1, 1);
        for (long boards : List.of(0L, 1L)) {
            var port = new ProductionChainAllocation.ProcessStock("oven", Map.of(), boards > 0 ? Map.of("board", boards) : Map.of(), 27, 100);
            var draft = plan(List.of(bake), Map.of("grain", 2L, "bread", 0L, "board", 0L), Map.of("bake", port))
                    .withHaul(Optional.of(haul));
            assertEquals(0, draft.allocate("bread", 1, 37, Set.of("bake")).quantity());
            var result = draft.allocate("bread", 1, 38, Set.of("bake"));
            assertEquals(boards, result.quantity());
            if (boards > 0) assertEquals(28, result.next().footprint().orElseThrow().workerTicks().get("worker"));
        }
    }

    @Test void stationWindowsRespectMealsAbsencesAndOneSharedWorker() {
        var worker = Map.of("baker", 20L);
        var place = new LocalHaul.Point(0, 0, 0);
        var haul = new LocalHaul(place, Map.of("oven", place), Map.of(), Map.of(), Map.of(), Map.of("baker", 4L));
        var p = new SupplyPlanner.Process("p", "x", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10, worker);
        var schedule = new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule(24000, List.of(
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(0, 12000,
                        io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.WORK),
                new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(12000, 24000,
                        io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.FREE)));
        assertEquals(12000, LabourCalendar.flexibleBudget(schedule, 24000));
        for (long phase : List.of(11999L, 12000L, 17043L, 23999L)) {
            var draft = new ProductionChainAllocation(List.of(p), Map.of("x", 0L), Map.of(), worker, Map.of(), Map.of("x", 1L),
                    Map.of("p", new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 20)))
                    .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, phase))).withHaul(Optional.of(haul))
                    .excludingLabour(Map.of("baker", List.of(new ProductionChainAllocation.Absence(0, 5),
                            new ProductionChainAllocation.Absence(3, 7))));
            assertEquals(0, draft.allocate("x", 1, 16, Set.of("p")).quantity());
            var next = draft.allocate("x", 1, 17, Set.of("p")).next();
            assertEquals(7, next.materialWitness().orElseThrow().events().getFirst().startsAt());
            assertEquals(10, next.footprint().orElseThrow().workerTicks().get("baker"));
        }
    }

    @Test void aRetainedSourceOccupationDatesOnlyOtherWorkAndDelivery() {
        var worker = Map.of("miner", 40L);
        var at = new LocalHaul.Point(0, 0, 0);
        var mining = new SupplyPlanner.Process("mining", "coal", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10, worker);
        var forestry = new SupplyPlanner.Process("forestry", "log", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10, worker);
        var haul = new LocalHaul(at, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                Map.of("miner", new LocalHaul.SourceOccupation("mining", 20, true)));
        var draft = new ProductionChainAllocation(List.of(mining, forestry), Map.of("coal", 0L, "log", 0L), Map.of(), worker, Map.of(),
                Map.of("coal", 1L, "log", 1L)).withHaul(Optional.of(haul));
        assertEquals(1, draft.allocate("coal", 1, 10, Set.of("mining")).quantity(),
                "the admitted current source must not be charged its own handoff twice");
        assertEquals(0, draft.allocate("log", 1, 29, Set.of("forestry")).quantity());
        var next = draft.allocate("log", 1, 30, Set.of("forestry"));
        assertEquals(1, next.quantity());
        assertEquals(30, next.next().materialWitness().orElseThrow().events().getFirst().releasedAt());
        var combined = draft.allocateAll(List.of(new ProductionChainAllocation.Request("coal", 1, 10, Set.of("mining"), 0),
                new ProductionChainAllocation.Request("log", 1, 30, Set.of("forestry"), 0)));
        assertEquals(Map.of("coal", 1L, "log", 1L), combined.quantities());
        var oven = new LocalHaul.Point(1, 0, 0);
        var supply = new LocalHaul(at, Map.of("oven", oven), Map.of("grain", List.of(new LocalHaul.Lot("grain-store", at, 1))),
                Map.of("miner", new LocalHaul.Courier(at, 0, 1, 40)), Map.of("grain", 1), Map.of(), List.of(),
                Map.of("miner", new LocalHaul.SourceOccupation("mining", 20, true)));
        var bake = process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 1, 1, 1);
        var local = new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 40);
        var delivery = plan(List.of(bake), Map.of("bread", 0L, "grain", 1L), Map.of("bake", local)).withHaul(Optional.of(supply));
        assertEquals(0, delivery.allocate("bread", 1, 23, Set.of("bake")).quantity());
        assertEquals(1, delivery.allocate("bread", 1, 24, Set.of("bake")).quantity());
    }

    @Test void boardHeatIsDatedAfterSawingAndTheLoadedTrip() {
        var saw = process("saw", "board", 4, Map.of("log", 1), 0, Map.of(), 100, 1, 1);
        var atSaw = new LocalHaul.Point(0, 0, 0);
        var atOven = new LocalHaul.Point(98, 0, 0);
        var haul = new LocalHaul(atSaw, Map.of("saw", atSaw, "oven", atOven), Map.of(),
                Map.of("porter", new LocalHaul.Courier(atSaw, 0, 1, 100)), Map.of("board", 4));
        var stock = Map.of("grain", 0L, "log", 0L, "board", 0L, "bread", 0L);
        var ports = Map.of("oven", new ProductionChainAllocation.ProcessStock("oven", Map.of("grain", 12L), Map.of(), 0, 2000),
                "saw", new ProductionChainAllocation.ProcessStock("saw", Map.of("log", 1L), Map.of(), 0, 2000));
        var oven = process("oven", "bread", 1, Map.of("grain", 3), 298, Map.of("board", 300L), 298, 4, 1);
        var draft = plan(List.of(saw, oven), stock, ports);
        assertEquals(0, draft.allocate("bread", 1, 298, Set.of("oven")).quantity());
        assertEquals(4, draft.allocate("bread", 4, 1292, Set.of("oven")).quantity());
        var delivery = draft.withHaul(Optional.of(haul));
        assertEquals(0, delivery.allocate("bread", 1, 497, Set.of("oven")).quantity());
        var result = delivery.allocate("bread", 4, 1400, Set.of("oven"));
        assertEquals(4, result.quantity());
        assertEquals(1392, result.next().releases().getLast().releasedAt());
        assertEquals(100, result.next().footprint().orElseThrow().workerTicks().get("porter"));
        var direct = process("oven", "bread", 1, Map.of("grain", 3), 298, Map.of("board", 300L, "log", 300L), 298, 4, 1);
        var alternative = plan(List.of(saw, direct), Map.of("grain", 12L, "log", 1L, "board", 0L, "bread", 0L),
                Map.of("oven", new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 2000)));
        assertEquals(1, alternative.allocate("bread", 4, 298, Set.of("oven")).quantity());
        assertEquals(4, alternative.allocate("bread", 4, 1400, Set.of("oven")).quantity());
    }

    @Test void loadedManifestHasItsOwnPortDateAndNoSecondPickup() {
        var bake = process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 5, 1, 1);
        var loaded = new LocalHaul.Inbound("hand", "grain", 1, "oven", false, 9);
        var depot = new LocalHaul.Point(0, 0, 0);
        var haul = new LocalHaul(depot, Map.of("oven", depot), Map.of(), Map.of(), Map.of(), Map.of(), List.of(loaded));
        for (String target : List.of("oven", "other")) {
            var port = new ProductionChainAllocation.ProcessStock(target, Map.of(), Map.of(), 0, 20);
            var draft = plan(List.of(bake), Map.of("grain", 0L, "bread", 0L), Map.of("bake", port)).withHaul(Optional.of(haul));
            assertEquals(0, draft.allocate("bread", 1, 13, Set.of("bake")).quantity());
            var choice = draft.allocate("bread", 1, 14, Set.of("bake"));
            assertEquals(target.equals("oven") ? 1 : 0, choice.quantity());
            if (target.equals("oven")) assertTrue(choice.next().footprint().orElseThrow().workerTicks().isEmpty());
            assertEquals(0, draft.withHaul(Optional.of(haul.withoutInbound())).allocate("bread", 1, 100, Set.of("bake")).quantity());
        }
    }
    /** Charcoal made in the smelter for the smelter itself: its last run, not the older fire, precedes the iron. */
    @Test void fuelMadeAtTheSameStationPrecedesTheRunItFeeds() {
        var char_ = new SupplyPlanner.Process("char", "charcoal", 1, Map.of("log", 1), 10, Map.of("coal", 30L), 0, 0, 10, 8, 0, Map.of());
        var iron = new SupplyPlanner.Process("iron", "ingot", 1, Map.of("ore", 1), 40, Map.of("charcoal", 60L), 0, 0, 40, 4, 0, Map.of());
        var fire = new ProductionChainAllocation.ProcessStock("smelter", Map.of(), Map.of(), 30, 10_000);
        var problem = plan(List.of(char_, iron), Map.of("ingot", 0L, "charcoal", 0L, "log", 8L, "ore", 4L, "coal", 0L),
                Map.of("char", fire, "iron", fire));
        var made = problem.allocate("ingot", 1, 1000, Set.of("iron"));
        assertEquals(1, made.quantity());
        var flows = made.next().materialWitness().orElseThrow().heat();
        assertEquals(List.of("char#0", "iron#0"), flows.stream().map(ProductionMaterialWitness.HeatTransfer::consumer).toList());
        assertEquals(Optional.of("char#0"), flows.getLast().predecessor());
    }
}
