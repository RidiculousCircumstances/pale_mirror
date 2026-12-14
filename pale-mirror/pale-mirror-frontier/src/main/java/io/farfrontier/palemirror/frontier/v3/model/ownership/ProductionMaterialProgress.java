package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FungibleResourceLedger;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.util.*;

/** Stock-owned acknowledgements for the currently selected finite programme.
 * These prove a predecessor's effect, never inventory or spending permission.
 * Event ordinals are local to a witness: physical outputs survive refinement,
 * and are rebound to the refined witness rather than trusting old ordinals. */
public record ProductionMaterialProgress(Optional<ProductionMaterialProgramme> programme,
        Map<SubjectId, Order> orders, Map<String, Receipt> receipts, boolean complete) {
    private static final int MAX_RECEIPTS = 4096;
    public record Order(CanonicalOwnerId producer, String recipe, SubjectId output, long quantity) {
        public Order {
            Objects.requireNonNull(producer); Objects.requireNonNull(recipe); Objects.requireNonNull(output);
            if (producer.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || quantity < 1) throw new IllegalArgumentException("invalid material order binding");
        }
    }
    public record Receipt(String identity, OwnerOperationId effect, String item, long quantity,
            Optional<SourceProductionRequest.Use> source, Optional<SubjectId> output, Map<String, Long> materials) {
        public Receipt {
            Objects.requireNonNull(identity); Objects.requireNonNull(effect); Objects.requireNonNull(item); Objects.requireNonNull(source); Objects.requireNonNull(output); materials = Map.copyOf(materials);
            if (materials.size() > 256 || materials.values().stream().anyMatch(quantityUsed -> quantityUsed < 1) || source.isPresent() && !materials.isEmpty())
                throw new IllegalArgumentException("invalid acknowledged material inputs");
            if (identity.isBlank() || item.isBlank() || quantity < 1 || source.isPresent() == output.isPresent()
                    || source.filter(use -> !use.producer().equals(effect.producer())).isPresent()) throw new IllegalArgumentException("invalid material fulfillment");
        }
    }
    public ProductionMaterialProgress {
        Objects.requireNonNull(programme); orders = Map.copyOf(orders); receipts = Map.copyOf(receipts);
        if (orders.size() > 4096 || receipts.size() > MAX_RECEIPTS || programme.isEmpty() && (!orders.isEmpty() || !receipts.isEmpty())
                || orders.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().output()))
                || receipts.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().identity())))
            throw new IllegalArgumentException("invalid bounded material progress");
    }
    public static ProductionMaterialProgress empty() { return new ProductionMaterialProgress(Optional.empty(), Map.of(), Map.of(), true); }
    public ProductionMaterialProgress admit(SettlementProductionPlan plan) {
        var next = plan.materialProgramme();
        if (next.isEmpty()) return empty();
        var selected = next.orElseThrow();
        // Physical invocation lineage is inherited across solver event expansion.
        boolean same = programme.filter(old -> old.stockOwner().equals(selected.stockOwner())
                && old.capturedAtTick() == selected.capturedAtTick() && old.witness().invocation().equals(selected.witness().invocation())).isPresent();
        var bound = new LinkedHashMap<SubjectId, Order>();
        if (same) orders.forEach((id, order) -> { if (selected.producers().values().stream().anyMatch(producer -> producer instanceof ProductionMaterialProgramme.Station station
                && station.station().equals(order.producer().subject()) && station.recipe().equals(order.recipe()))) bound.put(id, order); });
        for (var producer : selected.producers().values()) if (producer instanceof ProductionMaterialProgramme.Station station)
            station.continuing().ifPresent(value -> bound.putIfAbsent(value.output(), new Order(value.producer(), value.recipe().value(), value.output(), value.outputQuantity())));
        for (var step : plan.steps()) step.preparation().filter(plan::authorizesPreparation).ifPresent(order -> {
            var matching = selected.witness().events().stream().filter(event -> selected.producers().get(event.id()) instanceof ProductionMaterialProgramme.Station station
                    && station.station().equals(order.producer().subject()) && station.recipe().equals(order.recipe().value())).findFirst();
            matching.ifPresent(event -> bound.putIfAbsent(order.output(), new Order(order.producer(), order.recipe().value(), order.output(),
                    Math.multiplyExact(order.batches(), event.output() / event.batches()))));
        });
        var retained = new LinkedHashMap<String, Receipt>();
        if (same) receipts.forEach((key, receipt) -> {
            if (receipt.output().filter(bound::containsKey).isPresent() || receipt.source().filter(use -> selected.producers().values().stream()
                    .anyMatch(value -> value instanceof ProductionMaterialProgramme.Source source && source.accepts(use))).isPresent()) retained.put(key, receipt);
        });
        return new ProductionMaterialProgress(next, bound, retained, !same || complete);
    }
    public ProductionMaterialProgress produced(OwnerOperationId effect, StationStockUse use, FungibleResourceLedger before) {
        if (!(use instanceof StationStockUse.Recipe recipe) || programme.isEmpty()) return this;
        var bound = orders.get(recipe.operation().outputId());
        if (bound == null || !bound.producer().equals(recipe.producer()) || !bound.recipe().equals(recipe.operation().recipeId().value())) return this;
        var materials = new TreeMap<String, Long>();
        recipe.lots().forEach((lot, quantity) -> materials.merge(before.lots().get(lot).itemKind(), (long) quantity, Math::addExact));
        // Actual bound operation may be smaller than the staged order's cap.
        return acknowledge(new Receipt("station:" + recipe.producer() + "/" + recipe.operation().id(), effect, recipe.output().itemKind(),
                recipe.operation().outputQuantity(), Optional.empty(), Optional.of(recipe.operation().outputId()), materials));
    }
    public ProductionMaterialProgress extracted(ResourceExtractionAccrued effect) {
        if (programme.isEmpty() || effect.sourceUse().isEmpty()) return this;
        var use = effect.sourceUse().orElseThrow();
        if (programme.orElseThrow().producers().values().stream().noneMatch(value -> value instanceof ProductionMaterialProgramme.Source source && source.accepts(use))) return this;
        // part.quantity includes older cargo; only the actual extraction is new.
        return acknowledge(new Receipt("source:" + use.producer() + "/" + effect.effect().intent(), effect.operation(), effect.output().itemKind(),
                effect.output().quantity(), Optional.of(use), Optional.empty(), Map.of()));
    }
    private ProductionMaterialProgress acknowledge(Receipt receipt) {
        var prior = receipts.get(receipt.identity());
        if (prior != null) {
            if (!prior.item().equals(receipt.item()) || prior.quantity() != receipt.quantity() || !prior.source().equals(receipt.source()) || !prior.output().equals(receipt.output()) || !prior.materials().equals(receipt.materials()))
                throw new IllegalArgumentException("material effect changed its acknowledged result");
            return this;
        }
        if (receipts.size() == MAX_RECEIPTS) return complete ? new ProductionMaterialProgress(programme, orders, receipts, false) : this;
        var next = new LinkedHashMap<>(receipts); next.put(receipt.identity(), receipt);
        return new ProductionMaterialProgress(programme, orders, next, complete);
    }
    /** Quantities are distributed once over the CURRENT event slices. A completed
     * output has no implied current custody; consumers must still check stock. */
    public record Fulfillment(String receipt, String event, long quantity) { }
    public List<Fulfillment> fulfillment() {
        if (programme.isEmpty()) return List.of();
        var selected = programme.orElseThrow(); var result = new TreeMap<String, Long>();
        var assignments = new ArrayList<Fulfillment>();
        var inputs = new HashMap<String, Map<String, Long>>();
        for (var need : selected.witness().requirements()) if (need.use() == ProductionMaterialWitness.Use.INPUT)
            need.event().ifPresent(event -> inputs.computeIfAbsent(event, ignored -> new TreeMap<>()).merge(need.item(), need.quantity(), Math::addExact));
        var events = selected.witness().events().stream().sorted(Comparator.comparingLong(ProductionMaterialWitness.Event::releasedAt)
                .thenComparingLong(ProductionMaterialWitness.Event::startsAt).thenComparing(ProductionMaterialWitness.Event::id)).toList();
        for (var receipt : receipts.values().stream().sorted(Comparator.comparing(Receipt::identity)).toList()) {
            long left = receipt.quantity();
            for (var event : events) {
                if (left == 0 || !event.product().equals(receipt.item())) continue;
                var producer = selected.producers().get(event.id());
                boolean matches = producer instanceof ProductionMaterialProgramme.Source source && receipt.source().filter(source::accepts).isPresent();
                if (producer instanceof ProductionMaterialProgramme.Station station && receipt.output().isPresent()) {
                    var order = orders.get(receipt.output().orElseThrow());
                    matches = order != null && order.producer().subject().equals(station.station()) && order.recipe().equals(station.recipe())
                            && station.continuing().map(value -> value.output().equals(order.output())).orElse(true);
                    if (matches) {
                        var required = inputs.getOrDefault(event.id(), Map.of());
                        matches = required.keySet().equals(receipt.materials().keySet()) && required.entrySet().stream().allMatch(need ->
                                Math.multiplyExact(need.getValue(), receipt.quantity()) == Math.multiplyExact(receipt.materials().get(need.getKey()), event.output()));
                    }
                }
                if (!matches) continue;
                long take = Math.min(left, event.output() - result.getOrDefault(event.id(), 0L));
                if (take > 0) { result.merge(event.id(), take, Math::addExact); left -= take; assignments.add(new Fulfillment(receipt.identity(), event.id(), take)); }
            }
        }
        return List.copyOf(assignments);
    }
    public Map<String, Long> fulfilled() {
        var result = new TreeMap<String, Long>();
        fulfillment().forEach(value -> result.merge(value.event(), value.quantity(), Math::addExact));
        return Map.copyOf(result);
    }

}
