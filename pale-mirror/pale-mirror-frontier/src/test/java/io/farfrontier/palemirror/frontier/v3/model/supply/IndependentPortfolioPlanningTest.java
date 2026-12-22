package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class IndependentPortfolioPlanningTest {
    private static ProductionChainAllocation chain(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> labour) {
        var prices = new TreeMap<String, Long>(); stock.keySet().forEach(item -> prices.put(item, 1L));
        return new ProductionChainAllocation(processes, stock, Map.of(), labour, Map.of(), prices).costing(new Costing(1, Map.of()));
    }
    private static ProductionPortfolioChoice.Alternative frame(ProductionChainAllocation chain, List<Request> roots,
            List<Requirement> accepted, Map<String, Long> essential, Map<String, ProductionRequirement> early) {
        return new ProductionPortfolioChoice.Alternative(chain.requiredPortfolio(roots, accepted), Map.of(), essential, 0,
                essential, List.of(), 0, 0, early, Map.of());
    }
    private static PortfolioEngineEvidence.Run open(ProductionPortfolioChoice.Query query, int width) {
        return PortfolioEngineEvidence.create(PortfolioEngineEvidence.Engine.INDEPENDENT, query,
                new PortfolioEngineEvidence.Limits(12000, width, 12000, 2_000_000));
    }
    private static ProductionPortfolioChoice.Result finish(PortfolioEngineEvidence.Run run) {
        ProductionPortfolioChoice.Result previous = null;
        while (!run.advance()) {
            var current = run.checkpoint().orElse(null);
            if (previous != null && current != null) assertTrue(ProductionPortfolioChoice.compare(current.alternatives().getFirst(), previous.alternatives().getFirst()) >= 0);
            if (current != null) previous = current;
        }
        return run.result();
    }
    private static ProductionPortfolioChoice.Evaluation solve(ProductionPortfolioChoice.Alternative a, Map<String, Long> values) {
        return finish(open(new ProductionPortfolioChoice.Query(List.of(a), values), 4)).alternatives().getFirst();
    }
    private static ProductionPortfolioChoice.Alternative kitchen(long deadline) {
        var mill = new SupplyPlanner.Process("sawmill", "boards", 4, Map.of("log", 1), 0, Map.of(), 0, 5, 5, 1);
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 1), 1, Map.of("log", 1L, "boards", 1L), 0, 2, 2, 4);
        return frame(chain(List.of(mill, oven), Map.of("log", 1L, "boards", 0L, "grain", 4L, "food", 0L), Map.of()),
                List.of(new Request("food", 4, deadline, Set.of("oven"), 0)), List.of(), Map.of("food", 4L), Map.of("food", new ProductionRequirement(4, deadline)));
    }
    @Test void deadlineChangesDirectFuelVersusACompleteUpstreamChain() {
        var tight = solve(kitchen(2), Map.of("food", 100L));
        var longWindow = solve(kitchen(20), Map.of("food", 100L));
        assertEquals(1, tight.earlyService()); assertEquals(4, longWindow.earlyService());
        assertEquals(1, tight.materials().get("log").productionUse());
        assertTrue(tight.allocation().next().plannedProcesses().stream().noneMatch(p -> p.process().equals("sawmill")));
        assertEquals(1, longWindow.allocation().next().plannedProcesses().stream().filter(p -> p.process().equals("sawmill")).findFirst().orElseThrow().batches());
        assertEquals(4, longWindow.materials().get("boards").productionUse());
        assertEquals(0, longWindow.materials().get("boards").remainder());
    }
    @Test void genericIndustrialProcessesShareOneExactIntermediateLot() {
        var mine = new SupplyPlanner.Process("mine", "ore", 2, Map.of(), 0, Map.of(), 0, 2, 2, 1, 2, Map.of("worker", 30L));
        var spindle = new SupplyPlanner.Process("spindle", "thread", 2, Map.of("ore", 1), 0, Map.of(), 0, 2, 2, 2, 2, Map.of("worker", 30L));
        var loom = new SupplyPlanner.Process("loom", "fabric", 1, Map.of("thread", 1), 0, Map.of(), 0, 2, 2, 4, 2, Map.of("worker", 30L));
        var a = frame(chain(List.of(mine, spindle, loom), Map.of("ore", 0L, "thread", 0L, "fabric", 0L), Map.of("worker", 30L)),
                List.of(new Request("fabric", 4, 30, Set.of("loom"), 0), new Request("thread", 1, 30, Set.of("spindle"), 1)), List.of(),
                Map.of("fabric", 4L, "thread", 1L), Map.of());
        var selected = solve(a, Map.of("fabric", 100L, "thread", 10L));
        assertEquals(4, selected.essentialService());
        assertEquals(4, selected.materials().get("thread").produced());
        assertEquals(4, selected.materials().get("thread").productionUse() + selected.materials().get("thread").consumerAllocation());
        var events = selected.allocation().next().materialWitness().orElseThrow().events();
        for (int i = 1; i < events.size(); i++) assertTrue(events.get(i).startsAt() >= events.get(i - 1).releasedAt());
    }
    @Test void sharedWorkerOccupationExemptsOnlyTheActualSourceProcess() {
        var mine = new SupplyPlanner.Process("mine", "ore", 1, Map.of(), 0, Map.of(), 0, 2, 2, 1, 2, Map.of("worker", 100L));
        var craft = new SupplyPlanner.Process("craft", "cloth", 1, Map.of("fiber", 1), 0, Map.of(), 0, 2, 2, 1, 2, Map.of("worker", 100L));
        var haul = new LocalHaul(new LocalHaul.Point(0, 64, 0), Map.of(), Map.of(), Map.of(), Map.of());
        var local = chain(List.of(mine, craft), Map.of("ore", 0L, "fiber", 1L, "cloth", 0L), Map.of("worker", 100L)).withHaul(Optional.of(haul));
        var a = frame(local, List.of(new Request("ore", 1, 4, Set.of("mine"), 0), new Request("cloth", 1, 4, Set.of("craft"), 0)),
                List.of(), Map.of("ore", 1L, "cloth", 1L), Map.of());
        var q = new ProductionPortfolioChoice.Query(List.of(a), Map.of("ore", 100L, "cloth", 100L));
        var corrected = (ProductionPortfolioChoice.Query)PortfolioEngineEvidence.withOccupations(q, Map.of("worker", new LocalHaul.SourceOccupation("mine", 10, true)));
        var normal = finish(open(q, 4)).alternatives().getFirst();
        var occupied = finish(open(corrected, 4)).alternatives().getFirst();
        assertEquals(2, normal.essentialService()); assertEquals(1, occupied.essentialService());
        assertEquals(1, occupied.allocation().quantities().getOrDefault("ore", 0L));
        assertEquals(0, occupied.allocation().quantities().getOrDefault("cloth", 0L));
        var traced = PortfolioEngineEvidence.create(PortfolioEngineEvidence.Engine.INDEPENDENT, corrected,
                new PortfolioEngineEvidence.Limits(12000, 4, 12000, 2_000_000, true));
        var tracedResult = finish(traced).alternatives().getFirst();
        assertEquals(0, ProductionPortfolioChoice.compare(occupied, tracedResult));
        var proof = ((IndependentPortfolioPlanning.Review)traced.review().detail()).proof().orElseThrow();
        assertTrue(proof.workers().stream().anyMatch(span -> span.worker().equals("worker") && span.process().equals("mine")));
        assertTrue(proof.workers().stream().filter(span -> !span.process().equals("mine")).allMatch(span -> span.from() >= 10));
    }
    @Test void repairOutputIsDeliveredBeforeTheRenewedOperationAndCreditedOnce() {
        var wear = new FiniteProductionCapacity(Map.of("position", 0L), List.of(new FiniteProductionCapacity.Limit(1, 1)))
                .timed(new EquipmentTimeline.Use(List.of(), false, OptionalLong.empty(), List.of(new EquipmentTimeline.Recovery("tool", 1, 1000, 5))));
        var extraction = new SupplyPlanner.Process("source", "ore", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10, Map.of("worker", 100L), 1, List.of(), Optional.of(wear));
        var repair = new SupplyPlanner.Process("repair", "tool", 1, Map.of("part", 1), 0, Map.of(), 0, 10, 10, 1);
        var local = chain(List.of(extraction, repair), Map.of("ore", 0L, "tool", 0L, "part", 1L), Map.of("worker", 100L));
        var metric = new ProductionServiceDemand.Metric("units", 2, new ProductionPortfolioChoice.ServiceValue(0, Map.of("tool", 1L)),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)), false, ProductionServiceDemand.Minimum.AVAILABILITY);
        var a = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(List.of(new Request("ore", 1, 100, Set.of("source"), 0),
                new Request("tool", 2, 100, Set.of("repair"), 1)), List.of()), Map.of(), Map.of("ore", 1L), 0,
                Map.of("ore", 1L), List.of(new ProductionServiceDemand("work", Map.of("tool", 2L), List.of(metric))));
        var selected = solve(a, Map.of("ore", 100L, "tool", 100L));
        assertEquals(1, selected.essentialService()); assertEquals(1, selected.capabilityService());
        var events = selected.allocation().next().materialWitness().orElseThrow().events();
        assertEquals(2, events.size()); assertTrue(events.get(1).startsAt() >= events.getFirst().releasedAt() + 5);
        assertEquals(1, selected.materials().get("part").productionUse());
    }
    @Test void journeyWithoutDatedRationsCannotBorrowLaterPurchasedGoods() {
        var local = chain(List.of(), Map.of("ration", 1L, "cargo", 0L), Map.of());
        var root = new Request("cargo", 2, 20, Set.of(), 0);
        var road = new Requirement("road-rations", new Request("ration", 2, 2, Set.of(), 0), false);
        var home = frame(local, List.of(root), List.of(), Map.of("cargo", 2L), Map.of());
        var away = frame(local.withPurchases(Map.of("ration", List.of(new SupplyPlanner.Arrival(1, 10)))), List.of(root), List.of(road), Map.of("cargo", 2L), Map.of());
        var result = finish(open(new ProductionPortfolioChoice.Query(List.of(home, away), Map.of("cargo", 100L)), 4));
        assertEquals(0, result.selected()); assertFalse(result.alternatives().get(1).feasible());
    }
    @Test void capturedPurchaseMayBePartiallyAcceptedButCashAndLotAreUnique() {
        var local = chain(List.of(), Map.of("cargo", 0L), Map.of());
        var root = new Request("cargo", 3, 20, Set.of(), 0);
        var offer = new SourcingMarket.Offer("lot", "cargo", 5, 2, 2, 10, 0);
        var p = local.requiredPortfolio(List.of(root), List.of()).withPurchaseOptions(new ProductionPurchaseOptions(6,
                List.of(new ProductionPurchaseOptions.Lot(offer, false))));
        var a = new ProductionPortfolioChoice.Alternative(p, Map.of(), Map.of("cargo", 3L), 0, Map.of("cargo", 3L), List.of());
        var selected = solve(a, Map.of("cargo", 100L));
        assertEquals(3, selected.essentialService());
        assertEquals(1, selected.allocation().purchases().size()); assertEquals(6, selected.allocation().purchases().getFirst().cash());
        assertEquals(3, selected.materials().get("cargo").purchased());
    }
    @Test void checkedCheckpointsSurviveInterleavingAndRetirementFencesFurtherWork() {
        var q = new ProductionPortfolioChoice.Query(List.of(kitchen(20)), Map.of("food", 100L));
        var a = open(q, 4); var b = open(q, 4);
        for (int i = 0; i < 9; i++) { a.advance(); if (i % 2 == 0) b.advance(); }
        var result = finish(a); var other = finish(b);
        assertEquals(0, ProductionPortfolioChoice.compare(result.alternatives().getFirst(), other.alternatives().getFirst()));
        assertEquals(result.alternatives().getFirst().allocation().next().releases(), other.alternatives().getFirst().allocation().next().releases());
        var retired = open(q, 4); retired.advance(); retired.retire(); assertThrows(IllegalStateException.class, retired::advance);
    }
    @Test void independentAuditRejectsForeignCapturedStock() {
        var basis = new Basis(List.of(), Map.of("ore", 1L), Map.of(), Map.of(), Map.of(), Map.of("ore", 1L), Map.of());
        var invalid = new ProductionMaterialWitness("x", List.of(), List.of(new ProductionMaterialWitness.Supply(
                ProductionMaterialWitness.Origin.STOCK, "ore", 2, 0, Optional.empty(), Optional.empty())), List.of(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> PortfolioWitnessAudit.check(basis, Map.of(), invalid,
                new Footprint(Map.of(), Map.of(), Map.of(), Map.of(), Map.of())));
    }

    @Test void smallExactEnumerationChecksSharedMaterialAndWorkerBounds() {
        for (int ore = 0; ore <= 5; ore++) {
            var first = new SupplyPlanner.Process("press", "plate", 1, Map.of("ore", 2), 0, Map.of(), 0, 2, 2, 3, 2, Map.of("shared", 8L));
            var second = new SupplyPlanner.Process("lathe", "pin", 1, Map.of("ore", 1), 0, Map.of(), 0, 3, 3, 3, 3, Map.of("shared", 8L));
            var local = chain(List.of(first, second), Map.of("ore", (long)ore, "plate", 0L, "pin", 0L), Map.of("shared", 8L));
            var roots = List.of(new Request("plate", 3, 8, Set.of("press"), 0), new Request("pin", 3, 8, Set.of("lathe"), 0));
            var a = frame(local, roots, List.of(), Map.of("plate", 3L, "pin", 3L), Map.of("plate", new ProductionRequirement(2, 8)));
            var query = new ProductionPortfolioChoice.Query(List.of(a), Map.of("plate", 100L, "pin", 50L));
            var chosen = finish(open(query, 4)).alternatives().getFirst();
            long[] exact = {-1, -1, Long.MIN_VALUE};
            // Enumerate every integer pair. There is one worker, no intermediate
            // storage or transport and the two operations have constant duration.
            for (int x = 0; x <= 3; x++) for (int y = 0; y <= 3; y++) {
                if (2*x + y > ore || 2*x + 3*y > 8) continue;
                long[] option = {Math.min(x, 2), x + y, 100L*x + 50L*y - 4L*x - 4L*y};
                if (Arrays.compare(option, exact) > 0) exact = option;
            }
            assertArrayEquals(exact, new long[]{chosen.earlyService(), chosen.essentialService(), chosen.score()});
            var bounds = PortfolioFrameFacts.analyze(query).getFirst();
            assertEquals(1, bounds.conflictComponents().size(), "the same worker joins otherwise different process roots");
            for (var bound : bounds.roots()) assertTrue(chosen.allocation().quantities().getOrDefault(bound.item(), 0L) >= 0);
            for (var bound : bounds.roots()) if (bound.demand() == 3)
                assertTrue(chosen.allocation().quantities().getOrDefault(bound.item(), 0L) <= bound.optimistic());
        }
    }

    @Test void existingCapturedProgrammeIsRecheckedBeforeItCanSeedRefinement() {
        var a = kitchen(20);
        var incumbent = solve(a, Map.of("food", 100L));
        var retained = a.withIncumbent(incumbent.allocation());
        var query = new ProductionPortfolioChoice.Query(List.of(retained), Map.of("food", 100L));
        var run = open(query, 4);
        var result = finish(run).alternatives().getFirst();
        assertEquals(4, result.earlyService());
        assertTrue(run.review().checked() > 0);
        assertEquals(1, result.materials().get("log").productionUse());
    }

    @Test void anAcceptedNextCycleRequirementKeepsItsDeadlineWhenFreeWorkCompetes() {
        var repair = new SupplyPlanner.Process("repair", "tool", 1, Map.of("part", 1), 0, Map.of(), 0, 8, 8, 1);
        var ornament = new SupplyPlanner.Process("ornament", "decor", 1, Map.of("part", 1), 0, Map.of(), 0, 1, 1, 1);
        var local = chain(List.of(repair, ornament), Map.of("part", 1L, "tool", 0L, "decor", 0L), Map.of());
        var due = new Requirement("retained-next-cycle", new Request("tool", 1, 10, Set.of("repair"), 0), false);
        var frame = frame(local, List.of(new Request("decor", 1, 5, Set.of("ornament"), 0)), List.of(due),
                Map.of("decor", 1L), Map.of());
        var chosen = solve(frame, Map.of("decor", 10000L, "tool", 1L));
        assertTrue(chosen.feasible()); assertEquals(0, chosen.essentialService());
        assertEquals(1, chosen.materials().get("part").productionUse());
        assertEquals(1, chosen.materials().get("tool").consumerAllocation());
        assertTrue(chosen.allocation().next().releases().getFirst().releasedAt() <= 10);
    }

    @Test void stressThirteenAndTwoNinetyTwoUseFullCalendarAndExactFeasibleUpperWitness() {
        checkStress(13, 5500, new long[]{12,18,9}, new long[]{0,600,600}, 12,5,2,0,17);
        checkStress(292, 2700, new long[]{2,6,25}, new long[]{0,0,0},5,2,0,1,7);
    }

    private static void checkStress(int id, long arrival, long[] localGrain, long[] localHeat,
                                    long grain, long boards, long logs, long coal, long exact) {
        var processes = new ArrayList<SupplyPlanner.Process>();
        var scopes = new TreeMap<String, ProcessStock>();
        var bakeries = new TreeSet<String>();
        for (int i = 0; i < 3; i++) {
            String station = "oven-" + i;
            bakeries.add(station);
            processes.add(new SupplyPlanner.Process(station, "food", 1, Map.of("grain", 3), 298,
                    Map.of("boards", 300L, "log", 300L, "coal", 1600L), 0, 298, 298, 40));
            scopes.put(station, new ProcessStock(station, Map.of("grain", localGrain[i]), Map.of(), localHeat[i], 12000, Set.of()));
        }
        processes.add(new SupplyPlanner.Process("sawmill", "boards", 4, Map.of("log", 1), 0, Map.of(), 0, 38, 38, 8));
        var stock = Map.of("grain", 0L, "boards", 0L, "log", 0L, "coal", 0L, "food", 0L);
        var arrivals = new TreeMap<String, List<SupplyPlanner.Arrival>>();
        Map.of("grain", grain, "boards", boards, "log", logs, "coal", coal).forEach((item, amount) -> {
            if (amount > 0) arrivals.put(item, List.of(new SupplyPlanner.Arrival(amount, arrival)));
        });
        var local = new ProductionChainAllocation(processes, stock, Map.of(), Map.of(), Map.of(), stock, scopes)
                .costing(new Costing(1, Map.of())).withArrivals(arrivals);
        var a = frame(local, List.of(new Request("food", 80, 12000, bakeries, 0)), List.of(), Map.of("food", 80L),
                Map.of("food", new ProductionRequirement(80, 12000)));
        var p = a.production();
        // Exact upper from total grain and heat. The dated stock arrival is
        // explicit, local heat decays on the real calendar. No travel is assumed.
        long upper = Math.min((grain + Arrays.stream(localGrain).sum()) / 3,
                (Arrays.stream(localHeat).sum() + 300 * (boards + 4*logs) + 1600*coal) / 298);
        assertEquals(exact, upper);
        var schedule = new BatchProductionSchedule(p.basis, p.arrivals, p.reservations, new BatchProductionPlanning.Budget(12000), 0, true);
        if (id == 13) {
            assertTrue(schedule.produce(processes.get(1), 2, 12000, Set.of("food")));
            assertTrue(schedule.produce(processes.get(2), 2, 12000, Set.of("food")));
            assertTrue(schedule.produce(processes.get(3), 2, 12000, Set.of("boards")));
            for (int i = 0; i < 3; i++) {
                schedule.mode = new BatchProductionSchedule.Mode(processes.get(i).id(), "boards", "", "");
                assertTrue(schedule.produce(processes.get(i), i == 2 ? 5 : 4, 12000, Set.of("food")));
            }
        } else {
            for (var choice : List.of(Map.entry("coal", 5L), Map.entry("boards", 2L))) {
                schedule.mode = new BatchProductionSchedule.Mode("oven-2", choice.getKey(), "", "");
                assertTrue(schedule.produce(processes.get(2), choice.getValue(), 12000, Set.of("food")));
            }
        }
        assertTrue(schedule.root(new Goal("food", exact, 12000, bakeries, false), exact));
        assertEquals(exact, schedule.events.stream().filter(e -> e.product().equals("food")).mapToLong(ProductionMaterialWitness.Event::output).sum());
        var query = new ProductionPortfolioChoice.Query(List.of(a), Map.of("food", 100L));
        for (int width : List.of(1,4,16)) {
            var run = open(query, width);
            var selected = finish(run).alternatives().getFirst();
            assertTrue(selected.earlyService() <= exact);
            System.out.println("stress " + id + " width=" + width + " exact=" + exact + " selected=" + selected.earlyService()
                    + " work=" + run.review().work() + " validation=" + run.review().validationWork());
        }
    }
}
