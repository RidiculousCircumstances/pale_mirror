package io.farfrontier.palemirror.frontier.v3.model.work;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One piece of open work in the form shared by every trade. The family that owns the work declares it
 * and never names a worker. An offer grants neither a job, a tool nor stock.
 * Portions are the family's own unit, for example cells, logs or items. One worker takes at most a share. */
public record WorkOffer(SubjectId id, ResidentWorkKind kind, HumanCapability capability, SurfaceAnchor place,
                        int portions, int share, Optional<Tool> tool, OptionalLong neededBy, long openedAt) {
    /** The tool kind and the place it is fetched from. A worker who already holds that kind goes straight to the work. */
    public record Tool(String kind, SurfaceAnchor store) {
        public Tool {
            Objects.requireNonNull(store);
            if (kind.isBlank()) throw new IllegalArgumentException("work names an unknown tool");
        }
    }
    /** URGENT work already stops somebody or soon will. DUE work serves an accepted need with a date.
     * STOCK fills a reserve up to its limit and occupies hands that have nothing better to do. */
    public enum Urgency { URGENT, DUE, STOCK }

    public WorkOffer {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(capability);
        Objects.requireNonNull(place);
        Objects.requireNonNull(tool);
        Objects.requireNonNull(neededBy);
        if (portions < 1 || share < 1 || share > portions || openedAt < 0 || neededBy.isPresent() && neededBy.getAsLong() < 0)
            throw new IllegalArgumentException("open work has no usable amount or date");
    }

    /** Urgency follows the date. Reserve work that nobody took for the whole patience counts as due,
     * so small jobs are not left behind for ever. */
    public Urgency urgency(long tick, WorkRules rules) {
        if (neededBy.isPresent()) return neededBy.getAsLong() - tick <= rules.urgentTicks() ? Urgency.URGENT : Urgency.DUE;
        return tick - openedAt >= rules.patienceTicks() ? Urgency.DUE : Urgency.STOCK;
    }

    WorkOffer without(int taken) {
        int left = portions - taken;
        return new WorkOffer(id, kind, capability, place, left, Math.min(share, left), tool, neededBy, openedAt);
    }
}
