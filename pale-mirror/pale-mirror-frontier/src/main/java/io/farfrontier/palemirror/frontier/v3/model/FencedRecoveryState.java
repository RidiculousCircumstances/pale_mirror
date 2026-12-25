package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Durable, exact recovery authority. This is deliberately not a second roster, inventory or
 * effect ledger: it only fences which physical projection may speak for an already-owned asset.
 */
public record FencedRecoveryState(Map<SubjectId, FencedRecoveryBinding> current,
                                  Map<SubjectId, FencedRecoveryTombstone> tombstones,
                                  long retiredEpochFloor) {
    public static final int MAX_BINDINGS = 4_096;

    public FencedRecoveryState {
        if (retiredEpochFloor < 0L) throw new IllegalArgumentException("negative compacted recovery epoch floor");
        current = Map.copyOf(Objects.requireNonNull(current, "current recovery bindings"));
        tombstones = Map.copyOf(Objects.requireNonNull(tombstones, "recovery tombstones"));
        if (current.size() + tombstones.size() > MAX_BINDINGS) throw new IllegalArgumentException("recovery retention limit exceeded");
        for (Map.Entry<SubjectId, FencedRecoveryBinding> entry : current.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().bindingId())) throw new IllegalArgumentException("recovery binding key is not exact");
            FencedRecoveryTombstone tombstone = tombstones.get(entry.getKey());
            if (tombstone != null && (tombstone.asset() != entry.getValue().asset()
                    || entry.getValue().authorityEpoch() <= tombstone.retiredEpoch())) {
                throw new IllegalArgumentException("current recovery authority does not supersede its tombstone");
            }
        }
        for (Map.Entry<SubjectId, FencedRecoveryTombstone> entry : tombstones.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().bindingId())) throw new IllegalArgumentException("recovery tombstone key is not exact");
        }
    }

    public static FencedRecoveryState empty() { return new FencedRecoveryState(Map.of(), Map.of(), 0L); }


    /** Only the exact terminal owner can introduce a still-unacknowledged cleanup. */

    /** Live cargo authority reserves space for its eventual cleanup before materialization. */


    /** Monotonic allocator for an exact binding identity; callers never infer an epoch from a scene revision. */
    public long nextEpoch(SubjectId bindingId) {
        Objects.requireNonNull(bindingId, "recovery binding id");
        FencedRecoveryBinding live = current.get(bindingId);
        FencedRecoveryTombstone retired = tombstones.get(bindingId);
        long prior = Math.max(retiredEpochFloor, Math.max(live == null ? 0L : live.authorityEpoch(),
                retired == null ? 0L : retired.retiredEpoch()));
        if (prior == Long.MAX_VALUE) throw new IllegalArgumentException("recovery authority epoch is exhausted");
        return prior + 1L;
    }

    public FencedRecoveryState prepare(FencedRecoveryBinding binding) {
        Objects.requireNonNull(binding, "recovery binding"); binding.require(FencedRecoveryPhase.PREPARED);
        if (current.containsKey(binding.bindingId())) throw new IllegalArgumentException("recovery binding is already current");
        if (binding.authorityEpoch() < nextEpoch(binding.bindingId())) throw new IllegalArgumentException("recovery binding reuses retained authority epoch");
        FencedRecoveryTombstone prior = tombstones.get(binding.bindingId());
        if (prior != null && (prior.asset() != binding.asset() || binding.authorityEpoch() <= prior.retiredEpoch())) {
            throw new IllegalArgumentException("recovery binding reuses a stale authority epoch or owner");
        }
        // Detailed terminal history is bounded. Its compacted epoch floor remains durable:
        // rejecting unknown late loads alone does not prevent allocating their old epoch again.
        // Make room atomically with the new authority; never discard the numeric fence.
        FencedRecoveryState retained = compactForNewBinding(binding);
        Map<SubjectId, FencedRecoveryBinding> next = new LinkedHashMap<>(retained.current); next.put(binding.bindingId(), binding);
        return new FencedRecoveryState(next, retained.tombstones, retained.retiredEpochFloor);
    }

    /**
     * An attributed conflict-resolution boundary fences the unresolved projection before it
     * prepares its exact successor.  It is deliberately unavailable for running or observed
     * authority: only an ambiguous local consequence can be superseded without inventing its
     * postcondition.
     */
    FencedRecoveryState supersedeAmbiguous(FencedRecoveryBinding successor, String reason) {
        Objects.requireNonNull(successor, "recovery successor"); Objects.requireNonNull(reason, "recovery supersession reason");
        successor.require(FencedRecoveryPhase.PREPARED);
        FencedRecoveryBinding prior = current.get(successor.bindingId());
        if (prior == null || prior.phase() != FencedRecoveryPhase.AMBIGUOUS || prior.asset() != successor.asset()
                || !prior.ownerId().equals(successor.ownerId()) || prior.ownerRevision() != successor.ownerRevision()
                || successor.authorityEpoch() != nextEpoch(prior.bindingId())) {
            throw new IllegalArgumentException("recovery successor lacks exact ambiguous authority");
        }
        return retire(prior, FencedRecoveryDisposition.REJECT_STALE, reason).prepare(successor);
    }

    public FencedRecoveryState running(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch); return replace(binding.running());
    }
    public FencedRecoveryState observed(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch); return replace(binding.observed());
    }
    public FencedRecoveryState inspectedObserved(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch); return replace(binding.inspectedObserved());
    }
    public FencedRecoveryState inspectedRunning(SubjectId bindingId, long epoch) {
        return replace(requireCurrent(bindingId, epoch).inspectedRunning());
    }
    public FencedRecoveryState confirm(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch).confirmed();
        return retire(binding, FencedRecoveryDisposition.REJECT_STALE, "confirmed");
    }
    /** A causal container removal cannot be replayed as another projection at the same socket. */
    FencedRecoveryState retireObservedContainerRemoval(SubjectId bindingId, long epoch, SubjectId owner) {
        var binding = requireCurrent(bindingId, epoch);
        if (binding.asset() != FencedRecoveryAsset.CONTAINER || !binding.ownerId().equals(owner)
                || binding.phase() != FencedRecoveryPhase.RUNNING)
            throw new IllegalArgumentException("container removal lacks current running recovery authority");
        return retire(binding, FencedRecoveryDisposition.REJECT_STALE, "observed-container-removal");
    }
    /** Positive saved-body absence is not a rollback of a reversible effect checkpoint. */
    FencedRecoveryState retireObservedBodyAbsence(SubjectId bindingId, long epoch, SubjectId actor) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (binding.asset() != FencedRecoveryAsset.BODY || !binding.ownerId().equals(actor)
                || binding.ownerRevision() != 0L
                || binding.phase() != FencedRecoveryPhase.RUNNING && binding.phase() != FencedRecoveryPhase.AMBIGUOUS)
            throw new IllegalArgumentException("saved absence requires one exact admitted actor body");
        return retire(binding, FencedRecoveryDisposition.RESUME_COLD, "observed-saved-body-absence");
    }
    /** Exact observed death is terminal even if work was unstarted or recovery ambiguous. */
    FencedRecoveryState retireObservedBodyDeath(SubjectId bindingId, long epoch, SubjectId owner, long revision) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (binding.asset() != FencedRecoveryAsset.BODY || !binding.ownerId().equals(owner)
                || binding.ownerRevision() != revision) throw new IllegalArgumentException("death lacks exact body recovery authority");
        return retire(binding, FencedRecoveryDisposition.REJECT_STALE, "observed-body-death");
    }
    /**
     * Retires an unstarted effect because its exact canonical successor now owns the result.
     * This is neither a physical observation nor an ambiguity: a late projection of the old
     * effect is stale by construction and must not replay it.
     */
    public FencedRecoveryState compose(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        binding.require(FencedRecoveryPhase.PREPARED);
        return retire(binding, FencedRecoveryDisposition.REJECT_STALE, "canonical-composition");
    }
    /** Owning family has discharged every retained native effect and resource obligation.
     * This abandons the original work; it never fabricates its successful postcondition. */
    FencedRecoveryState retireSettledOwnerEffect(SubjectId bindingId, long epoch, SubjectId owner) {
        var binding = requireCurrent(bindingId, epoch);
        if (binding.asset() != FencedRecoveryAsset.EFFECT || !binding.ownerId().equals(owner))
            throw new IllegalArgumentException("settled owner retirement has a foreign effect fence");
        return retire(binding, FencedRecoveryDisposition.ABANDON, "owner-aftermath-settled");
    }
    /** Retain the last real saved-body absence while fencing a skipped, never-inserted incarnation. */
    FencedRecoveryState cancelBodyPreparation(SubjectId bindingId, long epoch, SubjectId actor) {
        var binding=requireCurrent(bindingId,epoch);
        if(binding.asset()!=FencedRecoveryAsset.BODY || binding.phase()!=FencedRecoveryPhase.PREPARED || !binding.ownerId().equals(actor))
            throw new IllegalArgumentException("body preparation cancellation lacks its exact unstarted incarnation");
        var next=new LinkedHashMap<>(current);next.remove(bindingId);
        return new FencedRecoveryState(next,tombstones,Math.max(retiredEpochFloor,epoch));
    }
    public static final String CANCELLED_BEFORE_EFFECT = "cancelled-before-effect";
    /** A distinct durable fact: the physical attempt was never begun. */
    public FencedRecoveryState cancelBeforeEffect(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (binding.phase() != FencedRecoveryPhase.PREPARED)
            throw new IllegalArgumentException("pre-effect cancellation requires an unbegun physical binding");
        return retire(binding, FencedRecoveryDisposition.CANCELLED_BEFORE_EFFECT, CANCELLED_BEFORE_EFFECT);
    }
    /** Terminal local owner disposition; it never becomes restart ambiguity or a new claim. */
    public FencedRecoveryState conflict(SubjectId bindingId, long epoch, String reason) {
        Objects.requireNonNull(reason, "recovery conflict reason");
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (binding.phase() == FencedRecoveryPhase.CONFIRMED || binding.phase() == FencedRecoveryPhase.AMBIGUOUS) {
            throw new IllegalArgumentException("only a current physical attempt may be terminally conflicted");
        }
        return retire(binding, FencedRecoveryDisposition.ABANDON, reason);
    }
    /** Only a declared reversible checkpoint may return to COLD without inspecting an old projection. */
    public FencedRecoveryState revokeToCold(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (!binding.reversibleCheckpoint() || (binding.phase() != FencedRecoveryPhase.PREPARED && binding.phase() != FencedRecoveryPhase.RUNNING)) {
            throw new IllegalArgumentException("only unconfirmed reversible checkpoint authority may resume cold");
        }
        return retire(binding, FencedRecoveryDisposition.RESUME_COLD, "revoked-to-cold");
    }
    public FencedRecoveryState ambiguous(SubjectId bindingId, long epoch, String reason, FencedRecoveryDisposition action) {
        Objects.requireNonNull(reason, "recovery ambiguity reason"); Objects.requireNonNull(action, "recovery ambiguity action");
        return replace(requireCurrent(bindingId, epoch).ambiguous(reason, action));
    }
    /** Bounded terminal policy: the owning process may abandon only after the local inspection budget. */
    public FencedRecoveryState abandon(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = requireCurrent(bindingId, epoch);
        if (binding.phase() != FencedRecoveryPhase.AMBIGUOUS || binding.recoveryAttempts() < FencedRecoveryBinding.MAX_RECOVERY_ATTEMPTS) {
            throw new IllegalArgumentException("recovery ambiguity has not reached its abandonment policy");
        }
        return retire(binding, FencedRecoveryDisposition.ABANDON, binding.reason());
    }
    /** Read-only natural-load guard; it never adopts a projection or creates a domain event. */
    public FencedRecoveryDisposition lateLoad(SubjectId bindingId, FencedRecoveryAsset asset, SubjectId ownerId, long epoch) {
        Objects.requireNonNull(bindingId, "late binding id"); Objects.requireNonNull(asset, "late asset"); Objects.requireNonNull(ownerId, "late owner");
        FencedRecoveryBinding binding = current.get(bindingId);
        if (binding != null && binding.asset() == asset && binding.ownerId().equals(ownerId) && binding.authorityEpoch() == epoch) return FencedRecoveryDisposition.RECLAIM;
        FencedRecoveryTombstone tombstone = tombstones.get(bindingId);
        if (tombstone != null && tombstone.asset() == asset && tombstone.ownerId().equals(ownerId) && epoch <= tombstone.retiredEpoch()) {
            return FencedRecoveryDisposition.REJECT_STALE;
        }
        return FencedRecoveryDisposition.REJECT_STALE;
    }
    /** Explicit retention compaction cannot forget current authority and only drops supplied terminal tombstones. */
    public FencedRecoveryState compactTombstones(java.util.Set<SubjectId> ids) {
        Objects.requireNonNull(ids, "recovery tombstone ids");
        Map<SubjectId, FencedRecoveryTombstone> next = new LinkedHashMap<>(tombstones);
        long floor = retiredEpochFloor;
        for (SubjectId id : ids) {
            if (current.containsKey(id)) throw new IllegalArgumentException("cannot compact a current recovery authority");
            var removed = next.get(id);
            if (removed != null) {
                if (!removed.asset().mayCompact(removed, java.util.Optional.empty()))
                    throw new IllegalArgumentException("retired owner still requires its exact history: " + id);
                next.remove(id); floor = Math.max(floor, removed.retiredEpoch());
            }
        }
        return new FencedRecoveryState(current, next, floor);
    }

    /** Deterministic bounded retention through each asset owner's declared capability.
     * A numeric floor fences allocation; it cannot replace still-needed exact owner history. */
    private FencedRecoveryState compactForNewBinding(FencedRecoveryBinding incoming) {
        if (current.size() + tombstones.size() < MAX_BINDINGS) return this;
        var incomingId = incoming.bindingId();
        java.util.function.Predicate<SubjectId> mayCompact = id -> {
            var value = tombstones.get(id);
            return value != null && value.asset().mayCompact(value, java.util.Optional.ofNullable(
                    id.equals(incomingId) ? incoming : current.get(id)));
        };
        SubjectId retired = tombstones.keySet().stream().filter(id -> !id.equals(incomingId) && mayCompact.test(id))
                .min(SubjectId::compareTo).orElseGet(() -> mayCompact.test(incomingId) ? incomingId : null);
        if (retired == null) throw new IllegalArgumentException("recovery current-authority limit exceeded");
        Map<SubjectId, FencedRecoveryTombstone> next = new LinkedHashMap<>(tombstones); next.remove(retired);
        return new FencedRecoveryState(current, next, Math.max(retiredEpochFloor, tombstones.get(retired).retiredEpoch()));
    }

    private FencedRecoveryBinding requireCurrent(SubjectId bindingId, long epoch) {
        FencedRecoveryBinding binding = current.get(Objects.requireNonNull(bindingId, "recovery binding id"));
        if (binding == null || binding.authorityEpoch() != epoch) throw new IllegalArgumentException("recovery authority is stale or unavailable");
        return binding;
    }
    private FencedRecoveryState replace(FencedRecoveryBinding binding) {
        Map<SubjectId, FencedRecoveryBinding> next = new LinkedHashMap<>(current); next.put(binding.bindingId(), binding);
        return new FencedRecoveryState(next, tombstones, retiredEpochFloor);
    }
    private FencedRecoveryState retire(FencedRecoveryBinding binding, FencedRecoveryDisposition disposition, String reason) {
        Map<SubjectId, FencedRecoveryBinding> nextCurrent = new LinkedHashMap<>(current); nextCurrent.remove(binding.bindingId());
        Map<SubjectId, FencedRecoveryTombstone> nextTombstones = new LinkedHashMap<>(tombstones);
        nextTombstones.put(binding.bindingId(), new FencedRecoveryTombstone(binding.bindingId(), binding.asset(), binding.ownerId(),
                binding.ownerRevision(), binding.authorityEpoch(), disposition, reason));
        return new FencedRecoveryState(nextCurrent, nextTombstones, retiredEpochFloor);
    }
}
