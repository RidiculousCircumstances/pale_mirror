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
        assertEquals(ProductionPortfolioChoice.Feasibility.INFEASIBLE, refused.feasibility());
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
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void expandedLoadScheduleReusesItsOwnRelaxationsButNotAnotherPhysicalProblem(boolean boundUnknown) {
        var phases = new HashMap<String, Integer>();
        java.util.function.Function<String, com.google.ortools.sat.CpSolver> solvers = phase -> {
            phases.merge(phase, 1, Integer::sum);
            var solver = new com.google.ortools.sat.CpSolver();
            solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(.2).setRandomSeed(1).setCpModelProbingLevel(0);
            if (boundUnknown && phase.endsWith("-bound")) solver.getParameters().setMaxDeterministicTime(0);
            return solver;
        };
        java.util.function.IntFunction<ProductionPortfolioChoice.Alternative> problem = grain -> {
            var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("grain", 1), 0, Map.of(), 0, 1, 1, 4);
            var local = new ProductionChainAllocation(List.of(bake), Map.of("grain", (long) grain, "bread", 0L), Map.of(), Map.of(), Map.of(),
                    Map.of("grain", 1L, "bread", 10L)).costing(new ProductionChainAllocation.Costing(1, Map.of()));
            var early = new ProductionChainAllocation.Requirement("first-load", new ProductionChainAllocation.Request("bread", 2, 2, BAKE, 0), false);
            var late = new ProductionChainAllocation.Requirement("second-load", new ProductionChainAllocation.Request("bread", 1, 5, BAKE, 0), false);
            var household = List.of(new ProductionChainAllocation.Request("bread", 1, 10, BAKE, 0));
            return essential(new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(household, List.of(early, late)),
                    Map.of(), Map.of("bread", 1L), 0), 1);
        };
        var calculation = new CpSatProductionPlanning.PortfolioCalculation(
                new ProductionPortfolioChoice.Query(List.of(problem.apply(4)), Map.of("bread", 10L)), solvers);
        for (int visit = 0; visit < 128 && !calculation.complete(); visit++) calculation.advance();
        var selected = calculation.result().alternatives().getFirst();
        assertTrue(calculation.result().commonWitness(), "unknown relaxation cannot block a feasible physical schedule");
        assertEquals(1, selected.essentialService());
        assertEquals(4, selected.materials().get("bread").consumerAllocation());
        assertTrue(selected.allocation().next().releases().stream().filter(release -> release.releasedAt() <= 2)
                .mapToLong(ProductionChainAllocation.Release::batches).sum() >= 2);
        assertTrue(phases.keySet().stream().anyMatch(phase -> phase.startsWith("essential-service/events:2")),
                "the required loads must really force expansion past one aggregate event");
        int assessedProblems = boundUnknown ? 2 : 1;
        assertEquals(assessedProblems, phases.get("portfolio-essential-bound"),
                "event expansion reuses UNKNOWN too; a stronger physical incumbent starts a new assessment scope");
        assertEquals(assessedProblems, phases.get("portfolio-material-bound"));

        var shortage = new CpSatProductionPlanning.PortfolioCalculation(
                new ProductionPortfolioChoice.Query(List.of(problem.apply(2)), Map.of("bread", 10L)), solvers);
        for (int visit = 0; visit < 128 && !shortage.complete(); visit++) shortage.advance();
        assertFalse(shortage.result().commonWitness(), "another stock must not inherit the feasible predecessor's witness");
        assertEquals(assessedProblems + 1, phases.get("portfolio-essential-bound"), "a different physical problem owns an independent assessment");
    }
    @Test void unknownWithoutACompleteRequiredWitnessCannotBecomeExecutable() {
        var local = kitchen(false);
        var floor = new ProductionChainAllocation.Requirement("meal", new ProductionChainAllocation.Request("bread", 2, 50, BAKE, 0), true);
        var frame = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(NEED, List.of(floor)), Map.of(), Map.of("bread", 32L), 0);
        var calculation = new CpSatProductionPlanning.PortfolioCalculation(new ProductionPortfolioChoice.Query(List.of(frame), Map.of("bread", 10L)), phase -> {
            var solver = new com.google.ortools.sat.CpSolver();
            solver.getParameters().setMaxDeterministicTime(0);
            return solver;
        }, true);
        for (int visit = 0; visit < 16 && !calculation.complete(); visit++) {
            calculation.advance();
            assertTrue(calculation.checkpoint().isEmpty(), "an unknown search or a relaxed bound cannot publish a physical programme");
        }
        assertTrue(calculation.complete());
        assertFalse(calculation.result().commonWitness());
        assertEquals(ProductionPortfolioChoice.Feasibility.UNKNOWN, calculation.result().alternatives().getFirst().feasibility());
        assertTrue(calculation.result().alternatives().getFirst().witness().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints = {0, 2})
    void identicalKitchenInputsCompareAnUnconstrainedChoiceWithATwoBreadFloor(int minimum) {
        var local = kitchen(false);
        var required = minimum == 0 ? List.<ProductionChainAllocation.Requirement>of()
                : List.of(new ProductionChainAllocation.Requirement("meal-floor",
                        new ProductionChainAllocation.Request("bread", minimum, 200, BAKE, 0), true));
        var frame = new ProductionPortfolioChoice.Alternative(local.requiredPortfolio(NEED, required),
                Map.of(), Map.of("bread", 32L), 0);
        var solvers = new LinkedHashMap<String, List<com.google.ortools.sat.CpSolver>>();
        var calculation = new CpSatProductionPlanning.PortfolioCalculation(
                new ProductionPortfolioChoice.Query(List.of(frame), Map.of("bread", 10L)), phase -> {
                    var solver = new com.google.ortools.sat.CpSolver();
                    solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(1).setRandomSeed(1);
                    solvers.computeIfAbsent(phase, ignored -> new ArrayList<>()).add(solver);
                    return solver;
                }, true);
        for (int visit = 0; visit < 64 && !calculation.complete(); visit++) calculation.advance();
        assertTrue(calculation.complete());
        var result = calculation.result();
        var selected = result.alternatives().getFirst();
        assertTrue(result.commonWitness());
        assertEquals(32, selected.allocation().quantities().get("bread"));
        assertEquals(32, selected.materials().get("grain").productionUse());
        System.out.println("ECO03 minimum=" + minimum + " bread=" + selected.allocation().quantities().get("bread")
                + " grain=" + selected.materials().get("grain").productionUse() + " score=" + selected.score()
                + " early=" + selected.earlyService() + " essential=" + selected.essentialService()
                + " optimal=" + result.optimal());
        solvers.forEach((phase, values) -> values.forEach(solver -> System.out.println(
                "ECO03 phase=" + phase + " status=" + solver.response().getStatus()
                        + " objective=" + solver.objectiveValue() + " bound=" + solver.bestObjectiveBound())));
    }
    @Test void aTruncatedFirstWitnessCannotEndEconomicSearchBeforeProfitableProductionIsConsidered() {
        var local = kitchen(false);
        var weak = local.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 1, 200, BAKE, 0)));
        var first = new java.util.concurrent.atomic.AtomicReference<com.google.ortools.sat.CpSolver>();
        var query = new ProductionPortfolioChoice.Query(List.of(alternative(local, weak, 0)), Map.of("bread", 10L));
        var calculation = new CpSatProductionPlanning.PortfolioCalculation(query, phase -> {
            var solver = new com.google.ortools.sat.CpSolver();
            solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(.2).setRandomSeed(1).setCpModelProbingLevel(0);
            if (phase.startsWith("joint-value") && first.compareAndSet(null, solver)) {
                // Interrupt on the real weak hinted solution, without a timing
                // race or fabrication of a solver response/physical witness.
                solver.getParameters().setCpModelPresolve(false).setLinearizationLevel(0)
                        .setSearchBranching(com.google.ortools.sat.SatParameters.SearchBranching.HINT_SEARCH)
                        .setStopAfterFirstSolution(true);
            }
            return solver;
        }, true);
        var continuation = new ProductionPlanningContinuation();
        var checkpoints = new ArrayList<ProductionPortfolioChoice.Result>();
        boolean publishedDuringValue = false;
        for (int visit = 0; visit < 32 && !calculation.complete(); visit++) {
            var done = continuation.advance(() -> ProductionPlanningContinuation.evaluate(query, () -> calculation, checkpoints::add));
            publishedDuringValue |= done.isEmpty() && !checkpoints.isEmpty() && calculation.nextPhase().startsWith("joint-value");
        }
        assertEquals(com.google.ortools.sat.CpSolverStatus.FEASIBLE, first.get().response().getStatus());
        assertTrue(publishedDuringValue, "an opted-in local programme need not wait for value escalation or date refinement");
        assertEquals(1, checkpoints.getFirst().alternatives().getFirst().allocation().quantities().get("bread"));
        assertFalse(checkpoints.getFirst().optimal());
        var result = calculation.result();
        assertTrue(first.get().objectiveValue() < 2.0 * result.alternatives().getFirst().score(),
                "the interrupted first witness must actually be economically worse than the refined programme");
        assertEquals(32, result.alternatives().getFirst().allocation().quantities().get("bread"),
                "date refinement must not lock the household to the first one-loaf witness");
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
                early.coverageOptimal(), early.quantities());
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
        for (int visit = 0; visit < 32 && result.isEmpty(); visit++) result = continuation.advance(() ->
                ProductionPortfolioChoice.choose(alternative(local, home, 0), alternative(travel, away, -3), Map.of("bread", 10L)));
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
    @Test void laterEssentialSearchTimeoutCannotEraseItsAlreadyFeasibleWitness() {
        var local = kitchen(false).costing(new ProductionChainAllocation.Costing(100, Map.of()));
        var weak = local.allocateAll(List.of(new ProductionChainAllocation.Request("bread", 2, 200, BAKE, 0)));
        var frame = essential(alternative(local, weak, 0), 32);
        var first = new java.util.concurrent.atomic.AtomicReference<com.google.ortools.sat.CpSolver>();
        var query = new ProductionPortfolioChoice.Query(List.of(frame), Map.of("bread", 1L));
        var calculation = new CpSatProductionPlanning.PortfolioCalculation(query, phase -> {
            var solver = new com.google.ortools.sat.CpSolver();
            solver.getParameters().setNumSearchWorkers(1).setRandomSeed(1).setCpModelProbingLevel(0);
            if (phase.startsWith("essential-service")) {
                if (first.compareAndSet(null, solver)) solver.getParameters().setCpModelPresolve(false).setLinearizationLevel(0)
                        .setSearchBranching(com.google.ortools.sat.SatParameters.SearchBranching.HINT_SEARCH).setStopAfterFirstSolution(true);
                else solver.getParameters().setMaxDeterministicTime(0);
            }
            return solver;
        }, true);
        var continuation = new ProductionPlanningContinuation();
        var checkpoints = new ArrayList<ProductionPortfolioChoice.Result>();
        boolean publishedBeforeCompletion = false;
        boolean valueAttempted = false;
        for (int visit = 0; visit < 128 && !calculation.complete(); visit++) {
            valueAttempted |= calculation.nextPhase().startsWith("joint-value");
            var done = continuation.advance(() -> ProductionPlanningContinuation.evaluate(query, () -> calculation, checkpoints::add));
            if (!valueAttempted) assertTrue(checkpoints.isEmpty(), "essential-only work has not chosen its resource expenditure");
            publishedBeforeCompletion |= done.isEmpty() && !checkpoints.isEmpty();
        }
        assertEquals(com.google.ortools.sat.CpSolverStatus.FEASIBLE, first.get().response().getStatus());
        assertTrue(publishedBeforeCompletion, "the feasible local programme must be available while later event models still wait");
        var invocation = calculation.result().alternatives().getFirst().allocation().next().materialWitness().orElseThrow().invocation();
        for (var checkpoint : checkpoints) {
            assertEquals(invocation, checkpoint.alternatives().getFirst().allocation().next().materialWitness().orElseThrow().invocation(),
                    "event expansion keeps its physical programme identity independently of solver query IDs");
            assertTrue(checkpoint.commonWitness());
            assertFalse(checkpoint.optimal(), "a useful bounded programme is not proof of the expanded optimum");
            assertTrue(checkpoint.alternatives().getFirst().essentialService() >= 2);
            assertTrue(ProductionPortfolioChoice.compare(calculation.result().alternatives().getFirst(), checkpoint.alternatives().getFirst()) >= 0,
                    "unfinished child search cannot withdraw the published physical service");
        }
        assertTrue(calculation.result().commonWitness(), "expiry of a later attempt does not invalidate the captured feasible plan");
        assertTrue(calculation.result().alternatives().getFirst().essentialService() >= 2);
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
        var firstLoad = new ProductionChainAllocation.JointSelection(early.next(), early.quantities(), early.coverageOptimal(), early.quantities());
        var frame = new ProductionPortfolioChoice.Alternative(available.portfolioProblem(NEED, urgent, firstLoad, firstLoad.next()),
                Map.of(), Map.of("bread", 32L), 0, Map.of("bread", 32L), List.of());
        var chosen = ProductionPortfolioChoice.optimize(frame, Map.of("bread", 1L)).alternatives().getFirst();
        assertEquals(32, chosen.essentialService());
        assertEquals(10, chosen.allocation().nearTerm().get("bread"));
        assertEquals(32, chosen.materials().get("grain").productionUse(), "event refinement retains the urgent load and adds the later load");
    }
}
