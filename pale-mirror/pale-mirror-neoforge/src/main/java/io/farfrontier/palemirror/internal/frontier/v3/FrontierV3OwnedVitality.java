package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** Shared body effect: no resource, care-job or patient-policy knowledge. One existing body confirmation serializes it. */
final class FrontierV3OwnedVitality {
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final FrontierV3OwnedBodyConfirmation confirmation;
    private final FrontierV3OwnedBodyTravel.Source source;
    private VitalityRecovery retained;
    private VitalityRecovery completed;
    private ActorBodyOwnerEvent.Change observation;
    FrontierV3OwnedVitality(FrontierV3ResidentOwners.ResidentHandle resident, FrontierV3OwnedBodyConfirmation confirmation, FrontierV3OwnedBodyTravel.Source source) {
        this.resident = resident; this.confirmation = confirmation; this.source = source;
    }
    boolean advance(ServerLevel level, Mob nativeBody) {
        var state = confirmation.current().orElseThrow();
        if (retained != null) {
            if (confirmation.accepted(retained.operation())) {
                var scope = FrontierV3ActivityTrace.scope(level, resident.declaration().settlementId());
                if (scope != null) io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "body-recovery",
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.EVENT, "RECOVERED", "OWNER_APPLIED", retained.operation().value(), level.getGameTime(), state.sequence(),
                        observation instanceof ActorBodyOwnerEvent.ColdRecovered ? "COLD" : "HOT", Map.of("actor", retained.target().subject().value(), "source", retained.source().kind().name(),
                                "before", retained.before().raw(), "after", state.body().location().condition().health().raw(), "throughTick", retained.throughTick()));
                completed = retained; retained = null; observation = null; return false;
            }
            if (state.body().location().condition().status() != ActorLifeStatus.ALIVE) { retained = null; observation = null; return false; }
            confirmation.change(retained.operation(), observation); return true;
        }
        if (confirmation.pending() || confirmation.pinned()) return false;
        var request = source.recovery(resident.declaration().id()).orElse(null);
        if (request == null || request.equals(completed) || !request.target().equals(state.body().owner()) || !request.before().equals(state.body().location().condition().health())
                || state.body().location().condition().status() != ActorLifeStatus.ALIVE) return false;
        request.require(state.body());
        if (nativeBody == null) {
            var vacancy = FrontierV3BodyVacancy.read(level, state); if (vacancy.isEmpty()) return false;
            retained = request; observation = new ActorBodyOwnerEvent.ColdRecovered(request, vacancy.orElseThrow());
            confirmation.change(request.operation(), observation); return true;
        }
        var binding = state.body().recovery().current().get(ActorBodyId.recoveryBindingId(resident.declaration().id()));
        if (binding == null || binding.phase() != FencedRecoveryPhase.RUNNING || !nativeBody.isAlive()
                || !FrontierV3ActorBodyController.residenceReady(nativeBody) || FrontierV3AmbientCarrierLedger.get(level, request.target().world()).hasBodyDeparture(resident.declaration().id())
                || !FrontierV3HealthObservation.survivor(nativeBody.getHealth()).equals(Optional.of(request.before()))) return false;
        var captured = FrontierV3BodyObservation.capture(nativeBody); var position = captured.supportedBody().orElse(null); if (position == null) return false;
        var identity = new ActorBodyId(resident.declaration().id(), binding.authorityEpoch());
        // Paired stop checkpoints cover both native and canonical state. Retain the
        // positive native consequence until the existing body owner acknowledges it.
        nativeBody.setHealth(Math.min(nativeBody.getMaxHealth(), (float) ((double) request.after().raw() / io.farfrontier.palemirror.frontier.v3.api.FixedScalar.SCALE)));
        var after = FrontierV3HealthObservation.survivor(nativeBody.getHealth()).orElseThrow();
        var pose = captured.departureContact().map(contact -> new ActorDeparturePose(identity, contact));
        retained = request;
        observation = new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(identity, ActorBodyInspected.Source.INDEXED_LIVING,
                state.body().location().body(), request.before(), position, after, resident.authorityView().flatMap(value -> value.state().current()).map(ResidentAuthorityState.Grant::execution),
                state.body().location().departurePose(), pose));
        confirmation.change(request.operation(), observation); return true;
    }
}
