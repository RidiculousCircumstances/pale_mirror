package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Geometry knowledge for one directed hop; never permission to execute it. */
public record PedestrianTransitionKnowledge(State state, Set<BlockPosition> missing) {
    public enum State { OPEN, BLOCKED, UNKNOWN }
    private static final PedestrianTransitionKnowledge OPEN = new PedestrianTransitionKnowledge(State.OPEN, Set.of());
    private static final PedestrianTransitionKnowledge BLOCKED = new PedestrianTransitionKnowledge(State.BLOCKED, Set.of());
    public PedestrianTransitionKnowledge {
        missing = Set.copyOf(missing);
        if (state == null || (state == State.UNKNOWN) != !missing.isEmpty() || missing.size() > 512)
            throw new IllegalArgumentException("transition knowledge lacks its bounded evidence");
    }
    static PedestrianTransitionKnowledge evaluate(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
        if (!geometry.bounds().contains(from.support()) || !geometry.bounds().contains(to.support())
                || !geometry.potentialTransition(from, to) || geometry.supportExcluded(from) || geometry.supportExcluded(to)) return BLOCKED;
        boolean fromKnown = geometry.clearanceKnown(from), toKnown = geometry.clearanceKnown(to);
        // A conservative refusal on unknown clearance is not a known obstacle.
        if (fromKnown && geometry.blocked(from) || toKnown && geometry.blocked(to)) return BLOCKED;
        if (fromKnown && toKnown && geometry.canTraverse(from, to)) return OPEN;
        var facts = new LinkedHashSet<BlockPosition>();
        if (!fromKnown) { var missing = geometry.missingGeometry(from); add(facts, missing.isEmpty() ? Set.of(from.support()) : missing); }
        if (!toKnown) { var missing = geometry.missingGeometry(to); add(facts, missing.isEmpty() ? Set.of(to.support()) : missing); }
        if (fromKnown && toKnown) add(facts, geometry.missingTransitionGeometry(from, to));
        return facts.isEmpty() ? BLOCKED : new PedestrianTransitionKnowledge(State.UNKNOWN, facts);
    }
    static Set<BlockPosition> missingColumn(PedestrianRouteGeometry geometry, SurfaceAnchor reached, int x, int z, boolean reverse) {
        var result = new LinkedHashSet<BlockPosition>();
        for (var point : geometry.missingColumnGeometry(reached, x, z, reverse)) {
            var candidate = new SurfaceAnchor(point);
            var from = reverse ? candidate : reached; var to = reverse ? reached : candidate;
            if (geometry.bounds().contains(point) && geometry.potentialTransition(from, to)
                    && !geometry.supportExcluded(from) && !geometry.supportExcluded(to)) {
                result.add(point); if (result.size() == 512) break;
            }
        }
        return Set.copyOf(result);
    }
    static void add(Set<BlockPosition> target, Collection<BlockPosition> points) {
        for (var point : points) { if (target.size() == 512) break; target.add(point); }
    }
}
