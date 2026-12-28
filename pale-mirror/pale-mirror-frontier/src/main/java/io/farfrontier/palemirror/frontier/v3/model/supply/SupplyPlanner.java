package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlan;
import java.util.*;

/** Pure supply advice. No jobs, physical endpoints, reservations or inventory authority. */
public final class SupplyPlanner {
    private final Set<String> stationHours;

    public SupplyPlanner() { stationHours = Set.of(); }

    /** The owner identifies which scoped jobs may use the extended window.
     * A bare pair of inconsistent capacities cannot grant extra time. */
    public SupplyPlanner(Map<String, ProductionChainAllocation.ProcessStock> workplaces) {
        stationHours = Set.copyOf(workplaces.keySet());
    }
    public enum Reason { STOCK_REPLENISHMENT, CONSUMPTION_DEADLINE, PRODUCTION_INPUT, PRODUCTION_FUEL, CRITICAL_PRODUCTION_DEADLINE, UNSECURED_PRODUCTION, ECONOMIC_PURCHASE }
    /** Quantity already included in Stock.incoming, with an owner-supplied relative planning ETA. */
    public record Arrival(long quantity, long afterTicks) {
        public Arrival {
            if (quantity < 1 || afterTicks < 0) throw new IllegalArgumentException("invalid incoming delivery timing");
        }
    }
    public record Stock(long available, long incoming, long promisedProduction, long target,
                        long protectedMinimum, long consumptionUnits, long consumptionPeriodTicks,
                        SupplyPolicy policy, List<Arrival> arrivals, OptionalLong plannedReorderPoint,
                        Optional<ProductionRequirement> requiredInput) {
        public Stock(long available, long incoming, long promisedProduction, long target,
                     long protectedMinimum, long consumptionUnits, long consumptionPeriodTicks,
                     SupplyPolicy policy, List<Arrival> arrivals, OptionalLong plannedReorderPoint) {
            this(available, incoming, promisedProduction, target, protectedMinimum, consumptionUnits,
                    consumptionPeriodTicks, policy, arrivals, plannedReorderPoint, Optional.empty());
        }
        public Stock(long available, long incoming, long promisedProduction, long target,
                     long protectedMinimum, long consumptionUnits, long consumptionPeriodTicks, SupplyPolicy policy, List<Arrival> arrivals) {
            this(available, incoming, promisedProduction, target, protectedMinimum, consumptionUnits, consumptionPeriodTicks, policy, arrivals, OptionalLong.empty());
        }
        public Stock(long available, long incoming, long promisedProduction, long target,
                     long protectedMinimum, long consumptionUnits, long consumptionPeriodTicks, SupplyPolicy policy) {
            this(available, incoming, promisedProduction, target, protectedMinimum, consumptionUnits, consumptionPeriodTicks, policy, List.of());
        }
        public Stock {
            Objects.requireNonNull(policy);
            Objects.requireNonNull(plannedReorderPoint);
            Objects.requireNonNull(requiredInput);
            arrivals = List.copyOf(arrivals);
            if (available < 0 || incoming < 0 || promisedProduction < 0 || target < 0
                    || protectedMinimum < 0 || consumptionUnits < 0 || consumptionPeriodTicks < 1 || plannedReorderPoint.orElse(0) < 0
                    || arrivals.size() > 1024 || arrivals.stream().mapToLong(Arrival::quantity).reduce(0, Math::addExact) > incoming)
                throw new IllegalArgumentException("invalid supply stock facts");
        }
        public long covered() { return Math.addExact(available, Math.addExact(incoming, promisedProduction)); }
        /** Unknown-time promises may reduce reserve replenishment, not a dated shortage. */
        public long coveredBy(long afterTicks) {
            return Math.addExact(available, arrivals.stream().filter(a -> a.afterTicks() <= afterTicks)
                    .mapToLong(Arrival::quantity).reduce(0L, Math::addExact));
        }
        public long deadline() {
            return consumptionUnits == 0 ? Long.MAX_VALUE
                    : Math.multiplyExact(available, consumptionPeriodTicks) / consumptionUnits;
        }
        public long reorderPoint() {
            if (plannedReorderPoint.isPresent()) return Math.max(protectedMinimum, plannedReorderPoint.getAsLong());
            long travelUse = Math.ceilDiv(Math.multiplyExact(consumptionUnits, policy.leadTicks()), consumptionPeriodTicks);
            return Math.max(protectedMinimum, Math.max(travelUse,
                    Math.multiplyExact(target, policy.reorderPermille()) / 1000));
        }
    }
    /** Cumulative recipes available after a bounded biological/production phase. */
    public record OutputRelease(long afterTicks, int recipes) {
        public OutputRelease {
            if (afterTicks < 0 || recipes < 1) throw new IllegalArgumentException("invalid production release");
        }
    }
    /** Capacity owner supplies feasible recipes and conservative timing, not an executor. */
    public record Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                          long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks,
                          long firstOutputDelayTicks, long operationTicks, int maximumBatches, long labourTicksPerOperation,
                          Map<String, Long> labourCapacity, int recipesPerOperation, List<OutputRelease> releases,
                          Optional<FiniteProductionCapacity> finite, List<FiniteProductionCapacity.Limit> labourLimits,
                          List<LabourScope> labourScopes) {
        /** Planner lookups hash whole captured problems thousands of times in one review. Ids are unique within a problem,
         * so the short facts tell processes apart; equality still compares everything. */
        @Override public int hashCode() {
            int hash = id.hashCode();
            hash = 31 * hash + Long.hashCode(availableFuelTicks);
            hash = 31 * hash + Long.hashCode(firstOutputDelayTicks);
            return 31 * hash + maximumBatches;
        }
        public record LabourScope(Set<String> workers, List<FiniteProductionCapacity.Limit> cumulative) {
            public LabourScope {
                workers = Set.copyOf(workers); cumulative = List.copyOf(cumulative);
                if (workers.isEmpty() || cumulative.isEmpty() || cumulative.size() > 4096)
                    throw new IllegalArgumentException("invalid scoped production labour");
            }
            long work(long recipes) { return FiniteProductionCapacity.required(cumulative, recipes); }
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long operationTicks, int maximumBatches, long labourTicksPerOperation,
                Map<String, Long> labourCapacity, int recipesPerOperation, List<OutputRelease> releases,
                Optional<FiniteProductionCapacity> finite, List<FiniteProductionCapacity.Limit> labourLimits) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    operationTicks, maximumBatches, labourTicksPerOperation, labourCapacity, recipesPerOperation, releases,
                    finite, labourLimits, List.of());
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long operationTicks, int maximumBatches, long labourTicksPerOperation,
                Map<String, Long> labourCapacity, int recipesPerOperation, List<OutputRelease> releases,
                Optional<FiniteProductionCapacity> finite) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    operationTicks, maximumBatches, labourTicksPerOperation, labourCapacity, recipesPerOperation, releases, finite, List.of());
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long operationTicks, int maximumBatches, long labourTicksPerOperation,
                Map<String, Long> labourCapacity, int recipesPerOperation, List<OutputRelease> releases) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    operationTicks, maximumBatches, labourTicksPerOperation, labourCapacity, recipesPerOperation, releases, Optional.empty());
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long operationTicks, int maximumBatches, long labourTicksPerOperation,
                Map<String, Long> labourCapacity, int recipesPerOperation) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    operationTicks, maximumBatches, labourTicksPerOperation, labourCapacity, recipesPerOperation, List.of());
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long batchTicks, int maximumBatches, long labourTicksPerBatch, Map<String, Long> labourCapacity) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    batchTicks, maximumBatches, labourTicksPerBatch, labourCapacity, 1);
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long batchTicks, int maximumBatches, long labourTicksPerBatch) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks, firstOutputDelayTicks,
                    batchTicks, maximumBatches, labourTicksPerBatch, Map.of());
        }
        public Process(String id, String product, int outputPerBatch, Map<String, Integer> inputs,
                long burnTicksPerBatch, Map<String, Long> fuels, long availableFuelTicks, long firstOutputDelayTicks,
                long batchTicks, int maximumBatches) {
            this(id, product, outputPerBatch, inputs, burnTicksPerBatch, fuels, availableFuelTicks,
                    firstOutputDelayTicks, batchTicks, maximumBatches, 0);
        }
        public Process {
            Objects.requireNonNull(id); Objects.requireNonNull(product);
            inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels);
            labourCapacity = Map.copyOf(labourCapacity);
            releases = List.copyOf(releases); Objects.requireNonNull(finite); labourLimits = List.copyOf(labourLimits);
            // Earlier retained choice packets predate labour scopes.
            labourScopes = labourScopes == null ? List.of() : List.copyOf(labourScopes);
            if (!labourScopes.isEmpty()) {
                var scopedWorkers = new HashSet<String>();
                for (var scope : labourScopes) {
                    if (scope.cumulative().size() != labourLimits.size())
                        throw new IllegalArgumentException("scoped labour must follow the same output prefixes");
                    for (String worker : scope.workers()) if (!scopedWorkers.add(worker))
                        throw new IllegalArgumentException("scoped production labour overlaps workers");
                    for (int i = 0; i < labourLimits.size(); i++) {
                        var limit = scope.cumulative().get(i);
                        if (limit.recipes() != labourLimits.get(i).recipes() || i > 0 && limit.units() < scope.cumulative().get(i - 1).units())
                            throw new IllegalArgumentException("scoped production labour went backwards");
                    }
                }
                if (!scopedWorkers.equals(labourCapacity.keySet()))
                    throw new IllegalArgumentException("scoped production labour lost eligible workers");
                for (int i = 0; i < labourLimits.size(); i++) {
                    long total = 0;
                    for (var scope : labourScopes) total = Math.addExact(total, scope.cumulative().get(i).units());
                    if (total != labourLimits.get(i).units()) throw new IllegalArgumentException("scoped production labour lost work");
                }
            }
            // An admitted finite prefix may already have paid its cutting work.
            if (labourLimits.size() > 4096 || !labourLimits.isEmpty()
                    && (labourLimits.getLast().recipes() != maximumBatches || labourLimits.getFirst().units() < 0))
                throw new IllegalArgumentException("inconsistent cumulative production labour");
            for (int i = 1; i < labourLimits.size(); i++)
                if (labourLimits.get(i).recipes() <= labourLimits.get(i - 1).recipes()
                        || labourLimits.get(i).units() < labourLimits.get(i - 1).units())
                    throw new IllegalArgumentException("cumulative production labour went backwards");
            if (finite.isPresent() && finite.orElseThrow().maximumRecipes() != maximumBatches)
                throw new IllegalArgumentException("finite capacity lost its process extent");
            if (id.isBlank() || product.isBlank() || outputPerBatch < 1 || recipesPerOperation < 1
                    || inputs.entrySet().stream().anyMatch(e -> e.getKey().isBlank() || e.getValue() < 1)
                    || burnTicksPerBatch < 0 || availableFuelTicks < 0 || firstOutputDelayTicks < 0
                    || operationTicks < 1 || maximumBatches < 1 || labourTicksPerOperation < 0
                    || labourCapacity.size() > 256 || labourCapacity.entrySet().stream().anyMatch(e -> e.getKey().isBlank() || e.getValue() < 0)
                    || !labourCapacity.isEmpty() && labourTicksPerOperation == 0 && labourLimits.isEmpty()
                    || fuels.entrySet().stream().anyMatch(e -> e.getKey().isBlank() || e.getValue() < 1)
                    || burnTicksPerBatch > 0 && fuels.isEmpty())
                throw new IllegalArgumentException("invalid supplied production capacity");
            if (releases.size() > 4096 || !releases.isEmpty()
                    && (releases.getFirst().afterTicks() != firstOutputDelayTicks
                        || releases.getLast().recipes() != maximumBatches))
                throw new IllegalArgumentException("inconsistent dated production capacity");
            for (int i = 1; i < releases.size(); i++)
                if (releases.get(i).afterTicks() <= releases.get(i - 1).afterTicks()
                        || releases.get(i).recipes() <= releases.get(i - 1).recipes())
                    throw new IllegalArgumentException("production releases must increase");
        }
        /** Inputs/output are per recipe; occupied processing/labour are per executable operation. */
        public long labourTicks(long recipes) {
            if (recipes < 0) throw new IllegalArgumentException("negative recipe count");
            if (!labourLimits.isEmpty()) return FiniteProductionCapacity.required(labourLimits, recipes);
            return Math.multiplyExact(Math.ceilDiv(recipes, recipesPerOperation), labourTicksPerOperation);
        }
        public long recipesForLabour(long ticks) {
            if (ticks < 0) throw new IllegalArgumentException("negative available labour");
            if (!labourLimits.isEmpty()) {
                long low = 0, high = maximumBatches;
                while (low < high) {
                    long middle = low + Math.ceilDiv(high - low, 2);
                    if (labourTicks(middle) <= ticks) low = middle; else high = middle - 1;
                }
                return low;
            }
            return labourTicksPerOperation == 0 ? maximumBatches : Math.min(maximumBatches,
                    Math.multiplyExact(ticks / labourTicksPerOperation, recipesPerOperation));
        }
        public long completionTicks(long recipes) {
            if (recipes < 1) throw new IllegalArgumentException("empty processing forecast");
            if (!releases.isEmpty()) return releases.stream().filter(release -> release.recipes() >= recipes)
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("production exceeds dated capacity")).afterTicks();
            return Math.addExact(firstOutputDelayTicks, Math.multiplyExact(Math.ceilDiv(recipes, recipesPerOperation) - 1, operationTicks));
        }
        public long recipesAvailableBy(long afterTicks) {
            if (afterTicks < firstOutputDelayTicks) return 0;
            if (!releases.isEmpty()) return releases.stream().filter(release -> release.afterTicks() <= afterTicks)
                    .mapToLong(OutputRelease::recipes).max().orElse(0);
            long additionalOperations = (afterTicks - firstOutputDelayTicks) / operationTicks;
            // Cap before adding or multiplying: an unbounded outlook still has
            // this source's finite capacity, even with immediate unit operations.
            if (additionalOperations >= Math.ceilDiv(maximumBatches, recipesPerOperation) - 1L) return maximumBatches;
            return Math.multiplyExact(recipesPerOperation, additionalOperations + 1);
        }
    }
    public record Demand(long purchase, long production, long recoveryProduction, long protectedInput, long deadlineTicks,
                         Set<Reason> reasons, Optional<String> process, long urgentPurchase) {
        public Demand(long purchase, long production, long recoveryProduction, long protectedInput, long deadlineTicks,
                      Set<Reason> reasons, Optional<String> process) {
            this(purchase, production, recoveryProduction, protectedInput, deadlineTicks, reasons, process,
                    reasons.contains(Reason.CONSUMPTION_DEADLINE) || reasons.contains(Reason.CRITICAL_PRODUCTION_DEADLINE) ? purchase : 0);
        }
        public Demand(long purchase, long production, long protectedInput, long deadlineTicks,
                      Set<Reason> reasons, Optional<String> process) {
            this(purchase, production, 0, protectedInput, deadlineTicks, reasons, process);
        }
        public Demand {
            reasons = Set.copyOf(reasons); process = Objects.requireNonNull(process);
            if (purchase < 0 || production < 0 || recoveryProduction < 0 || protectedInput < 0 || deadlineTicks < 0
                    || urgentPurchase < 0 || urgentPurchase > purchase)
                throw new IllegalArgumentException("invalid supply demand");
        }
        /** Only the urgent part of a recurring consumption need expires at its
         * first deadline. Later deliveries can cover the outstanding replenishment
         * within the same plan, without counting as emergency coverage. */
        public long purchaseCapacityAt(long arrival, long horizon) {
            if (arrival > horizon) return 0;
            if (arrival <= deadlineTicks) return purchase;
            return recurringRemainder();
        }
        public long purchaseDeadline(long lot, long horizon) {
            return lot > 0 && lot <= recurringRemainder() ? horizon : Math.min(deadlineTicks, horizon);
        }
        private long recurringRemainder() {
            return reasons.contains(Reason.CONSUMPTION_DEADLINE) && reasons.contains(Reason.STOCK_REPLENISHMENT)
                    ? purchase - urgentPurchase : 0;
        }
        public boolean urgent(long leadTicks) {
            return urgentPurchase > 0 && (reasons.contains(Reason.CONSUMPTION_DEADLINE) || reasons.contains(Reason.CRITICAL_PRODUCTION_DEADLINE))
                    && deadlineTicks <= leadTicks;
        }
    }
    public record Plan(Map<String, Demand> demands, Map<String, SupplyReservePlanner.Target> reserves,
                       Map<String, Long> preferredPurchaseSpending,
                       Map<String, Long> preferredPurchaseQuantities, Map<String, Long> inputRequirements,
                       Optional<EconomicPlan> economy,
                       Map<String, Long> backedRecipes) {
        public Plan(Map<String, Demand> demands, Map<String, SupplyReservePlanner.Target> reserves,
                    Map<String, Long> preferredPurchaseSpending, Map<String, Long> preferredPurchaseQuantities,
                    Map<String, Long> inputRequirements, Optional<EconomicPlan> economy) {
            this(demands, reserves, preferredPurchaseSpending, preferredPurchaseQuantities, inputRequirements, economy, Map.of());
        }
        public Plan(Map<String, Demand> demands, Map<String, SupplyReservePlanner.Target> reserves,
                    Map<String, Long> preferredPurchaseSpending,
                    Optional<EconomicPlan> economy) {
            this(demands, reserves, preferredPurchaseSpending, Map.of(), Map.of(), economy);
        }
        public Plan(Map<String, Demand> demands, Map<String, SupplyReservePlanner.Target> reserves,
                    Map<String, Long> preferredPurchaseSpending) { this(demands, reserves, preferredPurchaseSpending, Optional.empty()); }
        public Plan(Map<String, Demand> demands, Map<String, SupplyReservePlanner.Target> reserves) { this(demands, reserves, Map.of()); }
        public Plan(Map<String, Demand> demands) { this(demands, Map.of()); }
        public Plan { demands = Map.copyOf(demands); reserves = Map.copyOf(reserves);
            backedRecipes = Map.copyOf(backedRecipes);
            if (backedRecipes.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("negative backed capacity");
            economy = Objects.requireNonNull(economy);
            preferredPurchaseQuantities = Map.copyOf(preferredPurchaseQuantities); inputRequirements = Map.copyOf(inputRequirements);
            if (!demands.keySet().containsAll(preferredPurchaseQuantities.keySet())
                    || !demands.keySet().containsAll(inputRequirements.keySet())
                    || preferredPurchaseQuantities.values().stream().anyMatch(value -> value < 0)
                    || inputRequirements.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("invalid selected source requirements");
            preferredPurchaseSpending = Map.copyOf(preferredPurchaseSpending);
            if (!demands.keySet().containsAll(preferredPurchaseSpending.keySet())
                    || preferredPurchaseSpending.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("invalid sourced spending plan");
            if (!reserves.isEmpty() && !reserves.keySet().equals(demands.keySet())) throw new IllegalArgumentException("incomplete reserve plan"); }
        public Plan withEconomy(EconomicPlan projection) {
            return new Plan(demands, reserves, preferredPurchaseSpending, preferredPurchaseQuantities, inputRequirements,
                    Optional.of(projection), backedRecipes);
        }
        public Demand require(String item) { return Objects.requireNonNull(demands.get(item), "undeclared demand " + item); }
    }
    /** Remaining unsecured dependency of already committed production. Not a second output promise. */
    public record Dependency(String product, String resource, long quantity, Reason reason) {
        public Dependency {
            Objects.requireNonNull(product); Objects.requireNonNull(resource); Objects.requireNonNull(reason);
            if (product.isBlank() || resource.isBlank() || product.equals(resource) || quantity < 1
                    || reason != Reason.PRODUCTION_INPUT && reason != Reason.PRODUCTION_FUEL)
                throw new IllegalArgumentException("invalid committed production dependency");
        }
    }
    public Plan plan(Map<String, Stock> facts, List<Process> capacities) {
        return plan(facts, capacities, List.of());
    }
    public Plan plan(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments) {
        return plan(facts, capacities, commitments, SourcingMarket.none());
    }
    /** One complete owner-declared restart; inputs remain a bundle, never independent promises. */
    public record Restart(String product, Map<String, Long> inputs) {
        public Restart {
            Objects.requireNonNull(product); inputs = Map.copyOf(inputs);
            if (product.isBlank() || inputs.isEmpty() || inputs.values().stream().anyMatch(q -> q < 1))
                throw new IllegalArgumentException("invalid production restart bundle");
        }
    }
    /** Ephemeral dependency advice from the same source-selection pass, never another durable plan. */
    public record Assessment(Plan plan, List<Restart> restarts, List<SourcingMarket.Selection> sourcingSelections,
            List<ProductionChainAllocation.PlannedProcess> processes) {
        public Assessment(Plan plan, List<Restart> restarts) { this(plan, restarts, List.of()); }
        public Assessment(Plan plan, List<Restart> restarts, List<SourcingMarket.Selection> sourcingSelections) {
            this(plan, restarts, sourcingSelections, List.of());
        }
        public Assessment { Objects.requireNonNull(plan); restarts = List.copyOf(restarts); sourcingSelections = List.copyOf(sourcingSelections); processes = List.copyOf(processes); }
    }
    /** Scoped variants share the selected recipe's total ceiling. Nonempty fuel
     * choices also bound unbacked recovery to that selected dependency branch. */
    public record ProcessLimit(String group, long batches, Set<String> recoveryFuels) {
        public ProcessLimit(String group, long batches) { this(group, batches, Set.of()); }
        public ProcessLimit {
            recoveryFuels = Set.copyOf(recoveryFuels);
            if (Objects.requireNonNull(group).isBlank() || batches < 0) throw new IllegalArgumentException("invalid selected process ceiling");
        }
    }
    public Plan plan(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments, SourcingMarket market) {
        return assess(facts, capacities, commitments, market).plan();
    }
    public Assessment assess(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments, SourcingMarket market) {
        return assess(facts, capacities, commitments, market, Map.of());
    }
    /** Direct uses are distinct from an inventory buffer: a recipe cannot spend
     * the same unit that the owner already needs for another selected service. */
    public Assessment assess(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
                             SourcingMarket market, Map<String, Long> directUses) {
        return assess(facts, capacities, commitments, directUses, market.allocate(), Map.of(), Map.of());
    }
    public Assessment assessScoped(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            SourcingMarket market, Map<String, ProductionChainAllocation.ProcessStock> local, Map<String, Long> directUses) {
        return assessScoped(facts, capacities, commitments, market, local, directUses, Map.of());
    }
    public Assessment assessScoped(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            SourcingMarket market, Map<String, ProductionChainAllocation.ProcessStock> local, Map<String, Long> directUses,
            Map<String, Long> unsecuredOutput) {
        return assess(facts, capacities, commitments, directUses, market.allocate(), local, unsecuredOutput);
    }
    public Assessment reconcileScoped(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            Plan selected, Map<String, Long> costs, Map<String, ProductionChainAllocation.ProcessStock> local, Map<String, Long> directUses,
            Map<String, Long> unsecuredOutput) {
        return assess(facts, capacities, commitments, directUses, SourcingMarket.retained(selected, costs), local, unsecuredOutput);
    }
    public Assessment reconcileScoped(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            Plan selected, Map<String, Long> costs, Map<String, ProductionChainAllocation.ProcessStock> local, Map<String, Long> directUses,
            Map<String, Long> unsecuredOutput, Map<String, ProcessLimit> limits) {
        return assess(facts, capacities, commitments, directUses, SourcingMarket.retained(selected, costs), local, unsecuredOutput, limits);
    }
    public Assessment reconcileScoped(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            Plan selected, Map<String, Long> costs, Map<String, ProductionChainAllocation.ProcessStock> local,
            Map<String, Long> directUses, Map<String, Long> unsecuredOutput, Map<String, ProcessLimit> limits,
            List<SourcingMarket.Selection> selectedSources) {
        return assess(facts, capacities, commitments, directUses, SourcingMarket.retained(selected, costs, selectedSources), local, unsecuredOutput, limits);
    }
    /** Describe one captured material witness without choosing another recipe,
     * source, fuel or invoice. Uncovered consumer demand remains a purchase need;
     * it is not an unfunded manufacturing job. Native reconciliation separately
     * determines which of these dated operations is physically ready now. */
    public static Plan describeSelected(Map<String, Stock> facts, List<Process> processes,
            ProductionChainAllocation selected, Set<String> serviceOutputs,
            List<SourcingMarket.Selection> purchases, Map<String, Long> unsecuredOutput) {
        var definitions = processes.stream().collect(java.util.stream.Collectors.toMap(Process::id, process -> process));
        var produced = new TreeMap<String, Long>(); var identities = new TreeMap<String, String>();
        var inputs = new TreeMap<String, Long>(); var fuelKinds = new HashSet<String>();
        var dates = new TreeMap<String, Long>();
        var outputArrivals = new HashMap<String, List<Arrival>>();
        for (var step : selected.plannedProcesses()) {
            var process = Objects.requireNonNull(definitions.get(step.process()), "selected process lacks its captured definition");
            if (!serviceOutputs.contains(step.product())) {
                produced.merge(step.product(), Math.multiplyExact(step.batches(), process.outputPerBatch()), Math::addExact);
                identities.merge(step.product(), step.process(),
                        (first, second) -> first.compareTo(second) <= 0 ? first : second);
            }
            step.inputs().forEach((item, quantity) -> inputs.merge(item, quantity, Math::addExact));
            step.fuels().forEach((item, quantity) -> { inputs.merge(item, quantity, Math::addExact); fuelKinds.add(item); });
        }
        for (var release : selected.releases()) {
            var process = Objects.requireNonNull(definitions.get(release.process()));
            if (!serviceOutputs.contains(process.product())) outputArrivals.computeIfAbsent(process.product(), ignored -> new ArrayList<>())
                    .add(new Arrival(Math.multiplyExact(release.batches(), process.outputPerBatch()), release.releasedAt()));
            release.inputs().keySet().forEach(item -> dates.merge(item, release.startsAt(), Math::min));
            release.fuels().keySet().forEach(item -> dates.merge(item, release.startsAt(), Math::min));
        }
        // Station-local inputs already belong to their physical scopes. Their
        // consumption must not order or protect a second warehouse quantity.
        var balance = selected.materialWitness().map(ProductionMaterialWitness::balance).orElse(ProductionMaterialWitness.Balance.EMPTY);
        balance.localDraw().forEach((item, quantity) -> inputs.computeIfPresent(item, (ignored, required) -> Math.max(0, required - quantity)));
        var bought = new TreeMap<String, Long>(); var spending = new TreeMap<String, Long>();
        for (var purchase : purchases) if (purchase.departure() == io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY) {
            bought.merge(purchase.item(), purchase.quantity(), Math::addExact);
            spending.merge(purchase.item(), purchase.cash(), Math::addExact);
        }
        var demands = new TreeMap<String, Demand>();
        for (var entry : facts.entrySet()) {
            String item = entry.getKey(); var stock = entry.getValue();
            long input = inputs.getOrDefault(item, 0L), output = produced.getOrDefault(item, 0L);
            long required = Math.addExact(stock.target(), input);
            long covered = Math.addExact(stock.available(), Math.addExact(stock.incoming(),
                    Math.max(0, stock.promisedProduction() - unsecuredOutput.getOrDefault(item, 0L))));
            long purchase = Math.max(bought.getOrDefault(item, 0L), Math.max(0, required - covered - output));
            var reasons = EnumSet.noneOf(Reason.class);
            if (stock.target() > 0) reasons.add(Reason.STOCK_REPLENISHMENT);
            if (input > 0) reasons.add(fuelKinds.contains(item) ? Reason.PRODUCTION_FUEL : Reason.PRODUCTION_INPUT);
            if (bought.getOrDefault(item, 0L) > 0) reasons.add(Reason.ECONOMIC_PURCHASE);
            long deadline = dates.getOrDefault(item, Long.MAX_VALUE);
            if (stock.consumptionUnits() > 0) {
                deadline = Math.min(deadline, stock.deadline()); reasons.add(Reason.CONSUMPTION_DEADLINE);
            }
            // A consumption shortage does not move a later manufacturing input deadline.
            boolean criticalInput = input > 0 && dates.getOrDefault(item, Long.MAX_VALUE) <= stock.policy().leadTicks();
            if (criticalInput) reasons.add(Reason.CRITICAL_PRODUCTION_DEADLINE);
            // Retain the existing hard bound for critical production inputs.
            // Recurring replenishment instead keeps only its dated emergency portion.
            long urgent = criticalInput ? purchase : Math.min(purchase,
                    consumptionShortfall(stock, outputArrivals.getOrDefault(item, List.of())));
            long draw = balance.stockDraw().getOrDefault(item, 0L);
            demands.put(item, new Demand(purchase, output, 0, Math.max(input, draw), deadline, reasons,
                    Optional.ofNullable(identities.get(item)), urgent));
        }
        return new Plan(demands, Map.of(), spending, bought, inputs, Optional.empty(), Map.of());
    }
    /** Acquisition inquiries over alternative bills of materials. Alternatives
     * in one consumer pool use the per-item maximum; independent pools add.
     * Shared warehouse coverage is deducted once. No cash, work or stock is
     * assigned by this upper-bound discovery projection. */
    public Map<String, Demand> quoteAlternatives(Map<String, Stock> facts, List<Process> capacities,
            Map<String, Long> directTargets, List<ProductionServiceDemand> services, long horizon) {
        var remaining = new TreeMap<String, Long>(); facts.forEach((item, stock) -> remaining.put(item, stock.covered()));
        var context = ProductionPlanningContinuation.active() ? new QuoteContext(facts, capacities, horizon, stationHours) : null;
        var group = context == null ? null : ProductionPlanningContinuation.preparedGroup(context);
        var combined = new TreeMap<>(quotePrepared(group, facts, capacities, directTargets, Set.of(), horizon));
        for (var service : services) {
            var alternatives = new TreeMap<String, Demand>();
            for (var option : service.optionLimits().entrySet()) {
                var branch = quotePrepared(group, facts, capacities, Map.of(option.getKey(), option.getValue()), service.localOnlyOptions(), horizon);
                branch.forEach((item, need) -> alternatives.merge(item, need, (first, second) -> quoteNeed(first, second, false)));
            }
            alternatives.forEach((item, need) -> combined.merge(item, need, (first, second) -> quoteNeed(first, second, true)));
        }
        var result = new TreeMap<String, Demand>();
        combined.forEach((item, need) -> {
            long quantity = Math.max(0, need.purchase() - remaining.getOrDefault(item, 0L));
            if (quantity > 0) result.put(item, new Demand(quantity, 0, 0, 0, need.deadlineTicks(), need.reasons(), Optional.empty(),
                    Math.min(quantity, need.urgentPurchase())));
        });
        return Map.copyOf(result);
    }
    private record QuoteContext(Map<String, Stock> facts, List<Process> capacities, long horizon, Set<String> stationHours, int hash)
            implements ProductionPlanningContinuation.GroupKey<QuoteBranch, Map<String, Demand>> {
        QuoteContext(Map<String, Stock> facts, List<Process> capacities, long horizon, Set<String> stationHours) {
            this(facts, capacities, horizon, stationHours, 0);
        }
        QuoteContext {
            facts = Map.copyOf(facts); capacities = List.copyOf(capacities); stationHours = Set.copyOf(stationHours);
            // Facts are small relative to the finite process schedules. Full
            // equality still checks every capacity, its order and station.
            hash = Objects.hash(facts, horizon, capacities.size(), stationHours.size());
        }
        @Override public int hashCode() { return hash; }
    }
    private record QuoteBranch(Map<String, Long> targets, Set<String> localOnly) {
        QuoteBranch { targets = Map.copyOf(targets); localOnly = Set.copyOf(localOnly); }
    }
    private Map<String, Demand> quotePrepared(ProductionPlanningContinuation.PreparedGroup<QuoteBranch, Map<String, Demand>> group,
            Map<String, Stock> facts, List<Process> capacities, Map<String, Long> targets, Set<String> localOnly, long horizon) {
        if (group == null) return quoteBranch(facts, capacities, targets, localOnly, horizon);
        var branch = new QuoteBranch(targets, localOnly);
        // Preserve the caller's existing iteration order on the actual
        // calculation, as the former flat key did. The key is immutable.
        return group.prepared(branch, () -> quoteBranch(facts, capacities, targets, localOnly, horizon));
    }
    private static Demand quoteNeed(Demand first, Demand second, boolean independent) {
        long quantity = independent ? Math.addExact(first.purchase(), second.purchase()) : Math.max(first.purchase(), second.purchase());
        long urgent = independent ? Math.addExact(first.urgentPurchase(), second.urgentPurchase()) : Math.max(first.urgentPurchase(), second.urgentPurchase());
        var reasons = EnumSet.noneOf(Reason.class); reasons.addAll(first.reasons()); reasons.addAll(second.reasons());
        return new Demand(quantity, 0, 0, 0, Math.min(first.deadlineTicks(), second.deadlineTicks()), reasons, Optional.empty(), Math.min(quantity, urgent));
    }
    private Map<String, Demand> quoteBranch(Map<String, Stock> facts, List<Process> capacities,
            Map<String, Long> targets, Set<String> localOnly, long horizon) {
        if (targets.isEmpty()) return new TreeMap<>();
        var required = new HashSet<>(targets.keySet()); boolean changed;
        do {
            changed = false;
            for (var process : capacities) if (required.contains(process.product())) {
                changed |= required.addAll(process.inputs().keySet()); changed |= required.addAll(process.fuels().keySet());
            }
        } while (changed);
        var selected = capacities.stream().filter(process -> required.contains(process.product())).toList();
        var inquiry = new TreeMap<String, Stock>(); var policy = facts.values().iterator().next().policy();
        var keys = new HashSet<>(facts.keySet()); keys.addAll(required);
        for (var item : keys) {
            var original = facts.get(item); long target = targets.getOrDefault(item, 0L);
            long deadline = original == null ? horizon : Math.min(horizon, original.deadline());
            // An inquiry may count carried/promised intermediates to avoid
            // ordering their raw ingredients again. This grants no dated input
            // or physical readiness to the actual production allocation.
            inquiry.put(item, new Stock(original == null ? 0 : original.covered(), 0, 0, target, 0, 0, 1, original == null ? policy : original.policy(), List.of(), OptionalLong.empty(),
                    target > 0 ? Optional.of(new ProductionRequirement(target, deadline)) : Optional.empty()));
        }
        var plan = assessScoped(inquiry, selected, List.of(), SourcingMarket.none(), Map.of(), targets, Map.of()).plan();
        var result = new TreeMap<String, Demand>();
        plan.demands().forEach((item, need) -> {
            if (!facts.containsKey(item) || localOnly.contains(item)) return;
            long quantity = Math.max(Math.addExact(targets.getOrDefault(item, 0L), plan.inputRequirements().getOrDefault(item, 0L)),
                    Math.addExact(need.production(), Math.max(need.purchase(), need.recoveryProduction())));
            if (quantity > 0) result.put(item, new Demand(quantity, 0, 0, 0, need.deadlineTicks(), need.reasons(), Optional.empty(), Math.min(quantity, need.urgentPurchase())));
        });
        return result;
    }
    private Assessment assess(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            Map<String, Long> directUses, SourcingMarket.Allocation sourcing, Map<String, ProductionChainAllocation.ProcessStock> local,
            Map<String, Long> unsecuredOutput) {
        return assess(facts, capacities, commitments, directUses, sourcing, local, unsecuredOutput, Map.of());
    }
    private Assessment assess(Map<String, Stock> facts, List<Process> capacities, List<Dependency> commitments,
            Map<String, Long> directUses, SourcingMarket.Allocation sourcing, Map<String, ProductionChainAllocation.ProcessStock> local,
            Map<String, Long> unsecuredOutput, Map<String, ProcessLimit> limits) {
        var observed = Map.copyOf(facts); var processes = List.copyOf(capacities);
        directUses = Map.copyOf(directUses);
        commitments = List.copyOf(commitments);
        if (observed.isEmpty() || observed.size() > 256 || processes.size() > 256
                || commitments.size() > 4096
                || !observed.keySet().containsAll(directUses.keySet())
                || directUses.values().stream().anyMatch(quantity -> quantity < 0)
                || directUses.entrySet().stream().anyMatch(entry -> entry.getValue() > observed.get(entry.getKey()).target())
                || processes.stream().map(Process::id).distinct().count() != processes.size())
            throw new IllegalArgumentException("unbounded or duplicate supply inputs");
        for (var process : processes) {
            requireStock(observed, process.product());
            process.inputs().keySet().forEach(item -> requireStock(observed, item));
            process.fuels().keySet().forEach(item -> requireStock(observed, item));
        }
        validateDependencies(observed, processes, commitments);
        var ordinary = new HashMap<String, Long>();
        var flexible = new HashMap<String, Long>();
        for (var process : processes) {
            var window = stationHours.contains(process.id()) ? flexible : ordinary;
            process.labourCapacity().forEach((worker, ticks) -> {
                var previous = window.putIfAbsent(worker, ticks);
                if (previous != null && !previous.equals(ticks))
                    throw new IllegalArgumentException("inconsistent shared labour horizon");
            });
        }
        flexible.forEach((worker, ticks) -> {
            if (ticks < ordinary.getOrDefault(worker, 0L))
                throw new IllegalArgumentException("flexible window shorter than ordinary labour horizon");
        });
        var resources = new SupplyResources(observed, processes, directUses, local, limits);
        var unsecured = resources.retain(commitments);
        var pendingUnsecured = new HashMap<>(unsecuredOutput);
        for (var product : unsecured) pendingUnsecured.put(product, observed.get(product).promisedProduction());
        var backed = new HashMap<>(observed);
        pendingUnsecured.forEach((product, quantity) -> {
            var value = requireStock(observed, product);
            if (quantity < 0 || quantity > value.promisedProduction()) throw new IllegalArgumentException("invalid unsecured output quantity");
            resources.withholdUnsecuredOutput(product, quantity);
            backed.put(product, new Stock(value.available(), value.incoming(), value.promisedProduction() - quantity, value.target(),
                    value.protectedMinimum(), value.consumptionUnits(), value.consumptionPeriodTicks(), value.policy(), value.arrivals(), value.plannedReorderPoint(), value.requiredInput()));
        });
        var stocks = Map.copyOf(backed);
        var demands = new TreeMap<String, Demand>();
        var allocatedBatches = new HashMap<String, Long>();
        stocks.keySet().forEach(item -> demands.put(item,
                new Demand(0, 0, 0, Long.MAX_VALUE, Set.of(), Optional.empty())));
        for (var entry : stocks.entrySet()) entry.getValue().requiredInput().ifPresent(required -> {
            // An admitted recovery delivery already covers this finite restart.
            // Lateness remains visible; it must not buy another unit every review.
            if (entry.getValue().covered() < required.quantity()) {
                resources.requireRecovery(entry.getKey(), required.quantity());
                demands.put(entry.getKey(), new Demand(0, 0, required.quantity(), required.withinTicks(),
                        Set.of(Reason.PRODUCTION_INPUT), Optional.empty()));
            }
        });
        for (var committed : commitments) {
            resources.protect(committed.product(), committed.resource(), committed.quantity());
            var product = requireStock(stocks, committed.product());
            long deadline = product.policy().essential() ? product.deadline() : Long.MAX_VALUE;
            dependency(stocks, processes, demands, allocatedBatches, resources, committed.resource(), committed.quantity(), committed.quantity(),
                    deadline, deadline <= stocks.get(committed.resource()).policy().leadTicks() ? committed.quantity() : 0,
                    Set.of(), committed.reason(), new HashSet<>(Set.of(committed.product())), sourcing);
        }
        for (var entry : stocks.entrySet().stream().sorted(Comparator
                .<Map.Entry<String, Stock>>comparingLong(e -> e.getValue().policy().essential() ? e.getValue().deadline() : Long.MAX_VALUE)
                .thenComparing(Map.Entry::getKey)).toList()) {
            var stock = entry.getValue();
            var required = stock.requiredInput().filter(value -> stock.covered() < value.quantity());
            // An admitted replenishment finishes toward the upper target; its first
            // partial promise must not switch the same purchase off at the lower mark.
            long urgent = consumptionShortfall(stock, 0);
            if (stock.covered() > stock.reorderPoint() && stock.incoming() == 0 && urgent == 0 && required.isEmpty()) continue;
            long missing = Math.max(0, Math.max(stock.target(), stock.protectedMinimum()) - stock.covered());
            missing = Math.max(missing, required.map(value -> value.quantity() - stock.covered()).orElse(0L));
            missing = Math.max(missing, urgent);
            var retained = demands.get(entry.getKey());
            missing = Math.max(0, missing - plannedCoverage(retained));
            if (missing == 0) continue;
            var reasons = EnumSet.of(Reason.STOCK_REPLENISHMENT);
            long deadline = Math.min(stock.policy().essential() ? stock.deadline() : Long.MAX_VALUE,
                    required.map(ProductionRequirement::withinTicks).orElse(Long.MAX_VALUE));
            if (required.isPresent()) {
                reasons.add(Reason.PRODUCTION_INPUT);
                if (deadline <= stock.policy().leadTicks()) reasons.add(Reason.CRITICAL_PRODUCTION_DEADLINE);
            }
            if (deadline <= stock.policy().leadTicks()) reasons.add(Reason.CONSUMPTION_DEADLINE);
            expand(stocks, processes, demands, allocatedBatches, resources,
                    entry.getKey(), missing, deadline, reasons, new HashSet<>(), sourcing);
        }
        var decision = new Plan(demands, Map.of(), sourcing.spending(), sourcing.purchased(), resources.inputRequirements(),
                Optional.empty(), resources.backedRecipes());
        var selections = sourcing.selections();
        if (selections.stream().anyMatch(value -> value.departure()
                == io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED)) {
            var readyQuantities = new TreeMap<String, Long>(); var readySpending = new TreeMap<String, Long>();
            for (var selected : selections) if (selected.departure()
                    == io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY) {
                readyQuantities.merge(selected.item(), selected.quantity(), Math::addExact);
                readySpending.merge(selected.item(), selected.cash(), Math::addExact);
            }
            var executable = new Plan(demands, Map.of(), readySpending, readyQuantities, decision.inputRequirements(), Optional.empty(), decision.backedRecipes());
            // Preserve the common economic choice, but reconcile actual work using
            // only ready sources. Conditional imports neither back recipes nor
            // erase the raw dependency while their preparation is outstanding.
            var physical = assess(facts, capacities, commitments, directUses,
                    SourcingMarket.retained(executable, sourcing.processUnitCosts()), local, unsecuredOutput, limits);
            return new Assessment(physical.plan(), physical.restarts(), selections, physical.processes());
        }
        return new Assessment(decision, resources.restarts(), selections, resources.plannedProcesses());
    }
    private void expand(Map<String, Stock> stocks, List<Process> capacities, Map<String, Demand> demands, Map<String, Long> allocatedBatches, SupplyResources resources,
                        String item, long amount, long deadline, Set<Reason> reasons, Set<String> ancestors, SourcingMarket.Allocation sourcing) {
        if (!ancestors.add(item)) throw new IllegalArgumentException("cyclic production dependency at " + item);
        var stock = requireStock(stocks, item);
        sourcing.limitToUncovered(item, Math.max(0, Math.max(stock.target(), resources.inputRequired(item)) - stock.covered()));
        long pending = resources.useUnsecuredOutput(item, amount);
        if (pending > 0) {
            // An admitted order retains its own inputs. Its unsecured output
            // may need a replacement purchase, never a duplicate production job.
            long timely = sourcing.preferPurchase(item, pending, deadline, Optional.empty());
            sourcing.preferPurchase(item, pending - timely, Long.MAX_VALUE, Optional.empty());
            var retained = demands.get(item); var combined = EnumSet.of(Reason.UNSECURED_PRODUCTION);
            combined.addAll(reasons); combined.addAll(retained.reasons());
            long purchase = Math.addExact(retained.purchase(), pending);
            demands.put(item, new Demand(purchase, retained.production(), retained.recoveryProduction(),
                    retained.protectedInput(), Math.min(deadline, retained.deadlineTicks()), combined, retained.process(),
                    Math.min(purchase, Math.max(retained.urgentPurchase(), consumptionShortfall(stock, retained.production())))));
            amount -= pending;
            if (amount == 0) { ancestors.remove(item); return; }
        }
        long requested = amount;
        final long selectionAmount = amount;
        var selected = capacities.stream().filter(p -> p.product().equals(item)
                        && feasibleBatches(p, resources, allocatedBatches.getOrDefault(p.id(), 0L), selectionAmount, deadline) > 0)
                .sorted(Comparator.comparingLong(sourcing::processCost).thenComparingLong((Process p) -> firstOutput(p, stocks)).thenComparing(Process::id)).findFirst();
        // Missing a deadline must not delete the path to recovery. Keep emergency
        // purchasing separate: late production is not timely supply coverage.
        if (selected.isEmpty()) selected = capacities.stream().filter(p -> p.product().equals(item)
                        && potentialBatches(p, allocatedBatches.getOrDefault(p.id(), 0L), selectionAmount, resources) > 0)
                .sorted(Comparator.comparingLong(sourcing::processCost).thenComparingLong((Process p) -> firstOutput(p, stocks)).thenComparing(Process::id)).findFirst();
        var chosen = selected;
        boolean backedPeer = selected.isPresent() && capacities.stream().anyMatch(value -> value.product().equals(item)
                && !value.id().equals(chosen.orElseThrow().id()) && feasibleBatches(value, resources,
                        allocatedBatches.getOrDefault(value.id(), 0L), selectionAmount, Long.MAX_VALUE) > 0);
        long purchased = sourcing.preferPurchase(item, amount, deadline, selected);
        amount -= purchased;
        if (amount > 0 && !backedPeer && sourcing.hasAvailableOffer(item)) {
            long timelyOutput = 0, backedOutput = 0;
            if (selected.isPresent()) {
                var process = selected.orElseThrow();
                long allocated = allocatedBatches.getOrDefault(process.id(), 0L);
                timelyOutput = Math.multiplyExact(feasibleBatches(process, resources, allocated, amount, deadline), process.outputPerBatch());
                backedOutput = Math.multiplyExact(feasibleBatches(process, resources, allocated, amount, Long.MAX_VALUE), process.outputPerBatch());
            }
            // A local recovery batch cannot serve as the price benchmark for
            // the portion that it would deliver after the buyer needs it.
            long timelyPurchase = sourcing.preferPurchase(item, Math.max(0, amount - timelyOutput), deadline, Optional.empty());
            amount -= timelyPurchase;
            // For late replenishment, preserve all executable local work.
            long recoveryPurchase = sourcing.preferPurchase(item, Math.max(0, amount - backedOutput), Long.MAX_VALUE, Optional.empty());
            purchased = Math.addExact(purchased, Math.addExact(timelyPurchase, recoveryPurchase));
            amount -= recoveryPurchase;
        }
        long produced = 0, recovery = 0;
        if (selected.isPresent() && amount > 0) {
            var process = selected.orElseThrow();
            long allocated = allocatedBatches.getOrDefault(process.id(), 0L);
            long batches = potentialBatches(process, allocated, amount, resources);
            long secured = feasibleBatches(process, resources, allocated, amount, deadline);
            long backed = feasibleBatches(process, resources, allocated, amount, Long.MAX_VALUE);
            if (backedPeer) { batches = Math.min(batches, backed); secured = Math.min(secured, batches); }
            if (batches > 0 && backed == 0) resources.requirements(process, batches, allocated).fuel()
                    .ifPresent(fuel -> resources.sourceRecoveryFuel(process, fuel, sourcing, deadline));
            // A wish to recover the entire reserve is not an inventory hold. Protect
            // backed production (even if late) and one restart batch, not every
            // hypothetical batch whose complementary inputs have not been secured.
            long protectedBatches = Math.min(batches, Math.max(1, backed));
            // Coverage and intent are separate even for a partially funded batch plan.
            var required = resources.requirements(process, batches, allocated, backed);
            var protectedRequired = resources.requirements(process, protectedBatches, allocated);
            var fuel = required.fuelQuantities(); var protectedFuel = protectedRequired.fuelQuantities();
            if (batches > 0) {
                protectedRequired.inputs().forEach((input, quantity) -> { if (quantity > 0) resources.protect(item, input, quantity); });
                protectedFuel.forEach((fuelItem, quantity) -> resources.protect(item, fuelItem, quantity));
            }
            resources.commit(process, batches, backed, allocated);
            resources.allocateLabour(process, batches, allocated);
            allocatedBatches.put(process.id(), Math.addExact(allocated, batches));
            produced = Math.multiplyExact(secured, process.outputPerBatch());
            recovery = Math.multiplyExact(batches - secured, process.outputPerBatch());
            if (batches > 0) {
                for (var input : process.inputs().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                    long external = required.inputs().get(input.getKey()); if (external == 0) continue;
                    var timing = ProductionInputTiming.assess(stock, stocks.get(input.getKey()), process, allocated, batches,
                            resources.inputRequired(input.getKey()), deadline, input.getValue(), 1, 0);
                    dependency(stocks, capacities, demands, allocatedBatches, resources, input.getKey(), external,
                            protectedRequired.inputs().getOrDefault(input.getKey(), 0L),
                            timing.deadline(), Math.min(external, timing.urgentRequired()), reasons, Reason.PRODUCTION_INPUT, ancestors, sourcing);
                }
                for (var fuelInput : fuel.entrySet()) {
                    var timing = ProductionInputTiming.assess(stock, stocks.get(fuelInput.getKey()), process, allocated, batches,
                            resources.inputRequired(fuelInput.getKey()), deadline, process.burnTicksPerBatch(),
                            process.fuels().get(fuelInput.getKey()),
                            Math.max(0, process.availableFuelTicks() - Math.multiplyExact(allocated, process.burnTicksPerBatch())));
                    dependency(stocks, capacities, demands, allocatedBatches, resources, fuelInput.getKey(), fuelInput.getValue(),
                            protectedFuel.getOrDefault(fuelInput.getKey(), 0L),
                            timing.deadline(), Math.min(fuelInput.getValue(), timing.urgentRequired()), reasons, Reason.PRODUCTION_FUEL, ancestors, sourcing);
                }
            }
        }
        var previous = demands.get(item); var combined = EnumSet.noneOf(Reason.class);
        combined.addAll(previous.reasons()); combined.addAll(reasons);
        if (purchased > 0) combined.add(Reason.ECONOMIC_PURCHASE);
        if (recovery > 0) combined.add(Reason.UNSECURED_PRODUCTION);
        demands.put(item, new Demand(Math.addExact(previous.purchase(), Math.max(0, requested - produced)),
                Math.addExact(previous.production(), produced),
                Math.addExact(previous.recoveryProduction(), recovery), previous.protectedInput(),
                Math.min(previous.deadlineTicks(), deadline), combined,
                produced + recovery > 0 ? Optional.of(selected.orElseThrow().id()) : previous.process(),
                Math.min(Math.addExact(previous.purchase(), Math.max(0, requested - produced)), Math.max(previous.urgentPurchase(),
                        consumptionShortfall(stock, Math.addExact(previous.production(), produced))))));
        ancestors.remove(item);
        long remaining = Math.max(0, requested - purchased - produced - recovery);
        if (remaining > 0 && selected.isPresent()) {
            // One physical workplace is not the capacity of an entire product.
            // Continue across independent workplaces/alternatives, sharing the
            // same material, labour, source-money and machine budgets.
            String used = selected.orElseThrow().id();
            var alternatives = capacities.stream().filter(value -> !value.id().equals(used)).toList();
            if (alternatives.stream().anyMatch(value -> value.product().equals(item))) {
                var current = demands.get(item); long buying = Math.max(0, current.purchase() - remaining);
                demands.put(item, new Demand(buying, current.production(), current.recoveryProduction(), current.protectedInput(),
                        current.deadlineTicks(), current.reasons(), current.process(), Math.min(buying, current.urgentPurchase())));
                expand(stocks, alternatives, demands, allocatedBatches, resources, item, remaining, deadline, reasons, ancestors, sourcing);
            }
        }
    }
    private static long consumptionShortfall(Stock stock, long produced) {
        return Math.max(0, consumptionShortfall(stock, List.of()) - produced);
    }
    private static long consumptionShortfall(Stock stock, List<Arrival> output) {
        if (stock.consumptionUnits() == 0) return 0;
        var need = new SupplyReservePlanner.Need(
                SupplyReservePlanner.Rate.of(stock.consumptionUnits(), stock.consumptionPeriodTicks()), 1);
        var arrivals = new ArrayList<>(stock.arrivals()); arrivals.addAll(output);
        return DatedStockCoverage.assess(stock.available(), need, 0, arrivals,
                Math.max(1, stock.policy().leadTicks())).maximumShortfall();
    }
    private void dependency(Map<String, Stock> stocks, List<Process> capacities, Map<String, Demand> demands, Map<String, Long> allocatedBatches, SupplyResources resources,
                            String item, long required, long protectedQuantity, long deadline, long urgentRequired, Set<Reason> reasons,
                            Reason dependency, Set<String> ancestors, SourcingMarket.Allocation sourcing) {
        var stock = requireStock(stocks, item); var previous = demands.get(item);
        long total = resources.requireInput(item, required);
        long urgentMissing = Math.max(0, resources.requireUrgentInput(item, urgentRequired) - stock.coveredBy(deadline));
        long protection = Math.addExact(previous.protectedInput(), protectedQuantity);
        var combined = EnumSet.noneOf(Reason.class); combined.addAll(previous.reasons()); combined.add(dependency);
        long missing = Math.max(0, total - stock.covered());
        missing = Math.max(missing, urgentMissing);
        if (missing > 0 && deadline <= stock.policy().leadTicks()) combined.add(Reason.CRITICAL_PRODUCTION_DEADLINE);
        demands.put(item, new Demand(previous.purchase(), previous.production(), previous.recoveryProduction(), protection,
                Math.min(previous.deadlineTicks(), deadline), combined, previous.process(), previous.urgentPurchase()));
        long additional = Math.max(0, missing - plannedCoverage(previous));
        if (additional > 0) {
            combined.addAll(reasons); combined.add(dependency);
            if (deadline <= stock.policy().leadTicks()) combined.add(Reason.CRITICAL_PRODUCTION_DEADLINE);
            expand(stocks, capacities, demands, allocatedBatches, resources, item, additional, deadline, combined, ancestors, sourcing);
        }
        var result = demands.get(item);
        long fallback = Math.max(result.purchase(), Math.max(0, missing - result.production()));
        demands.put(item, new Demand(fallback, result.production(), result.recoveryProduction(), result.protectedInput(),
                result.deadlineTicks(), result.reasons(), result.process(), Math.min(fallback,
                Math.max(result.urgentPurchase(), urgentMissing - result.production()))));
    }
    /** Recovery production and its purchase fallback describe alternatives.
     * Include the last whole batch's surplus without counting those alternatives twice. */
    private static long plannedCoverage(Demand demand) {
        return Math.addExact(demand.production(), Math.max(demand.purchase(), demand.recoveryProduction()));
    }
    private static long potentialBatches(Process process, long allocated, long amount, SupplyResources resources) {
        return Math.min(resources.labourBatches(process, allocated), Math.min(process.maximumBatches() - allocated, Math.ceilDiv(amount, process.outputPerBatch())));
    }
    /** Only logistics-timed inputs may fund forecast output; normative lead time ranks intent only. */
    private static long feasibleBatches(Process process, SupplyResources resources, long allocated, long amount, long deadline) {
        long upper = potentialBatches(process, allocated, amount, resources);
        long lower = 0;
        while (lower < upper) {
            long candidate = lower + (upper - lower + 1) / 2;
            long total = Math.addExact(allocated, candidate);
            long completion = process.completionTicks(total);
            var ready = resources.readyAt(process, candidate, allocated);
            if (ready.isPresent() && ready.getAsLong() <= deadline && completion <= deadline - ready.getAsLong()) lower = candidate;
            else upper = candidate - 1;
        }
        return lower;
    }
    private static long firstOutput(Process process, Map<String, Stock> stocks) {
        return firstOutput(process, stocks, 1);
    }
    private static long firstOutput(Process process, Map<String, Stock> stocks, long batches) {
        long inputDelay = process.inputs().entrySet().stream()
                .filter(e -> stocks.get(e.getKey()).available() < Math.multiplyExact(batches, e.getValue()))
                .mapToLong(e -> stocks.get(e.getKey()).policy().leadTicks()).max().orElse(0);
        long requiredHeat = Math.multiplyExact(batches, process.burnTicksPerBatch());
        if (requiredHeat > process.availableFuelTicks()) {
            long heat = requiredHeat - process.availableFuelTicks();
            long fuelDelay = process.fuels().entrySet().stream().mapToLong(e ->
                    stocks.get(e.getKey()).available() >= Math.ceilDiv(heat, e.getValue()) ? 0 : stocks.get(e.getKey()).policy().leadTicks())
                    .min().orElseThrow();
            inputDelay = Math.max(inputDelay, fuelDelay);
        }
        return Math.addExact(process.firstOutputDelayTicks(), inputDelay);
    }
    private static void validateDependencies(Map<String, Stock> stocks, List<Process> processes, List<Dependency> commitments) {
        var graph = new TreeMap<String, Set<String>>();
        stocks.keySet().forEach(item -> graph.put(item, new TreeSet<>()));
        for (var process : processes) {
            graph.get(process.product()).addAll(process.inputs().keySet());
            if (process.burnTicksPerBatch() > 0) graph.get(process.product()).addAll(process.fuels().keySet());
        }
        for (var dependency : commitments) {
            requireStock(stocks, dependency.product()); requireStock(stocks, dependency.resource());
            graph.get(dependency.product()).add(dependency.resource());
        }
        var complete = new HashSet<String>();
        for (var item : graph.keySet()) validateAcyclic(graph, item, new HashSet<>(), complete);
    }
    private static void validateAcyclic(Map<String, Set<String>> graph, String item, Set<String> path, Set<String> complete) {
        if (complete.contains(item)) return;
        if (!path.add(item)) throw new IllegalArgumentException("cyclic production catalog at " + item);
        for (var dependency : graph.get(item)) validateAcyclic(graph, dependency, path, complete);
        path.remove(item); complete.add(item);
    }
    private static Stock requireStock(Map<String, Stock> stocks, String item) {
        return Objects.requireNonNull(stocks.get(item), "production references undeclared resource " + item);
    }
}
