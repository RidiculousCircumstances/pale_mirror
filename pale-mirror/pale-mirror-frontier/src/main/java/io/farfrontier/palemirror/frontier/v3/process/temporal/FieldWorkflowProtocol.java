package io.farfrontier.palemirror.frontier.v3.process.temporal;

import java.util.*;

/** One admitted field visit. Cell execution and authoritative resources stay local. */
public final class FieldWorkflowProtocol {
    private FieldWorkflowProtocol() { }
    public enum Stage { EQUIP, CULTIVATE, DEPOSIT, CLOSE, DONE }
    public enum Kind { EQUIPPED, BOUNDARY, DEPOSIT_CLOSED, CARGO_EXHAUSTED, ABORTING, FINISHED }
    public record Order(String world, String home, String visit, String actor, String field, Stage initial) {
        public Order {
            for (var value : List.of(world, home, visit, actor, field))
                if (value.isBlank() || value.length() > 256) throw new IllegalArgumentException("invalid field visit identity");
            Objects.requireNonNull(initial);
            if (initial == Stage.DONE) throw new IllegalArgumentException("field visit cannot start completed");
        }
        public String workflowId() { return "field/" + world + "/" + home + "/" + visit; }
    }
    /** Independent current facts at a safe boundary, never a native success instruction. */
    public record Boundary(boolean workAllowed, boolean toolReady, int eligibleCells, int waitingCells, int cargo, int dispatchAt) {
        public Boundary {
            if (eligibleCells < 0 || waitingCells < 0 || cargo < 0 || cargo > 64 || dispatchAt < 1 || dispatchAt > 64)
                throw new IllegalArgumentException("invalid field boundary facts");
        }
        public boolean canContinue() { return workAllowed && toolReady && (eligibleCells > 0 || waitingCells > 0); }
        public boolean coordinatorNeeded() { return !canContinue() || cargo >= dispatchAt; }
    }
    public record Observation(String workflowId, long step, Stage stage, Kind kind, long tick,
            Boundary boundary, String evidence) {
        public Observation {
            Objects.requireNonNull(workflowId); Objects.requireNonNull(stage); Objects.requireNonNull(kind);
            Objects.requireNonNull(boundary); Objects.requireNonNull(evidence);
            if (workflowId.isBlank() || step < 1 || tick < 0 || evidence.isBlank() || evidence.length() > 4096
                    || stage == Stage.DONE || kind == Kind.EQUIPPED && stage != Stage.EQUIP
                    || kind == Kind.BOUNDARY && stage != Stage.CULTIVATE
                    || (kind == Kind.DEPOSIT_CLOSED || kind == Kind.CARGO_EXHAUSTED) && (stage != Stage.DEPOSIT || boundary.cargo() != 0)
                    || kind == Kind.FINISHED && stage != Stage.CLOSE)
                throw new IllegalArgumentException("invalid field process evidence");
        }
    }
    public record State(Order order, Stage stage, long step, boolean closingAfterDeposit, Observation last) {
        public State { Objects.requireNonNull(order); Objects.requireNonNull(stage); if (step < 1) throw new IllegalArgumentException("invalid field step"); }
    }
}
