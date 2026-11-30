package io.farfrontier.palemirror.frontier.v3.process.temporal;

import java.util.*;

/** Value-only external execution protocol. No actor references or live world state. */
public final class BreadWorkflowProtocol {
    private BreadWorkflowProtocol() { }
    public enum Stage { SUPPLY, BAKE, STORE, DONE, NO_DELIVERY, CANCELLED }
    public enum ProgressKind { WAITING_RESOURCES, ALLOCATED, RUNNING, REPLAN_REQUIRED, CANCELLED }
    public record Progress(String workflowId, long allocation, long tick, ProgressKind kind, String reason) {
        public Progress {
            Objects.requireNonNull(workflowId); Objects.requireNonNull(kind); Objects.requireNonNull(reason);
            if (workflowId.isBlank() || allocation < 0 || tick < 0 || reason.length() > 2048) throw new IllegalArgumentException("invalid production progress");
        }
        public boolean sameCondition(Progress other) { return other != null && workflowId.equals(other.workflowId) && kind == other.kind && reason.equals(other.reason); }
    }
    /** sequence is an opaque positive execution-attempt identity, not the
     * physical station revision. The immutable plan carries that revision.
     * HTTP retries and checkpoint recovery keep this same complete Order. */
    public record Order(String world, String home, String station, long sequence, String output, String plan) {
        public Order {
            for (var value : List.of(world, home, station, output, plan)) if (value.isBlank()) throw new IllegalArgumentException("empty bread order identity");
            if (sequence < 1 || plan.length() > 65536) throw new IllegalArgumentException("invalid bread plan");
        }
        public String workflowId() { return "bread/" + world + "/" + home + "/" + station + "/" + sequence; }
    }
    public record Observation(String workflowId, Stage stage, long tick, int quantity, String evidence) {
        public Observation {
            Objects.requireNonNull(workflowId); Objects.requireNonNull(stage); Objects.requireNonNull(evidence);
            if (workflowId.isBlank() || !Set.of(Stage.SUPPLY, Stage.BAKE, Stage.STORE).contains(stage) || tick < 0 || quantity < 0 || quantity == 0 && stage != Stage.STORE || quantity > 64 || evidence.isBlank() || evidence.length() > 4096)
                throw new IllegalArgumentException("invalid bread stage evidence");
        }
    }
    public record State(Order order, Stage stage, List<Observation> evidence, Progress progress) {
        public State(Order order, Stage stage, List<Observation> evidence) { this(order, stage, evidence, null); }
        public State { Objects.requireNonNull(order); Objects.requireNonNull(stage); evidence = List.copyOf(evidence); }
    }
}
