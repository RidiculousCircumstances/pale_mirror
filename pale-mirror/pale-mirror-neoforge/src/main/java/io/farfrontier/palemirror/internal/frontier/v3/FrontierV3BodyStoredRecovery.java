package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/** Missing unload callbacks are a body-lifetime concern, independent of activity or scene. */
final class FrontierV3BodyStoredRecovery {
    private static final int MAX_BATCH = 256;
    private static final long MIN_REARM_TICKS = 20L;
    private static final Map<Object, Queue> QUEUES = new IdentityHashMap<>();
    private FrontierV3BodyStoredRecovery() { }

    static void forget(FrontierV3ServerRuntime<?, ?> runtime) { QUEUES.remove(runtime); }

    /** Existing bounded actor probes supply candidates; no additional full-world actor scan. */
    static void offer(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                      FrontierWorldState state, SubjectId actor) {
        var binding = state.fencedRecovery().current().get(ActorBodyId.recoveryBindingId(actor));
        if (binding == null || binding.phase() != FencedRecoveryPhase.RUNNING
                && binding.phase() != FencedRecoveryPhase.AMBIGUOUS) return;
        var location = state.actorLocations().get(actor);
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var entity = ActorBodyId.entityId(state.bootstrap().worldId(), actor);
        if (location == null || location.condition().status() != ActorLifeStatus.ALIVE
                || !permitsStoredProof(state, ledger, actor)
                || level.getEntity(entity) != null || FrontierV3AmbientPendingAdmissions.get(runtime, entity) != null) return;
        var epoch = FrontierV3EntityWriteEpochs.globalStamp(level);
        if (epoch.isEmpty()) return;
        var candidate = new Candidate(new ActorBodyId(actor, binding.authorityEpoch()), location, entity);
        var queue = QUEUES.computeIfAbsent(runtime, ignored -> new Queue());
        if (queue.pending.containsKey(actor) || queue.active != null && queue.active.candidates().containsKey(actor)
                || new Attempt(candidate, epoch.orElseThrow()).equals(queue.attempted.get(actor))) return;
        if (queue.pending.size() < MAX_BATCH) queue.pending.put(actor, new Probe(candidate, Optional.empty(), null));
    }

    /** Independent publications join the same bounded census, never a legacy world-image mirror. */
    static void offerIndependent(ServerLevel level, FrontierV3ResidentEnvironment environment,
            Supplier<Optional<FrontierV3StoredBodyDeparture.Access>> source) {
        var access = source.get().orElse(null); if (access == null) return;
        var state = access.body(); var actor = state.owner().subject();
        var binding = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
        if (binding == null || binding.phase() != FencedRecoveryPhase.RUNNING && binding.phase() != FencedRecoveryPhase.AMBIGUOUS
                || state.location().condition().status() != ActorLifeStatus.ALIVE) return;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        var recorded = ledger.bodyDeparture(actor); var entity = ActorBodyId.entityId(state.owner().world(), actor);
        if (ledger.hasDepartureConflict(actor) || ledger.returnRead(actor) || ledger.pendingAdoption(actor).isPresent()
                || (recorded.isPresent() ? !recorded.orElseThrow().current(state) || ledger.savedBodyDeparture(recorded.orElseThrow()) : ledger.hasBodyDeparture(actor))
                || level.getEntity(entity) != null || FrontierV3BodyInsertionJournal.get(level, state.owner().world(), actor) != null) return;
        var stamp = FrontierV3EntityWriteEpochs.globalStamp(level); if (stamp.isEmpty()) return;
        var candidate = new Candidate(new ActorBodyId(actor, binding.authorityEpoch()), state.location(), entity);
        var queue = QUEUES.computeIfAbsent(environment, ignored -> new Queue());
        if (queue.pending.containsKey(actor) || queue.active != null && queue.active.candidates().containsKey(actor)
                || new Attempt(candidate, stamp.orElseThrow(), Optional.of(access)).equals(queue.attempted.get(actor))) return;
        if (queue.pending.size() < MAX_BATCH) queue.pending.put(actor, new Probe(candidate, Optional.of(access), source));
    }

    /** An observed-but-unconfirmed unload needs the same positive disk proof as a missing callback. */
    static boolean permitsStoredProof(FrontierWorldState state, FrontierV3AmbientCarrierLedger ledger, SubjectId actor) {
        if (ledger.hasDepartureConflict(actor) || ledger.returnRead(actor)) return false;
        var recorded = ledger.bodyDeparture(actor);
        return recorded.isPresent() ? recorded.orElseThrow().current(state) && !ledger.savedBodyDeparture(recorded.orElseThrow())
                : !ledger.hasBodyDeparture(actor);
    }

    /** One bounded asynchronous census per batch; unresolved evidence rearms only when storage changes. */
    static void progress(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        progress(level, runtime, () -> runtime.decodedState().orElse(null), (candidate, proof, column, snapshot) ->
                FrontierV3ActorBodyController.confirmStoredDeparture(level, runtime, candidate.body(), candidate.location(), proof.census(), column, snapshot));
    }
    static void progressIndependent(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        progress(level, environment, environment::geometry, (candidate, proof, column, snapshot) -> {
            throw new IllegalStateException("resident stored-body probe lost its persistent-owner access");
        });
    }
    static void forgetIndependent(FrontierV3ResidentEnvironment environment) { QUEUES.remove(environment); }
    @FunctionalInterface private interface LegacyConfirmation {
        boolean confirm(Candidate candidate, FrontierV3StoredBodyEvidence.Proof proof, net.minecraft.world.level.ChunkPos column, FrontierV3StoredEntityInspection.StampedSnapshot snapshot);
    }
    private static void progress(ServerLevel level, Object owner, Supplier<FrontierWorldState> current, LegacyConfirmation legacy) {
        var queue = QUEUES.get(owner);
        if (queue == null || queue.lastProgressAt == level.getGameTime()) return;
        queue.lastProgressAt = level.getGameTime();
        if (queue.active != null) {
            if (!queue.active.future().isDone()) return;
            var active = queue.active;
            try {
                var proof = active.future().join();
                var budget = new FrontierV3PhysicalTransitionBudget(1_000_000L, System::nanoTime);
                int processed = 0;
                while (active.remaining.hasNext() && processed < 8 && budget.tryStart()) {
                    var probe = active.remaining.next(); processed++;
                    var candidate = probe.candidate();
                    var columns = proof.census().sightings().getOrDefault(candidate.entity(), Set.of());
                    if (columns.size() != 1) {
                        unresolved(candidate, columns.isEmpty() ? "SAVED_BODY_ABSENT" : "DUPLICATE_SAVED_BODY");
                        continue;
                    }
                    var column = columns.iterator().next();
                    var snapshot = proof.snapshots().get(column);
                    if (snapshot == null || level.areEntitiesLoaded(column.toLong())) continue;
                    boolean confirmed = probe.independent().isPresent()
                            ? FrontierV3StoredBodyDeparture.confirm(level, probe.independent().orElseThrow(), probe.source(), candidate.body(), proof.census(), column, snapshot)
                            : legacy.confirm(candidate, proof, column, snapshot);
                    if (confirmed)
                        PaleMirrorMod.LOGGER.info("PMV3_BODY_STORED_RECOVERY actor={} epoch={} column={} result=SAVED_DEPARTURE_PROVED",
                                candidate.body().actorId().value(), candidate.body().physicalEpoch(), column);
                    else unresolved(candidate, "STALE_OR_INCOMPLETE_BODY_EVIDENCE");
                }
                if (active.remaining.hasNext()) return;
                queue.active = null;
            } catch (CompletionException failure) {
                queue.active = null;
                PaleMirrorMod.LOGGER.warn("PMV3_BODY_STORED_RECOVERY batch={} reason={}", active.candidates().size(), failure.toString());
            }
        }
        if (queue.pending.isEmpty() || level.getGameTime() - queue.lastStartedAt < MIN_REARM_TICKS
                || FrontierV3DepartureReturnReadFence.anyReadPending(level)) return;
        var epoch = FrontierV3EntityWriteEpochs.globalStamp(level);
        if (epoch.isEmpty()) return;
        var selected = Map.copyOf(queue.pending); queue.pending.clear();
        // Retain only current-lifetime attempts. This is volatile evidence memory, not a new authority.
        var state = current.get();
        queue.attempted.keySet().removeIf(actor -> {
            var source = queue.independentSources.get(actor);
            return source == null ? state == null || !state.fencedRecovery().current().containsKey(ActorBodyId.recoveryBindingId(actor))
                    : source.get().filter(access -> access.body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(actor))).isEmpty();
        });
        queue.independentSources.keySet().retainAll(queue.attempted.keySet());
        selected.forEach((actor, probe) -> {
            queue.attempted.put(actor, new Attempt(probe.candidate(), epoch.orElseThrow(), probe.independent()));
            if (probe.independent().isPresent()) queue.independentSources.put(actor, probe.source());
        });
        var ids = selected.values().stream().map(Probe::candidate).map(Candidate::entity).collect(java.util.stream.Collectors.toSet());
        queue.lastStartedAt = level.getGameTime();
        queue.active = new Batch(selected, FrontierV3StoredBodyEvidence.inspect(level, ids));
    }

    /** Query one existing queue entry; diagnostics never offer work or allocate a queue. */
    static String diagnostic(FrontierV3ServerRuntime<?, ?> runtime, SubjectId actor) {
        var queue = QUEUES.get(runtime);
        if (queue == null) return "NOT_OFFERED";
        if (queue.pending.containsKey(actor)) return "QUEUED";
        if (queue.active != null && queue.active.candidates().containsKey(actor))
            return queue.active.future().isDone() ? "RESULT_READY" : "READING";
        return queue.attempted.containsKey(actor) ? "ATTEMPTED" : "NOT_OFFERED";
    }

    private static void unresolved(Candidate candidate, String reason) {
        PaleMirrorMod.LOGGER.warn("PMV3_BODY_STORED_RECOVERY actor={} epoch={} reason={}",
                candidate.body().actorId().value(), candidate.body().physicalEpoch(), reason);
    }
    record Candidate(ActorBodyId body, ActorLocation location, UUID entity) { }
    private record Probe(Candidate candidate, Optional<FrontierV3StoredBodyDeparture.Access> independent,
                         Supplier<Optional<FrontierV3StoredBodyDeparture.Access>> source) { }
    private record Attempt(Candidate candidate, long writeEpoch, Optional<FrontierV3StoredBodyDeparture.Access> independent) {
        Attempt(Candidate candidate, long writeEpoch) { this(candidate, writeEpoch, Optional.empty()); }
    }
    private static final class Batch {
        private final Map<SubjectId, Probe> candidates;
        private final CompletableFuture<FrontierV3StoredBodyEvidence.Proof> future;
        private final Iterator<Probe> remaining;
        Batch(Map<SubjectId, Probe> candidates, CompletableFuture<FrontierV3StoredBodyEvidence.Proof> future) {
            this.candidates = candidates; this.future = future; remaining = candidates.values().iterator();
        }
        Map<SubjectId, Probe> candidates() { return candidates; }
        CompletableFuture<FrontierV3StoredBodyEvidence.Proof> future() { return future; }
    }
    private static final class Queue {
        final Map<SubjectId, Probe> pending = new LinkedHashMap<>();
        final Map<SubjectId, Attempt> attempted = new HashMap<>();
        final Map<SubjectId, Supplier<Optional<FrontierV3StoredBodyDeparture.Access>>> independentSources = new HashMap<>();
        Batch active;
        long lastStartedAt = -MIN_REARM_TICKS;
        long lastProgressAt = Long.MIN_VALUE;
    }
}
