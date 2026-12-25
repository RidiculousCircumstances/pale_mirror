package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Derived unfinished producer quantities of one admitted programme. This is
 * neither stock nor another allowance. A compatible decision must solve these
 * quantities together with its new work, not append them after allocation. */
public record ProductionRemainder(CanonicalOwnerId owner, String programme, long capturedAt,
        Map<SourceProductionRequest.Use, Source> sources, Map<Station, Long> stations, boolean ordersOnly) {
    public ProductionRemainder(CanonicalOwnerId owner, String programme, long capturedAt,
            Map<SourceProductionRequest.Use, Source> sources, Map<Station, Long> stations) {
        this(owner, programme, capturedAt, sources, stations, false);
    }
    /** What the workshops were asked to finish, whichever current sources
     * supply it. Trees, cells and rock move between two decisions, so an exact
     * source rarely survives; the ordered goods and their gathered inputs do. */
    public ProductionRemainder workshopOrders() {
        return new ProductionRemainder(owner, programme, capturedAt, Map.of(), stations, true);
    }
    public record Source(SourceProductionRequest request, long batches) {
        public Source { Objects.requireNonNull(request); if (batches < 1 || batches > request.quantity()) throw new IllegalArgumentException("invalid source remainder"); }
        public long quantity() { return Math.multiplyExact(batches, request.witness() instanceof MiningProductionWitness mine ? mine.outputPerBatch() : 1); }
        public boolean matches(ProductionSourceWitness current) {
            var prior = request.witness();
            if (!prior.producer().equals(current.producer()) || !prior.item().equals(current.item())) return false;
            return switch (prior) {
                case CultivationProductionWitness crop -> current instanceof CultivationProductionWitness next && crop.crop() == next.crop();
                case TimberProductionWitness timber -> current instanceof TimberProductionWitness next && timber.worker().equals(next.worker())
                        && timber.workKind().equals(next.workKind()) && timber.prefix(request.quantity()).stream().map(TimberProductionWitness.Visit::source)
                            .collect(java.util.stream.Collectors.toSet()).containsAll(next.prefix(Math.min(batches, next.capacity())).stream().map(TimberProductionWitness.Visit::source).toList());
                case MiningProductionWitness mine -> current instanceof MiningProductionWitness next && mine.outputPerBatch() == next.outputPerBatch()
                        && mine.prefix(request.quantity()).stream().map(MiningProductionWitness.Target::key).collect(java.util.stream.Collectors.toSet())
                            .containsAll(next.prefix(Math.min(batches, next.capacity())).stream().map(MiningProductionWitness.Target::key).toList())
                        && next.prefix(Math.min(batches, next.capacity())).stream().allMatch(target ->
                            mine.cuts().get(target.key()).sourceRevision() == next.cuts().get(target.key()).sourceRevision()
                            && mine.cuts().get(target.key()).material().equals(next.cuts().get(target.key()).material()));
            };
        }
    }
    public record Station(SubjectId station, String recipe, Optional<SubjectId> maintenance, String product) {
        public Station { Objects.requireNonNull(station); Objects.requireNonNull(recipe); Objects.requireNonNull(maintenance); Objects.requireNonNull(product); }
    }
    public ProductionRemainder {
        Objects.requireNonNull(owner); Objects.requireNonNull(programme); sources = Map.copyOf(sources); stations = Map.copyOf(stations);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || programme.isBlank() || capturedAt < 0
                || ordersOnly && !sources.isEmpty() || sources.size() > 4096 || stations.size() > 4096 || stations.values().stream().anyMatch(value -> value < 1)
                || sources.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().request().use())))
            throw new IllegalArgumentException("invalid canonical production remainder");
    }
    /** Missing producer/progress publications are unknown, never completed work. */
    public static Optional<ProductionRemainder> capture(SettlementProductionPlan plan, ResourceStockState stock,
            Map<SourceProductionRequest.Use, Long> sourceRemaining) {
        if (!plan.owner().world().equals(stock.owner().world()) || !plan.owner().subject().equals(stock.owner().subject())
                || stock.allocations().plan().filter(plan::equals).isEmpty()) return Optional.empty();
        var sources = new LinkedHashMap<SourceProductionRequest.Use, Source>();
        for (var request : plan.sourceRequests()) {
            var remaining = sourceRemaining.get(request.use());
            if (remaining == null || remaining < 0) return Optional.empty();
            if (remaining > request.quantity()) {
                // The mining owner completes a whole contact before releasing
                // its output, even when the selected demand is smaller. Only
                // that witnessed physical excess can be normalized to the
                // economic quota; other oversized progress remains unknown.
                if (!(request.witness() instanceof MiningProductionWitness mine)
                        || remaining > mine.prefix(request.quantity()).size()) return Optional.empty();
                remaining = request.quantity();
            }
            if (remaining > 0) sources.put(request.use(), new Source(request, remaining));
        }
        var selected = plan.materialProgramme();
        if (selected.isEmpty()) {
            if (!plan.chain().isEmpty()) return Optional.empty();
            return Optional.of(new ProductionRemainder(plan.owner(), "plan:" + plan.sequence(), 0, sources, Map.of()));
        }
        var material = selected.orElseThrow(); var progress = stock.allocations().materialProgress();
        if (!progress.complete() || progress.programme().filter(material::equals).isEmpty()) return Optional.empty();
        var fulfilled = progress.fulfilled(); var stations = new LinkedHashMap<Station, Long>();
        for (var event : material.witness().events()) {
            long remaining = Math.max(0, event.output() - fulfilled.getOrDefault(event.id(), 0L));
            if (remaining == 0) continue;
            switch (material.producers().get(event.id())) {
                case ProductionMaterialProgramme.Source source -> {
                    if (plan.sourceRequests().stream().noneMatch(request -> request.use().equals(source.use()))) return Optional.empty();
                    // The source owner's cumulative counter includes actual
                    // output even before a child fulfillment is republished.
                }
                case ProductionMaterialProgramme.Station station -> stations.merge(new Station(station.station(), station.recipe(),
                        station.maintenanceTarget(), event.product()), remaining, Math::addExact);
                case ProductionMaterialProgramme.Unbound ignored -> { return Optional.empty(); }
            }
        }
        return Optional.of(new ProductionRemainder(plan.owner(), material.witness().invocation(), material.capturedAtTick(), sources, stations));
    }
    /** Completion may reduce this frozen obligation while its solver runs.
     * A different programme or newly added work needs another calculation. */
    public boolean covers(ProductionRemainder current) {
        return owner.equals(current.owner) && programme.equals(current.programme) && capturedAt == current.capturedAt
                && current.sources.entrySet().stream().allMatch(entry -> sources.containsKey(entry.getKey())
                    && sources.get(entry.getKey()).batches() >= entry.getValue().batches())
                && current.stations.entrySet().stream().allMatch(entry -> stations.getOrDefault(entry.getKey(), 0L) >= entry.getValue());
    }
}
