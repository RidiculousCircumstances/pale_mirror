package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPortfolioChoiceTest {
    private static final Set<String> BAKE = Set.of("bake");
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
        });
        for (int visit = 0; visit < 32 && !calculation.complete(); visit++) calculation.advance();
        assertEquals(com.google.ortools.sat.CpSolverStatus.FEASIBLE, first.get().response().getStatus());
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
}
