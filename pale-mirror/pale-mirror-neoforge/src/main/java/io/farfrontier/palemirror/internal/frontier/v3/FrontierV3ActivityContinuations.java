package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationDependency;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.BooleanSupplier;

/** Retained wakes for admitted activities. Physical and stock authority still
 * come from the current owner projections at the point of service. */
final class FrontierV3ActivityContinuations {
    private final ConcurrentHashMap<SubjectId, ActorExecutionId> pending = new ConcurrentHashMap<>();
    private record Waiting(ActorExecutionId execution, OwnerOperationDependency dependency, BooleanSupplier ready) { }
    private final ConcurrentHashMap<SubjectId, Waiting> waiting = new ConcurrentHashMap<>();
    private final FrontierV3FairTurn<SubjectId> turns = new FrontierV3FairTurn<>();

    boolean signal(ActorExecutionId execution) {
        waiting.computeIfPresent(execution.actorId(), (actor, before) -> before.execution().generation() <= execution.generation() ? null : before);
        var previous = pending.putIfAbsent(execution.actorId(), execution);
        return previous == null || previous.generation() < execution.generation()
                && advanceGeneration(execution);
    }

    private boolean advanceGeneration(ActorExecutionId execution) {
        return pending.compute(execution.actorId(), (actor, before) ->
                before == null || before.generation() < execution.generation() ? execution : before) == execution;
    }

    boolean hasReady() { return !pending.isEmpty(); }

    boolean consume(ActorExecutionId execution) {
        waiting.computeIfPresent(execution.actorId(), (actor, before) -> before.execution().equals(execution) ? null : before);
        return pending.remove(execution.actorId(), execution);
    }

    /** Arm before re-reading readiness. A response published before/during
     * registration is observed here; a previously queued wake is never erased. */
    boolean await(ActorExecutionId execution, OwnerOperationDependency dependency, BooleanSupplier ready) {
        var previous = waiting.get(execution.actorId());
        if (previous != null && previous.execution().equals(execution) && previous.dependency().equals(dependency))
            return previous.ready().getAsBoolean() && requestService(execution);
        var candidate = new Waiting(execution, dependency, ready);
        var retained = waiting.compute(execution.actorId(), (actor, before) -> {
            if (before == null || before.execution().generation() < execution.generation()) return candidate;
            if (before.execution().equals(execution)) return before.dependency().equals(dependency) ? before : candidate;
            return before;
        });
        return retained.execution().equals(execution) && retained.ready().getAsBoolean() && requestService(execution);
    }

    private boolean requestService(ActorExecutionId execution) {
        signal(execution);
        // A retained pending wake may have been parked. Its presence does not
        // prove that the caller still has a service turn in the main queue.
        return execution.equals(pending.get(execution.actorId()));
    }

    /** Publishers supply only identity. The consuming domain supplies the
     * exact readiness predicate over its current authoritative publications. */
    boolean published(CanonicalOwnerId producer) {
        boolean signalled = false;
        for (var value : waiting.values()) if (value.dependency().producer().equals(producer) && value.ready().getAsBoolean())
            signalled |= requestService(value.execution());
        return signalled;
    }

    Optional<OwnerOperationDependency> dependency(ActorExecutionId execution) {
        return Optional.ofNullable(waiting.get(execution.actorId())).filter(value -> value.execution().equals(execution)).map(Waiting::dependency);
    }

    List<ActorExecutionId> eligible(Function<SubjectId, ActorExecutionId> current, Optional<ActorExecutionId> stockHolder) {
        waiting.forEach((actor, value) -> { if (!value.execution().equals(current.apply(actor))) waiting.remove(actor, value); });
        return pending.values().stream().filter(execution -> {
            if (execution.equals(current.apply(execution.actorId()))) return stockHolder.isEmpty() || stockHolder.orElseThrow().equals(execution);
            consume(execution);
            return false;
        }).toList();
    }

    Optional<ActorExecutionId> next(List<ActorExecutionId> eligible) {
        return turns.next(eligible, ActorExecutionId::actorId).filter(this::consume);
    }
}
