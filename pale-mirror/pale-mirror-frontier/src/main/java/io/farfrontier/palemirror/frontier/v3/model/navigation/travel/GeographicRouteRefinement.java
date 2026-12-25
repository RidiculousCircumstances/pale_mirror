package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;

/** Learned local uncertainty is resolved by the existing local planner, never by a second far cell search. */
public final class GeographicRouteRefinement {
    public record Prepared(Optional<TravelCorridor> corridor, List<SurfaceAnchor> local) { }
    private GeographicRouteRefinement() { }
    public static Optional<PassageRefinementArea.Crossing> first(Set<PassageRefinementArea> passages, TravelCorridor corridor) {
        return passages.stream().map(passage -> passage.crossing(corridor)).flatMap(Optional::stream)
                .filter(crossing -> crossing.exit() > 1e-7).min(Comparator.comparingDouble(PassageRefinementArea.Crossing::enter)
                        .thenComparing(Comparator.comparingDouble(PassageRefinementArea.Crossing::exit).reversed())
                        .thenComparingInt(crossing -> crossing.passage().area().minX())
                        .thenComparingInt(crossing -> crossing.passage().area().minZ())
                        .thenComparingInt(crossing -> crossing.passage().area().width())
                        .thenComparingInt(crossing -> crossing.passage().area().depth()));
    }
    public static Prepared prepare(Set<PassageRefinementArea> passages, PedestrianRouteGeometry geometry, SurfaceAnchor origin, TravelCorridor corridor) {
        var first = first(passages, corridor);
        if (first.isEmpty()) return new Prepared(Optional.of(corridor), List.of());
        var crossing = first.orElseThrow();
        if (crossing.enter() > 2) return new Prepared(Optional.of(corridor.prefix(crossing.enter() - 1)), List.of());
        var beyond = corridor.pointAt(Math.min(corridor.totalCost(), crossing.exit() + 4));
        int x = (int) Math.floor(beyond.x()), z = (int) Math.floor(beyond.z());
        var targets = new LinkedHashSet<SurfaceAnchor>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            for (var at : geometry.surfacesAt(x + dx, z + dz))
                if (!at.equals(origin) && !crossing.passage().area().contains(at.support()) && geometry.clearStation(at)) targets.add(at);
        // This is only a query for missing geometry. It cannot grant arrival or a supporting surface.
        // A coarse leg may end inside the learned area. Reaching that centre
        // (or already standing near it) does not complete the local crossing.
        if (targets.isEmpty() && !crossing.passage().area().contains(new BlockPosition(x, origin.y(), z)))
            targets.add(SurfaceAnchor.at(x, (int) Math.floor(beyond.y()) - 1, z));
        if (targets.isEmpty()) return escape(crossing.passage().area(), geometry, origin);
        int minX = Math.max(geometry.bounds().minX(), Math.min(origin.x(), x) - 16);
        int minZ = Math.max(geometry.bounds().minZ(), Math.min(origin.z(), z) - 16);
        int maxX = Math.min(geometry.bounds().maxXExclusive(), Math.max(origin.x(), x) + 17);
        int maxZ = Math.min(geometry.bounds().maxZExclusive(), Math.max(origin.z(), z) + 17);
        var query = PedestrianRouteRequest.toAny(geometry, origin, targets);
        var bounded = new BoundedPedestrianGeometry(query.geometry(), new WorldBounds(minX, minZ, maxX - minX, maxZ - minZ));
        try {
            return local(bounded, origin, targets);
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            if (unavailable.awaitable()) throw unavailable;
            // The preferred connector failed. Search all exits of the learned local area,
            // rather than relabelling a final NO_PATH as a wait without a producer.
            return escape(crossing.passage().area(), geometry, origin);
        }
    }
    private static Prepared escape(WorldBounds area, PedestrianRouteGeometry geometry, SurfaceAnchor origin) {
        var exits = new LinkedHashSet<SurfaceAnchor>();
        int west = area.minX() - 4, east = area.maxXExclusive() + 3, north = area.minZ() - 4, south = area.maxZExclusive() + 3;
        for (int cx = west; cx <= east; cx++) { collect(geometry, exits, cx, north); collect(geometry, exits, cx, south); }
        for (int cz = north + 1; cz < south; cz++) { collect(geometry, exits, west, cz); collect(geometry, exits, east, cz); }
        exits.remove(origin);
        if (exits.isEmpty()) {
            var seed = SurfaceAnchor.at(west, origin.y(), north);
            exits.add(seed.equals(origin) ? SurfaceAnchor.at(east, origin.y(), north) : seed);
        }
        int bx = Math.max(geometry.bounds().minX(), Math.min(west, origin.x()) - 2);
        int bz = Math.max(geometry.bounds().minZ(), Math.min(north, origin.z()) - 2);
        int ex = Math.min(geometry.bounds().maxXExclusive(), Math.max(east, origin.x()) + 3);
        int ez = Math.min(geometry.bounds().maxZExclusive(), Math.max(south, origin.z()) + 3);
        var escape = new BoundedPedestrianGeometry(geometry, new WorldBounds(bx, bz, ex - bx, ez - bz));
        return local(escape, origin, exits);
    }
    /** A free surface is only a candidate. Select a connected contact with one bounded search. */
    public static List<SurfaceAnchor> toward(PedestrianRouteGeometry geometry, SurfaceAnchor origin, TravelCorridor.Point target) {
        int x = (int) Math.floor(target.x()), z = (int) Math.floor(target.z());
        var targets = new LinkedHashSet<SurfaceAnchor>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            for (var at : geometry.surfacesAt(x + dx, z + dz))
                if (!at.equals(origin) && geometry.clearStation(at)) targets.add(at);
        if (targets.isEmpty()) targets.add(SurfaceAnchor.at(x, (int) Math.floor(target.y()) - 1, z));
        int minX = Math.max(geometry.bounds().minX(), Math.min(origin.x(), x) - 16);
        int minZ = Math.max(geometry.bounds().minZ(), Math.min(origin.z(), z) - 16);
        int maxX = Math.min(geometry.bounds().maxXExclusive(), Math.max(origin.x(), x) + 17);
        int maxZ = Math.min(geometry.bounds().maxZExclusive(), Math.max(origin.z(), z) + 17);
        return KnownPedestrianNavigation.plannedToAny(PedestrianRouteRequest.toAny(
                new BoundedPedestrianGeometry(geometry, new WorldBounds(minX, minZ, maxX - minX, maxZ - minZ)), origin, targets));
    }
    /** Reattach a real contact to any nearby reachable coarse vertex. The
     * coarse centre is only a query target: existing local geometry proves the path. */
    public static List<SurfaceAnchor> attach(PedestrianRouteGeometry geometry, SurfaceAnchor origin, Collection<SurfaceAnchor> candidates) {
        var targets = candidates.stream().filter(at -> !at.equals(origin)
                && geometry.bounds().contains(at.support())).toList();
        if (targets.isEmpty()) throw new IllegalArgumentException("local attachment requires a nearby coarse candidate");
        // Candidates are the forecast atlas's bounded local neighbourhood,
        // whose scale grows with world extent. Search only its actual contact
        // envelope plus the same local detour halo, not a fixed-radius square.
        int minX = Math.max(geometry.bounds().minX(), Math.min(origin.x(), targets.stream().mapToInt(SurfaceAnchor::x).min().orElseThrow()) - 16);
        int minZ = Math.max(geometry.bounds().minZ(), Math.min(origin.z(), targets.stream().mapToInt(SurfaceAnchor::z).min().orElseThrow()) - 16);
        int maxX = Math.min(geometry.bounds().maxXExclusive(), Math.max(origin.x(), targets.stream().mapToInt(SurfaceAnchor::x).max().orElseThrow()) + 17);
        int maxZ = Math.min(geometry.bounds().maxZExclusive(), Math.max(origin.z(), targets.stream().mapToInt(SurfaceAnchor::z).max().orElseThrow()) + 17);
        return local(new BoundedPedestrianGeometry(geometry, new WorldBounds(minX, minZ, maxX - minX, maxZ - minZ)), origin, targets).local();
    }
    private static void collect(PedestrianRouteGeometry geometry, Set<SurfaceAnchor> targets, int x, int z) {
        var surfaces = geometry.surfacesAt(x, z); surfaces.stream().filter(geometry::clearStation).forEach(targets::add);
        if (surfaces.isEmpty() && !geometry.supportColumnKnown(x, z)) {
            // Carry a query for each unknown exit column, never a physical contact assertion.
            var seed = geometry.supportAt(x, z);
            targets.add(seed == null ? SurfaceAnchor.at(x, 0, z) : seed);
        }
    }
    private static Prepared local(PedestrianRouteGeometry geometry, SurfaceAnchor origin, Collection<SurfaceAnchor> targets) {
        var path = KnownPedestrianNavigation.plannedToAny(PedestrianRouteRequest.toAny(geometry, origin, targets));
        return new Prepared(Optional.empty(), List.copyOf(path.subList(0, Math.min(64, path.size()))));

    }
}
