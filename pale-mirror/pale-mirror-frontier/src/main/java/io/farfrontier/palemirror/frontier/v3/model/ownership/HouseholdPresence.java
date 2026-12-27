package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.Optional;

/** Household-owned temporary presence. A native passage request is demand, never activity permission. */
public final class HouseholdPresence {
    private HouseholdPresence() { }
    public static Optional<ResidentAuthorityChange> request(SettlementActivityState home, ResidentAuthorityState resident, boolean needed) {
        var actor = resident.owner().subject(); var person = home.people().get(actor);
        if (person == null || !home.owner().world().equals(resident.owner().world()) || !resident.alive() || resident.pending().isPresent()
                || home.stock().filter(value -> value.resident().equals(actor)).isPresent()) return Optional.empty();
        var current = resident.current().orElse(null);
        boolean idle = person.meal().isEmpty() && person.sleep().isEmpty() && person.production().isEmpty() && resident.continuations().isEmpty();
        long sequence = Math.incrementExact(resident.acceptedSequences().getOrDefault(home.owner(), 0L));
        if (needed && idle && current == null && resident.permittedActivities().getOrDefault(home.owner(), java.util.Set.of()).contains(ActorActivityKind.PRESENCE))
            return Optional.of(new ResidentAuthorityChange.Acquire(resident.owner(), new OwnerOperationId(home.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    resident.generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRESENCE,
                        actor, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRESENCE).interruption()),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty()));
        if ((!needed || !idle) && current != null && current.controller().equals(home.owner()) && current.execution().activityKind() == ActorActivityKind.PRESENCE)
            return Optional.of(new ResidentAuthorityChange.Release(resident.owner(), new OwnerOperationId(home.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, sequence),
                    resident.generation(), current.execution()));
        return Optional.empty();
    }
}
