package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A retained handoff at the boundary between two owner callbacks. */
final class FrontierV3EconomicReviewTurn {
    record Version(long proposed, long admitted, long stockAllocation) { }
    private Version staffingPending;

    /** The parent has admitted this visit; only start the second operation if
     * the same budget still permits it. A retained staffing visit needs no new
     * allocation and rechecks its actual published predecessors. */
    boolean advance(Runnable allocate, BooleanSupplier canStart, Supplier<Version> version, Consumer<Boolean> staff) {
        if (staffingPending != null) {
            boolean changed = !staffingPending.equals(version.get());
            staffingPending = null;
            staff.accept(changed);
            return true;
        }
        allocate.run();
        if (!canStart.getAsBoolean()) {
            staffingPending = Objects.requireNonNull(version.get());
            return false;
        }
        staff.accept(false);
        return true;
    }
}
