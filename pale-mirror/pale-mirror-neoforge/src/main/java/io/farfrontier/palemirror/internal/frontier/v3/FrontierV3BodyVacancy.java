package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;

/** Positive native custody checkpoint for COLD travel. Activity handoff may
 * finish after canonical retirement while the next residency remains unknown. */
final class FrontierV3BodyVacancy {
    private FrontierV3BodyVacancy() { }
    static boolean readyForHandoff(ServerLevel level, ActorBodyOwnerState state) {
        if (state.travel().isPresent()) return false;
        if (!retiredForHandoff(state)) return read(level, state).isPresent();
        var actor = state.body().owner().subject();
        return idleLedger(level, state.body()).filter(ledger -> !ledger.returnRead(actor)).isPresent();
    }

    static boolean retiredForHandoff(ActorBodyOwnerState state) {
        var body = state.body();
        var retirement = body.recovery().tombstones().get(ActorBodyId.recoveryBindingId(body.owner().subject()));
        return body.recovery().current().isEmpty() && state.travel().isEmpty()
                && retirement != null && retirement.disposition() == FencedRecoveryDisposition.RESUME_COLD;
    }

    static Optional<ActorColdTravel.Vacancy> read(ServerLevel level, ActorBodyOwnerState state) {
        var body = state.body(); var owner = body.owner(); var actor = owner.subject(); var uuid = ActorBodyId.entityId(owner.world(), actor);
        var ledger = idleLedger(level, body).orElse(null);
        if (ledger == null) return Optional.empty();
        var permission = ledger.firstAdmission(actor).orElse(null);
        if (permission == null || !permission.identity().actorId().equals(actor) || !permission.identity().entityId().equals(uuid)
                || permission.identity().kind() != body.location().kind()) return Optional.empty();
        if (permission.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED && body.recovery().tombstones().isEmpty()
                && ledger.inactiveCarrier(actor).isEmpty() && !ledger.hasBodyDeparture(actor))
            return Optional.of(new ActorColdTravel.Vacancy(owner, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, permission.attemptGeneration(), 0));
        var retired = body.recovery().tombstones().get(ActorBodyId.recoveryBindingId(actor));
        var carrier = ledger.inactiveCarrier(actor).orElse(null); var departure = ledger.bodyDeparture(actor).orElse(null);
        if (retired == null || retired.disposition() != FencedRecoveryDisposition.RESUME_COLD || carrier == null || departure == null
                || permission.phase() != FrontierV3ActorFirstAdmission.Phase.ESTABLISHED
                || carrier.identity().epoch() != retired.retiredEpoch() || !carrier.identity().equals(departure.identity())
                || !ledger.savedBodyDeparture(departure) || !ledger.currentBodyResidence(actor, departure.residenceGeneration())
                || FrontierV3ActorBodyController.departureReadPending(level, departure)) return Optional.empty();
        return Optional.of(new ActorColdTravel.Vacancy(owner, ActorColdTravel.Vacancy.Kind.FENCED_SAVED,
                retired.retiredEpoch(), permission.attemptGeneration(), departure.residenceGeneration()));
    }

    private static Optional<FrontierV3AmbientCarrierLedger> idleLedger(ServerLevel level, ActorBodyState body) {
        var owner = body.owner(); var actor = owner.subject(); var uuid = ActorBodyId.entityId(owner.world(), actor);
        if (!body.recovery().current().isEmpty() || body.location().condition().status() != ActorLifeStatus.ALIVE
                || level.getEntity(uuid) != null || FrontierV3OperationLedger.get(level).hasOpenEntity(uuid)) return Optional.empty();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, owner.world());
        if (ledger.hasDepartureConflict(actor) || ledger.pendingAdoption(actor).isPresent() || ledger.bodyOperation(actor).isPresent()
                || FrontierV3BodyInsertionPermit.get(level, owner.world(), actor) != null) return Optional.empty();
        return Optional.of(ledger);
    }
}
