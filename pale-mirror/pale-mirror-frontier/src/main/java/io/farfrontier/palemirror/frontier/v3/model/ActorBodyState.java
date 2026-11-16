package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.util.Objects;

/** One body's facts and incarnation fence. Family progress and resource settlement are separate inputs/owners. */
public record ActorBodyState(CanonicalOwnerId owner, ActorLocation location, FencedRecoveryState recovery) {
    public ActorBodyState {
        Objects.requireNonNull(owner); Objects.requireNonNull(location); Objects.requireNonNull(recovery);
        if (owner.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION || recovery.current().size() > 1 || recovery.tombstones().size() > 1)
            throw new IllegalArgumentException("body state requires one declared physical owner");
        if (location.condition().status() == ActorLifeStatus.DEAD && !recovery.current().isEmpty())
            throw new IllegalArgumentException("dead body cannot retain a current physical incarnation");
        var key = ActorBodyId.recoveryBindingId(owner.subject());
        for (var binding : recovery.current().values()) {
            if (!binding.bindingId().equals(key) || binding.asset() != FencedRecoveryAsset.BODY
                    || !binding.ownerId().equals(owner.subject()) || binding.ownerRevision() != 0 || binding.phase() == FencedRecoveryPhase.CONFIRMED)
                throw new IllegalArgumentException("body state contains another asset or incarnation owner");
        }
        for (var retired : recovery.tombstones().values()) {
            if (!retired.bindingId().equals(key) || retired.asset() != FencedRecoveryAsset.BODY
                    || !retired.ownerId().equals(owner.subject()) || retired.ownerRevision() != 0)
                throw new IllegalArgumentException("body state contains another owner's retirement");
        }
    }

    public FencedRecoveryBinding require(ActorBodyId body) {
        var binding = recovery.current().get(ActorBodyId.recoveryBindingId(body.actorId()));
        if (!body.actorId().equals(owner.subject()) || binding == null || binding.authorityEpoch() != body.physicalEpoch())
            throw new IllegalArgumentException("body observation names an absent, foreign or stale incarnation");
        return binding;
    }
    private void requireLiving() {
        if (location.condition().status() != ActorLifeStatus.ALIVE) throw new IllegalArgumentException("body transition requires a living actor");
    }
    public ActorBodyState prepare(ActorBodyId body) {
        requireLiving();
        var key = ActorBodyId.recoveryBindingId(owner.subject());
        if (!body.actorId().equals(owner.subject()) || !recovery.current().isEmpty() || body.physicalEpoch() != recovery.nextEpoch(key))
            throw new IllegalArgumentException("body preparation lacks its exact vacant physical generation");
        return new ActorBodyState(owner, location, recovery.prepare(FencedRecoveryBinding.prepared(key,
                FencedRecoveryAsset.BODY, owner.subject(), 0, body.physicalEpoch(), true)));
    }
    public ActorBodyState cancelPreparation(ActorBodyId body) {
        requireLiving();require(body);
        return new ActorBodyState(owner,location,recovery.cancelBodyPreparation(ActorBodyId.recoveryBindingId(body.actorId()),body.physicalEpoch(),owner.subject()));
    }
    public ActorBodyState running(ActorBodyId body) {
        requireLiving(); var binding = require(body);
        return new ActorBodyState(owner, location, recovery.running(binding.bindingId(), body.physicalEpoch()));
    }
    public ActorBodyState present(ActorBodyPresent observed, WorldBounds bounds) {
        requireLiving(); var binding = require(observed.body());
        if (!location.body().equals(observed.expectedBody()) || !location.condition().health().equals(observed.expectedHealth())
                || !location.departurePose().equals(observed.expectedDeparturePose()))
            throw new IllegalArgumentException("body presence has a stale canonical baseline");
        if (binding.phase() != FencedRecoveryPhase.PREPARED && binding.phase() != FencedRecoveryPhase.AMBIGUOUS)
            throw new IllegalArgumentException("body presence requires exact pending admission or inspection");
        FrontierWorldStateSupport.requirePosition(bounds, observed.observedBody().supportingSurface().support());
        var next = location.withPhysicalObservation(observed.observedBody(), location.condition().withHealth(observed.observedHealth()),
                observed.observedDeparturePose());
        var after = binding.phase() == FencedRecoveryPhase.PREPARED
                ? recovery.running(binding.bindingId(), observed.body().physicalEpoch())
                : recovery.inspectedRunning(binding.bindingId(), observed.body().physicalEpoch());
        return new ActorBodyState(owner, next, after);
    }
    /** Physical pose/health observation alone grants no activity, work arrival or resource custody. */
    public ActorBodyState inspected(ActorBodyInspected observed, WorldBounds bounds) {
        requireLiving(); var binding = require(observed.body());
        if (!location.body().equals(observed.expectedBody()) || !location.condition().health().equals(observed.expectedHealth())
                || !location.departurePose().equals(observed.expectedDeparturePose()))
            throw new IllegalArgumentException("body inspection has stale canonical physical evidence");
        if (binding.phase() != FencedRecoveryPhase.RUNNING && binding.phase() != FencedRecoveryPhase.AMBIGUOUS)
            throw new IllegalArgumentException("body inspection cannot admit an uncreated incarnation");
        FrontierWorldStateSupport.requirePosition(bounds, observed.observedBody().supportingSurface().support());
        var next = location.withPhysicalObservation(observed.observedBody(), location.condition().withHealth(observed.observedHealth()),
                observed.observedDeparturePose());
        var after = binding.phase() == FencedRecoveryPhase.AMBIGUOUS && observed.source() == ActorBodyInspected.Source.INDEXED_LIVING
                ? recovery.inspectedRunning(binding.bindingId(), observed.body().physicalEpoch()) : recovery;
        return new ActorBodyState(owner, next, after);
    }
    public ActorBodyState unloaded(ActorBodyUnloaded observed, WorldBounds bounds) {
        requireLiving(); var binding = require(observed.body());
        if (!location.body().equals(observed.expectedBody()) || !location.condition().health().equals(observed.expectedHealth())
                || !location.departurePose().equals(observed.expectedDeparturePose())
                || binding.phase() != FencedRecoveryPhase.RUNNING && binding.phase() != FencedRecoveryPhase.AMBIGUOUS)
            throw new IllegalArgumentException("body unload lacks its exact live baseline and physical incarnation");
        FrontierWorldStateSupport.requirePosition(bounds, observed.observedBody().supportingSurface().support());
        return new ActorBodyState(owner, location.withPhysicalObservation(observed.observedBody(), location.condition().withHealth(observed.observedHealth()),
                observed.observedDeparturePose()), recovery.retireObservedBodyAbsence(binding.bindingId(), observed.body().physicalEpoch(), owner.subject()));
    }
    public ActorBodyState died(ActorBodyDied observed, WorldBounds bounds) {
        requireLiving(); var binding = require(observed.body());
        if (binding.phase() != FencedRecoveryPhase.RUNNING && binding.phase() != FencedRecoveryPhase.AMBIGUOUS)
            throw new IllegalArgumentException("body death requires an actually admitted incarnation");
        if (!location.body().equals(observed.expectedBody()) || !location.condition().health().equals(observed.expectedHealth()))
            throw new IllegalArgumentException("body death has a stale canonical physical baseline");
        var position = observed.observedBody().orElse(location.body());
        FrontierWorldStateSupport.requirePosition(bounds, position.supportingSurface().support());
        return new ActorBodyState(owner, location.deadAt(position), recovery.retireObservedBodyDeath(
                binding.bindingId(), observed.body().physicalEpoch(), owner.subject(), 0));
    }
}
