package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Optional bounded local proof reuse. Current geometry validates every reverse
 * edge; a forward proof grants no reverse movement, access or actor authority. */
final class PedestrianLocalRouteReuse {
    private static final int MAX_SURFACES = 128;
    private PedestrianLocalRouteReuse() { }
    private record RegionalScope(Object baseline, Object geometryScope) { }
    /** A completed regional route needs its access/profile scope, not the old
     * terrain reader and all of that reader's mutable memo tables. Unversioned
     * readers still require the original reader's identity. */
    record Source(PedestrianCalculationMemory.Query query,
            io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds,
            Optional<RegionalScope> regional, Optional<PedestrianRouteGeometry> exact) {
        static Source capture(PedestrianRouteRequest request) {
            var revision = request.geometry().regionalRevision();
            return new Source(PedestrianCalculationMemory.Query.of(request), request.geometry().bounds(),
                    revision.map(value -> new RegionalScope(value.baseline(), value.geometryScope())),
                    revision.isPresent() ? Optional.empty() : Optional.of(request.geometry()));
        }
        boolean compatible(PedestrianRouteGeometry geometry) {
            if (!bounds.equals(geometry.bounds())) return false;
            if (exact.isPresent()) return exact.orElseThrow() == geometry;
            return geometry.regionalRevision().filter(value -> value.baseline() == regional.orElseThrow().baseline()
                    && value.geometryScope().equals(regional.orElseThrow().geometryScope())).isPresent();
        }
    }
    static Optional<PedestrianRouteResult> reverse(PedestrianRouteRequest source, PedestrianRouteResult result,
            PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
        if (!extent.equals(PedestrianRouteExtent.COMPLETE) || !source.extent().equals(PedestrianRouteExtent.COMPLETE)
                || result.status() != PedestrianRouteResult.Status.FOUND || result.route().size() > MAX_SURFACES
                || source.multipleTargets() || !source.start().equals(target) || !source.target().equals(start)
                || !source.geometry().bounds().equals(geometry.bounds())) return Optional.empty();
        if (source.geometry() != geometry) {
            var old = source.geometry().regionalRevision(); var current = geometry.regionalRevision();
            if (old.isEmpty() || current.isEmpty() || old.orElseThrow().baseline() != current.orElseThrow().baseline()
                    || !old.orElseThrow().geometryScope().equals(current.orElseThrow().geometryScope())) return Optional.empty();
        }
        return reversePath(result, geometry);
    }
    static Optional<PedestrianRouteResult> reverse(Source source, PedestrianRouteResult result,
            PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
        if (!extent.equals(PedestrianRouteExtent.COMPLETE) || !source.query().extent().equals(PedestrianRouteExtent.COMPLETE)
                || result.status() != PedestrianRouteResult.Status.FOUND || result.route().size() > MAX_SURFACES
                || source.query().targets().size() != 1
                || !source.query().start().equals(target) || !source.query().targets().getFirst().equals(start)
                || !source.compatible(geometry)) return Optional.empty();
        return reversePath(result, geometry);
    }
    private static Optional<PedestrianRouteResult> reversePath(PedestrianRouteResult result, PedestrianRouteGeometry geometry) {
        var reversed = new ArrayList<>(result.route()); Collections.reverse(reversed);
        for (var surface : reversed) if (!geometry.clearanceKnown(surface)) return Optional.empty();
        if (!KnownPedestrianNavigation.supportsRoute(geometry, reversed)) return Optional.empty();
        return Optional.of(new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, reversed,
                2L * reversed.size(), result.regions(), "CURRENT_GEOMETRY_VALIDATED_REVERSE"));
    }
}
