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

    record ShortGap(PedestrianGeometryRevision.Region approach,
                    io.farfrontier.palemirror.frontier.v3.model.BlockPosition column, int count) { }

    /** A short survey follows the direct chunk corridor one unknown column at a time. */
    Optional<ShortGap> shortGap(SurfaceAnchor start, SurfaceAnchor target, int remaining) {
        int x = start.x() >> 4, z = start.z() >> 4, tx = target.x() >> 4, tz = target.z() >> 4;
        long dx = Math.abs((long) tx - x), dz = Math.abs((long) tz - z), length = dx + dz;
        if (length > 8 || components.get(x, z) == null || components.get(tx, tz) == null) return Optional.empty();
        PedestrianGeometryRevision.Region approach = null;
        io.farfrontier.palemirror.frontier.v3.model.BlockPosition column = null;
        long movedX = 0, movedZ = 0;
        int count = 0;
        while (x != tx || z != tz) {
            int lastX = x, lastZ = z;
            if (x != tx && (z == tz || movedX * dz <= movedZ * dx)) { x += Integer.compare(tx, x); movedX++; }
            else { z += Integer.compare(tz, z); movedZ++; }
            if (components.get(x, z) != null) continue;
            if (++count > remaining) return Optional.empty();
            if (column == null) {
                approach = new PedestrianGeometryRevision.Region(lastX, lastZ);
                int y = start.y() + (int) (((long) target.y() - start.y()) * (movedX + movedZ) / length);
                column = new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(x * 16 + 8, y, z * 16 + 8);
            }
        }
        return Optional.of(new ShortGap(approach, column, count));
    }

    /** Bounded survey requests, not a proposed walking route. The native reader
     * captures the whole column; this interpolated Y is only an addressed wake. */
    public Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingToward(SurfaceAnchor start, SurfaceAnchor target) {
        var missing = new LinkedHashSet<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        int x = start.x() >> 4, z = start.z() >> 4, tx = target.x() >> 4, tz = target.z() >> 4;
        long dx = Math.abs((long) tx - x), dz = Math.abs((long) tz - z), length = dx + dz;
        // World bounds already cap requests. Avoid an unbounded synthetic caller.
        if (length > 65_536) return Set.of();
        long movedX = 0, movedZ = 0;
        while ((x != tx || z != tz) && missing.size() < 8) {
            if (x != tx && (z == tz || movedX * dz <= movedZ * dx)) { x += Integer.compare(tx, x); movedX++; }
            else { z += Integer.compare(tz, z); movedZ++; }
            if (components.get(x, z) == null) {
                int y = start.y() + (int) (((long) target.y() - start.y()) * (movedX + movedZ) / length);
                missing.add(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(x * 16 + 8, y, z * 16 + 8));
            }
        }
        return Set.copyOf(missing);
    }
}
