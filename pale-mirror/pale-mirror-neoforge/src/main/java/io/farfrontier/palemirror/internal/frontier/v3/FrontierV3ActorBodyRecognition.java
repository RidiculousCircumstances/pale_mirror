package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Physical provenance consumes one body's owner facts, never another owner's world image. */
final class FrontierV3ActorBodyRecognition {
    private FrontierV3ActorBodyRecognition() { }
    static boolean declaration(ActorBodyState state, FrontierV3ActorCarrierComposition.Declaration declaration) {
        var actor = state.location();
        if (!state.owner().subject().equals(declaration.actorId())
                || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || actor.kind() != declaration.kind() || actor.condition().status() != ActorLifeStatus.ALIVE
                || !ActorBodyId.entityId(state.owner().world(), declaration.actorId()).equals(declaration.entityId())) return false;
        var retained = state.recovery().current().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        return retained != null && retained.authorityEpoch() == declaration.epoch();
    }
    static boolean entity(ActorBodyState state, Entity entity) {
        if (entity == null || entity.isRemoved()) return false;
        return FrontierV3ActorCarrierComposition.declaredBy(entity).filter(value -> declaration(state, value)).isPresent();
    }
    static boolean retained(ServerLevel level, ActorBodyState state, Entity entity) {
        if (entity == null || entity.level() != level || !entity(state, entity)) return false;
        var binding = FrontierV3ActorOwnerBinding.from(entity).orElseThrow(); var declaration = binding.declaration();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != entity) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        if (!FrontierV3ActorBodyController.hasKnownResidence(ledger, entity, declaration.actorId())
                || !ledger.currentBodyResidence(declaration.actorId(), entity.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY))
                || ledger.hasCarrier(declaration.actorId()) || ledger.hasDepartureConflict(declaration.actorId())) return false;
        return ledger.pendingAdoption(declaration.actorId()).filter(value -> value.matches(binding)).isPresent()
                || ledger.firstAdmission(declaration.actorId()).filter(value -> value.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING
                    && value.attempt().orElseThrow().equals(binding)).isPresent();
    }
    static boolean recorded(ServerLevel level, ActorBodyState state, Entity entity) {
        if (entity == null || entity.level() != level || !entity(state, entity)) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElseThrow();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != entity) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        if (!FrontierV3ActorBodyController.hasKnownResidence(ledger, entity, declaration.actorId())
                || ledger.hasCarrier(declaration.actorId()) || ledger.hasBodyDeparture(declaration.actorId())
                || ledger.hasDepartureConflict(declaration.actorId())
                || !ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))) return false;
        var phase = state.require(new ActorBodyId(declaration.actorId(), declaration.epoch())).phase();
        // A saved PREPARED body may join so its actual supported presence can be
        // observed. It is retained native history, never a new creation permit.
        return phase == FencedRecoveryPhase.RUNNING || phase == FencedRecoveryPhase.AMBIGUOUS
                || phase == FencedRecoveryPhase.PREPARED && ledger.currentBodyResidence(declaration.actorId(),
                    entity.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY));
    }
}
