package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyReleased;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ActorKind;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryPhase;
import net.minecraft.server.level.ServerLevel;

/** One activity-independent boundary for proven physical absence; lookup alone is insufficient. */
final class FrontierV3ActorBodyCustody {
    private FrontierV3ActorBodyCustody() { }

    static boolean unstartedEvidence(ActorBodyId body, ActorKind kind, java.util.UUID id,
                                    java.util.Optional<FrontierV3ActorFirstAdmission> first,
                                    java.util.Optional<FrontierV3AmbientCarrierLedger.Carrier> inactive, boolean pending) {
        if (pending) return false;
        boolean neverCreated = first.filter(value -> value.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                && value.identity().actorId().equals(body.actorId()) && value.identity().kind() == kind
                && value.identity().entityId().equals(id)).isPresent();
        // A retained older fenced incarnation plus no pending insertion proves this PREPARED
        // successor was not attempted. Skipped unstarted epochs are allocated only canonically.
        boolean predecessor = inactive.filter(value -> value.identity().actorId().equals(body.actorId())
                && value.identity().kind() == kind && value.identity().entityId().equals(id)
                && value.identity().epoch() < body.physicalEpoch()).isPresent();
        return neverCreated || predecessor;
    }

}
