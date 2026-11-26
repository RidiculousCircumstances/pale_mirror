package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Retained wakes for admitted courier jobs. Physical and stock authority still
 * come from the current owner projections at the point of service. */
final class FrontierV3CourierContinuations {
    private final ConcurrentHashMap<SubjectId, ActorExecutionId> pending = new ConcurrentHashMap<>();
    private final FrontierV3FairTurn<SubjectId> turns = new FrontierV3FairTurn<>();

    boolean signal(ActorExecutionId execution) {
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
        return pending.remove(execution.actorId(), execution);
    }

    List<ActorExecutionId> eligible(Function<SubjectId, ActorExecutionId> current, Optional<ActorExecutionId> stockHolder) {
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
