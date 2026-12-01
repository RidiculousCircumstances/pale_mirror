package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;

/** Immutable surveyed genesis facts. Later explicit observations retain their common precedence. */
final class SurveyedTerrainKnownGeometry implements KnownSpatialGeometry.Provider {
    @Override public Optional<Object> adoptionInputs(FrontierWorldState state, Set<Region> regions) {
        return Optional.of(PreparedNavigationGeometry.identity(state.bootstrap()));
    }
    private static final ImmutableResultView<String, Snapshot> SNAPSHOTS = new ImmutableResultView<>(8);
    private static Snapshot snapshot(FrontierBootstrap bootstrap) {
        // The shared geometry composer keys complete immutable provider images by
        // identity. A fresh wrapper here invalidates every route view on every read.
        return SNAPSHOTS.get(List.of(bootstrap), "surveyed-terrain", () ->
                new Snapshot(bootstrap.terrain().surveyedTerrain(),InitialPavingPreparation.clearance(bootstrap)));
    }
    static BoundedPedestrianApproach.SurveyedSurface initial(FrontierBootstrap bootstrap,
            BoundedPedestrianApproach.SurveyedSurface base) {
        return snapshot(bootstrap).overlay(base);
    }
    @Override public KnownSpatialGeometry.Key key() { return KnownSpatialGeometry.Key.SURVEYED_TERRAIN; }
    @Override public Set<NavigationBlockState> palette(FrontierWorldState state) {
        return state.bootstrap().terrain().surveyedTerrain().map(WorldTerrainSurvey::states).orElse(Set.of());
    }
    @Override public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        return snapshot(state.bootstrap());
    }
    private record Snapshot(Optional<WorldTerrainSurvey> terrain,Set<BlockPosition> cleared) implements KnownSpatialGeometry.Snapshot {
        @Override public Set<Region> potentialSupportRegions() { return terrain.map(value -> value.tiles().keySet()).orElse(Set.of()); }
        @Override public BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base) {
            if(terrain.isEmpty())return base;
            var facts=terrain.orElseThrow();
            return KnownBlockSurfaceOverlay.apply(base,
                    p->InitialPavingPreparation.clearedCell(cleared,p).or(()->facts.cellAt(p))
                            .map(c->new KnownBlockSurfaceOverlay.Cell(c,KnownBlockSurfaceOverlay.Precedence.OBSERVATION_FIRST)),
                    c->facts.supportCandidates(c.x(),c.z()),
                    area->io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationRegionCoverage.intersects(facts.tiles().keySet(),area),
                    base::blockKnown,base::clearanceKnown,(x,z)-> {
                        if(!facts.data().supportColumnKnown(x,z)) return base.supportColumnKnown(x,z);
                        // A pristine full column must not erase a current unavailable cell.
                        for(int y=facts.data().minY();y<facts.data().maxY();y++)
                            if(!base.blockKnown(new BlockPosition(x,y,z)))return false;
                        return true;
                    });
        }
        @Override public Set<Region> regions() { return Set.of(); }
        @Override public Optional<Object> token(Region region) { return Optional.empty(); }
        @Override public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            if(!(previous instanceof Snapshot before))throw new IllegalArgumentException("foreign surveyed terrain snapshot");
            if(terrain.equals(before.terrain) && cleared.equals(before.cleared))return Set.of();
            var changes=new HashSet<Region>();terrain.ifPresent(t->changes.addAll(t.tiles().keySet()));
            before.terrain.ifPresent(t->changes.addAll(t.tiles().keySet()));return Set.copyOf(changes);
        }
    }
}
