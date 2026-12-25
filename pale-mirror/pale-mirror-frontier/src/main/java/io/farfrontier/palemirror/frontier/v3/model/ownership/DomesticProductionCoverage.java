package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FoodCatalog;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;

/** Feasible domestic quantities actually allocated by the shared batch planner.
 * Optional forecasts and unselected capacity estimates are not admission proof. */
public record DomesticProductionCoverage(long capturedTick, long horizon, Map<String, Long> urgent,
        Map<String, Long> quantities, Map<String, Long> targets, Map<String, Integer> priorities,
        boolean obligationsCovered, boolean demandCovered, ConstraintStatus constraints, List<Obligation> obligations,
        Optional<ProductionChainAllocation.Footprint> footprint, Optional<ProductionChainAllocation.Expenditure> expenditure) {
    public enum ObligationKind { LOADING, HOUSEHOLD_MINIMUM }
    /** Required/allocated are the additional quantity after credited coverage.
     * An unfinished maximum is UNKNOWN, never proof of a resource shortage. */
    public record Obligation(ObligationKind kind, String item, long required, long credited, long allocated,
            long deadlineTick, ConstraintStatus constraints, String query) { }
    public enum ConstraintStatus {
        FEASIBLE, INFEASIBLE, UNKNOWN;
        public ConstraintStatus require(boolean covered, boolean provenMaximum) {
            if (covered || this == INFEASIBLE) return this;
            return provenMaximum ? INFEASIBLE : UNKNOWN;
        }
    }
    public DomesticProductionCoverage {
        urgent = Map.copyOf(urgent); quantities = Map.copyOf(quantities);
        targets = Map.copyOf(targets); priorities = Map.copyOf(priorities);
        obligations = List.copyOf(obligations);
        Objects.requireNonNull(footprint);
        Objects.requireNonNull(expenditure);
        Objects.requireNonNull(constraints);
        if (obligationsCovered != (constraints == ConstraintStatus.FEASIBLE)) throw new IllegalArgumentException("coverage and constraint status differ");
        if (capturedTick < 0 || horizon < 1) throw new IllegalArgumentException("invalid domestic coverage window");
    }
    /** Same captured problem; comparison uses its existing food/restoration/other
     * priority levels and normalized root quantities, not prices as nutrition. */
    public int compareBenefit(DomesticProductionCoverage other) {
        if (capturedTick != other.capturedTick || horizon != other.horizon)
            throw new IllegalArgumentException("alternative portfolios have different captured windows");
        int result = Long.compare(urgent.getOrDefault(FoodCatalog.BREAD, 0L), other.urgent.getOrDefault(FoodCatalog.BREAD, 0L));
        if (result != 0) return result;
        result = Long.compare(quantities.getOrDefault(FoodCatalog.BREAD, 0L), other.quantities.getOrDefault(FoodCatalog.BREAD, 0L));
        if (result != 0) return result;
        var roots = new TreeSet<>(targets.keySet()); roots.addAll(other.targets.keySet()); roots.remove(FoodCatalog.BREAD);
        var levels = new TreeSet<>(priorities.values()); levels.addAll(other.priorities.values());
        for (int level : levels) {
            long own = 0, prior = 0;
            for (var root : roots) if (Math.min(priorities.getOrDefault(root, Integer.MAX_VALUE), other.priorities.getOrDefault(root, Integer.MAX_VALUE)) == level) {
                long weight = Math.max(1, 1_000_000L / Math.max(1, Math.max(targets.getOrDefault(root, 0L), other.targets.getOrDefault(root, 0L))));
                own = Math.addExact(own, Math.multiplyExact(weight, quantities.getOrDefault(root, 0L)));
                prior = Math.addExact(prior, Math.multiplyExact(weight, other.quantities.getOrDefault(root, 0L)));
            }
            if (own != prior) return Long.compare(own, prior);
        }
        return 0;
    }
}
