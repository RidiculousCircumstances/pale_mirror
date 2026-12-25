package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FiniteProductionServiceTest {
    private static final String REPAIR = "service:repair:hoe-1/damage-130";
    private static FiniteProductionService service() {
        var alternatives = new ArrayList<SupplyPlanner.Process>();
        for (String station : List.of("a", "b")) alternatives.add(new SupplyPlanner.Process("repair@" + station,
                REPAIR, 1, Map.of("stone", 1, "handle", 1), 5, Map.of("fuel", 5L), 0, 10, 10, 1, 10,
                Map.of("worker", 100L)));
        return new FiniteProductionService(REPAIR, alternatives, Map.of(), 100);
    }
    private static ProductionChainAllocation allocation(int handles, int fuel) {
        var secondary = new SupplyPlanner.Process("secondary", "secondary", 1, Map.of("stone", 1),
                0, Map.of(), 0, 10, 10, 2, 10, Map.of("worker", 100L));
        return new ProductionChainAllocation(List.of(secondary), Map.of("stone", 2L, "handle", (long) handles,
                "fuel", (long) fuel, "secondary", 0L), Map.of(), Map.of("worker", 100L), Map.of(),
                Map.of("stone", 1L, "handle", 1L, "fuel", 1L, "secondary", 5L))
                .withServices(List.of(service())).costing(new ProductionChainAllocation.Costing(1, Map.of()));
    }
    private static ProductionPortfolioChoice.Evaluation choose(ProductionChainAllocation planner) {
        var roots = List.of(new ProductionChainAllocation.Request("secondary", 2, 100, Set.of("secondary"), 2),
                new ProductionChainAllocation.Request(REPAIR, 1, 100, service().processes(), 1));
        var incumbent = planner.allocateAll(roots);
        var alternative = new ProductionPortfolioChoice.Alternative(planner.portfolioProblem(roots, List.of(), incumbent, incumbent.next()),
                Map.of(), Map.of("secondary", 2L), 0, Map.of(), List.of(new ProductionServiceDemand("restoration", Map.of(REPAIR, 1L),
                        List.of(new ProductionServiceDemand.Metric("completion", 1, new ProductionPortfolioChoice.ServiceValue(100, Map.of()), Map.of(REPAIR,
                                new ProductionServiceDemand.Contribution(1, 0)))))));
        return ProductionPortfolioChoice.optimize(alternative, Map.of("secondary", 20L)).alternatives().getFirst();
    }
    @Test void fullServiceCompetesForTheSameInputsWithoutCreatingATool() {
        var result = choose(allocation(1, 1));
        assertEquals(1, result.allocation().quantities().get(REPAIR));
        assertEquals(1, result.allocation().quantities().get("secondary"));
        assertEquals(2, result.materials().get("stone").productionUse());
        assertEquals(1, result.materials().get("handle").productionUse());
        assertEquals(1, result.materials().get("fuel").productionUse());
        assertFalse(result.materials().containsKey("hoe"), "a service witness is not tool inventory");
    }
    @Test void neitherAnIncompleteKitNorMissingHeatEarnsRestorationValue() {
        for (var missing : List.of(allocation(0, 1), allocation(1, 0))) {
            var result = choose(missing);
            assertEquals(0, result.allocation().quantities().get(REPAIR));
            assertEquals(2, result.allocation().quantities().get("secondary"));
        }
    }
    @Test void twoWorkplacesCannotRestoreTheSameCapturedTargetTwice() {
        var planner = allocation(2, 2).withPurchases(Map.of("fuel", List.of(new SupplyPlanner.Arrival(1, 1))))
                .excludingLabour(Map.of("worker", List.of(new ProductionChainAllocation.Absence(90, 100))));
        var result = planner.allocateAll(List.of(new ProductionChainAllocation.Request(REPAIR, 2, 100, service().processes(), 0)));
        assertEquals(1, result.quantities().get(REPAIR));
        assertEquals(1, result.next().plannedProcesses().stream().filter(process -> service().processes().contains(process.process()))
                .mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum());
    }
}
