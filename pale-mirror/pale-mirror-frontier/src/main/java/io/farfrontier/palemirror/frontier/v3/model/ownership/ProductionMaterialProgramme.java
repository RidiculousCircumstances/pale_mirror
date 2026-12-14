package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.util.*;

/** Selected finite flows bound to their real producers. This is immutable
 * intention/provenance, not stock, an order receipt or a second executor. */
public record ProductionMaterialProgramme(CanonicalOwnerId stockOwner, long capturedAtTick, Optional<String> query,
        ProductionMaterialWitness witness, Map<String, Producer> producers) {
    public sealed interface Producer permits Source, Station, Unbound { }
    public record Source(SourceProductionRequest.Use use, Set<SourceProductionRequest.Use> continuations) implements Producer {
        public Source {
            Objects.requireNonNull(use); continuations = Set.copyOf(continuations);
            // A selected physical witness can retain work from an older plan,
            // including a project renamed after admission. Its exact old Use,
            // not the new forecast's process label, identifies that work.
            if (continuations.size() > 4096 || continuations.stream().anyMatch(old -> !old.producer().equals(use.producer())))
                throw new IllegalArgumentException("foreign continued material source: selected=" + use + ", continuations=" + continuations);
        }
        public boolean accepts(SourceProductionRequest.Use actual) { return use.equals(actual) || continuations.contains(actual); }
        public static Source of(SourceProductionRequest request) {
            var continued = new HashSet<SourceProductionRequest.Use>();
            switch (request.witness()) {
                case CultivationProductionWitness crop -> continued.addAll(crop.continuations());
                case TimberProductionWitness timber -> timber.prefix(request.quantity()).forEach(visit -> visit.continuation().ifPresent(continued::add));
                case MiningProductionWitness mine -> mine.prefix(request.quantity()).forEach(target -> mine.cuts().get(target.key()).continuation().ifPresent(continued::add));
            }
            return new Source(request.use(), continued);
        }
    }
    public record Station(SubjectId station, String recipe, Optional<SubjectId> maintenanceTarget,
            Optional<ProductionCompletion> continuing) implements Producer {
        public Station {
            Objects.requireNonNull(station); Objects.requireNonNull(recipe); Objects.requireNonNull(maintenanceTarget); Objects.requireNonNull(continuing);
            if (recipe.isBlank() || continuing.filter(value -> !value.producer().subject().equals(station)
                    || !value.recipe().value().equals(recipe)).isPresent()) throw new IllegalArgumentException("foreign material completion");
        }
    }
    public record Unbound(String reason) implements Producer {
        public Unbound { if (reason == null || reason.isBlank()) throw new IllegalArgumentException("missing material binding reason"); }
    }
    public ProductionMaterialProgramme {
        Objects.requireNonNull(stockOwner); Objects.requireNonNull(query); Objects.requireNonNull(witness); producers = Map.copyOf(producers);
        if (stockOwner.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || capturedAtTick < 0
                || !producers.keySet().equals(witness.events().stream().map(ProductionMaterialWitness.Event::id).collect(java.util.stream.Collectors.toSet())))
            throw new IllegalArgumentException("material programme lost its producer references");
        for (var producer : producers.values()) if (producer instanceof Source source
                && (!source.use().producer().world().equals(stockOwner.world()) || !source.use().producer().subject().equals(stockOwner.subject())))
            throw new IllegalArgumentException("foreign source must use a selected external receipt");
    }
    /** An arrival without its producer identity is not proved by equal dates or
     * quantities. Its existing adapter must supply that receipt binding. */
    public Set<Integer> unboundArrivals() {
        var result = new TreeSet<Integer>();
        for (int i = 0; i < witness.supplies().size(); i++) {
            var origin = witness.supplies().get(i).origin();
            if (origin == ProductionMaterialWitness.Origin.ARRIVAL || origin == ProductionMaterialWitness.Origin.PURCHASE) result.add(i);
        }
        return Set.copyOf(result);
    }
}
