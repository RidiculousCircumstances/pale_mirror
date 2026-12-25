package io.farfrontier.palemirror.frontier.v3.model.supply;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SupplyPlannerTest {
    @Test void alternativeInquiriesDeductSharedMaterialOnceAndStopAtCoveredIntermediates() {
        var forge = new SupplyPlanner.Process("forge", "tool", 1, Map.of("metal", 1), 0, Map.of(), 0, 1, 1, 4);
        var smelt = new SupplyPlanner.Process("smelt", "metal", 1, Map.of("ore", 2), 0, Map.of(), 0, 1, 1, 4);
        var stocks = Map.of("tool", stock(0, 0, 0, 0, MATERIAL), "metal", stock(0, 1, 0, 0, MATERIAL),
                "ore", stock(0, 0, 0, 0, MATERIAL));
        var covered = new SupplyPlanner().quoteAlternatives(stocks, List.of(forge, smelt), Map.of("tool", 1L), List.of(), 100);
        assertEquals(1, covered.get("tool").purchase());
        assertFalse(covered.containsKey("metal"));
        assertFalse(covered.containsKey("ore"), "carried metal must not order the ore that would make the same metal again");

        var metric = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(1, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)));
        var pools = List.of(new ProductionServiceDemand("field", Map.of("tool", 1L), List.of(metric)),
                new ProductionServiceDemand("forest", Map.of("tool", 1L), List.of(metric)));
        var shared = new SupplyPlanner().quoteAlternatives(stocks, List.of(forge, smelt), Map.of(), pools, 100);
        assertEquals(2, shared.get("tool").purchase());
        assertEquals(1, shared.get("metal").purchase(), "one carried intermediate cannot cover two independent consumer inquiries");
    }
    @Test void groupedQuoteReplayKeepsAllSixInputDimensionsAndTheCompleteUncachedResult() {
        var forge = new SupplyPlanner.Process("forge", "tool", 1, Map.of("metal", 1), 0, Map.of(), 0, 1, 1, 4);
        var smelt = new SupplyPlanner.Process("smelt", "metal", 1, Map.of("ore", 2), 0, Map.of(), 0, 1, 1, 4);
        var fueled = new SupplyPlanner.Process("forge", "tool", 1, Map.of("metal", 1), 2, Map.of("coal", 8L), 0, 1, 1, 4);
        var mineral = stock(0, 0, 0, 0, MATERIAL);
        var original = new TreeMap<>(Map.of("tool", mineral, "metal", mineral, "ore", mineral, "coal", mineral));
        var metric = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(1, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0), "metal", new ProductionServiceDemand.Contribution(1, 0)));
        var service = new ProductionServiceDemand("field", Map.of("tool", 1L, "metal", 1L), List.of(metric));
        var other = new ProductionServiceDemand("forest", Map.of("tool", 1L, "metal", 1L), List.of(metric));
        var localOnly = new ProductionServiceDemand("field", service.optionLimits(), service.metrics(), Set.of("tool"));
        var local = new ProductionChainAllocation.ProcessStock("scope", Map.of(), Map.of(), 0);
        java.util.function.Supplier<List<Map<String, SupplyPlanner.Demand>>> questions = () -> {
            var facts = new TreeMap<>(original);
            var capacities = new ArrayList<>(List.of(forge, smelt));
            var planner = new SupplyPlanner(); var targets = Map.of("tool", 1L);
            var result = new ArrayList<Map<String, SupplyPlanner.Demand>>();
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service, other), 100));
            result.add(planner.quoteAlternatives(new TreeMap<>(facts), new ArrayList<>(capacities), targets, List.of(service, other), 100));
            // Same context, direct target quantity and local-only restriction change independently.
            result.add(planner.quoteAlternatives(facts, capacities, Map.of("tool", 2L), List.of(), 100));
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(localOnly, other), 100));
            result.add(planner.quoteAlternatives(facts, capacities, Map.of(), List.of(), 100));
            // Mutating the source collections between calls must not change the old context.
            facts.put("metal", stock(1, 0, 0, 0, MATERIAL));
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service), 100));
            facts.put("metal", mineral);
            Collections.reverse(capacities);
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service), 100));
            Collections.reverse(capacities);
            capacities.set(0, fueled);
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service), 100));
            capacities.set(0, forge);
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service), 50));
            result.add(new SupplyPlanner(Map.of("forge", local)).quoteAlternatives(facts, capacities, targets, List.of(service), 100));
            result.add(new SupplyPlanner(Map.of("smelt", local)).quoteAlternatives(facts, capacities, targets, List.of(service), 100));
            result.add(planner.quoteAlternatives(facts, capacities, targets, List.of(service, other), 100));
            return List.copyOf(result);
        };
        var reference = questions.get();
        var scope = new ProductionPlanningContinuation();
        Optional<List<Map<String, SupplyPlanner.Demand>>> result = Optional.empty();
        for (int visit = 0; visit < 512 && result.isEmpty(); visit++) result = scope.advance(questions);
        assertEquals(reference, result.orElseThrow());
        assertEquals(reference.getFirst(), reference.getLast());
        assertEquals(7, scope.progress().groupBuilds(), "facts, capacities/order, horizon and equal-size station sets define exact groups");
        assertTrue(scope.progress().groupBranchHits() > 0);
        assertTrue(scope.progress().groupHits() > 0);
    }
    @Test void reserveCompletionDoesNotInventAnImmediateInputShortage() {
        var stocks = Map.of("bread", stock(19, 0, 300, 1, FOOD),
                "wheat", stock(414, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                80, Map.of("coal", 1600L), 0, 100, 10, 300);
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertTrue(plan.require("wheat").purchase() > 0);
        assertTrue(plan.require("wheat").deadlineTicks() > MATERIAL.leadTicks());
        assertFalse(plan.require("wheat").urgent(MATERIAL.leadTicks()));
        assertEquals(0, plan.require("wheat").urgentPurchase());
    }

    @Test void urgentRestartQuantityIsSeparateFromTheWholeDesiredReserve() {
        var stocks = Map.of("bread", stock(0, 0, 100, 1, FOOD),
                "wheat", stock(0, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                80, Map.of("coal", 1600L), 0, 100, 10, 100);
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertEquals(300, plan.require("wheat").purchase());
        assertEquals(6, plan.require("wheat").urgentPurchase());
        assertEquals(5, plan.require("coal").purchase());
        assertEquals(1, plan.require("coal").urgentPurchase());
        assertEquals(2, plan.require("bread").urgentPurchase());
    }

    @Test void productionPriorityUsesDeadlineAndRelativeShortageNotACommodityNameOrRawStackSize() {
        var urgent = new SupplyPlanner.Demand(1, 0, 1, 100,
                Set.of(SupplyPlanner.Reason.CRITICAL_PRODUCTION_DEADLINE, SupplyPlanner.Reason.PRODUCTION_FUEL), Optional.empty());
        var ordinary = SupplyPriority.from(192, 192, Optional.empty(), 100);
        var critical = SupplyPriority.from(1, 8, Optional.of(urgent), 100);
        assertTrue(critical.compareTo(ordinary) < 0);
        assertTrue(critical.withAssigned(1).compareTo(ordinary) > 0,
                "one already assigned unit covers this deficit without inventing a whole future batch");
        assertTrue(SupplyPriority.from(4, 8, Optional.empty(), 0)
                .compareTo(SupplyPriority.from(64, 192, Optional.empty(), 0)) < 0);
        assertEquals(0, SupplyPriority.from(4, 8, Optional.empty(), 0)
                .compareTo(SupplyPriority.from(96, 192, Optional.empty(), 0)));
        assertDoesNotThrow(() -> SupplyPriority.from(Long.MAX_VALUE, Long.MAX_VALUE, Optional.empty(), 0)
                .compareTo(SupplyPriority.from(Long.MAX_VALUE - 1, Long.MAX_VALUE, Optional.empty(), 0)));
    }
    private static final SupplyPolicy FOOD = new SupplyPolicy(500, 32, 64, 100, 500, true);
    private static final SupplyPolicy MATERIAL = new SupplyPolicy(500, 4, 8, 100, 500, false);
    private static SupplyPlanner.Stock stock(long held, long incoming, long target, long use, SupplyPolicy policy) {
        return new SupplyPlanner.Stock(held, incoming, 0, target, 0, use, 100, policy);
    }
    @Test void replenishesToUpperTargetWithoutRoundingAndDoesNotDoubleCountIncoming() {
        var planner = new SupplyPlanner();
        assertEquals(100, planner.plan(Map.of("bread", stock(0, 0, 100, 1, FOOD)), List.of()).require("bread").purchase());
        assertEquals(36, planner.plan(Map.of("bread", stock(0, 64, 100, 1, FOOD)), List.of()).require("bread").purchase());
        assertEquals(2, planner.plan(Map.of("bread", stock(0, 100, 100, 1, FOOD)), List.of()).require("bread").urgentPurchase(),
                "undated cargo covers the reserve but cannot suppress the immediate food gap");
        assertEquals(0, planner.plan(Map.of("bread", stock(75, 0, 100, 1, FOOD)), List.of()).require("bread").purchase());
    }
    @Test void lateFullReserveDoesNotHideThePrefixFoodGapButTimelyArrivalDoes() {
        var delayed = new SupplyPlanner.Stock(2, 100, 0, 100, 0, 1, 10, FOOD,
                List.of(new SupplyPlanner.Arrival(100, 200)));
        var late = new SupplyPlanner().plan(Map.of("food", delayed), List.of()).require("food");
        assertEquals(9, late.urgentPurchase());
        var timely = new SupplyPlanner.Stock(2, 100, 0, 100, 0, 1, 10, FOOD,
                List.of(new SupplyPlanner.Arrival(100, 10)));
        assertEquals(0, new SupplyPlanner().plan(Map.of("food", timely), List.of()).require("food").purchase());
    }
    @Test void expandsProductionInputsAndFuelButAnEmptyFuelStoreAloneIsNotAnEmergency() {
        var stocks = Map.of("bread", stock(20, 0, 100, 1, FOOD), "wheat", stock(0, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3), 80, Map.of("coal", 1600L), 0, 100, 10, 100);
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertEquals(0, plan.require("bread").production()); assertEquals(80, plan.require("bread").purchase());
        assertEquals(80, plan.require("bread").recoveryProduction(), "unsecured inputs retain intent, not supply coverage");
        assertEquals(240, plan.require("wheat").purchase()); assertEquals(4, plan.require("coal").purchase());
        assertTrue(plan.require("coal").reasons().contains(SupplyPlanner.Reason.PRODUCTION_FUEL));
        assertFalse(plan.require("coal").urgent(100));
    }
    @Test void overdueFoodKeepsEmergencyPurchaseAndRestoresItsProductionChain() {
        var stocks = Map.of("bread", stock(0, 0, 100, 1, FOOD), "wheat", stock(0, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3), 80, Map.of("coal", 1600L), 0, 100, 10, 100);
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertEquals(100, plan.require("bread").purchase()); assertEquals(300, plan.require("wheat").purchase());
        assertEquals(0, plan.require("bread").production(), "late recovery is not timely coverage");
        assertEquals(100, plan.require("bread").recoveryProduction());
        assertEquals(5, plan.require("coal").purchase());
        assertTrue(plan.require("coal").urgent(100));
        assertTrue(plan.require("wheat").urgent(100));
        assertTrue(plan.require("bread").urgent(100));
    }
    @Test void unfundedRecoveryDoesNotLockTheWholeGrainReserveAgainstFinancingFuel() {
        var stocks = Map.of("bread", stock(0, 0, 62, 1, FOOD),
                "wheat", stock(204, 0, 116, 0, MATERIAL), "coal", stock(0, 0, 1, 0, MATERIAL));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                80, Map.of("coal", 1600L), 0, 100, 10, 100);
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertEquals(62, plan.require("bread").recoveryProduction());
        assertEquals(4, plan.require("coal").purchase(), "full recovery demand remains visible");
        assertEquals(1, plan.require("coal").protectedInput(), "fund one restart, not all speculative fuel");
        assertEquals(3, plan.require("wheat").protectedInput(), "the other 183 grain are not funded production");
        var supplied = new HashMap<>(stocks); supplied.put("coal", stock(4, 0, 1, 0, MATERIAL));
        var backed = new SupplyPlanner().plan(supplied, List.of(process));
        assertEquals(186, backed.require("wheat").protectedInput(), "late but fully backed work retains its inputs");
        assertEquals(0, backed.require("bread").production(), "protection is not proof of timely output");
    }
    @Test void promisedOutputStillPublishesUnfundedDependenciesWithoutNewCapacity() {
        var stocks = Map.of("bread", new SupplyPlanner.Stock(0, 0, 21, 21, 0, 1, 100, FOOD),
                "coal", stock(0, 0, 8, 0, MATERIAL));
        var commitment = new SupplyPlanner.Dependency("bread", "coal", 2, SupplyPlanner.Reason.PRODUCTION_FUEL);
        var plan = new SupplyPlanner().plan(stocks, List.of(), List.of(commitment));
        assertEquals(21, plan.require("bread").purchase(), "a retained batch without fuel cannot cover the food shortage");
        assertEquals(0, plan.require("bread").recoveryProduction(), "do not recreate the already retained job");
        assertEquals(8, plan.require("coal").purchase(), "dependency and stock replenishment overlap rather than sum");
        assertEquals(2, plan.require("coal").protectedInput());
        assertTrue(plan.require("coal").urgent(100));
        var funded = new HashMap<>(stocks); funded.put("coal", stock(0, 8, 8, 0, MATERIAL));
        assertEquals(2, new SupplyPlanner().plan(funded, List.of(), List.of(commitment)).require("coal").purchase(),
                "the undated fuel delivery cannot erase the urgent retained-job dependency");
        assertEquals(21, new SupplyPlanner().plan(funded, List.of(), List.of(commitment)).require("bread").purchase(),
                "an order without an arrival bound does not prove timely production");
        funded.put("coal", stock(8, 0, 8, 0, MATERIAL));
        assertEquals(2, new SupplyPlanner().plan(funded, List.of(), List.of(commitment)).require("bread").purchase(),
                "backed but undated output withdraws reserve replenishment, not the short-term food gap");
        assertThrows(IllegalArgumentException.class, () -> new SupplyPlanner().plan(stocks, List.of(), List.of(
                commitment, new SupplyPlanner.Dependency("coal", "bread", 1, SupplyPlanner.Reason.PRODUCTION_INPUT))));
    }
    @Test void urgentFuelRequiresAnActualDownstreamDeadlineAndSupplyTimeCountsBeforeProduction() {
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3), 80, Map.of("coal", 1600L), 0, 200, 10, 100);
        var immediateRestock = new SupplyPolicy(1000, 32, 64, 100, 500, true);
        var stocks = Map.of("bread", stock(3, 0, 4, 1, immediateRestock), "wheat", stock(0, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var plan = new SupplyPlanner().plan(stocks, List.of(process));
        assertEquals(0, plan.require("bread").production());
        assertEquals(1, plan.require("bread").purchase());
        assertEquals(100, plan.require("coal").deadlineTicks());
        assertTrue(plan.require("coal").urgent(100));
        var late = new HashMap<>(stocks); late.put("bread", stock(2, 0, 4, 1, FOOD));
        assertEquals(2, new SupplyPlanner().plan(late, List.of(process)).require("bread").purchase());
    }
    @Test void oneAvailableBatchCannotPromiseTheWholeVolumeBeforeMissingGrainOrFuelArrives() {
        var food = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var stocks = Map.of("bread", stock(1, 0, 10, 1, food),
                "wheat", stock(3, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var grainLimited = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                0, Map.of(), 0, 10, 5, 10);
        var grainPlan = new SupplyPlanner().plan(stocks, List.of(grainLimited));
        assertEquals(1, grainPlan.require("bread").production());
        assertEquals(8, grainPlan.require("bread").purchase());
        assertEquals(24, grainPlan.require("wheat").purchase(), "keep restoring the unfunded remainder");
        assertEquals(8, grainPlan.require("bread").recoveryProduction());
        var fuelStocks = new HashMap<>(stocks); fuelStocks.put("wheat", stock(30, 0, 0, 0, MATERIAL));
        var fuelLimited = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                80, Map.of("coal", 1600L), 80, 10, 5, 10);
        var fuelPlan = new SupplyPlanner().plan(fuelStocks, List.of(fuelLimited));
        assertEquals(1, fuelPlan.require("bread").production());
        assertEquals(8, fuelPlan.require("bread").purchase());
        assertEquals(1, fuelPlan.require("coal").purchase());
        assertEquals(8, fuelPlan.require("bread").recoveryProduction());
    }
    @Test void deliveryAndLossReassessCoverageWithoutAClockBasedImaginaryPurchase() {
        var stocks = new HashMap<>(Map.of("bread", stock(20, 0, 100, 1, FOOD),
                "wheat", stock(240, 0, 0, 0, MATERIAL), "coal", stock(0, 4, 0, 0, MATERIAL)));
        var process = new SupplyPlanner.Process("bakery", "bread", 1, Map.of("wheat", 3),
                80, Map.of("coal", 1600L), 0, 100, 10, 100);
        var planner = new SupplyPlanner();
        assertEquals(80, planner.plan(stocks, List.of(process)).require("bread").purchase());
        assertEquals(0, planner.plan(stocks, List.of(process)).require("coal").purchase(), "do not duplicate the admitted order");
        stocks.put("coal", stock(4, 0, 0, 0, MATERIAL));
        assertEquals(80, planner.plan(stocks, List.of(process)).require("bread").production());
        assertEquals(0, planner.plan(stocks, List.of(process)).require("bread").purchase());
        stocks.put("coal", stock(0, 0, 0, 0, MATERIAL));
        assertEquals(80, planner.plan(stocks, List.of(process)).require("bread").purchase());
        assertEquals(4, planner.plan(stocks, List.of(process)).require("coal").purchase());
    }
    @Test void twoProcessesCannotCountTheSamePhysicalInputsTwice() {
        var stocks = Map.of("a", stock(10, 0, 20, 0, FOOD), "b", stock(10, 0, 20, 0, FOOD),
                "grain", stock(10, 0, 0, 0, MATERIAL));
        var a = new SupplyPlanner.Process("a", "a", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 10);
        var b = new SupplyPlanner.Process("b", "b", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 10);
        var plan = new SupplyPlanner().plan(stocks, List.of(a, b));
        assertEquals(10, plan.require("a").production() + plan.require("b").production());
        assertEquals(10, plan.require("a").purchase() + plan.require("b").purchase());
    }
    @Test void anUnusedCyclicCatalogCannotHideBehindFullStocks() {
        var stocks = Map.of("bread", stock(100, 0, 100, 0, FOOD), "wheat", stock(100, 0, 100, 0, MATERIAL));
        var a = new SupplyPlanner.Process("a", "bread", 1, Map.of("wheat", 1), 0, Map.of(), 0, 1, 1, 1);
        var b = new SupplyPlanner.Process("b", "wheat", 1, Map.of("bread", 1), 0, Map.of(), 0, 1, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> new SupplyPlanner().plan(stocks, List.of(a, b)));
    }
    @Test void reserveRemaindersWaitForConsolidationButUsefulLoadsAndCriticalFoodDepart() {
        var ordinary = new SupplyPlanner.Demand(2, 0, 0, Long.MAX_VALUE, Set.of(SupplyPlanner.Reason.STOCK_REPLENISHMENT), Optional.empty());
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING,
                TripDispatchPolicy.assess(List.of(new TripDispatchPolicy.Goods(2, 100, ordinary, false, TripDispatchPolicy.Continuity.RECURRING)), 23225, 400));
        var urgent = new SupplyPlanner.Demand(2, 0, 0, 10, Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.empty());
        assertEquals(TripDispatchPolicy.Cause.SUPPLY_DEADLINE,
                TripDispatchPolicy.assess(List.of(new TripDispatchPolicy.Goods(2, 100, urgent, true, TripDispatchPolicy.Continuity.RECURRING)), 100, 10));
        assertEquals(TripDispatchPolicy.Cause.ECONOMIC_LOT,
                TripDispatchPolicy.assess(List.of(new TripDispatchPolicy.Goods(100, 100, ordinary, false, TripDispatchPolicy.Continuity.RECURRING)), 100, 10));
    }
    @Test void routeForecastNotFixedLeadDeterminesTheLastSafeReviewForSmallFuelLoads() {
        var fuel = new SupplyPlanner.Demand(1, 0, 0, 23663,
                Set.of(SupplyPlanner.Reason.PRODUCTION_FUEL), Optional.empty());
        assertFalse(fuel.urgent(MATERIAL.leadTicks()), "not classified urgent by the old fixed lead");
        var manifest = List.of(new TripDispatchPolicy.Goods(1, 80, fuel, true, TripDispatchPolicy.Continuity.RECURRING));
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING, TripDispatchPolicy.assess(manifest, 23262, 400));
        assertEquals(TripDispatchPolicy.Cause.SUPPLY_DEADLINE, TripDispatchPolicy.assess(manifest, 23263, 400));
        assertEquals(TripDispatchPolicy.Cause.SUPPLY_DEADLINE, TripDispatchPolicy.assess(manifest, 50000, 400),
                "late partial recovery remains useful; there is no hard minimum lot");
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING, TripDispatchPolicy.assess(manifest, 1000, 400),
                "shorter exact journey can leave room to consolidate after a conservative estimate");
    }
    @Test void mixedManifestCanConsolidateSmallNeedsWithoutInventingSupply() {
        var ordinary = new SupplyPlanner.Demand(100, 0, 0, Long.MAX_VALUE,
                Set.of(SupplyPlanner.Reason.STOCK_REPLENISHMENT), Optional.empty());
        var a = new TripDispatchPolicy.Goods(50, 100, ordinary, false, TripDispatchPolicy.Continuity.RECURRING);
        var b = new TripDispatchPolicy.Goods(100, 200, ordinary, false, TripDispatchPolicy.Continuity.RECURRING);
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING, TripDispatchPolicy.assess(List.of(a), 100, 10));
        assertEquals(TripDispatchPolicy.Cause.ECONOMIC_LOT, TripDispatchPolicy.assess(List.of(a, b), 100, 10));
        assertThrows(IllegalArgumentException.class, () -> TripDispatchPolicy.assess(List.of(a), -1, 10));
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING, TripDispatchPolicy.assess(List.of(a), Long.MAX_VALUE, 400));
    }
    @Test void reservedIncomingFoodDoesNotDispatchAnotherSmallReserveRemainder() {
        var demand = new SupplyPlanner.Demand(7, 0, 6, 0, 15294,
                Set.of(SupplyPlanner.Reason.STOCK_REPLENISHMENT, SupplyPlanner.Reason.UNSECURED_PRODUCTION), Optional.empty(), 0);
        var need = new SupplyReservePlanner.Need(SupplyReservePlanner.Rate.of(21, 15294), 0);
        boolean uncovered = TripDispatchPolicy.uncovered(demand, need, 21,
                List.of(new SupplyPlanner.Arrival(105, 0)), 23000, 400);
        assertFalse(uncovered);
        assertEquals(TripDispatchPolicy.Cause.ACCUMULATING, TripDispatchPolicy.assess(
                List.of(new TripDispatchPolicy.Goods(3, 100, demand, uncovered, TripDispatchPolicy.Continuity.RECURRING)), 23000, 400));
        assertTrue(TripDispatchPolicy.uncovered(demand, need, 21, List.of(), 23000, 400),
                "a long actual journey can be urgent even outside the initial lead window");
        assertTrue(TripDispatchPolicy.uncovered(demand, need, 21,
                List.of(new SupplyPlanner.Arrival(105, 50000)), 23000, 400),
                "a late incoming shipment cannot cover consumption before its arrival");
    }
    @Test void independentStockedWorkplacesFinishBeforeAnUnbackedRecoveryOrdersMoreIngredients() {
        var stocks = Map.of("bread", stock(0, 0, 3, 0, FOOD), "wheat", stock(0, 0, 0, 0, MATERIAL), "coal", stock(0, 0, 0, 0, MATERIAL));
        var first = new SupplyPlanner.Process("oven-a", "bread", 1, Map.of("wheat", 3), 80, Map.of("coal", 1600L), 0, 100, 100, 3);
        var second = new SupplyPlanner.Process("oven-b", "bread", 1, Map.of("wheat", 3), 80, Map.of("coal", 1600L), 0, 100, 100, 3);
        var local = Map.of(first.id(), new ProductionChainAllocation.ProcessStock("a", Map.of("wheat", 3L), Map.of("coal", 1L), 0, 1000),
                second.id(), new ProductionChainAllocation.ProcessStock("b", Map.of("wheat", 6L), Map.of("coal", 1L), 0, 1000));
        var plan = new SupplyPlanner().assessScoped(stocks, List.of(first, second), List.of(), SourcingMarket.none(), local, Map.of()).plan();
        assertEquals(3, plan.require("bread").production());
        assertEquals(0, plan.require("wheat").purchase());
        assertEquals(0, plan.require("coal").purchase());
    }
    @Test void dedicatedFuelIsUsedBeforeAnAbundantWarehouseAlternative() {
        var stocks = Map.of("bread", stock(0, 0, 1, 0, FOOD), "wheat", stock(0, 0, 0, 0, MATERIAL),
                "log", stock(0, 0, 0, 0, MATERIAL), "planks", stock(100, 0, 0, 0, MATERIAL));
        var oven = new SupplyPlanner.Process("oven", "bread", 1, Map.of("wheat", 3), 80, Map.of("log", 300L, "planks", 300L), 0, 100, 100, 1);
        var local = Map.of(oven.id(), new ProductionChainAllocation.ProcessStock("oven", Map.of("wheat", 3L), Map.of("log", 1L), 0, 1000));
        var plan = new SupplyPlanner().assessScoped(stocks, List.of(oven), List.of(), SourcingMarket.none(), local, Map.of()).plan();
        assertEquals(1, plan.require("bread").production());
        assertEquals(0, plan.require("planks").protectedInput());
        assertEquals(0, plan.inputRequirements().getOrDefault("planks", 0L));
        assertEquals(100, stocks.get("planks").available());
    }

}
