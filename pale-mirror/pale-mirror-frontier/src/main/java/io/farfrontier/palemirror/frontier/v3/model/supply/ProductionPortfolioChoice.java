package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Advisory improvement or choice of captured, individually feasible physical programmes.
 * Cash is a forecast, service values are finite policy, and no stock is granted. */
public final class ProductionPortfolioChoice {
    private ProductionPortfolioChoice() { }
    /** A restored concurrent unit and its wear describe the same service;
     * take the larger finite value, rather than paying for it twice. */
    public record ServiceValue(long wearValue, Map<String, Long> restoredUnits) {
        public ServiceValue {
            restoredUnits = Map.copyOf(restoredUnits);
            if (wearValue < 0 || restoredUnits.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("negative restored service");
        }
        public long value(Map<String, Long> values) {
            long units = 0;
            for (var restored : restoredUnits.entrySet()) units = Math.addExact(units,
                    Math.multiplyExact(restored.getValue(), values.getOrDefault(restored.getKey(), 0L)));
            return Math.max(wearValue, units);
        }
    }
    public record Alternative(ProductionChainAllocation.PortfolioProblem production,
            Map<String, Long> serviceCredits, Map<String, Long> serviceLimits, long cash,
            Map<String, Long> essentialServices, List<ProductionServiceDemand> serviceDemands, long capabilityCredit, long continuityCredit,
            Map<String, ProductionRequirement> earlyServices, Map<String, Long> earlyCredits, ReserveSteps reserves) {
        public Alternative(ProductionChainAllocation.PortfolioProblem production, Map<String, Long> serviceCredits, Map<String, Long> serviceLimits,
                long cash, Map<String, Long> essentialServices, List<ProductionServiceDemand> serviceDemands, long capabilityCredit, long continuityCredit,
                Map<String, ProductionRequirement> earlyServices, Map<String, Long> earlyCredits) {
            this(production, serviceCredits, serviceLimits, cash, essentialServices, serviceDemands, capabilityCredit, continuityCredit, earlyServices, earlyCredits, ReserveSteps.NONE);
        }
        public Alternative(ProductionChainAllocation.PortfolioProblem production, Map<String, Long> serviceCredits, Map<String, Long> serviceLimits,
                long cash, Map<String, Long> essentialServices, List<ProductionServiceDemand> serviceDemands, long capabilityCredit, long continuityCredit) {
            this(production, serviceCredits, serviceLimits, cash, essentialServices, serviceDemands, capabilityCredit, continuityCredit, Map.of(), Map.of());
        }
        public Alternative(ProductionChainAllocation.PortfolioProblem production, Map<String, Long> serviceCredits,
                Map<String, Long> serviceLimits, long cash, Map<String, Long> essentialServices, List<ProductionServiceDemand> serviceDemands) {
            this(production, serviceCredits, serviceLimits, cash, essentialServices, serviceDemands, 0, 0);
        }
        public Alternative(ProductionChainAllocation.PortfolioProblem production,
                Map<String, Long> serviceCredits, Map<String, Long> serviceLimits, long cash) {
            this(production, serviceCredits, serviceLimits, cash, Map.of(), List.of());
        }
        public Alternative {
            if (capabilityCredit < 0 || continuityCredit < 0) throw new IllegalArgumentException("negative capability service credit");
            serviceDemands = List.copyOf(serviceDemands);
            var separatelyCredited = Set.copyOf(serviceLimits.keySet());
            if (serviceDemands.stream().map(ProductionServiceDemand::key).distinct().count() != serviceDemands.size()
                    || serviceDemands.stream().anyMatch(demand -> demand.optionLimits().keySet().stream().anyMatch(separatelyCredited::contains)))
                throw new IllegalArgumentException("duplicate household service credit");
            earlyServices = Map.copyOf(earlyServices); earlyCredits = Map.copyOf(earlyCredits);
            if (!serviceLimits.keySet().containsAll(earlyServices.keySet()) || !earlyServices.keySet().containsAll(earlyCredits.keySet())
                    || earlyCredits.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid dated consumer service");
            for (var criterion : earlyServices.entrySet()) if (criterion.getValue().quantity() > serviceLimits.get(criterion.getKey()))
                throw new IllegalArgumentException("dated service exceeds consumer total");
            essentialServices = Map.copyOf(essentialServices);
            if (!serviceLimits.keySet().containsAll(essentialServices.keySet()) || essentialServices.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("invalid essential service");
            Objects.requireNonNull(reserves);
            Objects.requireNonNull(production); serviceCredits = Map.copyOf(serviceCredits); serviceLimits = Map.copyOf(serviceLimits);
            if (serviceCredits.values().stream().anyMatch(value -> value < 0) || serviceLimits.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("negative household service");
        }
        public long value(String item, Map<String, Long> values) {
            return values.getOrDefault(item, 0L);
        }
        public Alternative withIncumbent(ProductionChainAllocation.JointSelection selected) {
            return new Alternative(production.withIncumbent(selected), serviceCredits, serviceLimits, cash, essentialServices, serviceDemands, capabilityCredit, continuityCredit, earlyServices, earlyCredits, reserves);
        }
        private long commodityService(Map<String, Long> quantities, Map<String, Long> values) {
            long result = 0;
            for (var limit : serviceLimits.entrySet()) {
                long quantity = Math.min(limit.getValue(), Math.addExact(quantities.getOrDefault(limit.getKey(), 0L), serviceCredits.getOrDefault(limit.getKey(), 0L)));
                result = Math.addExact(result, Math.multiplyExact(quantity, value(limit.getKey(), values)));
            }
            return result;
        }
        public long service(ProductionChainAllocation.JointSelection allocation, Map<String, Long> values) {
            long result = commodityService(allocation.quantities(), values);
            for (var demand : serviceDemands) result = Math.addExact(result,
                    demand.value(allocation.serviceAssignments().getOrDefault(demand.key(), Map.of()), values));
            return result;
        }
        public long useExpense(ProductionChainAllocation.JointSelection allocation) {
            long expense = 0;
            for (var demand : serviceDemands) expense = Math.addExact(expense,
                    demand.useExpense(allocation.serviceAssignments().getOrDefault(demand.key(), Map.of())));
            return expense;
        }
        public long capabilityService(ProductionChainAllocation.JointSelection allocation) {
            long result = capabilityCredit;
            for (var demand : serviceDemands) for (var metric : demand.metrics()) if (metric.minimum() == ProductionServiceDemand.Minimum.AVAILABILITY)
                result = Math.addExact(result, metric.coverage(allocation.serviceAssignments().getOrDefault(demand.key(), Map.of())));
            return result;
        }
        public long maximumCapability() {
            long result = capabilityCredit;
            for (var demand : serviceDemands) for (var metric : demand.metrics()) if (metric.minimum() == ProductionServiceDemand.Minimum.AVAILABILITY) result = Math.addExact(result, metric.maximum());
            return result;
        }
        public long continuityService(ProductionChainAllocation.JointSelection allocation) {
            long result = continuityCredit;
            for (var demand : serviceDemands) for (var metric : demand.metrics()) if (metric.minimum() == ProductionServiceDemand.Minimum.CONTINUITY)
                result = Math.addExact(result, metric.coverage(allocation.serviceAssignments().getOrDefault(demand.key(), Map.of())));
            return result;
        }
        public long maximumContinuity() {
            long result = continuityCredit;
            for (var demand : serviceDemands) for (var metric : demand.metrics()) if (metric.minimum() == ProductionServiceDemand.Minimum.CONTINUITY)
                result = Math.addExact(result, metric.maximum());
            return result;
        }
        public Map<String, Long> earlyCoverage(ProductionChainAllocation.JointSelection allocation) {
            var result = new TreeMap<String, Long>();
            earlyServices.forEach((item, required) -> result.put(item, Math.min(required.quantity(), Math.addExact(
                    earlyCredits.getOrDefault(item, 0L), allocation.nearTerm().getOrDefault(item, 0L)))));
            return Map.copyOf(result);
        }
        public long reserveService(Map<String, Long> quantities) {
            if (reserves.isEmpty()) return 0;
            var levels = new TreeMap<>(serviceCredits);
            quantities.forEach((item, quantity) -> levels.merge(item, quantity, Math::addExact));
            return reserves.service(levels);
        }
        public long maximumEarly() { return earlyServices.values().stream().mapToLong(ProductionRequirement::quantity).reduce(0L, Math::addExact); }
        /** Household allocation only: loading/export roots are not service.
         * Targets name service at this frame's horizon, not a guarantee of earlier delivery. */
        public Map<String, Long> essentialCoverage(Map<String, Long> quantities) {
            var result = new TreeMap<String, Long>();
            essentialServices.forEach((item, maximum) -> result.put(item, Math.min(maximum, Math.min(serviceLimits.get(item),
                    Math.addExact(quantities.getOrDefault(item, 0L), serviceCredits.getOrDefault(item, 0L))))));
            return Map.copyOf(result);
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
    public enum Feasibility { FEASIBLE, INFEASIBLE, UNKNOWN }
    public record Evaluation(Optional<ProductionChainAllocation.JointSelection> witness, Feasibility feasibility,
            long service, long cash, long expenditure, long useExpense, long purchaseExpense, long score, long capabilityService, long continuityService,
            Map<String, MaterialBalance> materials, Map<String, Long> essentialTargets, Map<String, Long> essentialCoverage, Map<String, Long> earlyCoverage, long reserveService) {
        public Evaluation(ProductionChainAllocation.JointSelection allocation, long service, long cash, long expenditure, long useExpense, long purchaseExpense,
                long score, long capabilityService, long continuityService, Map<String, MaterialBalance> materials,
                Map<String, Long> essentialTargets, Map<String, Long> essentialCoverage) {
            this(allocation, service, cash, expenditure, useExpense, purchaseExpense, score, capabilityService, continuityService, materials, essentialTargets, essentialCoverage, Map.of());
        }
        public Evaluation(ProductionChainAllocation.JointSelection allocation, long service, long cash, long expenditure, long useExpense, long purchaseExpense,
                long score, long capabilityService, long continuityService, Map<String, MaterialBalance> materials,
                Map<String, Long> essentialTargets, Map<String, Long> essentialCoverage, Map<String, Long> earlyCoverage) {
            this(allocation, service, cash, expenditure, useExpense, purchaseExpense, score, capabilityService, continuityService,
                    materials, essentialTargets, essentialCoverage, earlyCoverage, 0);
        }
        public Evaluation(ProductionChainAllocation.JointSelection allocation, long service, long cash, long expenditure, long useExpense, long purchaseExpense,
                long score, long capabilityService, long continuityService, Map<String, MaterialBalance> materials,
                Map<String, Long> essentialTargets, Map<String, Long> essentialCoverage, Map<String, Long> earlyCoverage, long reserveService) {
            this(Optional.of(allocation), Feasibility.FEASIBLE, service, cash, expenditure, useExpense, purchaseExpense, score,
                    capabilityService, continuityService, materials, essentialTargets, essentialCoverage, earlyCoverage, reserveService);
        }
        public Evaluation {
            Objects.requireNonNull(witness); Objects.requireNonNull(feasibility);
            if (witness.isPresent() != (feasibility == Feasibility.FEASIBLE)) throw new IllegalArgumentException("feasibility differs from allocation witness");
            materials = Map.copyOf(materials); essentialTargets = Map.copyOf(essentialTargets); essentialCoverage = Map.copyOf(essentialCoverage); earlyCoverage = Map.copyOf(earlyCoverage);
        }
        public static Evaluation unavailable(Feasibility status, Map<String, Long> essentialTargets) {
            return new Evaluation(Optional.empty(), status, 0, 0, 0, 0, 0, 0, 0, 0, Map.of(), essentialTargets, Map.of(), Map.of(), 0);
        }
        public boolean feasible() { return witness.isPresent(); }
        public ProductionChainAllocation.JointSelection allocation() { return witness.orElseThrow(() -> new IllegalStateException("no feasible production witness: " + feasibility)); }
        /** Do not exchange an earlier protected good, or a complete good
         * over the same horizon, for a better aggregate in a recovery trial. */
        boolean protects(Evaluation prior) {
            if (!feasible()) return false;
            for (var entry : prior.earlyCoverage().entrySet())
                if (earlyCoverage.getOrDefault(entry.getKey(), 0L) < entry.getValue()) return false;
            for (var entry : prior.essentialCoverage().entrySet())
                if (essentialCoverage.getOrDefault(entry.getKey(), 0L) < entry.getValue()) return false;
            return true;
        }
        public long earlyService() { return earlyCoverage.values().stream().reduce(0L, Math::addExact); }
        public long essentialService() { return essentialCoverage.values().stream().reduce(0L, Math::addExact); }
    }
    /** The same order governs checked candidates, refinements and actual adoption. */
    enum Distinction { FEASIBILITY, EARLY, ESSENTIAL, CAPABILITY, CONTINUITY, RESERVES, SCORE, TIE }

    static Distinction distinction(Evaluation first, Evaluation second) {
        if (first.feasible() != second.feasible()) return Distinction.FEASIBILITY;
        if (!first.feasible()) return Distinction.TIE;
        if (first.earlyService() != second.earlyService()) return Distinction.EARLY;
        if (first.essentialService() != second.essentialService()) return Distinction.ESSENTIAL;
        if (first.capabilityService() != second.capabilityService()) return Distinction.CAPABILITY;
        if (first.continuityService() != second.continuityService()) return Distinction.CONTINUITY;
        if (first.reserveService() != second.reserveService()) return Distinction.RESERVES;
        return first.score() != second.score() ? Distinction.SCORE : Distinction.TIE;
    }

    public static int compare(Evaluation first, Evaluation second) {
        return switch (distinction(first, second)) {
            case FEASIBILITY -> Boolean.compare(first.feasible(), second.feasible());
            case EARLY -> Long.compare(first.earlyService(), second.earlyService());
            case ESSENTIAL -> Long.compare(first.essentialService(), second.essentialService());
            case CAPABILITY -> Long.compare(first.capabilityService(), second.capabilityService());
            case CONTINUITY -> Long.compare(first.continuityService(), second.continuityService());
            case RESERVES -> Long.compare(first.reserveService(), second.reserveService());
            case SCORE -> Long.compare(first.score(), second.score());
            case TIE -> 0;
        };
    }
    /** Whether a replacement repays abandoning work already under way. The
     * criteria keep their order, but a difference inside the switching margin
     * is noise of a moving stock, not a reason to discard gathered inputs. */
    public static boolean worthSwitching(Evaluation continued, Evaluation replacement, int marginPermille) {
        if (marginPermille < 0 || marginPermille >= 1000) throw new IllegalArgumentException("invalid switching margin");
        if (!continued.feasible() || !replacement.feasible()) return replacement.feasible();
        long[][] criteria = {{continued.earlyService(), replacement.earlyService()}, {continued.essentialService(), replacement.essentialService()},
                {continued.capabilityService(), replacement.capabilityService()}, {continued.continuityService(), replacement.continuityService()},
                {continued.reserveService(), replacement.reserveService()}, {continued.score(), replacement.score()}};
        for (var pair : criteria) {
            var margin = java.math.BigInteger.valueOf(Math.max(Math.abs(pair[0]), Math.abs(pair[1]))).multiply(java.math.BigInteger.valueOf(marginPermille));
            var gain = java.math.BigInteger.valueOf(pair[1]).subtract(java.math.BigInteger.valueOf(pair[0])).multiply(java.math.BigInteger.valueOf(1000));
            if (gain.abs().compareTo(margin) > 0) return gain.signum() > 0;
        }
        return false;
    }
    /** commonWitness means a selected feasible programme over the same frozen
     * values. An unresolved peer is not a proven refusal; the assessment describes a finite local comparison.
     * Unavailable alternatives carry no allocation that an executor can project. */
    public enum Assessment { CHECKED_OPTIONS, WORK_LIMIT, NO_WITNESS }
    public record Result(int selected, List<Evaluation> alternatives, boolean commonWitness, Assessment assessment, String query) {
        public Result { alternatives = List.copyOf(alternatives); }
    }
    record Query(List<Alternative> alternatives, Map<String, Long> values, ProductionSearchReview.Focus focus) implements ProductionPlanningContinuation.Query<Result> {
        Query(List<Alternative> alternatives, Map<String, Long> values) {
            this(alternatives, values, ProductionPlanningContinuation.focus());
        }
        Query {
            alternatives = List.copyOf(alternatives); values = Map.copyOf(values);
            if (alternatives.isEmpty() || alternatives.size() > 2) throw new IllegalArgumentException("one programme or two alternatives required");
            if (alternatives.size() == 2 && !alternatives.get(0).essentialServices().equals(alternatives.get(1).essentialServices()))
                throw new IllegalArgumentException("alternatives have different essential service targets");
            if (alternatives.size() == 2 && !alternatives.get(0).reserves().equals(alternatives.get(1).reserves()))
                throw new IllegalArgumentException("alternatives have different reserves");
            if (alternatives.size() == 2 && !alternatives.get(0).earlyServices().equals(alternatives.get(1).earlyServices()))
                throw new IllegalArgumentException("alternatives have different dated service targets");
        }
        @Override public String label() { return alternatives.size() == 1 ? "portfolio-baseline" : "portfolio-choice"; }
    }
    /** Improve one feasible programme without pretending that an identical
     * duplicate is a competing trip whose rejection needs further proof.
     * A bounded witness remains usable without a global optimality claim. */
    public static Result optimize(Alternative programme, Map<String, Long> values) {
        if (values.isEmpty() || values.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid finite service values");
        var query = new Query(List.of(programme), values);
        return ProductionPlanningContinuation.evaluate(query, () -> new BatchPortfolioPlanning(query));
    }
    /** Publish a labour-valid, value-qualified local witness while value,
     * dates or larger event models refine it. The caller still owns admission;
     * this is not a trade choice or an essential-only candidate. */
    public static Result optimize(Alternative programme, Map<String, Long> values,
            java.util.function.Consumer<? super Result> checkpoint) {
        Objects.requireNonNull(checkpoint);
        if (values.isEmpty() || values.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid finite service values");
        var query = new Query(List.of(programme), values);
        return ProductionPlanningContinuation.evaluate(query, () -> new BatchPortfolioPlanning(query), checkpoint);
    }
    public static Result choose(Alternative withoutTrip, Alternative withTrip, Map<String, Long> values) {
        if (values.isEmpty() || values.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid finite service values");
        var query = new Query(List.of(withoutTrip, withTrip), values);
        return ProductionPlanningContinuation.evaluate(query, () -> new BatchPortfolioPlanning(query));
    }
}
