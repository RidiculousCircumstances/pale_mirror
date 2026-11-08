package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** Immutable surveyed genesis facts. Later explicit observations retain their common precedence. */
final class SurveyedTerrainKnownGeometry implements KnownSpatialGeometry.Provider {
    static BoundedPedestrianApproach.SurveyedSurface initial(FrontierBootstrap bootstrap,
            BoundedPedestrianApproach.SurveyedSurface base) {
        return new Snapshot(bootstrap.terrain().surveyedTerrain()).overlay(base);
    }
    @Override public KnownSpatialGeometry.Key key() { return KnownSpatialGeometry.Key.SURVEYED_TERRAIN; }
    @Override public Set<NavigationBlockState> palette(FrontierWorldState state) {
        return state.bootstrap().terrain().surveyedTerrain().map(SurveyedTerrain::states).orElse(Set.of());
    }
    @Override public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        return new Snapshot(state.bootstrap().terrain().surveyedTerrain());
    }
    private record Snapshot(Optional<SurveyedTerrain> terrain) implements KnownSpatialGeometry.Snapshot {
        @Override public BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base) {
            if(terrain.isEmpty())return base;
            var facts=terrain.orElseThrow();
            return KnownBlockSurfaceOverlay.apply(base,
                    p->facts.cellAt(p).map(c->new KnownBlockSurfaceOverlay.Cell(c,KnownBlockSurfaceOverlay.Precedence.OBSERVATION_FIRST)),
                    c->facts.supportCandidates(c.x(),c.z()),
                    area->io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationRegionCoverage.intersects(facts.tiles().keySet(),area));
        }
        @Override public Set<Region> regions() { return Set.of(); }
        @Override public Optional<Object> token(Region region) { return Optional.empty(); }
        @Override public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            if(!(previous instanceof Snapshot before))throw new IllegalArgumentException("foreign surveyed terrain snapshot");
            if(terrain.equals(before.terrain))return Set.of();
            var changes=new HashSet<Region>();terrain.ifPresent(t->changes.addAll(t.tiles().keySet()));
            before.terrain.ifPresent(t->changes.addAll(t.tiles().keySet()));return Set.copyOf(changes);
        }
    }
}
