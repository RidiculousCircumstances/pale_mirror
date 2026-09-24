package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import java.util.Objects;

/** Before physical startup, reconcile write-ahead permissions against fully recovered canonical state. */
final class FrontierV3ActorBirthRecovery {
    private FrontierV3ActorBirthRecovery() { }
    static int retireUnpublished(FrontierWorldState recovered, FrontierV3AmbientCarrierLedger ledger, Runnable persist) {
        Objects.requireNonNull(recovered); Objects.requireNonNull(ledger); Objects.requireNonNull(persist);
        int retired = 0;
        // Bounded permission journal only, not a discovery scan or a second actor roster.
        for (var permission : ledger.firstAdmissions()) {
            if (permission.phase() != FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                    || recovered.actorLocations().containsKey(permission.identity().actorId())) continue;
            if (!ledger.retireUnbornPermission(recovered, permission))
                throw new IllegalStateException("unpublished birth contradicts retained custody: " + permission.identity().actorId().value());
            retired++;
        }
        if (retired != 0) persist.run();
        return retired;
    }
}
