package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Narrow, offline diagnostic entry points. No world, owner, scheduler or mutation authority. */
public final class ProductionPlanningEvidence {
    private ProductionPlanningEvidence() { }
    public static String kind(Object query) {
        if (query instanceof ProductionPortfolioChoice.Query) return "PORTFOLIO";
        if (query instanceof BatchProductionPlanning.Query) return "BATCH";
        return "UNSUPPORTED";
    }
    public static Class<?> queryType(String kind) {
        return switch (kind) {
            case "PORTFOLIO" -> ProductionPortfolioChoice.Query.class;
            case "BATCH" -> BatchProductionPlanning.Query.class;
            default -> throw new IllegalArgumentException("unsupported production evidence kind");
        };
    }
    public static Class<?> resultType(String kind) {
        return switch (kind) {
            case "PORTFOLIO" -> ProductionPortfolioChoice.Result.class;
            case "BATCH" -> BatchProductionPlanning.JointResult.class;
            default -> throw new IllegalArgumentException("unsupported production evidence kind");
        };
    }
    /** The selected witness only, never a losing peer or an incumbent buried inside its physical basis. */
    public static Set<String> selectedWitnessQueries(Object result) {
        if (result instanceof ProductionPortfolioChoice.Result portfolio && portfolio.commonWitness()
                && portfolio.selected() >= 0 && portfolio.selected() < portfolio.alternatives().size()) {
            var selected = portfolio.alternatives().get(portfolio.selected());
            return selected.feasible() ? selected.allocation().query().map(Set::of).orElse(Set.of()) : Set.of();
        }
        if (result instanceof BatchProductionPlanning.JointResult batch) return Set.of(batch.query());
        return Set.of();
    }
    /** Useful for isolated, explicitly supplied counterfactuals; never registers a game intention. */
    public static Object portfolioInput(ProductionPortfolioChoice.Alternative input, Map<String, Long> values) {
        return new ProductionPortfolioChoice.Query(List.of(input), values);
    }
    /** Dated roots of the actual captured comparison, before portfolio trials. */
    public static List<ProductionChainAllocation.Request> requests(ProductionPortfolioChoice.Alternative alternative) {
        return List.copyOf(alternative.production().requests);
    }
    public record Replay(Object result, boolean complete, int steps, String nextPhase) { }
    /** Stop at the captured trial boundary, including a first useful prefix before final refinement. */
    public static Replay replay(Object query, int workLimit, int steps) {
        if (workLimit < 0 || workLimit > BatchProductionPlanning.WORK_LIMIT || steps < 1 || steps > 4096)
            throw new IllegalArgumentException("invalid finite replay boundary");
        if (query instanceof BatchProductionPlanning.Query batch) {
            var calculation = new BatchProductionPlanning.Search(batch, workLimit);
            int advanced = 0;
            while (advanced < steps && !calculation.complete()) { calculation.advance(); advanced++; }
            var result = calculation.complete() ? calculation.result() : calculation.checkpoint().orElse(null);
            return new Replay(result, calculation.complete(), advanced, calculation.nextPhase());
        }
        if (query instanceof ProductionPortfolioChoice.Query portfolio) {
            var calculation = new BatchPortfolioPlanning(portfolio, workLimit);
            int advanced = 0;
            while (advanced < steps && !calculation.complete()) { calculation.advance(); advanced++; }
            var result = calculation.complete() ? calculation.result() : calculation.checkpoint().orElse(null);
            return new Replay(result, calculation.complete(), advanced, calculation.nextPhase());
        }
        throw new IllegalArgumentException("unsupported production evidence object");
    }
}
