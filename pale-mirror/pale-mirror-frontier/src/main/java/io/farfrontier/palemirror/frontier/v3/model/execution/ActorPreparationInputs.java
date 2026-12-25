package io.farfrontier.palemirror.frontier.v3.model.execution;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;

/** Shared immutable actor/body/custody reads for independent preparation.
 * Families additionally declare their task, resource, geometry and clock facts.
 * Neither the complete world nor unrelated nutrition/vitality observations are retained. */
public record ActorPreparationInputs(SubjectId actorId,BodyPosition body,ActorLifeStatus life,ActorKind kind,
        UnitNavigationProfile profile,Optional<ActorExecution> execution,Optional<AmbientActorLease> ambient,Optional<FencedRecoveryBinding> physical,
        Optional<ActorDeparturePose> departurePose) {
    public ActorPreparationInputs {
        Objects.requireNonNull(actorId);Objects.requireNonNull(body);Objects.requireNonNull(life);Objects.requireNonNull(kind);
        Objects.requireNonNull(profile);Objects.requireNonNull(execution);Objects.requireNonNull(ambient);Objects.requireNonNull(physical);
        Objects.requireNonNull(departurePose);
    }
    public static ActorPreparationInputs capture(FrontierWorldState state,SubjectId actorId) {
        var location=Objects.requireNonNull(state.actorLocations().get(actorId),"preparation actor");
        return new ActorPreparationInputs(actorId,location.body(),location.condition().status(),location.kind(),location.navigationProfile(),
                Optional.ofNullable(state.actorExecutions().actors().get(actorId)),Optional.ofNullable(state.ambientLeases().get(actorId)),
                Optional.ofNullable(state.fencedRecovery().current().get(ActorBodyId.recoveryBindingId(actorId))),location.departurePose());
    }
}
