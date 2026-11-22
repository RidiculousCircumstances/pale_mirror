package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.Map;

/** Exact receipt footprint for success; the full frontier for negative proofs; the addressed missing-fact footprint for awaitable knowledge requests. */
record PedestrianRegionDependencies(WorldBounds bounds, Object scope, Object geometryScope, Map<PedestrianRegion.Tile, Object> revisions,
        java.util.Optional<PedestrianKnownRegionCoverage> coverage) {
    PedestrianRegionDependencies(WorldBounds bounds, Object scope, Object geometryScope, Map<PedestrianRegion.Tile, Object> revisions) {
        this(bounds, scope, geometryScope, revisions, java.util.Optional.empty());
    }
    PedestrianRegionDependencies { revisions = PedestrianRegionFacts.copyOf(revisions); }
    long retainedUnits() { return ((PedestrianRegionFacts) revisions).retainedUnits(); }
    boolean matches(PedestrianRouteGeometry geometry) {
        var current = geometry.regionalRevision();
        return bounds.equals(geometry.bounds()) && current.isPresent() && current.orElseThrow().scope().equals(scope)
                && (coverage.isEmpty() || coverage.equals(geometry.knownRegionCoverage()))
                && current.orElseThrow().geometryScope().equals(geometryScope)
                && ((PedestrianRegionFacts) revisions).matches(current.orElseThrow());
    }
}
