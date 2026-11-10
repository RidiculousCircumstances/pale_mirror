package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.FacilityFacing;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.Predicate;

/** Disposable walking frontier. A slice boundary is neither a completed search nor NO_PATH.
 * Snapshots contain geometry facts only; current destination/permission predicates are never retained. */
final class LocalOpportunitySearch {
    // Keep the previous optional query's worst-case retained vertex allowance.
    // Resumption increases progress, not the work or memory admitted in one call.
    private static final int MAX_SURFACES = 4096;
    private static final FacilityFacing[] DIRECTIONS = FacilityFacing.values();
    record Frontier(Map<SurfaceAnchor, SurfaceAnchor> parents, List<SurfaceAnchor> visited,
                    List<SurfaceAnchor> pending, SurfaceAnchor expanding, int direction, int edge,
                    boolean saturated) {
        Frontier {
            parents = Map.copyOf(parents); visited = List.copyOf(visited); pending = List.copyOf(pending);
        }
        static Frontier start(SurfaceAnchor start) {
            return new Frontier(Map.of(start, start), List.of(), List.of(start), null, 0, 0, false);
        }
    }
    record Slice(Frontier frontier, Optional<PedestrianRouteReceipt> result) { }

    static Slice advance(PedestrianRouteGeometry geometry, SurfaceAnchor start, int radius, int maximumChecks,
            Frontier previous, Predicate<SurfaceAnchor> suitable, Predicate<List<SurfaceAnchor>> allowed) {
        for (var candidate : previous.visited()) {
            var result = candidate(start, candidate, previous.parents(), suitable, allowed);
            if (result.isPresent()) return new Slice(previous, result);
        }
        if (previous.saturated() || previous.expanding() == null && previous.pending().isEmpty())
            return new Slice(previous, Optional.empty());
        if (!geometry.clearStation(start)) return new Slice(previous, Optional.empty());
        var parents = new HashMap<>(previous.parents());
        var visited = new ArrayList<>(previous.visited());
        var pending = new ArrayDeque<>(previous.pending());
        var current = previous.expanding();
        int direction = previous.direction(), edge = previous.edge(), checks = 0;
        while (current != null || !pending.isEmpty()) {
            if (current == null) {
                current = pending.removeFirst(); visited.add(current); direction = 0; edge = 0;
                var result = candidate(start, current, parents, suitable, allowed);
                if (result.isPresent()) return new Slice(new Frontier(parents, visited, List.copyOf(pending),
                        current, direction, edge, false), result);
            }
            while (direction < DIRECTIONS.length) {
                var facing = DIRECTIONS[direction];
                int x = current.x() + facing.x(), z = current.z() + facing.z();
                if (Math.abs((long) x - start.x()) <= radius && Math.abs((long) z - start.z()) <= radius) {
                    var surfaces = geometry.surfacesAt(x, z);
                    while (edge < surfaces.size()) {
                        if (checks == maximumChecks) return new Slice(new Frontier(parents, visited,
                                List.copyOf(pending), current, direction, edge, false), Optional.empty());
                        var next = surfaces.get(edge++); checks++;
                        if (Math.abs((long) next.y() - start.y()) > radius || parents.containsKey(next)
                                || !geometry.bounds().contains(next.support()) || !geometry.canTraverse(current, next)) continue;
                        if (parents.size() == MAX_SURFACES) {
                            // Every discovered vertex has a proven parent chain. Retain
                            // queued contacts as candidates too when the memory allowance
                            // prevents further expansion; saturation still proves no absence.
                            visited.addAll(pending);
                            return new Slice(new Frontier(parents, visited, List.of(), null, 0, 0, true), Optional.empty());
                        }
                        parents.put(next, current); pending.addLast(next);
                    }
                }
                direction++; edge = 0;
            }
            current = null;
        }
        return new Slice(new Frontier(parents, visited, List.of(), null, 0, 0, false), Optional.empty());
    }

    private static Optional<PedestrianRouteReceipt> candidate(SurfaceAnchor start, SurfaceAnchor target,
            Map<SurfaceAnchor, SurfaceAnchor> parents, Predicate<SurfaceAnchor> suitable,
            Predicate<List<SurfaceAnchor>> allowed) {
        if (target.equals(start) || !suitable.test(target)) return Optional.empty();
        var route = new ArrayList<SurfaceAnchor>(); var step = target;
        while (!step.equals(start)) { route.add(step); step = parents.get(step); }
        route.add(start); Collections.reverse(route);
        var proof = List.copyOf(route);
        return allowed.test(proof) ? Optional.of(new PedestrianRouteReceipt(proof)) : Optional.empty();
    }

    private LocalOpportunitySearch() { }
}
