package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** The same completed work can have a material credit and exact tool wear.
 * Source adoption requires every declared consequence, never merely a wake. */
public record OwnerWorkResultDependency(OwnedWorkEffect effect, Optional<ExactEquipmentChange.WorkUsed> tool,
        Optional<ResourceExtractionAccrued> output) implements OwnerDependency {
    /** PENDING means no matching consequence in the captured publication,
     * not evidence that its producer is currently computing or admitted. */
    public enum Status { NOT_REQUIRED, PUBLICATION_UNKNOWN, PENDING, CONFIRMED }
    public record Part(Status status, Optional<OwnerOperationDependency> result) {
        public boolean confirmed() { return status == Status.NOT_REQUIRED || status == Status.CONFIRMED; }
    }
    public record Observation(Part material, Part tool) {
        public boolean ready() { return material.confirmed() && tool.confirmed(); }
        public boolean completeEvidence() { return material.status() != Status.PUBLICATION_UNKNOWN && tool.status() != Status.PUBLICATION_UNKNOWN; }
    }
    public OwnerWorkResultDependency {
        Objects.requireNonNull(effect); Objects.requireNonNull(tool); Objects.requireNonNull(output);
        if (tool.filter(value -> !value.effect().equals(effect)).isPresent() || output.filter(value -> !value.effect().equals(effect)).isPresent())
            throw new IllegalArgumentException("work result combines different completed effects");
    }
    public static String resultKey(OwnedWorkEffect effect) {
        var producer = effect.source().producer();
        return "work-result:" + producer.world().value() + "/" + producer.kind().wireTag() + "/" + producer.subject().value() + "/" + effect.intent();
    }
    public String resultKey() { return resultKey(effect); }
    @Override public Set<CanonicalOwnerId> producers() {
        var result = new HashSet<CanonicalOwnerId>(); tool.ifPresent(value -> result.add(value.target())); output.ifPresent(value -> result.add(value.target()));
        return Set.copyOf(result);
    }
    /** Reads immutable peer publications. It does not send requests, inspect the
     * world, mutate stock or reinterpret a newer receipt as this exact result. */
    public Observation observe(Optional<ResourceStockState> stock, Optional<ExactEquipmentState> equipment) {
        var material = output.map(request -> {
            var result = new OwnerOperationDependency(request.target(), request.operation());
            var peer = stock.filter(value -> value.owner().equals(request.target()));
            return new Part(peer.isEmpty() ? Status.PUBLICATION_UNKNOWN : peer.orElseThrow().accepted(request) ? Status.CONFIRMED : Status.PENDING, Optional.of(result));
        }).orElseGet(() -> new Part(Status.NOT_REQUIRED, Optional.empty()));
        var wear = tool.map(request -> {
            var result = new OwnerOperationDependency(request.target(), request.operation());
            var peer = equipment.filter(value -> value.owner().equals(request.target()));
            return new Part(peer.isEmpty() ? Status.PUBLICATION_UNKNOWN : peer.orElseThrow().lastWork().equals(Optional.of(request)) ? Status.CONFIRMED : Status.PENDING, Optional.of(result));
        }).orElseGet(() -> new Part(Status.NOT_REQUIRED, Optional.empty()));
        return new Observation(material, wear);
    }
}
