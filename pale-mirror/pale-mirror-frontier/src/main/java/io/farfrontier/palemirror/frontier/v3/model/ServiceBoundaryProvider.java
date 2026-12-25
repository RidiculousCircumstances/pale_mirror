package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** A declared point owner supplies its access footprint; access arbitration owns no facility semantics. */
public interface ServiceBoundaryProvider {
    record Declaration(ServicePointId identity, ServiceAccessBoundary boundary,
                       Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume> idleClearanceArea) {
        public Declaration { Objects.requireNonNull(identity); Objects.requireNonNull(boundary); Objects.requireNonNull(idleClearanceArea); }
        public Declaration(ServicePointId identity, ServiceAccessBoundary boundary) { this(identity, boundary, Optional.empty()); }
        /** Purposeful activities may occupy this area without holding the exclusive access turn. */
        public boolean idleClearanceAt(SurfaceAnchor surface) {
            return idleClearanceArea.filter(area -> area.contains(surface.support().offset(0, 1, 0))).isPresent();
        }
        public ServicePointId.Kind kind() { return identity.kind(); }
        public SubjectId pointId() { return identity.containerId(); }
        public SubjectId settlementId() { return identity.settlementId(); }
    }
    ServicePointId.Kind kind();
    Object version(FrontierWorldState state);
    List<Declaration> declarations(FrontierWorldState state);
    /** Exact contact query. Large producers may locate candidates from raw
     * declarations before constructing boundaries; the answer retains full typed identities. */
    default List<Declaration> occupiedDeclarations(FrontierWorldState state, Collection<SurfaceAnchor> contacts) {
        if (contacts.isEmpty()) return List.of();
        return declarations(state).stream().filter(point -> contacts.stream().anyMatch(point.boundary().occupiedSurfaces()::contains)).toList();
    }
    /** Compact declared broad phase; independent of stock, actors and terrain verdicts. */
    record SearchFootprint(ServiceAccessBoundary boundary, SurfaceAnchor center,
                           List<SurfaceAnchor> preferred, int population, boolean waiting) {
        public SearchFootprint { preferred = List.copyOf(preferred); }
        Set<TerrainColumn> columns() {
            return ServiceWaitingTargets.searchColumns(boundary, center, preferred, population, waiting);
        }
        Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> geometryRegions() {
            var result = new HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
            if (waiting) {
                include(result, center, ServiceWaitingTargets.radius(population) + 1);
                preferred.forEach(point -> include(result, point, 1));
            }
            boundary.occupiedSurfaces().forEach(point -> include(result, point, 2));
            return Set.copyOf(result);
        }
        private static void include(Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> result,
                SurfaceAnchor center, int radius) {
            for (int x = (center.x() - radius) >> 4; x <= (center.x() + radius) >> 4; x++)
                for (int z = (center.z() - radius) >> 4; z <= (center.z() + radius) >> 4; z++)
                    result.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x, z));
        }
    }
    SearchFootprint searchFootprint(FrontierWorldState state, Declaration declaration);
    KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, Declaration declaration);
    ServiceAccessPoint geometry(FrontierWorldState state, Declaration declaration);
    /** Passage/parking geometry needs no resource-transfer contact resolution. */
    GeometryPreparation prepareTurnover(FrontierWorldState state, Declaration declaration);
    record GeometryPreparation(ServicePointId point, GeometryCalculation calculation) {
        public GeometryPreparation { Objects.requireNonNull(point);Objects.requireNonNull(calculation); }
    }
    interface GeometryCalculation {
        Optional<ServiceAccessPoint> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget);
    }
}
