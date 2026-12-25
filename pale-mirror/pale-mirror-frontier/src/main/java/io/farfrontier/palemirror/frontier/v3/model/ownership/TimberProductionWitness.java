package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference;
import java.util.*;

/** The exact virtual worker/tool itinerary used to price a timber alternative. */
public record TimberProductionWitness(CanonicalOwnerId producer, String process, String item,
        long capturedAtTick, SubjectId worker, SubjectId tool, String workKind, int workSpeedPermille, List<Visit> visits) implements ProductionSourceWitness {
    public record Visit(TreeReference source, int producedBefore, int quantity, long workTicks, long releasedAtTick,
            Optional<SourceProductionRequest.Use> continuation) {
        public Visit(TreeReference source, int producedBefore, int quantity, long workTicks, long releasedAtTick) {
            this(source, producedBefore, quantity, workTicks, releasedAtTick, Optional.empty());
        }
        public Visit {
            Objects.requireNonNull(source); Objects.requireNonNull(continuation);
            if (producedBefore < 0 || quantity < 1 || workTicks < 0 || releasedAtTick < 0)
                throw new IllegalArgumentException("invalid captured source visit");
        }
    }
    public TimberProductionWitness {
        Objects.requireNonNull(producer); Objects.requireNonNull(process); Objects.requireNonNull(item);
        Objects.requireNonNull(worker); Objects.requireNonNull(tool); Objects.requireNonNull(workKind); visits = List.copyOf(visits);
        if (visits.stream().flatMap(visit -> visit.continuation().stream()).anyMatch(use -> !use.producer().equals(producer)))
            throw new IllegalArgumentException("timber continuation belongs to another producer");
        if (producer.kind() != CanonicalOwnerId.Kind.FORESTRY || process.isBlank() || item.isBlank()
                || capturedAtTick < 0 || workKind.isBlank() || workSpeedPermille < 1 || visits.isEmpty() || visits.size() > 4096
                || visits.stream().map(Visit::source).distinct().count() != visits.size()
                || visits.stream().anyMatch(visit -> visit.releasedAtTick() < capturedAtTick))
            throw new IllegalArgumentException("invalid timber production witness");
    }
    @Override public long capacity() { return visits.stream().mapToLong(Visit::quantity).sum(); }
    /** The chosen finite prefix; finishing an earlier visit is not a new order. */
    public List<Visit> prefix(long quantity) {
        if (quantity < 1 || quantity > capacity()) throw new IllegalArgumentException("source selection exceeds captured capacity");
        var result = new ArrayList<Visit>(); long remaining = quantity;
        for (var visit : visits) {
            int count = Math.toIntExact(Math.min(remaining, visit.quantity()));
            result.add(new Visit(visit.source(), visit.producedBefore(), count, visit.workTicks(), visit.releasedAtTick(), visit.continuation()));
            remaining -= count; if (remaining == 0) break;
        }
        return List.copyOf(result);
    }
}
