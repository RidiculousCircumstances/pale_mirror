package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.function.BooleanSupplier;

/** One pre-effect boundary for the first ambient or scene body; requires a previously issued permit. */
final class FrontierV3ActorFirstAdmissionBoundary {
    private FrontierV3ActorFirstAdmissionBoundary() { }
    static boolean admit(FrontierV3AmbientCarrierLedger ledger, FrontierV3ActorOwnerBinding target,
                         Runnable persist, BooleanSupplier addFreshEntity) {
        if (!ledger.beginFirstAdmission(target)) return false;
        var pending = ledger.firstAdmission(target.declaration().actorId()).orElseThrow();
        persist.run();
        // Throwing/unknown outcome remains pending. An empty column later is not
        // equivalent to this exact call explicitly reporting that it inserted nothing.
        if (addFreshEntity.getAsBoolean()) return true;
        if (!ledger.rejectUncreatedFirstAdmission(pending))
            throw new IllegalStateException("rejected first admission changed custody");
        persist.run();
        return false;
    }
}
