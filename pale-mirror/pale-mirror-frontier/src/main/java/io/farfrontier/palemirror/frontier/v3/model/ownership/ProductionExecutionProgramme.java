package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Derived allowance for continuing one accepted economic choice. Canonical
 * orders, resources and effects remain with their owners. On recovery discard
 * this allowance and obtain a fresh choice; never replay an old allowance. */
public record ProductionExecutionProgramme(CanonicalOwnerId owner, long generation, long expiresAt,
        Map<String, Long> limits, Map<OrderId, Charge> charges) {
    private static final int MAX_ORDERS = 4096;
    /** A repaired item keeps its output ID across distinct maintenance orders. */
    public record OrderId(CanonicalOwnerId producer, long sequence, SubjectId output) {
        public static OrderId of(StationSupplyOrder order) { return new OrderId(order.producer(), order.sequence(), order.output()); }
    }
    public record Charge(SubjectId station, String recipe, long batches, boolean bound, long admittedBatches) {
        public Charge(SubjectId station, String recipe, long batches, boolean bound) {
            this(station, recipe, batches, bound, batches);
        }
        public Charge {
            if (batches < 1 || admittedBatches < batches || !bound && batches != admittedBatches)
                throw new IllegalArgumentException("invalid production charge");
        }
    }
    public ProductionExecutionProgramme {
        limits = Map.copyOf(limits); charges = Map.copyOf(charges);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || generation < 1 || expiresAt < 0
                || limits.size() > 256 || charges.size() > MAX_ORDERS || limits.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("invalid production execution allowance");
        var spent = new HashMap<String, Long>();
        charges.values().forEach(value -> {
            if (value.batches() < 1) throw new IllegalArgumentException("empty production charge");
            spent.merge(value.recipe(), value.batches(), Math::addExact);
        });
        var ceiling = limits;
        if (spent.entrySet().stream().anyMatch(value -> value.getValue() > ceiling.getOrDefault(value.getKey(), 0L)))
            throw new IllegalArgumentException("production allowance exceeded");
    }
    /** Protect the identity of already authorized work while a partial
     * result is being improved. A lower bound on immediate competing demand
     * above the entire physical stock proves a conflict even with all ports
     * and deliveries available. An inconclusive comparison cannot grant work. */
    public static boolean omitsUncontestedPreparation(ResourceStockState stock,
            Collection<ProductionStationOwnerState> stations, SettlementProductionPlan plan) {
        if (stock.allocations().plan().isEmpty()) return false;
        var omitted = new ArrayList<StationSupplyOrder>();
        for (var station : stations) {
            var order = StationSupplyPlanning.promisedOrder(station, stock).orElse(null);
            if (order == null || !stock.allocations().acceptsPreparation(order)) continue;
            if (plan.step(station.owner()).flatMap(SettlementProductionPlan.Step::preparation).filter(order::equals).isEmpty())
                omitted.add(order);
        }
        if (omitted.isEmpty()) return false;
        // A mandatory allocation can already demonstrate contention. Count
        // only the admitted operation, never its speculative later batches.
        var required = new HashMap<String, Long>();
        for (var group : plan.allocations()) if (group.required()) {
            group.materials().forEach((kind, count) -> required.merge(kind, count, Math::addExact));
            group.fuel().forEach((kind, count) -> required.merge(kind, count, Math::addExact));
        }
        var totals = new HashMap<String, Long>();
        for (var lot : stock.resources().lots().values()) {
            if (lot.economicOwnerId().equals(stock.owner().subject()) && required.containsKey(lot.itemKind()))
                totals.merge(lot.itemKind(), (long) lot.quantity(), Math::addExact);
        }
        for (var order : omitted) {
            var allocation = stock.allocations().plan().orElseThrow().operationAdmission(order);
            if (allocation.isEmpty()) return true;
            boolean contested = false;
            for (var part : allocation.orElseThrow().operationMaterials().entrySet()) {
                long wanted = required.getOrDefault(part.getKey(), 0L);
                if (wanted > 0 && wanted + part.getValue() > totals.getOrDefault(part.getKey(), 0L)) {
                    contested = true; break;
                }
            }
            if (!contested) return true;
        }
        return false;
    }

    /** A forecast debits its captured preparations before issuing any new
     * allowance. If a successor has withdrawn one, projecting with those
     * ceilings cannot repair the missing dependency. A new forecast must
     * establish the actual balance; never refund a disappeared order. */
    public static boolean needsFreshForecast(OwnedProductionDemand.Result proposal, ResourceStockState stock,
            Collection<ProductionStationOwnerState> stations) {
        var definition = proposal.definition().filter(value -> value.stage() == OwnedProductionDemand.ProgrammeStage.FORECAST);
        if (definition.isEmpty()) return false;
        return needsFreshForecast(definition.orElseThrow().completions(), stock, stations);
    }

    static boolean needsFreshForecast(Collection<ProductionCompletion> completions, ResourceStockState stock,
            Collection<ProductionStationOwnerState> stations) {
        if (stock.allocations().plan().isEmpty()) return false;
        for (var completion : completions) {
            var order = completion.preparation().orElse(null);
            if (order == null) continue;
            var bound = stations.stream().filter(value -> value.owner().equals(order.producer())).findFirst()
                    .flatMap(value -> value.machine().operation()).filter(operation -> matches(order, operation));
            // A partial bind changes the captured completion even before an
            // order disappears. Its physical operation continues independently.
            if (bound.isPresent()) {
                if (bound.orElseThrow().outputQuantity() < completion.outputQuantity()) return true;
                continue;
            }
            // The resource owner can still hold the exact applied cold receipt
            // after a station releases its operation. A completed order proves
            // only its actual output, whether or not the plan has moved on.
            var applied = stock.stationUses().get(order.producer());
            if (applied != null && applied.use() instanceof StationStockUse.Recipe receipt
                    && matches(order, receipt.operation())) {
                if (receipt.operation().outputQuantity() < completion.outputQuantity()) return true;
                continue;
            }
            if (stock.allocations().currentIntent(order.intent()).equals(Optional.of(false))) return true;
        }
        return false;
    }

    private static boolean matches(StationSupplyOrder order, ProductionOperation operation) {
        return operation.recipeId().equals(order.recipe()) && operation.outputId().equals(order.output())
                && operation.intent().filter(order.intent()::equals).isPresent();
    }

    public static Map<String, Long> limits(OwnedProductionDemand.Result demand) {
        var result = new TreeMap<String, Long>();
        demand.chain().forEach(process -> result.merge(process.process(), process.batches(), Math::addExact));
        demand.definition().filter(definition -> definition.stage() == OwnedProductionDemand.ProgrammeStage.FORECAST).stream()
                .flatMap(definition -> definition.completions().stream()).filter(completion -> completion.preparation().isPresent())
                .forEach(completion -> result.computeIfPresent(completion.recipe().value(), (recipe, quantity) -> Math.max(0, quantity - completion.nextBatches())));
        demand.requests().stream().filter(request -> request.maintenance().isPresent())
                .forEach(request -> result.merge(request.recipe().id().value(), request.batches(), Math::addExact));
        return Map.copyOf(result);
    }
    public static ProductionExecutionProgramme open(CanonicalOwnerId owner, long generation, long expiresAt, OwnedProductionDemand.Result demand) {
        return new ProductionExecutionProgramme(owner, generation, expiresAt, limits(demand), Map.of());
    }
    /** A better witness of the SAME captured invocation replaces its ceilings,
     * not the expenditure already admitted from that invocation. Completed
     * orders may have disappeared from canonical station publications. */
    public ProductionExecutionProgramme refine(long nextGeneration, long until, OwnedProductionDemand.Result demand) {
        if (nextGeneration <= generation) throw new IllegalArgumentException("refinement must advance its choice generation");
        var next = new TreeMap<>(limits(demand));
        var spent = new HashMap<String, Long>();
        charges.values().forEach(charge -> spent.merge(charge.recipe(), charge.batches(), Math::addExact));
        spent.forEach((recipe, quantity) -> next.merge(recipe, quantity, Math::max));
        return new ProductionExecutionProgramme(owner, nextGeneration, until, next, charges);
    }
    public boolean current(long expectedGeneration, long tick) { return generation == expectedGeneration && tick < expiresAt; }
    public Map<String, Long> remaining() {
        var result = new TreeMap<>(limits);
        charges.values().forEach(value -> result.merge(value.recipe(), -value.batches(), Math::addExact));
        return Map.copyOf(result);
    }
    /** Charge only new, authorized orders, once. Existing canonical work was
     * already netted out when the choice was accepted. Failed admission spends
     * nothing: callers install the returned value only on the owner's receipt. */
    public Optional<ProductionExecutionProgramme> admit(SettlementProductionPlan plan, Set<OrderId> existing) {
        if (!plan.owner().equals(owner)) return Optional.empty();
        var next = new HashMap<>(charges); var remaining = new HashMap<>(remaining());
        for (var step : plan.steps()) {
            var order = step.preparation().filter(plan::authorizesPreparation).orElse(null);
            if (order == null) continue;
            var id = OrderId.of(order);
            var charged = next.get(id);
            if (charged != null) {
                if (!charged.station().equals(order.producer().subject()) || !charged.recipe().equals(order.recipe().value())
                        || charged.admittedBatches() != order.batches()) return Optional.empty();
                continue;
            }
            if (existing.contains(id)) continue;
            if (next.size() == MAX_ORDERS || order.batches() > remaining.getOrDefault(order.recipe().value(), 0L)) return Optional.empty();
            remaining.merge(order.recipe().value(), -(long) order.batches(), Math::addExact);
            next.put(id, new Charge(order.producer().subject(), order.recipe().value(), order.batches(), false));
        }
        return Optional.of(new ProductionExecutionProgramme(owner, generation, expiresAt, limits, next));
    }
    /** Binding may use less than a staged cap. Return that unused allowance
     * once, from the exact operation, not from disappearing orders or eaten
     * output. If a whole operation was missed, conservatively retain its charge
     * until a fresh economic choice; absence is not proof of cancellation. */
    public ProductionExecutionProgramme observe(Collection<ProductionStationOwnerState> stations, ProductionCatalog catalog) {
        var operations = new HashMap<OrderId, ProductionOperation>();
        stations.forEach(station -> station.machine().operation().ifPresent(operation ->
                operation.intent().filter(intent -> intent.owner().equals(station.owner())
                        && intent.subject().equals(operation.outputId())).ifPresent(intent ->
                        operations.put(new OrderId(intent.owner(), intent.generation(), intent.subject()), operation))));
        Map<OrderId, Charge> next = null;
        for (var entry : charges.entrySet()) {
            var old = entry.getValue(); if (old.bound()) continue;
            var operation = operations.get(entry.getKey());
            if (operation == null || !old.station().equals(operation.stationId()) || !old.recipe().equals(operation.recipeId().value())) continue;
            var recipe = catalog.require(operation.recipeId());
            // Exact repair identities can be reused. Their cap is always one;
            // they have no partial-batch allowance to return.
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair) continue;
            long batches = operation.outputQuantity() / recipe.product().quantity();
            if (operation.outputQuantity() % recipe.product().quantity() != 0 || batches < 1 || batches > old.batches()) throw new IllegalStateException("bound operation exceeds its admitted allowance");
            if (next == null) next = new HashMap<>(charges);
            next.put(entry.getKey(), new Charge(old.station(), old.recipe(), batches, true, old.admittedBatches()));
        }
        return next == null ? this : new ProductionExecutionProgramme(owner, generation, expiresAt, limits, next);
    }
    public static Set<OrderId> existing(SettlementEconomyState economy, Collection<ProductionStationOwnerState> stations) {
        var result = new HashSet<OrderId>();
        stations.forEach(station -> station.supply().ifPresent(order -> result.add(OrderId.of(order))));
        economy.production().ifPresent(plan -> plan.steps().stream().flatMap(step -> step.preparation().stream())
                .filter(plan::authorizesPreparation).forEach(order -> result.add(OrderId.of(order))));
        return Set.copyOf(result);
    }
    /** Lifecycle wakeup excludes clock and attendance renewals. */
    public static boolean changed(ProductionStationOwnerState before, ProductionStationOwnerState after) {
        if (before == null || !before.supply().equals(after.supply()) || before.pending().isPresent() != after.pending().isPresent()) return true;
        var old = before.machine().operation().orElse(null); var next = after.machine().operation().orElse(null);
        return old == null ? next != null : next == null || !old.outputId().equals(next.outputId()) || old.transformed() != next.transformed();
    }
}
