package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Result of the predicate used by execution, including the absence of an
 * admitted job. It owns no task or permission and never evaluates policy. */
public record OwnerAdmissionDecision(State state, String reason, Optional<OwnerWait> condition,
        long evaluatedAtTick, Map<String, Long> exclusions, List<OwnerAdmissionEvidence> evidence) {
    public OwnerAdmissionDecision(State state, String reason, Optional<OwnerWait> condition, long tick, Map<String, Long> exclusions) {
        this(state, reason, condition, tick, exclusions, List.of());
    }
    public OwnerAdmissionDecision withEvidence(List<OwnerAdmissionEvidence> values) {
        return new OwnerAdmissionDecision(state, reason, condition, evaluatedAtTick, exclusions, values);
    }
    public enum State { NOT_EVALUATED, PERMITTED, WAITING, DEFERRED, DECLINED, FAILED, OFFERED, ACCEPTED }
    public OwnerAdmissionDecision {
        Objects.requireNonNull(state); Objects.requireNonNull(reason); Objects.requireNonNull(condition);
        exclusions = Map.copyOf(exclusions); evidence = List.copyOf(evidence);
        if (evidence.size() > 24) throw new IllegalArgumentException("unbounded admission evidence");
        if (reason.isBlank() || reason.length() > 256 || evaluatedAtTick < 0 || exclusions.size() > 64
                || exclusions.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid admission decision");
        if (state == State.WAITING && condition.isEmpty()) throw new IllegalArgumentException("waiting admission requires its real dependency");
    }
    public boolean permitted() { return state == State.PERMITTED; }
    public static OwnerAdmissionDecision permitted(long tick) {
        return new OwnerAdmissionDecision(State.PERMITTED, "ADMISSIBLE", Optional.empty(), tick, Map.of());
    }
    public static OwnerAdmissionDecision declined(String reason, long tick) {
        return new OwnerAdmissionDecision(State.DECLINED, reason, Optional.empty(), tick, Map.of());
    }
}
