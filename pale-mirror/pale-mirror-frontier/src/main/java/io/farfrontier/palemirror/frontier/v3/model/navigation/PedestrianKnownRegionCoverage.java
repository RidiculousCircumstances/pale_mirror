package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.ImmutableRegionMap;
import java.util.*;

/** Conservative support-region envelope. Connectivity permits a search, never a route.
 * Missing links mean missing knowledge, not an impassable physical world. */
public final class PedestrianKnownRegionCoverage {
    private final ImmutableRegionMap<Integer> components;
    public PedestrianKnownRegionCoverage(Set<PedestrianGeometryRevision.Region> regions) {
        var remaining = new HashSet<>(regions);
        var labels = new HashMap<PedestrianGeometryRevision.Region, Integer>();
        var queue = new ArrayDeque<PedestrianGeometryRevision.Region>();
        int component = 0;
        while (!remaining.isEmpty()) {
            var first = remaining.iterator().next(); remaining.remove(first); queue.add(first); component++;
            while (!queue.isEmpty()) {
                var at = queue.removeFirst(); labels.put(at, component);
                for (var next : List.of(new PedestrianGeometryRevision.Region(at.x() - 1, at.z()),
                        new PedestrianGeometryRevision.Region(at.x() + 1, at.z()),
                        new PedestrianGeometryRevision.Region(at.x(), at.z() - 1),
                        new PedestrianGeometryRevision.Region(at.x(), at.z() + 1)))
                    if (remaining.remove(next)) queue.addLast(next);
            }
        }
        components = ImmutableRegionMap.copyOf(labels);
    }
    /** Every declared contact matters: a container centre is not the complete
     * access envelope. Missing coverage defers to the ordinary exact search. */
    public boolean mayConnect(Collection<SurfaceAnchor> starts, Collection<SurfaceAnchor> targets) {
        if (starts.isEmpty() || targets.isEmpty()) return true;
        var origins = new HashSet<Integer>();
        for (var start : starts) {
            var component = components.get(start.x() >> 4, start.z() >> 4);
            if (component == null) return true;
            origins.add(component);
        }
        for (var target : targets) {
            var component = components.get(target.x() >> 4, target.z() >> 4);
            if (component == null || origins.contains(component)) return true;
        }
        return false;
    }
    public boolean mayConnect(SurfaceAnchor start, SurfaceAnchor target) {
        var a = components.get(start.x() >> 4, start.z() >> 4);
        var b = components.get(target.x() >> 4, target.z() >> 4);
        // An endpoint outside the declared envelope may be a separately supplied
        // departure/field overlay. Absence cannot reject that provider's facts.
        return a == null || b == null || a.equals(b);
    }
}
