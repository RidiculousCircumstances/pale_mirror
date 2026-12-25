package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import java.util.function.UnaryOperator;

/** Bounded operational absence evidence, separate from completed route memory.
 * Capture acquires no search or wake. An admitted continuation may watch changes.
 * An incomplete certificate
 * refuses publication rather than silently forgetting a negative dependency. */
public final class PedestrianInspectionReads {
    public static final int MAX_REQUESTS = 4096;
    private static final PedestrianInspectionReads EMPTY = new PedestrianInspectionReads(Set.of(), true, false);
    private final Set<PedestrianRouteRequest> requests;
    private final boolean complete;
    private final boolean invalidated;
    private PedestrianInspectionReads(Set<PedestrianRouteRequest> requests, boolean complete, boolean invalidated) {
        this.requests = Set.copyOf(requests); this.complete = complete; this.invalidated = invalidated;
    }
    public static PedestrianInspectionReads empty() { return EMPTY; }
    public boolean complete() { return complete; }
    public int size() { return requests.size(); }
    public Set<PedestrianRouteRequest> requests() { return requests; }
    public boolean current() { return complete && !invalidated && PedestrianRoutePlanning.inspectionsCurrent(requests); }
    /** Once a subscribed input changes, later cache absence cannot revive the old choice. */
    public PedestrianInspectionReads invalidated() {
        return invalidated ? this : new PedestrianInspectionReads(requests, complete, true);
    }
    public PedestrianInspectionReads merge(PedestrianInspectionReads other) {
        if (other == EMPTY || other == this) return this;
        if (this == EMPTY) return other;
        var capture = new Capture(); capture.add(this); capture.add(other); return capture.snapshot();
    }
    PedestrianInspectionReads readdress(UnaryOperator<PedestrianRouteRequest> current) {
        var capture = new Capture(); capture.complete = complete; capture.invalidated = invalidated;
        for (var prior : requests) {
            var next = Objects.requireNonNull(current.apply(prior));
            if (!prior.sameDemand(next)) throw new IllegalArgumentException("prepared inspection changed its demand scope");
            capture.add(next);
        }
        return capture.snapshot();
    }
    static final class Capture {
        private final Set<PedestrianRouteRequest> requests = new LinkedHashSet<>();
        private boolean complete = true;
        private boolean invalidated;
        void add(PedestrianRouteRequest request) {
            if (requests.contains(request)) return;
            if (requests.size() == MAX_REQUESTS) { complete = false; return; }
            requests.add(Objects.requireNonNull(request));
        }
        void add(PedestrianInspectionReads reads) { complete &= reads.complete; invalidated |= reads.invalidated; reads.requests.forEach(this::add); }
        void add(Capture reads) { complete &= reads.complete; invalidated |= reads.invalidated; reads.requests.forEach(this::add); }
        PedestrianInspectionReads snapshot() {
            return requests.isEmpty() && complete && !invalidated ? EMPTY : new PedestrianInspectionReads(requests, complete, invalidated);
        }
    }
}
