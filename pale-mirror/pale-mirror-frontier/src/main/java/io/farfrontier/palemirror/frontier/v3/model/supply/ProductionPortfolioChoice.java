package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Advisory improvement or choice of captured, individually feasible physical programmes.
 * Cash is a forecast, service values are finite policy, and no stock is granted. */
public final class ProductionPortfolioChoice {
    private ProductionPortfolioChoice() { }
    public record Alternative(ProductionChainAllocation.PortfolioProblem production,
            Map<String, Long> serviceCredits, Map<String, Long> serviceLimits, long cash) {
        public Alternative {
            Objects.requireNonNull(production); serviceCredits = Map.copyOf(serviceCredits); serviceLimits = Map.copyOf(serviceLimits);
            if (serviceCredits.values().stream().anyMatch(value -> value < 0) || serviceLimits.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("negative household service");
        }
        public long service(Map<String, Long> quantities, Map<String, Long> values) {
            long result = 0;
            for (var limit : serviceLimits.entrySet()) {
                long quantity = Math.min(limit.getValue(), Math.addExact(quantities.getOrDefault(limit.getKey(), 0L), serviceCredits.getOrDefault(limit.getKey(), 0L)));
                result = Math.addExact(result, Math.multiplyExact(quantity, values.getOrDefault(limit.getKey(), 0L)));
            }
            return result;
        }
    }
    /** Consumer allocation includes loading/export/household roots; it is not
     * a claim that every issued item has already been eaten or destroyed. */
    public record MaterialBalance(long owned, long purchased, long produced, long productionUse, long consumerAllocation, long remainder) {
        public MaterialBalance {
            if (owned < 0 || purchased < 0 || produced < 0 || productionUse < 0 || consumerAllocation < 0 || remainder < 0
                    || Math.addExact(owned, Math.addExact(purchased, produced)) != Math.addExact(productionUse, Math.addExact(consumerAllocation, remainder)))
                throw new IllegalArgumentException("unbalanced portfolio material");
        }
    }
    public record Evaluation(ProductionChainAllocation.JointSelection allocation, long service, long cash, long expenditure, long score,
            Map<String, MaterialBalance> materials) {
        public Evaluation { materials = Map.copyOf(materials); }
    }
    /** commonWitness=false retains the domestic incumbent without proving a
     * rejection or projecting independently obtained alternative witnesses. */
    public record Result(int selected, List<Evaluation> alternatives, boolean commonWitness, boolean optimal, Optional<Double> scoreUpperBound, String query) {
        public Result { alternatives = List.copyOf(alternatives); }
    }
    record Query(List<Alternative> alternatives, Map<String, Long> values) implements ProductionPlanningContinuation.Query<Result> {
        Query {
            alternatives = List.copyOf(alternatives); values = Map.copyOf(values);
            if (alternatives.isEmpty() || alternatives.size() > 2) throw new IllegalArgumentException("one programme or two alternatives required");
        }
        @Override public String label() { return alternatives.size() == 1 ? "portfolio-baseline" : "portfolio-choice"; }
    }
    /** Improve one feasible programme without pretending that an identical
     * duplicate is a competing trip whose rejection needs further proof.
     * A bounded witness remains usable with optimal=false. */
    public static Result optimize(Alternative programme, Map<String, Long> values) {
        if (values.isEmpty() || values.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid finite service values");
        var query = new Query(List.of(programme), values);
        return ProductionPlanningContinuation.evaluate(query, () -> new CpSatProductionPlanning.PortfolioCalculation(query));
    }
    public static Result choose(Alternative withoutTrip, Alternative withTrip, Map<String, Long> values) {
        if (values.isEmpty() || values.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid finite service values");
        var query = new Query(List.of(withoutTrip, withTrip), values);
        return ProductionPlanningContinuation.evaluate(query, () -> new CpSatProductionPlanning.PortfolioCalculation(query));
    }
}
