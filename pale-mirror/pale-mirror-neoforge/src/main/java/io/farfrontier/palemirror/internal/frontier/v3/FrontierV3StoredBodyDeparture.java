package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** Positive disk evidence only. Canonical departure and resource settlement stay with their owners. */
final class FrontierV3StoredBodyDeparture {
    record Access(ActorBodyOwnerState owner, Optional<ActorExecutionId> execution) {
        Access {
            Objects.requireNonNull(owner); Objects.requireNonNull(execution);
            if (execution.filter(value -> !value.actorId().equals(owner.body().owner().subject())).isPresent())
                throw new IllegalArgumentException("stored body access names another actor's execution");
        }
        ActorBodyState body() { return owner.body(); }
    }
    private FrontierV3StoredBodyDeparture() { }

    /** Same positive retirement boundary as rejection of a late loaded body.
     * Mere UUID equality, an older number or absence never excludes a disk row. */
    static boolean retired(ActorBodyState state, long knownResidence, FrontierV3StoredBodyImage saved) {
        var actor = state.owner().subject();
        var retired = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(actor));
        return state.location().condition().status() == ActorLifeStatus.ALIVE && retired != null
                && saved.id().equals(ActorBodyId.entityId(state.owner().world(), actor))
                && saved.actor().equals(actor.value()) && saved.kind().equals(state.location().kind().name())
                && saved.owner().equals(FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY.name())
                && saved.representation().equals(FrontierV3ActorCarrierComposition.Representation.LIVE_BODY.name())
                && saved.type().equals(FrontierV3ActorCarrierFactory.entityType(state.location().kind()))
                && saved.revision() == 0 && saved.epoch() > 0 && saved.epoch() <= retired.retiredEpoch()
                && saved.residenceGeneration() > 0 && saved.residenceGeneration() <= knownResidence;
    }

    static boolean rejectRetired(ServerLevel level, ActorBodyState state, net.minecraft.world.entity.Entity entity) {
        if (state.location().condition().status() != ActorLifeStatus.ALIVE
                || !(entity instanceof net.minecraft.world.entity.Mob body) || body.level() != level || body.isRemoved()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || !state.owner().subject().equals(declaration.actorId()) || state.location().kind() != declaration.kind()
                || !ActorBodyId.entityId(state.owner().world(), declaration.actorId()).equals(declaration.entityId())) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        var retired = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        long residence = body.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY);
        if (retired == null || declaration.epoch() > retired.retiredEpoch() || ledger.hasDepartureConflict(declaration.actorId())
                || !ledger.knownBodyResidence(declaration.actorId(), residence)) return false;
        // Reuse the native storage decoder: identity, pose, health and complete
        // hands must match before rejection can renew an absence certificate.
        var receipt = ledger.bodyDeparture(declaration.actorId()).orElse(null);
        var raw = body.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        // Loading does not restore vanilla's cached corner-support block. A fresh
        // terrain capture is not the historical pose being fenced and discarded.
        FrontierV3BodyObservationSave.preserveLoadedObservation(body, raw);
        raw.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(body.getType()).toString());
        var saved = FrontierV3StoredBodyImage.from(raw);
        boolean imageMatches = receipt != null && saved.filter(value -> value.matches(receipt)).isPresent();
        boolean fenced = ledger.fencesBody(declaration);
        boolean renewable = permitsRetiredReturnRenewal(state, declaration.epoch()) && receipt != null
                && fenced && imageMatches;
        if (!FrontierV3GoalNavigation.retireIncarnation(body, new ActorBodyId(declaration.actorId(), declaration.epoch()))) return false;
        body.stopRiding(); body.discard();
        boolean renewed = renewable && body.isRemoved() && ledger.confirmFencedReturnDiscarded(receipt);
        if (renewed) ledger.setDirty();
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_BODY_RETIRED_RETURN actor={} epoch={} residence={} absenceRenewed={} imageMatches={} fenced={} removed={}",
                declaration.actorId().value(), declaration.epoch(), residence, renewed, imageMatches, fenced, body.isRemoved());
        return true;
    }

    /** A successor may have been prepared while its saved predecessor was
     * still loading. The exact inactive fence and the discarded returning
     * replica renew that predecessor's receipt before any adoption can occur. */
    static boolean permitsRetiredReturnRenewal(ActorBodyState state, long returningEpoch) {
        var key = ActorBodyId.recoveryBindingId(state.owner().subject());
        var retired = state.recovery().tombstones().get(key);
        var successor = state.recovery().current().get(key);
        return state.location().condition().status() == ActorLifeStatus.ALIVE && retired != null
                && retired.disposition() == FencedRecoveryDisposition.RESUME_COLD && returningEpoch == retired.retiredEpoch()
                && (successor == null || successor.phase() == FencedRecoveryPhase.PREPARED
                        && successor.authorityEpoch() > returningEpoch);
    }

    static Optional<FrontierV3ActorBodyDeparture> from(Access access, ActorBodyId id,
            FrontierV3StoredBodyImage saved) {
        return from(access.body(), access.execution(), id, saved);
    }

    static Optional<FrontierV3ActorBodyDeparture> from(ActorBodyState state, Optional<ActorExecutionId> execution, ActorBodyId id,
            FrontierV3StoredBodyImage saved) {
        try {
            var actor = state.location(); var phase = state.require(id).phase();
            if (actor.condition().status() != ActorLifeStatus.ALIVE || !actor.kind().name().equals(saved.kind())
                    || phase != FencedRecoveryPhase.RUNNING && phase != FencedRecoveryPhase.AMBIGUOUS) return Optional.empty();
            var inactive = new FrontierV3ActorCarrierComposition.Declaration(id.actorId(), actor.kind(),
                    FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(state.owner().world(), id.actorId()),
                    FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, id.physicalEpoch());
            var receipt = new FrontierV3ActorBodyDeparture(inactive, saved.residenceGeneration(),
                    new SceneMemberPosition(id.actorId(), saved.body(), saved.health()), actor.body(), actor.condition().health(),
                    execution, saved.offhand(), saved.mainhand(), saved.attachedStorage(), saved.departurePose(),saved.pockets());
            return saved.matches(receipt) ? Optional.of(receipt) : Optional.empty();
        } catch (IllegalArgumentException staleOrForeign) { return Optional.empty(); }
    }

    static Optional<FrontierV3ActorBodyDeparture> forConfirmation(Access access, ActorBodyId id,
            FrontierV3StoredBodyImage saved, Optional<FrontierV3ActorBodyDeparture> recorded) {
        var converted = from(access, id, saved);
        if (converted.isEmpty() || recorded.isEmpty()) return converted;
        return recorded.filter(receipt -> receipt.current(access.owner()) && saved.matches(receipt));
    }

    static boolean confirm(ServerLevel level, Access expected, Supplier<Optional<Access>> source, ActorBodyId id,
            FrontierV3StoredEntityCensus.Result census, ChunkPos column, FrontierV3StoredEntityInspection.StampedSnapshot snapshot) {
        var current = source.get(); var entity = ActorBodyId.entityId(expected.body().owner().world(), id.actorId());
        if (current.filter(expected::equals).isEmpty() || !census.stillCurrent(level) || !census.uniqueAt(entity, column)
                || !snapshot.stillCurrent(level, column) || level.areEntitiesLoaded(column.toLong()) || level.getEntity(entity) != null) return false;
        var saved = snapshot.snapshot().actors().get(entity); if (saved == null) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, expected.body().owner().world());
        if (ledger.hasDepartureConflict(id.actorId()) || ledger.returnRead(id.actorId()) || ledger.pendingAdoption(id.actorId()).isPresent()) return false;
        var receipt = forConfirmation(expected, id, saved, ledger.bodyDeparture(id.actorId())).orElse(null);
        if (receipt == null || !ledger.currentBodyResidence(id.actorId(), receipt.residenceGeneration())
                || !ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(receipt.identity().liveBody(
                    FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, 0L, id.physicalEpoch())))
                || !ledger.recordBodyDeparture(receipt)) return false;
        ledger.publishSavedDepartures(List.of(receipt),
                () -> ledger.setDirty());
        // The existing prepareActorDurable fence must finish this exact journal
        // prefix before body retirement or COLD custody.
        return ledger.savedBodyDeparture(receipt);
    }
}
