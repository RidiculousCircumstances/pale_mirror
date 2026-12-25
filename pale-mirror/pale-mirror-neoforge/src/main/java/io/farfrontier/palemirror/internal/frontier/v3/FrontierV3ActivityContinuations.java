package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.BooleanSupplier;

/** Retained wakes for admitted activities. Physical and stock authority still
 * come from the current owner projections at the point of service. */
final class FrontierV3ActivityContinuations {
    private final ConcurrentHashMap<SubjectId, ActorExecutionId> pending = new ConcurrentHashMap<>();
    enum Phase { WAITING, QUEUED_FOR_REVIEW }
    record Observation(ActorExecutionId execution, Optional<OwnerWait> condition, Phase phase) {
        Observation(ActorExecutionId execution, OwnerWait condition, Phase phase) { this(execution, Optional.of(condition), phase); }
        Observation {
            java.util.Objects.requireNonNull(execution); java.util.Objects.requireNonNull(condition); java.util.Objects.requireNonNull(phase);
            if (condition.isEmpty() && phase != Phase.QUEUED_FOR_REVIEW) throw new IllegalArgumentException("unobserved prerequisite is not a wait");
        }
    }
    private record Waiting(ActorExecutionId execution, OwnerWait condition, BooleanSupplier ready) { }
    private final ConcurrentHashMap<SubjectId, Waiting> waiting = new ConcurrentHashMap<>();
    private final FrontierV3FairTurn<SubjectId> turns = new FrontierV3FairTurn<>();
    private final java.util.function.BiConsumer<Observation, String> observer;
    private final java.util.concurrent.atomic.AtomicBoolean observerFailed = new java.util.concurrent.atomic.AtomicBoolean();
    FrontierV3ActivityContinuations() { observer = null; }
    FrontierV3ActivityContinuations(java.util.function.BiConsumer<Observation, String> observer) { this.observer = observer; }
    static FrontierV3ActivityContinuations traced(CanonicalOwnerId owner, String channel, Supplier<ActivityTrace.Scope> scope) {
        return new FrontierV3ActivityContinuations((observation, phase) -> trace(scope.get(), owner, channel, observation, phase));
    }

    static void trace(ActivityTrace.Scope scope, CanonicalOwnerId owner, String channel, Observation observation, String phase) {
        if (scope == null || !ActivityTrace.enabled(scope)) return;
        var facts = new TreeMap<String, Object>();
        facts.put("consumer", owner.toString());
        facts.put("channel", channel);
        facts.put("queuePhase", observation.phase().name());
        if (observation.condition().isEmpty()) {
            facts.put("statusSource", "ACTUAL_CONTINUATION_QUEUE");
            ActivityTrace.record(scope, observation.execution(), "owner-service", ActivityTrace.Kind.STATE, phase, "OWNER_SERVICE_QUEUED",
                    observation.execution().toString(), -1, -1, "REVIEW", facts);
            return;
        }
        var condition = observation.condition().orElseThrow();
        var dependency = condition.dependency();
        facts.put("sinceTick", condition.sinceTick());
        facts.put("expectedResult", condition.expectedResult().name());
        facts.put("dependencyType", dependency.getClass().getSimpleName());
        facts.put("producers", dependency.producers().stream().map(Object::toString).sorted().toList());
        String resultKey = switch (dependency) {
            case OwnerOperationDependency value -> value.resultKey();
            case OwnerNativeEffectDependency value -> value.resultKey();
            case OwnerStockRequestDependency value -> {
                facts.put("producer", value.request().target().toString());
                facts.put("replyOwner", value.replyOwner().toString());
                yield value.resultKey();
            }
            case OwnerReplyDependency value -> value.resultKey();
            case OwnerCalculationDependency value -> value.resultKey();
            case OwnerCalculationPartDependency value -> value.resultKey();
            case OwnerWorkResultDependency value -> value.resultKey();
            case OwnerProductionPlanDependency value -> value.resultKey();
            case OwnerNavigationDependency value -> value.calculation().resultKey() + "/navigation";
            case OwnerReviewDependency value -> {
                value.deadline().ifPresent(deadline -> facts.put("deadlineTick", deadline));
                facts.put("observedVersions", versions(value.publications()));
                yield "review/" + versions(value.publications()) + "/" + value.deadline();
            }
            case OwnerVersionDependency value -> {
                facts.put("observedVersions", versions(value));
                yield "publication/" + versions(value);
            }
            case OwnerResultDependency value -> {
                facts.put("observedVersions", versions(value.reconsideration()));
                yield switch (value.result()) {
                    case OwnerOperationDependency operation -> operation.resultKey();
                    case OwnerNativeEffectDependency effect -> effect.resultKey();
                    default -> throw new IllegalArgumentException("unsupported exact result");
                };
            }
            case OwnerPublicationDependency value -> "publication/" + facts.get("producers");
        };
        facts.put("resultKey", resultKey);
        ActivityTrace.record(scope, observation.execution(), "owner-continuation", ActivityTrace.Kind.STATE, phase, condition.reason(), resultKey,
                phase.equals("ARMED") ? condition.sinceTick() : -1, -1, "REVIEW", facts);
    }

    private static Map<String, Long> versions(OwnerVersionDependency dependency) {
        var result = new TreeMap<String, Long>();
        dependency.observed().forEach((owner, revision) -> result.put(owner.toString(), revision));
        return result;
    }

    private void observe(Waiting value, String phase) {
        if (value != null && observer != null && !observerFailed.get()) observe(new Observation(value.execution(), value.condition(), value.execution().equals(pending.get(value.execution().actorId()))
                ? Phase.QUEUED_FOR_REVIEW : Phase.WAITING), phase);
    }
    private void observe(Observation observation, String phase) {
        if (observer == null || observerFailed.get()) return;
        try { observer.accept(observation, phase); }
        catch (RuntimeException failure) {
            if (observerFailed.compareAndSet(false, true)) org.slf4j.LoggerFactory.getLogger(FrontierV3ActivityContinuations.class)
                    .warn("PMV3_ACTIVITY_OBSERVER_FAILED executionContinues=true", failure);
        }
    }

    boolean signal(ActorExecutionId execution) {
        discardWait(execution, true, "SUPERSEDED");
        var previous = pending.putIfAbsent(execution.actorId(), execution);
        boolean added = previous == null || previous.generation() < execution.generation() && advanceGeneration(execution);
        if (added && observer != null && !observerFailed.get() && !waiting.containsKey(execution.actorId()))
            observe(new Observation(execution, Optional.empty(), Phase.QUEUED_FOR_REVIEW), "QUEUED");
        return added;
    }

    private boolean advanceGeneration(ActorExecutionId execution) {
        return pending.compute(execution.actorId(), (actor, before) ->
                before == null || before.generation() < execution.generation() ? execution : before) == execution;
    }

    boolean hasReady() { return !pending.isEmpty(); }

    boolean consume(ActorExecutionId execution) { return consume(execution, "CONSUMED"); }
    boolean consume(ActorExecutionId execution, String phase) {
        if (!pending.remove(execution.actorId(), execution)) return false;
        var retained = waiting.get(execution.actorId());
        if (observer != null && !observerFailed.get() && (retained == null || !retained.execution().equals(execution)))
            observe(new Observation(execution, Optional.empty(), Phase.QUEUED_FOR_REVIEW), phase);
        discardWait(execution, false, phase);
        return true;
    }
    private void discardWait(ActorExecutionId execution, boolean olderGeneration, String phase) {
        while (true) {
            var value = waiting.get(execution.actorId());
            if (value == null || (olderGeneration ? value.execution().generation() >= execution.generation()
                    : !value.execution().equals(execution))) return;
            // Optional serialization/logging runs outside the concurrent map's
            // atomic update. A replacement cannot be removed by a stale read.
            if (waiting.remove(execution.actorId(), value)) { observe(value, phase); return; }
        }
    }

    /** Arm before re-reading readiness. A response published before/during
     * registration is observed here; a previously queued wake is never erased. */
    boolean await(ActorExecutionId execution, OwnerWait condition, BooleanSupplier ready) {
        var previous = waiting.get(execution.actorId());
        if (previous != null && previous.execution().equals(execution) && previous.condition().sameCondition(condition))
            return ready(previous);
        var candidate = new Waiting(execution, condition, ready);
        var retained = waiting.compute(execution.actorId(), (actor, before) -> {
            if (before == null || before.execution().generation() < execution.generation()) return candidate;
            if (before.execution().equals(execution)) return before.condition().sameCondition(condition) ? before : candidate;
            return before;
        });
        if (retained != previous && retained == candidate) {
            if (previous != null) observe(previous, "REPLACED");
            observe(retained, "ARMED");
        }
        return retained.execution().equals(execution) && ready(retained);
    }
    private boolean ready(Waiting value) {
        if (!value.ready().getAsBoolean()) return false;
        observe(value, "CONDITION_READY"); return requestService(value.execution());
    }

    /** An attempted service found a different prerequisite. Arm before the
     * readiness reread, so a publication racing this replacement is observed. */
    boolean defer(ActorExecutionId execution, OwnerWait condition, BooleanSupplier ready) {
        pending.remove(execution.actorId(), execution);
        return await(execution, condition, ready);
    }

    /** The future is the result authority. Exact callback matching prevents an
     * abandoned attempt from scheduling its replacement under a reused key. */
    boolean awaitCompletion(ActorExecutionId execution, OwnerWait condition,
            java.util.concurrent.CompletableFuture<?> result, Runnable service) {
        var previous = waiting.get(execution.actorId());
        boolean attach = previous == null || !previous.execution().equals(execution) || !previous.condition().sameCondition(condition);
        boolean ready = await(execution, condition, result::isDone);
        if (attach) result.whenComplete((ignored, failure) -> {
            if (completed(execution, condition)) service.run();
        });
        return ready;
    }

    boolean completed(ActorExecutionId execution, OwnerWait condition) {
        var retained = waiting.get(execution.actorId());
        return retained != null && retained.execution().equals(execution) && retained.condition().sameCondition(condition)
                && ready(retained);
    }

    boolean requestService(ActorExecutionId execution) {
        signal(execution);
        // A retained pending wake may have been parked. Its presence does not
        // prove that the caller still has a service turn in the main queue.
        return execution.equals(pending.get(execution.actorId()));
    }

    /** Publishers supply only identity. The consuming domain supplies the
     * exact readiness predicate over its current authoritative publications. */
    boolean published(CanonicalOwnerId producer) {
        boolean signalled = false;
        for (var value : waiting.values()) if (value.condition().dependency().observes(producer)) signalled |= ready(value);
        return signalled;
    }

    Optional<OwnerDependency> dependency(ActorExecutionId execution) {
        return Optional.ofNullable(waiting.get(execution.actorId())).filter(value -> value.execution().equals(execution)).map(value -> value.condition().dependency());
    }

    /** Copies scheduling records only; inspection never evaluates readiness. */
    List<Observation> observations() {
        var queued = java.util.Map.copyOf(pending);
        var result = new java.util.HashMap<ActorExecutionId, Observation>();
        waiting.values().forEach(value -> result.put(value.execution(), new Observation(value.execution(), value.condition(),
                value.execution().equals(queued.get(value.execution().actorId())) ? Phase.QUEUED_FOR_REVIEW : Phase.WAITING)));
        queued.values().forEach(execution -> result.putIfAbsent(execution, new Observation(execution, Optional.empty(), Phase.QUEUED_FOR_REVIEW)));
        return result.values().stream().sorted(java.util.Comparator.comparing((Observation value) -> value.execution().actorId())
                .thenComparingLong(value -> value.execution().generation())).toList();
    }

    List<ActorExecutionId> eligible(Function<SubjectId, ActorExecutionId> current, Optional<ActorExecutionId> stockHolder) {
        waiting.forEach((actor, value) -> {
            if (!value.execution().equals(current.apply(actor)) && waiting.remove(actor, value)) observe(value, "SUPERSEDED");
        });
        return pending.values().stream().filter(execution -> {
            if (execution.equals(current.apply(execution.actorId()))) return stockHolder.isEmpty() || stockHolder.orElseThrow().equals(execution);
            consume(execution, "SUPERSEDED");
            return false;
        }).toList();
    }

    Optional<ActorExecutionId> next(List<ActorExecutionId> eligible) {
        return turns.next(eligible, ActorExecutionId::actorId).filter(this::consume);
    }

    Optional<ActorExecutionId> select(List<ActorExecutionId> eligible) {
        return turns.next(eligible, ActorExecutionId::actorId);
    }
}
