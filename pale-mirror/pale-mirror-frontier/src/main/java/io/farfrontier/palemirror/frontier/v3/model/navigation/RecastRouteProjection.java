package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Optional;

/** Positive-only adapter from a continuous Detour path to exact cardinal movement steps. */
final class RecastRouteProjection {
    private static final double MAX_VERTICAL_SNAP = .6;
    private static final int MAX_SAMPLES = 1024;

    private RecastRouteProjection() { }

    static Optional<List<SurfaceAnchor>> toAnchors(PedestrianRouteGeometry geometry, NavigationCollisionView collisions,
            UnitNavigationProfile profile, BlockPosition origin, SurfaceAnchor start, SurfaceAnchor target, float[] points) {
        if (points.length < 3 || points.length % 3 != 0) return Optional.empty();
        if (!inColumn(points[0], points[2], origin, start)
                || !inColumn(points[points.length - 3], points[points.length - 1], origin, target)) return Optional.empty();
        var route = new ArrayList<SurfaceAnchor>();
        route.add(start);
        int remaining = MAX_SAMPLES;
        for (int i = 3; i < points.length; i += 3) {
            double dx = points[i] - points[i - 3];
            double dy = points[i + 1] - points[i - 2];
            double dz = points[i + 2] - points[i - 1];
            int samples = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)) * 4));
            if (samples > remaining) return Optional.empty();
            remaining -= samples;
            for (int sample = 1; sample <= samples; sample++) {
                double along = (double) sample / samples;
                int x = origin.x() + (int) Math.floor(points[i - 3] + along * dx);
                int z = origin.z() + (int) Math.floor(points[i - 1] + along * dz);
                double feetY = origin.y() + points[i - 2] + along * dy;
                var from = route.getLast();
                if (x == from.x() && z == from.z()) continue;
                if (Math.abs(x - from.x()) > 1 || Math.abs(z - from.z()) > 1) return Optional.empty();
                if (x != from.x() && z != from.z()) {
                    var turn = corner(geometry, collisions, profile, from, x, z, feetY, target);
                    if (turn.isEmpty()) return Optional.empty();
                    route.addAll(turn.orElseThrow());
                } else {
                    var next = step(geometry, collisions, profile, from, x, z, feetY, target);
                    if (next == null) return Optional.empty();
                    route.add(next);
                }
            }
        }
        return route.getLast().equals(target) && PedestrianPathValidation.supportsRoute(geometry, route)
                ? Optional.of(List.copyOf(route)) : Optional.empty();
    }

    private static Optional<List<SurfaceAnchor>> corner(PedestrianRouteGeometry geometry, NavigationCollisionView collisions,
            UnitNavigationProfile profile, SurfaceAnchor from, int x, int z, double feetY, SurfaceAnchor target) {
        var turn = throughCorner(geometry, collisions, profile, from, x, from.z(), x, z, feetY, target);
        return turn.isPresent() ? turn : throughCorner(geometry, collisions, profile, from, from.x(), z, x, z, feetY, target);
    }

    private static Optional<List<SurfaceAnchor>> throughCorner(PedestrianRouteGeometry geometry, NavigationCollisionView collisions,
            UnitNavigationProfile profile, SurfaceAnchor from, int midX, int midZ, int x, int z, double feetY, SurfaceAnchor target) {
        var via = step(geometry, collisions, profile, from, midX, midZ, feetY, target);
        if (via == null) return Optional.empty();
        var next = step(geometry, collisions, profile, via, x, z, feetY, target);
        return next == null ? Optional.empty() : Optional.of(List.of(via, next));
    }

    private static SurfaceAnchor step(PedestrianRouteGeometry geometry, NavigationCollisionView collisions, UnitNavigationProfile profile,
            SurfaceAnchor from, int x, int z, double feetY, SurfaceAnchor target) {
        SurfaceAnchor best = null;
        double error = MAX_VERTICAL_SNAP;
        for (var candidate : geometry.surfacesAt(x, z)) {
            if (x == target.x() && z == target.z() && !candidate.equals(target)) continue;
            if (!geometry.bounds().contains(candidate.support()) || !geometry.clearanceKnown(candidate)
                    || geometry.blocked(candidate) || !geometry.canTraverse(from, candidate)) continue;
            var cell = collisions.cell(candidate.support());
            if (cell.isEmpty()) continue;
            var top = NavigationBodyGeometry.supportTop(cell.orElseThrow().shape(), .5, .5, profile.width());
            if (top.isEmpty()) continue;
            double distance = Math.abs(candidate.y() + top.orElseThrow() - feetY);
            if (distance < error) {
                best = candidate;
                error = distance;
            }
        }
        return best;
    }

    /** Include adjacent support columns so independent corner rounding cannot sever a polygon corridor. */
    static Set<Long> refinementColumns(BlockPosition origin, float[] points) {
        var columns = new HashSet<Long>();
        int remaining = MAX_SAMPLES;
        for (int i = 3; i < points.length; i += 3) {
            double dx = points[i] - points[i - 3], dz = points[i + 2] - points[i - 1];
            int samples = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)) * 2));
            if (samples + 1 > remaining) return Set.of();
            remaining -= samples + 1;
            for (int j = 0; j <= samples; j++) {
                double ratio = (double) j / samples;
                int x = origin.x() + (int) Math.floor(points[i - 3] + ratio * dx);
                int z = origin.z() + (int) Math.floor(points[i - 1] + ratio * dz);
                for (int adjacentX = x - 1; adjacentX <= x + 1; adjacentX++) {
                    for (int adjacentZ = z - 1; adjacentZ <= z + 1; adjacentZ++)
                        columns.add(PedestrianLocalSearch.column(adjacentX, adjacentZ));
                }
            }
        }
        return columns;
    }

    private static boolean inColumn(float x, float z, BlockPosition origin, SurfaceAnchor surface) {
        return origin.x() + (int) Math.floor(x) == surface.x() && origin.z() + (int) Math.floor(z) == surface.z();
    }
}
