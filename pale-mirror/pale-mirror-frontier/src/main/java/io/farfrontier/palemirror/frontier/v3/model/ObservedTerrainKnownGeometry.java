package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;
import java.util.function.Predicate;

/** Compact native knowledge beyond genesis. No route, economic or body authority. */
final class ObservedTerrainKnownGeometry implements KnownSpatialGeometry.Provider {
    @Override public Optional<Object> adoptionInputs(FrontierWorldState state, Set<Region> regions) {
        var cells = RegionalBlockMap.copyOf(state.navigationGeometry().cells());
        var inputs = new ArrayList<Object>();
        inputs.add(PreparedNavigationGeometry.identity(state.navigationGeometry().definitions()));
        for (var region : regions.stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList()) {
            inputs.add(PreparedNavigationGeometry.identity(cells.in(region)));
            inputs.add(PreparedNavigationGeometry.identity(state.navigationGeometry().surveys().get(region)));
        }
        return Optional.of(List.copyOf(inputs));
    }
    private final ImmutableResultView<String, KnownSpatialGeometry.Snapshot> snapshots = new ImmutableResultView<>(4);
    @Override public KnownSpatialGeometry.Key key() { return KnownSpatialGeometry.Key.OBSERVED_TERRAIN; }
    @Override public Set<NavigationBlockState> palette(FrontierWorldState state) {
        // Runtime tiles carry their own exact collision palette; they do not
        // expand the catalogue of authored/installed block declarations.
        return Set.of();
    }
    @Override public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        var unknown = PhysicalDeltaGeometry.unknown(state);
        return snapshots.get(List.of(state.navigationGeometry().surveys(), state.navigationGeometry().cells(), unknown), "native-terrain",
                () -> new Snapshot(state.navigationGeometry().surveys().index(), state.navigationGeometry().cells(), unknown));
    }
    private record Snapshot(ImmutableRegionMap<SurveyedTerrain> surveys, Map<BlockPosition, NavigationObservation> observations,
            Set<BlockPosition> unknown) implements KnownSpatialGeometry.Snapshot {
        private Optional<NavigationCell> cell(BlockPosition p) {
            var survey = surveys.get(p.x() >> 4, p.z() >> 4);
            return survey == null ? Optional.empty() : survey.cellAt(p);
        }
        @Override public Set<Region> regions() { return surveys.keySet(); }
        @Override public Set<Region> potentialSupportRegions() { return surveys.keySet(); }
        @Override public Optional<Object> token(Region region) { return Optional.ofNullable(surveys.get(region)); }
        @Override public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            if (!(previous instanceof Snapshot before)) throw new IllegalArgumentException("foreign native terrain snapshot");
            return surveys.changesFrom(before.surveys);
        }
        @Override public BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base) {
            if (surveys.isEmpty()) return base;
            Predicate<BlockPosition> known = p -> {
                // An explicit unavailable observation fences the baseline even
                // when a copied tile contains an older, perfectly ordinary block.
                if (observations.containsKey(p) || unknown.contains(p)) return base.blockKnown(p) && !unknown.contains(p);
                return base.blockKnown(p) || cell(p).isPresent();
            };
            return KnownBlockSurfaceOverlay.apply(base,
                    p -> cell(p).map(c -> new KnownBlockSurfaceOverlay.Cell(c, KnownBlockSurfaceOverlay.Precedence.OBSERVATION_FIRST)),
                    column -> {
                        var survey = surveys.get(column.x() >> 4, column.z() >> 4);
                        return survey == null ? List.of() : survey.supportCandidates(column.x(), column.z());
                    }, area -> NavigationRegionCoverage.intersects(surveys.keySet(), area), known,
                    surface -> known.test(surface.support()) && known.test(surface.support().offset(0, 1, 0))
                            && known.test(surface.support().offset(0, 2, 0)), (x,z) -> {
                        var survey=surveys.get(x>>4,z>>4);
                        if(survey==null || !survey.supportColumnKnown(x,z)) return base.supportColumnKnown(x,z);
                        // Check the composed availability, including explicit observation/write fences.
                        for(int y=survey.minY();y<survey.maxY();y++)
                            if(!known.test(new BlockPosition(x,y,z)))return false;
                        return true;
                    });
        }
    }
}
