package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Retains contact filtering across CPU grants for one action and geometry view. */
public final class PedestrianContactSet {
    private final List<SurfaceAnchor> candidates;
    private final List<SurfaceAnchor> accepted = new ArrayList<>();
    private int next;
    private List<SurfaceAnchor> result;

    public PedestrianContactSet(List<SurfaceAnchor> candidates) {
        this.candidates = List.copyOf(candidates);
    }

    public boolean advance(Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget) {
        while (next < candidates.size()) {
            if (!budget.tryAcquire()) return false;
            var point = candidates.get(next);
            if (eligible.test(point)) accepted.add(point);
            next++;
        }
        if (result == null) result = List.copyOf(accepted);
        return true;
    }

    public int inspected() { return next; }

    public List<SurfaceAnchor> targets() {
        if (result == null) throw new IllegalStateException("contacts are still being filtered");
        return result;
    }
}
