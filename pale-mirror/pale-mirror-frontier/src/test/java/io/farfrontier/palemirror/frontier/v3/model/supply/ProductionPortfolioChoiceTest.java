package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPortfolioChoiceTest {
    private static ProductionChainAllocation workshop(int ore, boolean alternatives) {
        var tools = new ArrayList<SupplyPlanner.Process>();
        tools.add(new SupplyPlanner.Process("make_tool", "tool", 1, Map.of("ore", 1), 0, Map.of(), 0, 1, 1, 3, 1, Map.of("maker", 100L)));
        if (alternatives) tools.add(new SupplyPlanner.Process("make_better", "better", 1, Map.of("ore", 1), 0, Map.of(), 0, 1, 1, 1, 1, Map.of("maker", 100L)));
        return new ProductionChainAllocation(tools, Map.of("ore", (long) ore, "tool", 0L, "better", 0L), Map.of(),
                Map.of("maker", 100L), Map.of(), Map.of("ore", 1L, "tool", 1000L, "better", 1000L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()));
    }
    private static ProductionPortfolioChoice.Alternative services(ProductionChainAllocation prefix,
            List<ProductionChainAllocation.Request> roots, List<ProductionServiceDemand> services) {
        var empty = prefix.allocateAll(List.of());
        return new ProductionPortfolioChoice.Alternative(prefix.portfolioProblem(roots, List.of(), empty, empty.next()),
                Map.of(), Map.of(), 0, Map.of(), services);
    }
    @Test void manyIndependentRootsDoNotCrowdOutAProvisionableServiceSubstitution() {
        var stock = new TreeMap<>(Map.of("ore", 1L, "tool", 0L, "better", 0L));
        var roots = new ArrayList<ProductionChainAllocation.Request>();
        for (int index = 0; index < 16; index++) {
            String item = "unavailable-" + index;
            stock.put(item, 0L);
            roots.add(new ProductionChainAllocation.Request(item, 1, 100, Set.of(), 1));
        }
        roots.add(new ProductionChainAllocation.Request("tool", 2, 100, Set.of("make_tool"), 1));
        roots.add(new ProductionChainAllocation.Request("better", 1, 100, Set.of("make_better"), 1));
        var planner = new ProductionChainAllocation(List.of(
                new SupplyPlanner.Process("make_tool", "tool", 1, Map.of("ore", 1), 0, Map.of(), 0, 10, 10, 2),
                new SupplyPlanner.Process("make_better", "better", 1, Map.of("ore", 1), 0, Map.of(), 0, 1, 1, 1)),
                stock, Map.of(), Map.of(), Map.of(), stock).costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var metric = new ProductionServiceDemand.Metric("continuity", 2, new ProductionPortfolioChoice.ServiceValue(0, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0), "better", new ProductionServiceDemand.Contribution(2, 0)),
                false, ProductionServiceDemand.Minimum.CONTINUITY);
        var demand = new ProductionServiceDemand("field", Map.of("tool", 2L, "better", 1L), List.of(metric));
        var chosen = ProductionPortfolioChoice.optimize(services(planner, roots, List.of(demand)), Map.of("tool", 1L, "better", 1L)).alternatives().getFirst();
        assertEquals(2, chosen.continuityService());
        assertEquals(1, chosen.allocation().quantities().get("better"));
        assertEquals(0, chosen.allocation().quantities().get("tool"));
        assertEquals(1, chosen.materials().get("ore").productionUse());
    }

    @Test void oneProducedToolCannotBeCreditedToTwoConcurrentServicePools() {
        var contribution = new ProductionServiceDemand.Contribution(1, 0);
        var metric = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(0, Map.of("tool", 1L)), Map.of("tool", contribution));
        var first = new ProductionServiceDemand("field", Map.of("tool", 1L), List.of(metric));
        var second = new ProductionServiceDemand("mine", Map.of("tool", 1L), List.of(metric));
        var roots = List.of(new ProductionChainAllocation.Request("tool", 2, 100, Set.of("make_tool"), 1));
        var alternative = services(workshop(1, false), roots, List.of(first, second));
        var result = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1000L));
        var chosen = result.alternatives().getFirst();
        assertTrue(result.commonWitness());
        assertEquals(1, chosen.allocation().quantities().get("tool"));
        assertEquals(1000, chosen.service(), "one actual tool must not close both consumer deficits");
        assertEquals(1, chosen.allocation().serviceAssignments().values().stream().flatMap(map -> map.values().stream()).mapToLong(Long::longValue).sum());
        assertEquals(chosen.service(), alternative.service(chosen.allocation(), Map.of("tool", 1000L)), "incumbent replay keeps the selected allocation of service");
    }
    @Test void quantityAndWearAreOneCappedBenefitWhileSeveralRequiredToolsCanBeMade() {
        var unit = new ProductionServiceDemand.Metric("units", 3, new ProductionPortfolioChoice.ServiceValue(0, Map.of("tool", 1L)), Map.of("tool",
                new ProductionServiceDemand.Contribution(1, 0)));
        var wear = new ProductionServiceDemand.Metric("wear", 180, new ProductionPortfolioChoice.ServiceValue(10, Map.of()), Map.of("tool",
                new ProductionServiceDemand.Contribution(60, 0)));
        var demand = new ProductionServiceDemand("field", Map.of("tool", 3L), List.of(unit, wear));
        var roots = List.of(new ProductionChainAllocation.Request("tool", 3, 100, Set.of("make_tool"), 1));
        var alternative = services(workshop(3, false), roots, List.of(demand));
        var result = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1000L));
        var chosen = result.alternatives().getFirst();
        assertEquals(3, chosen.allocation().quantities().get("tool"));
        assertEquals(3, chosen.materials().get("ore").productionUse());
        assertEquals(3000, chosen.service(), "concurrency and wear describe the same three tools, not two paid services");
    }
    @Test void differentWearAlternativesShareOneDemandInsteadOfEachBuyingItsOwnMaximum() {
        var value = new ProductionPortfolioChoice.ServiceValue(1, Map.of());
        var metric = new ProductionServiceDemand.Metric("wear", 120, value, Map.of("tool", new ProductionServiceDemand.Contribution(60, 0),
                "better", new ProductionServiceDemand.Contribution(120, 0)));
        var demand = new ProductionServiceDemand("field", Map.of("tool", 2L, "better", 1L), List.of(metric));
        var roots = List.of(new ProductionChainAllocation.Request("tool", 2, 100, Set.of("make_tool"), 1),
                new ProductionChainAllocation.Request("better", 1, 100, Set.of("make_better"), 1));
        var result = ProductionPortfolioChoice.optimize(services(workshop(2, true), roots, List.of(demand)), Map.of("tool", 1000L, "better", 1000L));
        var chosen = result.alternatives().getFirst();
        assertEquals(1, chosen.allocation().quantities().get("better"));
        assertEquals(0, chosen.allocation().quantities().get("tool"));
        assertEquals(1, chosen.materials().get("ore").productionUse());
        assertEquals(120, chosen.service());
    }
    private static final Set<String> BAKE = Set.of("bake");
    @Test void anOccupiedStationCannotStartASuccessorBeforeItsBlockedOperationCompletes() {
        var running = new SupplyPlanner.Process("running", "bread", 2, Map.of(), 1, Map.of("coal", 1L), 0, 10, 10, 1);
        var next = new SupplyPlanner.Process("next", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 3);
        var machine = new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0, 30, Set.of("running"));
        var local = new ProductionChainAllocation(List.of(running, next), Map.of("grain", 3L, "bread", 0L, "coal", 0L), Map.of(),
                Map.of(), Map.of(), Map.of("grain", 1L, "bread", 1L, "coal", 1L), Map.of("running", machine, "next", machine));
        assertEquals(0, local.allocate("bread", 3, 30, Set.of("next")).quantity(),
                "free successor inputs do not release the machine from its real blocked operation");
        var funded = local.withPurchases(Map.of("coal", List.of(new SupplyPlanner.Arrival(1, 5))))
                .allocate("bread", 3, 30, Set.of("next"));
        assertEquals(3, funded.quantity());
        long completed = funded.next().releases().stream().filter(value -> value.process().equals("running"))
                .mapToLong(ProductionChainAllocation.Release::releasedAt).max().orElseThrow();
        assertTrue(completed >= 15);
        assertTrue(funded.next().releases().stream().filter(value -> value.process().equals("next"))
                .allMatch(value -> value.startsAt() >= completed));
    }
    @Test void earlyMealsAndLaterMealsShareOneMaterialBudgetAcrossRefinement() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 10, 1);
        var local = new ProductionChainAllocation(List.of(bake), Map.of("grain", 10L, "bread", 0L), Map.of(),
                Map.of(), Map.of(), Map.of("grain", 1L, "bread", 1L)).costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var root = new ProductionChainAllocation.Request("bread", 10, 20, BAKE, 0);
        var frame = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(List.of(root), List.of()),
                Map.of(), Map.of("bread", 10L), 0, Map.of("bread", 10L), List.of(), 0, 0,
                Map.of("bread", new ProductionRequirement(2, 2)), Map.of());
        var selected = ProductionPortfolioChoice.optimize(frame, Map.of("bread", 1L)).alternatives().getFirst();
        assertEquals(2, selected.earlyService());
        assertEquals(10, selected.essentialService());
        assertEquals(10, selected.materials().get("grain").productionUse());
        var replay = ProductionPortfolioChoice.optimize(frame.withIncumbent(selected.allocation()), Map.of("bread", 1L)).alternatives().getFirst();
        assertEquals(2, replay.earlyService());
        assertEquals(10, replay.allocation().quantities().get("bread"), "timely meals are part of the same total, not another grant");
        assertEquals(10, replay.materials().get("grain").productionUse());
    }
    @Test void identicalLoadingAndHouseholdRequirementsDoNotCreditCargoAsAnEarlyMeal() {
        var local = new ProductionChainAllocation(List.of(), Map.of("bread", 2L), Map.of(), Map.of(), Map.of(), Map.of("bread", 1L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var total = new ProductionChainAllocation.Request("bread", 2, 10, Set.of(), 0);
        var one = new ProductionChainAllocation.Request("bread", 1, 10, Set.of(), 0);
        var required = List.of(new ProductionChainAllocation.Requirement("household", one, true),
                new ProductionChainAllocation.Requirement("cargo", one, false));
        var frame = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(List.of(total), required),
                Map.of(), Map.of("bread", 2L), 0, Map.of("bread", 2L), List.of(), 0, 0,
                Map.of("bread", new ProductionRequirement(2, 5)), Map.of());
        var selected = ProductionPortfolioChoice.optimize(frame, Map.of("bread", 1L)).alternatives().getFirst();
        assertEquals(1, selected.earlyService());
        assertEquals(1, selected.allocation().nearTerm().get("bread"));
        assertEquals(2, selected.materials().get("bread").consumerAllocation());
    }
    @Test void aLargeContinuityReserveCannotDisplaceAnAbsentWorkingTool() {
        var missingUnit = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(0, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)), false, ProductionServiceDemand.Minimum.AVAILABILITY);
        var reserve = new ProductionServiceDemand.Metric("continuity", 100, new ProductionPortfolioChoice.ServiceValue(0, Map.of()),
                Map.of("better", new ProductionServiceDemand.Contribution(100, 0)), false, ProductionServiceDemand.Minimum.CONTINUITY);
        var roots = List.of(new ProductionChainAllocation.Request("tool", 1, 100, Set.of("make_tool"), 1),
                new ProductionChainAllocation.Request("better", 1, 100, Set.of("make_better"), 1));
        var alternative = services(workshop(1, true), roots, List.of(new ProductionServiceDemand("working-place", Map.of("tool", 1L), List.of(missingUnit)),
                new ProductionServiceDemand("already-working-place", Map.of("better", 1L), List.of(reserve))));
        var result = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1L, "better", 1L));
        assertTrue(result.commonWitness());
        var chosen = result.alternatives().getFirst();
        assertEquals(1, chosen.allocation().quantities().get("tool"));
        assertEquals(0, chosen.allocation().quantities().get("better"));
        assertEquals(1, chosen.capabilityService());
        assertEquals(0, chosen.continuityService());
    }
    @Test void equalCurrentMealsPreferTheReserveThatCanActuallySupplyTheNextHarvest() {
        var stock = Map.of("bread", 1L, "ore", 1L, "tool", 0L, "better", 0L);
        var planner = new ProductionChainAllocation(List.of(
                new SupplyPlanner.Process("make_tool", "tool", 1, Map.of("ore", 1), 0, Map.of(), 0, 1, 1, 1),
                new SupplyPlanner.Process("make_better", "better", 1, Map.of("ore", 1), 0, Map.of(), 0, 1, 1, 1)),
                stock, Map.of(), Map.of(), Map.of(), stock).costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var metric = new ProductionServiceDemand.Metric("reserve", 3, new ProductionPortfolioChoice.ServiceValue(0, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0),
                        "better", new ProductionServiceDemand.Contribution(3, 0)),
                false, ProductionServiceDemand.Minimum.CONTINUITY);
        var service = new ProductionServiceDemand("field", Map.of("tool", 1L, "better", 1L), List.of(metric));
        var meal = new ProductionChainAllocation.Request("bread", 1, 10, Set.of(), 0);
        var alternatives = new ArrayList<ProductionPortfolioChoice.Alternative>();
        for (String tool : List.of("tool", "better")) {
            var root = new ProductionChainAllocation.Request(tool, 1, 10, Set.of("make_" + tool), 1);
            alternatives.add(new ProductionPortfolioChoice.Alternative(planner.requiredPortfolio(List.of(meal, root), List.of()),
                    Map.of(), Map.of("bread", 1L), 0, Map.of("bread", 1L), List.of(service), 1, 0,
                    Map.of("bread", new ProductionRequirement(1, 1)), Map.of()));
        }
        var result = ProductionPortfolioChoice.choose(alternatives.get(0), alternatives.get(1),
                Map.of("bread", 1L, "tool", 1L, "better", 1L));
        assertTrue(result.commonWitness());
        assertEquals(1, result.selected());
        var nextHarvests = new ArrayList<Long>();
        for (int index = 0; index < alternatives.size(); index++) {
            var evaluated = result.alternatives().get(index);
            assertEquals(1, evaluated.earlyService());
            assertEquals(1, evaluated.essentialService());
            assertEquals(1, evaluated.capabilityService());
            assertEquals(1, evaluated.materials().get("ore").productionUse());
            String product = index == 0 ? "tool" : "better";
            assertEquals(1, evaluated.materials().get(product).produced());
            assertEquals(1, evaluated.allocation().serviceAssignments().get("field").get(product));
            var release = evaluated.allocation().next().releases().stream()
                    .filter(value -> value.process().equals("make_" + product)).findFirst().orElseThrow();
            assertTrue(release.releasedAt() <= 10);
            // Both programmes have the same consumed meal and no field work yet.
            // Continue with only the delivered tool's remaining wear.
            long wear = index == 0 ? 1 : 3;
            var capacity = new FiniteProductionCapacity(Map.of(product, wear), List.of(
                    new FiniteProductionCapacity.Limit(1, 1), new FiniteProductionCapacity.Limit(2, 2),
                    new FiniteProductionCapacity.Limit(3, 3))).timed(new EquipmentTimeline.Use(
                    List.of(new EquipmentTimeline.Item(product, "field", 1000, 0)), false, OptionalLong.empty()));
            var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 3,
                    1, Map.of("farmer", 3L), 1, List.of(), Optional.of(capacity));
            var next = new ProductionChainAllocation(List.of(field), Map.of("grain", 0L), Map.of(),
                    Map.of("farmer", 3L), Map.of(), Map.of("grain", 1L));
            nextHarvests.add(next.allocate("grain", 3, 3, Set.of("field")).quantity());
        }
        assertEquals(List.of(1L, 3L), nextHarvests);
    }

    @Test void minimumAvailabilityAndIndependentWorkBudgetDoNotDisappearInsideCapitalValue() {
        var unit = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(1, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)), false, ProductionServiceDemand.Minimum.AVAILABILITY);
        var wear = new ProductionServiceDemand.Metric("wear", 1, new ProductionPortfolioChoice.ServiceValue(0, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(60, 0)));
        var work = new ProductionServiceDemand.Metric("work", 1, new ProductionPortfolioChoice.ServiceValue(20, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(60, 20)), true, ProductionServiceDemand.Minimum.NONE);
        var demand = new ProductionServiceDemand("required-place", Map.of("tool", 1L), List.of(unit, wear, work));
        var root = new ProductionChainAllocation.Request("tool", 1, 100, Set.of("make_tool"), 1);
        var alternative = services(workshop(1, false), List.of(root), List.of(demand));
        var chosen = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1L)).alternatives().getFirst();
        assertEquals(1, chosen.capabilityService(), "a declared minimum has priority over discretionary monetary return");
        assertEquals(21, chosen.service(), "replacement capital and the independent work budget are distinct benefits");
        assertEquals(20, chosen.useExpense());
        assertEquals(-1, chosen.score());
        assertEquals(chosen.service(), alternative.service(chosen.allocation(), Map.of("tool", 1L)));
    }
    @Test void localOnlyServiceCannotReuseProductionAlreadyCommittedToAFreshLoad() {
        var prefix = workshop(1, false).allocateNewOutput("tool", 1, 100, Set.of("make_tool")).next();
        var metric = new ProductionServiceDemand.Metric("units", 1, new ProductionPortfolioChoice.ServiceValue(1000, Map.of()),
                Map.of("tool", new ProductionServiceDemand.Contribution(1, 0)));
        var demand = new ProductionServiceDemand("local-post", Map.of("tool", 1L), List.of(metric), Set.of("tool"));
        var root = new ProductionChainAllocation.Request("tool", 1, 100, Set.of("make_tool"), 1);
        var alternative = services(prefix, List.of(root), List.of(demand));
        var offer = new SourcingMarket.Offer("import:tool", "tool", 1, 1, 1, 1, 0);
        var purchases = new ProductionPurchaseOptions(1, List.of(new ProductionPurchaseOptions.Lot(offer, false)));
        alternative = new ProductionPortfolioChoice.Alternative(alternative.production().withPurchaseOptions(purchases), Map.of(), Map.of(), 0,
                Map.of(), List.of(demand));
        var chosen = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1000L)).alternatives().getFirst();
        assertEquals(0, chosen.allocation().quantities().get("tool"));
        assertEquals(0, chosen.service(), "one made tool already backs the fresh load; an import cannot back local-only service");
        assertTrue(chosen.allocation().purchases().isEmpty());
        assertEquals(1, chosen.materials().get("tool").produced());
    }
    @Test void productiveUseCostFavorsTheFasterToolAndSurvivesIncumbentReplay() {
        var value = new ProductionPortfolioChoice.ServiceValue(20, Map.of());
        var metric = new ProductionServiceDemand.Metric("wear", 10, value, Map.of(
                "tool", new ProductionServiceDemand.Contribution(60, 10),
                "better", new ProductionServiceDemand.Contribution(120, 2)));
        var demand = new ProductionServiceDemand("field", Map.of("tool", 1L, "better", 1L), List.of(metric));
        var roots = List.of(new ProductionChainAllocation.Request("tool", 1, 100, Set.of("make_tool"), 1),
                new ProductionChainAllocation.Request("better", 1, 100, Set.of("make_better"), 1));
        var alternative = services(workshop(1, true), roots, List.of(demand));
        var result = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1000L, "better", 1000L));
        var chosen = result.alternatives().getFirst();
        assertEquals(1, chosen.allocation().quantities().get("better"));
        assertEquals(0, chosen.allocation().quantities().get("tool"));
        assertEquals(200, chosen.service());
        assertEquals(20, chosen.useExpense(), "charge only the ten needed wear units, not all 120 future durability");
        assertEquals(chosen.service() + chosen.cash() - chosen.expenditure() - chosen.useExpense(), chosen.score());
        var replay = ProductionPortfolioChoice.optimize(alternative.withIncumbent(chosen.allocation()), Map.of("tool", 1000L, "better", 1000L))
                .alternatives().getFirst();
        assertTrue(replay.score() >= chosen.score());
        assertEquals(replay.useExpense(), alternative.useExpense(replay.allocation()));
    }
    @Test void concurrentUnitsStillPayActualWorkOnceEvenWhenTheirBenefitDominatesWear() {
        var units = new ProductionServiceDemand.Metric("units", 2, new ProductionPortfolioChoice.ServiceValue(1000, Map.of()), Map.of(
                "tool", new ProductionServiceDemand.Contribution(1, 0), "better", new ProductionServiceDemand.Contribution(1, 0)));
        var wear = new ProductionServiceDemand.Metric("wear", 10, new ProductionPortfolioChoice.ServiceValue(20, Map.of()), Map.of(
                "tool", new ProductionServiceDemand.Contribution(60, 10), "better", new ProductionServiceDemand.Contribution(120, 2)));
        var demand = new ProductionServiceDemand("field", Map.of("tool", 1L, "better", 1L), List.of(units, wear));
        var roots = List.of(new ProductionChainAllocation.Request("tool", 1, 100, Set.of("make_tool"), 1),
                new ProductionChainAllocation.Request("better", 1, 100, Set.of("make_better"), 1));
        var alternative = services(workshop(2, true), roots, List.of(demand));
        var chosen = ProductionPortfolioChoice.optimize(alternative, Map.of("tool", 1000L, "better", 1000L)).alternatives().getFirst();
        assertEquals(1, chosen.allocation().quantities().get("tool"));
        assertEquals(1, chosen.allocation().quantities().get("better"));
        assertEquals(2000, chosen.service(), "the same tools do not earn both unit and wear benefits");
        assertEquals(20, chosen.useExpense(), "the faster assigned tool can cover all the forecast work; ID order cannot overcharge it");
        assertEquals(chosen.useExpense(), alternative.useExpense(chosen.allocation()));
    }
    private static final List<ProductionChainAllocation.Request> NEED = List.of(new ProductionChainAllocation.Request("bread", 32, 200, BAKE, 0));
    private static ProductionChainAllocation kitchen(boolean fuel) {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), fuel ? 1 : 0,
                fuel ? Map.of("coal", 32L) : Map.of(), 0, 1, 1, 64, 1, Map.of("worker", 300L));
        return new ProductionChainAllocation(List.of(bake), Map.of("grain", 64L, "bread", 0L, "coal", 0L), Map.of(),
                Map.of("worker", 300L), Map.of(), Map.of("grain", 1L, "bread", 10L, "coal", 3L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()));
    }
    private static ProductionPortfolioChoice.Alternative alternative(ProductionChainAllocation prefix,
            ProductionChainAllocation.JointSelection incumbent, long cash) {
        return new ProductionPortfolioChoice.Alternative(prefix.portfolioProblem(NEED, List.of(), incumbent, incumbent.next()),
                Map.of(), Map.of("bread", 32L), cash);
    }
    @Test void impossibleJourneyHasNoAllocationAndCannotSuppressFeasibleDomesticWork() {
        var local = kitchen(false);
        var home = alternative(local, local.allocateAll(NEED), 0);
        var cargo = new ProductionChainAllocation.Requirement("road-load", new ProductionChainAllocation.Request("bread", 65, 50, BAKE, 0), false);
        var journey = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(NEED, List.of(cargo)), Map.of(), Map.of("bread", 32L), 10000);
        var result = ProductionPortfolioChoice.choose(home, journey, Map.of("bread", 10L));
        assertTrue(result.commonWitness());
        assertEquals(0, result.selected());
        assertEquals(32, result.alternatives().getFirst().allocation().quantities().get("bread"));
        var refused = result.alternatives().get(1);
        assertEquals(ProductionPortfolioChoice.Feasibility.UNKNOWN, refused.feasibility(), "no checked programme is not a global impossibility proof");
        assertTrue(refused.witness().isEmpty(), "an impossible trip cannot supply a fake zero-stock physical programme");
        assertThrows(IllegalStateException.class, refused::allocation);
    }
    @Test void requiredEarlyAndLateOutputCanExpandWithoutAnAlreadyFeasibleSeed() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 3);
        var local = new ProductionChainAllocation(List.of(bake), Map.of("grain", 3L, "bread", 0L), Map.of(), Map.of(), Map.of(),
                Map.of("grain", 1L, "bread", 10L)).costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var early = new ProductionChainAllocation.Requirement("first-load", new ProductionChainAllocation.Request("bread", 2, 2, BAKE, 0), false);
        var late = new ProductionChainAllocation.Requirement("second-load", new ProductionChainAllocation.Request("bread", 1, 5, BAKE, 0), false);
        var frame = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(List.of(), List.of(early, late)), Map.of(), Map.of(), 0);
        var result = ProductionPortfolioChoice.optimize(frame, Map.of("bread", 10L));
        assertTrue(result.commonWitness(), "one aggregate event being infeasible cannot reject the complete two-load plan");
        var chosen = result.alternatives().getFirst();
        assertEquals(3, chosen.materials().get("bread").consumerAllocation());
        assertEquals(0, chosen.service(), "road loading is separate from household service");
        assertTrue(chosen.allocation().next().releases().stream().filter(release -> release.releasedAt() <= 2).mapToLong(ProductionChainAllocation.Release::batches).sum() >= 2);
    }




    @Test void aSingleProgrammeCanImproveThenRemainAnIncumbentOfTheRealTradeComparison() {
        var local = kitchen(false);
        var weak = local.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 1, 200, BAKE, 0)));
        var baseline = ProductionPortfolioChoice.optimize(alternative(local, weak, 0), Map.of("bread", 10L));
        assertTrue(baseline.commonWitness());
        assertEquals(1, baseline.alternatives().size());
        var improved = baseline.alternatives().getFirst();
        assertEquals(32, improved.allocation().quantities().get("bread"));
        assertEquals(32, improved.materials().get("grain").productionUse());
        var retained = alternative(local, weak, 0).production().withIncumbent(improved.allocation());
        var travel = kitchen(false).withPurchases(Map.of("bread", List.of(new SupplyPlanner.Arrival(1, 100))));
        var away = travel.allocateAll(NEED);
        var choice = ProductionPortfolioChoice.choose(new ProductionPortfolioChoice.Alternative(retained, Map.of(), Map.of("bread", 32L), 0),
                alternative(travel, away, -20), Map.of("bread", 10L));
        assertEquals(0, choice.selected(), "an expensive loaf cannot inherit an unrelated domestic improvement");
        assertTrue(choice.alternatives().getFirst().score() >= improved.score());
    }
    @Test void anUrgentFirstLoadDoesNotCapLaterDomesticProductionAtItsDeadline() {
        var local = kitchen(false);
        var urgent = List.of(new ProductionChainAllocation.Request("bread", 10, 12, BAKE, 0));
        var early = local.allocateAll(urgent);
        var firstLoad = new ProductionChainAllocation.JointSelection(early.next(), early.quantities(),
                early.requestedCoverageComplete(), early.quantities());
        assertEquals(10, firstLoad.quantities().get("bread"));
        var problem = local.portfolioProblem(NEED, urgent, firstLoad, firstLoad.next());
        var choice = ProductionPortfolioChoice.optimize(new ProductionPortfolioChoice.Alternative(problem,
                Map.of(), Map.of("bread", 32L), 0), Map.of("bread", 10L));
        var selected = choice.alternatives().getFirst();
        assertTrue(choice.commonWitness());
        assertEquals(32, selected.allocation().quantities().get("bread"),
                "ten urgent loaves must leave the same oven able to bake the next load later");
        assertEquals(10, selected.allocation().nearTerm().get("bread"));
        assertEquals(32, selected.materials().get("grain").productionUse());
    }
    @Test void aBetterFoundDomesticProgrammeCannotBeAttributedToAnUnprofitablePurchase() {
        var local = kitchen(false);
        var travel = kitchen(false).withPurchases(Map.of("bread", List.of(new SupplyPlanner.Arrival(1, 100))));
        var weakHome = local.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 1, 200, BAKE, 0)));
        var strongerTrip = travel.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 16, 200, BAKE, 0)));
        var selected = ProductionPortfolioChoice.choose(alternative(local, weakHome, 0), alternative(travel, strongerTrip, -20), Map.of("bread", 10L));
        assertEquals(0, selected.selected());
        assertEquals(32, selected.alternatives().getFirst().allocation().quantities().get("bread"),
                "the joint problem can improve the weak no-trip incumbent using the same local kitchen");
    }
    @Test void grossFoodCannotHideProvisionPreparationAndTheInvoice() {
        var local = kitchen(false);
        var travel = kitchen(false).excludingLabour(Map.of("worker", List.of(new ProductionChainAllocation.Absence(50, 150))));
        var load = travel.allocateRequiredAll(List.of(new ProductionChainAllocation.Request("bread", 22, 50, BAKE, 0)));
        var loaded = load.next().withPurchases(Map.of("bread", List.of(new SupplyPlanner.Arrival(25, 150))));
        var home = local.allocateAll(NEED); var away = loaded.allocateAll(NEED);
        var selected = ProductionPortfolioChoice.choose(alternative(local, home, 0), alternative(loaded, away, -100), Map.of("bread", 10L));
        assertEquals(0, selected.selected(), "25 imported loaves do not justify a costly trip requiring 22 loaves first");
        assertTrue(selected.alternatives().get(0).score() >= selected.alternatives().get(1).score());
    }
    @Test void importedFuelCanLegitimatelyUnlockDownstreamFoodProduction() {
        var local = kitchen(true);
        var travel = kitchen(true).withPurchases(Map.of("coal", List.of(new SupplyPlanner.Arrival(1, 10))));
        var home = local.allocateAll(NEED); var away = travel.allocateAll(NEED);
        var continuation = new ProductionPlanningContinuation();
        Optional<ProductionPortfolioChoice.Result> result = Optional.empty();
        var stay = alternative(local, home, 0);
        var trip = alternative(travel, away, -3);
        while (result.isEmpty()) {
            result = continuation.advance(() -> ProductionPortfolioChoice.choose(stay, trip, Map.of("bread", 10L)));
            assertTrue(continuation.progress().visits() < 4096, "finite comparison must terminate");
        }
        var selected = result.orElseThrow();
        assertEquals(1, selected.selected());
        assertEquals(32, selected.alternatives().get(1).allocation().quantities().get("bread"));
        var coal = selected.alternatives().get(1).materials().get("coal");
        assertEquals(1, coal.purchased());
        assertEquals(1, coal.productionUse());
        assertEquals(0, coal.remainder());
        assertTrue(selected.alternatives().get(1).score() > selected.alternatives().get(0).score());
        assertTrue(continuation.progress().visits() > 1, "the common solve yields through the existing forecast continuation");
    }
    @Test void refiningAHouseholdProgrammeKeepsTheCargoBackingItsForecastReceipt() {
        var local = kitchen(false);
        var initial = local.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 4, 200, BAKE, 0)));
        var sale = initial.next().allocateNewOutput("bread", 40, 200, BAKE);
        var export = local.portfolioProblem(NEED, List.of(), initial, sale.next());
        var home = local.allocateAll(NEED);
        var first = ProductionPortfolioChoice.choose(alternative(local, home, 0),
                new ProductionPortfolioChoice.Alternative(export, Map.of(), Map.of("bread", 32L), 1000), Map.of("bread", 10L));
        assertEquals(1, first.selected());
        var retained = export.withIncumbent(first.alternatives().get(1).allocation());
        var second = ProductionPortfolioChoice.choose(alternative(local, home, 0),
                new ProductionPortfolioChoice.Alternative(retained, Map.of(), Map.of("bread", 32L), 1000), Map.of("bread", 10L));
        var retainedSale = second.alternatives().get(1);
        long household = retainedSale.allocation().quantities().get("bread");
        assertTrue(household <= 24, "forty of sixty-four finite outputs still belong to the sale");
        assertEquals(40 + household, retainedSale.materials().get("bread").consumerAllocation(),
                "the retained sales receipt still requires its actual cargo, independently of optimizer completeness");
    }
    @Test void alreadyCoveredHouseholdsDoNotPreventSellingAnOtherwiseUnusedStock() {
        var prefix = kitchen(false).allocateRequiredAll(NEED).next();
        var settled = new ProductionChainAllocation.JointSelection(prefix, Map.of(), true);
        var cargo = prefix.allocate("grain", 1, 200, Set.of());
        var home = prefix.portfolioProblem(List.of(), List.of(), settled, prefix);
        var travel = prefix.portfolioProblem(List.of(), List.of(), settled, cargo.next());
        var credits = Map.of("bread", 32L);
        var selected = ProductionPortfolioChoice.choose(new ProductionPortfolioChoice.Alternative(home, credits, credits, 0),
                new ProductionPortfolioChoice.Alternative(travel, credits, credits, 1), Map.of("bread", 10L));
        assertEquals(1, selected.selected());
        assertTrue(selected.alternatives().get(1).allocation().quantities().isEmpty(), "no new household demand was invented");
    }
    private static ProductionPortfolioChoice.Alternative essential(ProductionPortfolioChoice.Alternative alternative, long quantity) {
        return new ProductionPortfolioChoice.Alternative(alternative.production(), alternative.serviceCredits(), alternative.serviceLimits(),
                alternative.cash(), Map.of("bread", quantity), alternative.serviceDemands());
    }
    @Test void attainableEssentialFoodIsNotRejectedForHavingNegativeMonetaryMargin() {
        var local = kitchen(false).costing(new ProductionChainAllocation.Costing(100, Map.of()));
        var empty = local.allocateAll(List.of());
        var result = ProductionPortfolioChoice.optimize(essential(alternative(local, empty, 0), 12), Map.of("bread", 1L));
        var chosen = result.alternatives().getFirst();
        assertTrue(result.commonWitness());
        assertEquals(12, chosen.essentialService());
        assertEquals(12, chosen.allocation().quantities().get("bread"));
        assertTrue(chosen.score() < 0, "physically possible household food must survive its real labour and material bill");
        assertEquals(12, chosen.materials().get("grain").productionUse());
    }

    @Test void commonFoodPrioritySurvivesTradeChoiceAndAlreadyCoveredFoodStillAllowsTrade() {
        var local = kitchen(true);
        var travel = local.withPurchases(Map.of("coal", List.of(new SupplyPlanner.Arrival(1, 10))));
        var home = local.allocateAll(NEED); var away = travel.allocateAll(NEED);
        var choice = ProductionPortfolioChoice.choose(essential(alternative(local, home, 100_000), 12),
                essential(alternative(travel, away, -100_000), 12), Map.of("bread", 1L));
        assertEquals(1, choice.selected(), "cash cannot outweigh attainable essential food");
        assertEquals(12, choice.alternatives().get(1).essentialService());
        assertTrue(choice.alternatives().get(1).score() < choice.alternatives().get(0).score());
        assertTrue(ProductionPortfolioChoice.compare(choice.alternatives().get(1), choice.alternatives().get(0)) > 0);

        var credits = Map.of("bread", 32L);
        var covered = ProductionPortfolioChoice.choose(new ProductionPortfolioChoice.Alternative(alternative(local, home, 0).production(),
                        credits, credits, 0, Map.of("bread", 12L), List.of()),
                new ProductionPortfolioChoice.Alternative(alternative(local, home, 0).production(), credits, credits, 1, Map.of("bread", 12L), List.of()),
                Map.of("bread", 1L));
        assertEquals(1, covered.selected(), "covered households leave the same ordinary cash comparison available");
        assertEquals(12, covered.alternatives().get(1).essentialService(), "credits are capped and never counted twice");
    }
    @Test void impossibleFoodDoesNotFenceIndependentWorkAndEarlyFoodLeavesRoomForLaterService() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 1, Map.of("coal", 1L),
                0, 1, 1, 64, 1, Map.of("worker", 300L));
        var weave = new SupplyPlanner.Process("weave", "cloth", 1, Map.of("thread", 1), 0, Map.of(),
                0, 1, 1, 4, 1, Map.of("worker", 300L));
        var local = new ProductionChainAllocation(List.of(bake, weave), Map.of("grain", 64L, "thread", 4L, "bread", 0L, "cloth", 0L, "coal", 0L), Map.of(),
                Map.of("worker", 300L), Map.of(), Map.of("grain", 1L, "thread", 1L, "bread", 1L, "cloth", 10L, "coal", 1L))
                .costing(new ProductionChainAllocation.Costing(1, Map.of()));
        var roots = new ArrayList<>(NEED); roots.add(new ProductionChainAllocation.Request("cloth", 4, 200, Set.of("weave"), 2));
        var empty = local.allocateAll(List.of());
        var independent = new ProductionPortfolioChoice.Alternative(local.portfolioProblem(roots, List.of(), empty, empty.next()),
                Map.of(), Map.of("bread", 32L, "cloth", 4L), 0, Map.of("bread", 12L), List.of());
        var impossible = ProductionPortfolioChoice.optimize(independent, Map.of("bread", 1L, "cloth", 10L));
        assertTrue(impossible.commonWitness());
        assertEquals(0, impossible.alternatives().getFirst().essentialService());
        assertEquals(4, impossible.alternatives().getFirst().allocation().quantities().get("cloth"));

        var available = kitchen(false).costing(new ProductionChainAllocation.Costing(100, Map.of()));
        var urgent = List.of(new ProductionChainAllocation.Request("bread", 10, 12, BAKE, 0));
        var early = available.allocateAll(urgent);
        var firstLoad = new ProductionChainAllocation.JointSelection(early.next(), early.quantities(), early.requestedCoverageComplete(), early.quantities());
        var frame = new ProductionPortfolioChoice.Alternative(available.portfolioProblem(NEED, urgent, firstLoad, firstLoad.next()),
                Map.of(), Map.of("bread", 32L), 0, Map.of("bread", 32L), List.of());
        var chosen = ProductionPortfolioChoice.optimize(frame, Map.of("bread", 1L)).alternatives().getFirst();
        assertEquals(32, chosen.essentialService());
        assertEquals(10, chosen.allocation().nearTerm().get("bread"));
        assertEquals(32, chosen.materials().get("grain").productionUse(), "event refinement retains the urgent load and adds the later load");
    }

    @Test void theLastWorkerCarriesForEarlyBreadUnlessGrainIsAlreadyAtTheOven() {
        var depot = new LocalHaul.Point(0, 0, 0);
        var oven = new LocalHaul.Point(8, 0, 0);
        var baker = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 5, 5, 1);
        var targets = Map.of("bread", 1L, "fresh", 1L);
        for (boolean local : List.of(false, true)) {
            var options = new ArrayList<ProductionPortfolioChoice.Alternative>();
            for (boolean harvest : List.of(false, true)) {
                var stock = Map.of("grain", local ? 0L : 1L, "bread", 0L, "fresh", 0L);
                var haul = new LocalHaul(depot, Map.of("oven", oven), Map.of("grain", List.of(new LocalHaul.Lot("store", depot, 1))),
                        Map.of("worker", new LocalHaul.Courier(depot, 0, 1, 10)), Map.of("grain", 1));
                var port = new ProductionChainAllocation.ProcessStock("oven", local ? Map.of("grain", 1L) : Map.of(), Map.of(), 0, 20);
                var field = new SupplyPlanner.Process("field", "fresh", 1, Map.of(), 0, Map.of(), 0, 10, 10, 1, 10, Map.of("worker", 10L));
                var plan = new ProductionChainAllocation(List.of(baker, field), stock, Map.of(), Map.of("worker", 10L),
                        Map.of(), stock, Map.of("bake", port)).withHaul(Optional.of(haul)).costing(new ProductionChainAllocation.Costing(1, Map.of()));
                var gather = new ProductionChainAllocation.Requirement("fresh", new ProductionChainAllocation.Request(
                        "fresh", 1, 10, Set.of("field"), 1), false);
                var root = new ProductionChainAllocation.Request("bread", 1, 15, BAKE, 0);
                options.add(new ProductionPortfolioChoice.Alternative(plan.requiredPortfolio(List.of(root), harvest ? List.of(gather) : List.of()),
                        harvest ? Map.of("fresh", 1L) : Map.of(), targets, 0, targets, List.of(), 0, 0,
                        Map.of("bread", new ProductionRequirement(1, 15)), Map.of()));
            }
            var result = ProductionPortfolioChoice.choose(options.getFirst(), options.getLast(), targets);
            assertEquals(local ? 1 : 0, result.selected());
            assertEquals(1, result.alternatives().get(result.selected()).earlyService());
        }
    }
}
