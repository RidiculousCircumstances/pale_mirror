package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentRecoveryOutputTest {
    @Test void protectedSearchDoesNotSpendWorkProbingSourcesThatRequireNewTools() {
        var physical = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1);
        var wear = new FiniteProductionCapacity(Map.of("position", 0L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(new EquipmentTimeline.Use(
                List.of(), false, OptionalLong.empty(), List.of(new EquipmentTimeline.Recovery("hoe", 1, 1000, 5))));
        var extra = new SupplyPlanner.Process("extra", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1,
                10, Map.of("farmer", 100L), 1, List.of(), Optional.of(wear));
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("board", 1), 0, Map.of(), 0, 10, 10, 1);
        var stock = Map.of("grain", 0L, "hoe", 0L, "board", 1L);
        var goal = new ProductionChainAllocation.Goal("grain", 2, 100, Set.of("field", "extra"), false,
                List.of(), ProductionChainAllocation.Purpose.PROTECTED);
        var costs = new ArrayList<Integer>();
        for (var processes : List.of(List.of(physical, forge), List.of(physical, extra, forge))) {
            var basis = new ProductionChainAllocation.Basis(processes, stock, Map.of(), Map.of("farmer", 100L), Map.of(), stock, Map.of());
            var budget = new BatchProductionPlanning.Budget(12000);
            var schedule = new BatchProductionSchedule(basis, Map.of(), Map.of(), budget, 0);
            int before = budget.remaining;
            assertFalse(schedule.root(goal, 2));
            costs.add(before - budget.remaining);
            if (processes.contains(extra)) {
                var ordinary = new BatchProductionSchedule(basis, Map.of(), Map.of(), new BatchProductionPlanning.Budget(12000), 0);
                assertTrue(ordinary.root(new ProductionChainAllocation.Goal("grain", 2, 100, Set.of("field", "extra"), false), 2));
            }
        }
        assertEquals(costs.getFirst(), costs.getLast(), "a conditional source cannot satisfy a protected root");
    }

    @Test void recoveredToolSatisfiesOnlyOneEquipmentServiceRoot() {
        var wear = new FiniteProductionCapacity(Map.of("position", 0L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(new EquipmentTimeline.Use(
                List.of(), false, OptionalLong.empty(), List.of(new EquipmentTimeline.Recovery("hoe", 1, 1000, 5))));
        var processes = List.of(
                new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1,
                        10, Map.of("farmer", 100L), 1, List.of(), Optional.of(wear)),
                new SupplyPlanner.Process("forge", "hoe", 1, Map.of("board", 1), 0, Map.of(), 0, 10, 10, 1));
        var stock = Map.of("grain", 0L, "hoe", 0L, "board", 1L);
        var basis = new ProductionChainAllocation.Basis(processes, stock, Map.of(), Map.of("farmer", 100L), Map.of(), stock, Map.of());
        var schedule = new BatchProductionSchedule(basis, Map.of(), Map.of(), new BatchProductionPlanning.Budget(12000), 0);
        assertTrue(schedule.root(new ProductionChainAllocation.Goal("grain", 1, 100, Set.of("field"), false), 1));
        var service = new ProductionChainAllocation.Goal("hoe", 1, 100, Set.of("forge"), false,
                List.of(), ProductionChainAllocation.Purpose.EQUIPMENT_SERVICE);
        assertTrue(schedule.root(service, 1));
        assertFalse(new BatchProductionSchedule(schedule).root(service, 1));
        assertFalse(schedule.root(service, 1));
    }

    private ProductionChainAllocation.Selection expand(boolean established, int coal, long arrival,
            boolean secondWorker, int speed, boolean circular) {
        var lines = new ArrayList<SupplyPlanner.Process>();
        if (established) {
            var wear = new FiniteProductionCapacity(Map.of("existing", 18L),
                    List.of(new FiniteProductionCapacity.Limit(10, 10)));
            lines.add(new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 10, 10, 10,
                    Map.of("farmer", 100L), 1, List.of(new SupplyPlanner.OutputRelease(100, 10)), Optional.of(wear)));
        }
        lines.add(new SupplyPlanner.Process("bakery", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 5, 5, 6));
        lines.add(new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 1,
                Map.of(circular ? "grain" : "coal", 50L), 0, 120, 120, 1));
        var work = Math.ceilDiv(80000L, speed);
        var wear = new FiniteProductionCapacity(Map.of("position", 0L), java.util.stream.IntStream.rangeClosed(1, 8)
                .mapToObj(n -> new FiniteProductionCapacity.Limit(n, n)).toList());
        var extra = new SupplyPlanner.Process("extra", "grain", 1, Map.of(), 0, Map.of(), 0, work, work / 8,
                8, work / 8, Map.of("other", 100L), 1, List.of(new SupplyPlanner.OutputRelease(work, 8)), Optional.of(wear));
        var stock = Map.of("iron", 1L, "coal", (long) coal, "grain", 0L, "hoe", 0L, "bread", 0L);
        var labour = secondWorker ? Map.of("farmer", 100L, "other", 100L) : Map.of("farmer", 100L);
        var planner = new ProductionChainAllocation(lines, stock, Map.of(), labour, Map.of(), stock)
                .withExpansion(List.of(new EquipmentTimeline.Expansion("position", speed, extra)),
                        Map.of("extra", List.of(new EquipmentTimeline.Recovery("hoe", 8, speed, arrival))));
        return planner.allocate("bread", 6, 1000, Set.of("bakery"));
    }

    @Test void directlyProvisionableToolPrecedesAQuickerFieldWithLongMaterialChain() {
        var fastWear = new FiniteProductionCapacity(Map.of("field-position", 0L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(new EquipmentTimeline.Use(
                List.of(), false, OptionalLong.empty(), List.of(new EquipmentTimeline.Recovery("iron-hoe", 1, 1500, 5))));
        var slowWear = new FiniteProductionCapacity(Map.of("field-position", 0L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(new EquipmentTimeline.Use(
                List.of(), false, OptionalLong.empty(), List.of(new EquipmentTimeline.Recovery("stone-hoe", 1, 1000, 5))));
        var fast = new SupplyPlanner.Process("fast-field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1,
                10, Map.of("farmer", 1000L), 1, List.of(), Optional.of(fastWear));
        var slow = new SupplyPlanner.Process("slow-field", "grain", 1, Map.of(), 0, Map.of(), 0, 20, 20, 1,
                20, Map.of("farmer", 1000L), 1, List.of(), Optional.of(slowWear));
        var processes = List.of(fast, slow,
                new SupplyPlanner.Process("mine", "iron", 1, Map.of(), 0, Map.of(), 0, 500, 500, 1),
                new SupplyPlanner.Process("iron-forge", "iron-hoe", 1, Map.of("iron", 1), 0, Map.of(), 0, 10, 10, 1),
                new SupplyPlanner.Process("stone-forge", "stone-hoe", 1, Map.of("stone", 1), 0, Map.of(), 0, 10, 10, 1));
        for (long stone : List.of(1L, 0L)) {
            var stock = Map.of("grain", 0L, "iron", 0L, "iron-hoe", 0L, "stone-hoe", 0L, "stone", stone);
            var basis = new ProductionChainAllocation.Basis(processes, stock, Map.of(), Map.of("farmer", 1000L), Map.of(), stock, Map.of());
            var schedule = new BatchProductionSchedule(basis, Map.of(), Map.of(), new BatchProductionPlanning.Budget(12000), 0);
            assertTrue(schedule.root(new ProductionChainAllocation.Goal("grain", 1, 1000, Set.of("fast-field", "slow-field"), false), 1));
            var field = schedule.events.stream().filter(event -> event.product().equals("grain")).findFirst().orElseThrow();
            assertEquals(stone > 0 ? "slow-field" : "fast-field", field.process());
            assertEquals(stone > 0 ? 35 : 525, field.releasedAt());
        }
    }

    @Test void extraWorkerRequiresSeparateDatedToolEvenWhenFirstHasSpareWear() {
        for (int speed : List.of(1000, 2000)) {
            var choice = expand(true, 1, 50, true, speed, false);
            assertEquals(6, choice.quantity());
            var extra = choice.next().releases().stream().filter(r -> r.process().equals("extra")).findFirst().orElseThrow();
            assertEquals(170, extra.startsAt());
            assertEquals(170 + 80000 / speed, extra.releasedAt());
            var current = choice.next().executable(Map.of("field", 10L));
            assertEquals(Map.of("field", 10L, "forge", 1L, "bakery", 3L), current.current().plannedProcesses().stream()
                    .collect(java.util.stream.Collectors.toMap(p -> p.process(), p -> p.batches())));
        }
        assertEquals(3, expand(true, 1, 50, false, 1000, false).quantity());
        assertEquals(3, expand(true, 0, 50, true, 1000, false).quantity());
        assertEquals(3, expand(true, 1, 950, true, 1000, false).quantity());
        assertTrue(expand(true, 1, 50, true, 500, false).quantity() < 6);
    }

    @Test void firstToolCanOpenProductionButItsOwnFutureHarvestCannotFinanceIt() {
        var start = expand(false, 1, 50, true, 1000, false);
        assertEquals(2, start.quantity());
        assertEquals(List.of("forge"), start.next().executable(Map.of()).current().releases().stream()
                .map(ProductionChainAllocation.Release::process).toList());
        assertEquals(0, expand(false, 0, 50, true, 1000, true).quantity());
    }
    private ProductionChainAllocation.Selection plan(int coal, long labour, long delivery, int ripe, boolean cycle) {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("existing", "field", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("existing", 10L), java.util.stream.IntStream.rangeClosed(1, 18)
                .mapToObj(n -> new FiniteProductionCapacity.Limit(n, n)).toList()).timed(use);
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 10, 18, 10,
                Map.of("farmer", labour), 1, List.of(new SupplyPlanner.OutputRelease(100, 10),
                new SupplyPlanner.OutputRelease(ripe, 18)), Optional.of(wear));
        var bakery = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 5, 5, 6);
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 1, Map.of(cycle ? "grain" : "coal", 50L), 0, 120, 120, 1);
        var stock = Map.of("iron", 1L, "coal", (long) coal, "grain", 0L, "hoe", 1L, "bread", 0L);
        var planner = new ProductionChainAllocation(List.of(field, bakery, forge), stock, Map.of(), Map.of("farmer", labour), Map.of(), stock)
                .withRecovery(Map.of("field", List.of(new EquipmentTimeline.Recovery("hoe", 8, 1000, delivery))));
        return planner.allocate("bread", 6, 1000, Set.of("bakery"));
    }

    @Test void toolReceiptChangesTheForecastButDoesNotReleaseUnconfirmedWork() {
        var choice = plan(1, 1000, 50, 180, false);
        assertEquals(6, choice.quantity());
        var execution = choice.next().executable(Map.of("field", 18L));
        var releases = execution.current().plannedProcesses();
        assertEquals(Map.of("field", 10L, "forge", 1L, "bakery", 3L), releases.stream().collect(
                java.util.stream.Collectors.toMap(p -> p.process(), p -> p.batches())));
        assertEquals(Map.of("bread", 3L), execution.conditionalDemand());
        var witness = choice.next().materialWitness().orElseThrow();
        var second = witness.events().stream().filter(e -> e.process().equals("field") && execution.deferred().contains(e.id())).findFirst().orElseThrow();
        assertTrue(second.startsAt() >= 170);
        assertTrue(witness.transfers().stream().anyMatch(t -> witness.supplies().get(t.source()).item().equals("hoe")
                && witness.supplies().get(t.source()).event().isPresent()
                && witness.requirements().get(t.consumer()).event().equals(Optional.of(second.id()))));
        assertTrue(choice.next().executable(Map.of("field", 0L)).current().plannedProcesses().stream()
                .noneMatch(p -> p.process().equals("field") || p.process().equals("bakery")));
    }

    @Test void repairMustFollowPhysicalUseAndItsReturnCannotMeetAProtectedMinimum() {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("hoe", "worker", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("hoe", 1L), List.of(
                new FiniteProductionCapacity.Limit(1, 1), new FiniteProductionCapacity.Limit(2, 2))).timed(use);
        var source = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 2, 10,
                Map.of("farmer", 100L), 1, List.of(), Optional.of(wear));
        var target = new FiniteProductionCapacity(Map.of("maintenance:hoe", 1L),
                List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(EquipmentTimeline.Use.repair("hoe"));
        var repair = new SupplyPlanner.Process("forge", "service:hoe", 1, Map.of("wood", 1), 0, Map.of(), 0, 20, 20, 1, 0,
                Map.of(), 1, List.of(), Optional.of(target));
        var stock = Map.of("grain", 0L, "wood", 1L);
        var planner = new ProductionChainAllocation(List.of(source), stock, Map.of(), Map.of("farmer", 100L), Map.of(), stock)
                .withServices(List.of(new FiniteProductionService("service:hoe", List.of(repair), Map.of(), 100)))
                .withRecovery(Map.of("field", List.of(new EquipmentTimeline.Recovery("service:hoe", 1, 1000, 5))));
        var result = planner.allocate("grain", 2, 100, Set.of("field"));
        assertEquals(2, result.quantity());
        var releases = result.next().releases();
        assertEquals(3, releases.size());
        assertEquals("forge", releases.get(1).process());
        assertTrue(releases.get(1).startsAt() >= releases.getFirst().releasedAt());
        assertTrue(releases.getLast().startsAt() >= releases.get(1).releasedAt() + 5);
        assertEquals(2, result.next().executable(Map.of("field", 2L)).current().releases().size());
        var mandatory = planner.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("grain", 2, 100, Set.of("field"), 0)));
        assertFalse(mandatory.requestedCoverageComplete());
    }

    @Test void aFuturePickCannotMineItsOwnStartingFuel() {
        var use = new EquipmentTimeline.Use(List.of(new EquipmentTimeline.Item("old", "shaft", 1000, 0)), false, OptionalLong.empty());
        var wear = new FiniteProductionCapacity(Map.of("old", 0L), List.of(new FiniteProductionCapacity.Limit(1, 1))).timed(use);
        var mine = new SupplyPlanner.Process("mine", "coal", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10,
                Map.of("miner", 100L), 1, List.of(), Optional.of(wear));
        var forge = new SupplyPlanner.Process("forge", "pick", 1, Map.of(), 1, Map.of("coal", 50L), 0, 10, 10, 1);
        for (long seed : List.of(0L, 1L)) {
            var stock = Map.of("coal", seed, "pick", 0L);
            var result = new ProductionChainAllocation(List.of(mine, forge), stock, Map.of(), Map.of("miner", 100L), Map.of(), stock)
                    .withRecovery(Map.of("mine", List.of(new EquipmentTimeline.Recovery("pick", 1, 1000, 1))))
                    .allocateNewOutput("coal", 1, 100, Set.of("mine"));
            assertEquals(seed, result.quantity());
        }
    }

    @Test void existingStockCannotFundTheReplacementAndOwnerLimitsRemainBinding() {
        assertEquals(3, plan(0, 1000, 50, 180, false).quantity());
        assertEquals(3, plan(1, 100, 50, 180, false).quantity());
        assertEquals(3, plan(1, 1000, 900, 180, false).quantity());
        assertEquals(3, plan(1, 1000, 50, 1100, false).quantity());
        // One of ten physically available units can seed the forge, leaving 17.
        assertEquals(5, plan(0, 1000, 50, 180, true).quantity());
    }

    @Test void aHoeCanAccelerateTheSameSixCellsButCannotCreateASeventh() {
        var cells = Collections.nCopies(6, new RenewableWorkForecast.Source(1, 0, 100, 0, 1000, 10, true, false, 0, 1));
        var schedule = io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.initial();
        var base = new RenewableWorkForecast.Memo(1).forecast(cells, 1, schedule, 0, 800);
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 6, 100,
                Map.of("farmer", 800L), 1, base.releases(), Optional.of(new FiniteProductionCapacity(Map.of("old", 6L), base.wear())), base.labour());
        var part = cells.subList(3, 6);
        var quote = new RenewableWorkForecast.Memo(1).forecast(part, 1, schedule, 0, 800);
        var extra = new SupplyPlanner.Process("extra", "grain", 1, Map.of(), 0, Map.of(), 0, 100, 100, 3, 100,
                Map.of("other", 800L), 1, quote.releases(), Optional.of(new FiniteProductionCapacity(Map.of("extra", 0L), quote.wear())), quote.labour());
        var forge = new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 0, Map.of(), 0, 10, 10, 1);
        var bakery = new SupplyPlanner.Process("oven", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 7);
        var stock = Map.of("grain", 0L, "bread", 0L, "hoe", 0L, "iron", 1L);
        var split = new EquipmentTimeline.Partition("field", 4, part, 800);
        var plan = new ProductionChainAllocation(List.of(field, bakery, forge), stock, Map.of(),
                Map.of("farmer", 800L, "other", 800L), Map.of(), stock)
                .withLabourCalendar(Optional.of(LabourCalendar.at(schedule, 0)))
                .withExpansion(List.of(new EquipmentTimeline.Expansion("extra", 1000, extra, Optional.of(split))),
                        Map.of("extra", List.of(new EquipmentTimeline.Recovery("hoe", 3, 1000, 20))));
        var early = plan.allocate("bread", 6, 350, Set.of("oven"));
        assertEquals(6, early.quantity());
        assertTrue(early.next().releases().stream().anyMatch(r -> r.process().equals("forge")));
        assertEquals(6, plan.allocate("bread", 7, 800, Set.of("oven")).quantity());
    }
}
