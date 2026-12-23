package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.util.OptionalLong;
import java.util.function.BiConsumer;

/** A proven game-time review boundary is a wakeup of the already registered
 * economy owner. A due review is handled on this visit; never requeue the same
 * expired deadline, and never cancel another subsystem's earlier wakeup. */
final class FrontierV3ReviewWakeup {
    private FrontierV3ReviewWakeup() { }

    static boolean schedule(CanonicalOwnerId economy, long tick, OptionalLong provenDeadline,
            BiConsumer<CanonicalOwnerId,Long> deadline) {
        if (economy.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || tick < 0)
            throw new IllegalArgumentException("review wakeup has another registered owner");
        if (provenDeadline.isEmpty()) return false;
        long due = provenDeadline.getAsLong();
        if (due < 0) throw new IllegalArgumentException("negative review deadline");
        if (due <= tick) return false;
        deadline.accept(economy, due);
        return true;
    }
}
