package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalColumnSet;
import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion;

/** Shared protected land for development owners. Crop work never recompiles this geometry. */
public final class LandUseExclusions {
    private record AccessImage(List<ServiceAccessBoundary> boundaries) {
        private AccessImage { boundaries = List.copyOf(boundaries); }
    }
    private static final ImmutableSnapshotView<Boolean,RegionalColumnSet> SNAPSHOTS = new ImmutableSnapshotView<>(4,1);
    private static final ImmutableResultView<String, RegionalColumnSet> VIEW = new ImmutableResultView<>(16), FIXED = new ImmutableResultView<>(16);
    // Read only the components that determine service footprints, not the world
    // revision, item quantities, visitors or reservations. Reconstructed equal
    // declarations share the same exact value even across preparation threads.
    private static final ImmutableResultView<String, RegionalColumnSet> SERVICE_INPUTS = new ImmutableResultView<>(8);
    private static final ImmutableResultView<RegionalFactVersion, RegionalColumnSet> SERVICE_VALUES = new ImmutableResultView<>(16);
    private static final ImmutableResultView<String, RegionalColumnSet> BASE = new ImmutableResultView<>(4), ROADS = new ImmutableResultView<>(4), ORGANS = new ImmutableResultView<>(4);
    private static final ImmutableResultView<String, RegionalColumnSet> FIELDS = new ImmutableResultView<>(ResourceSiteState.MAX_SITES);
    private static final ImmutableResultView<RegionalFactVersion, RegionalColumnSet> FIELD_VALUES = new ImmutableResultView<>(ResourceSiteState.MAX_SITES);
    public static RegionalColumnSet columns(FrontierWorldState state) {
        // Prospect alternatives all read the same protected-land image. Avoid
        // rebuilding its field/access keys for each blueprint on one snapshot;
        // every changed immutable state still passes the existing exact proof.
        return SNAPSHOTS.get(state, Boolean.TRUE, () -> compile(state,
                state.resourceSites().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, entry -> entry.getValue().layout()))));
    }
    public static RegionalColumnSet columns(FrontierWorldState geometry, Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResourceFieldLayout> fields) {
        return compile(geometry, fields);
    }
    private static RegionalColumnSet compile(FrontierWorldState state, Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResourceFieldLayout> layouts) {
        var base = BASE.get(List.of(state.bootstrap()), "initial", () -> {
            var positions = new HashSet<BlockPosition>();
            for (var settlement : state.bootstrap().settlements()) {
                positions.addAll(FrontierSettlementActorSlots.intactStructureOccupancy(state.bootstrap().terrain(), settlement.structures()));
                // The native survey predates settlement paving. Its buried soil
                // cannot authorize development through a retained public floor.
                SettlementPedestrianGround.localSupports(state.bootstrap(), settlement.id()).values()
                        .forEach(surface -> positions.add(surface.support()));
                settlement.residents().forEach(resident -> positions.add(resident.home()));
            }
            positions.addAll(FrontierGrayboxPlan.intactOrganOccupancy(state.bootstrap().hive().organs()));
            return RegionalColumnSet.fromPositions(positions);
        });
        var roads = ROADS.get(List.of(state.bootstrap(), state.routeTopology()), "routes", () -> {
            var footprint = FrontierRouteNetwork.footprint(state.bootstrap(), state.routeTopology());
            var positions = new HashSet<>(footprint.foundationCells()); positions.addAll(footprint.surfaceCells());
            return RegionalColumnSet.fromPositions(positions);
        });
        var organs = ORGANS.get(List.of(state.hiveColony().addedOrgans()), "added", () -> RegionalColumnSet.fromPositions(
                FrontierGrayboxPlan.intactOrganOccupancy(List.copyOf(state.hiveColony().addedOrgans().values()))));
        var access = serviceColumns(state);
        var fixed = FIXED.get(List.of(base, roads, organs, access), "fixed", () -> RegionalColumnSet.union(List.of(base, roads, organs, access)));
        if (layouts.size() > ResourceSiteState.MAX_SITES) throw new IllegalArgumentException("derived registry exceeds its declared producer bound");
        var parts = new ArrayList<RegionalColumnSet>(); parts.add(fixed);
        layouts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> parts.add(
                FIELDS.get(List.of(entry.getValue()), "field", () -> {
                    var columns = RegionalColumnSet.fromPositions(entry.getValue().managedSlots());
                    // Revision/ordering/height metadata cannot change the horizontal
                    // footprint when the complete projected columns are still equal.
                    return FIELD_VALUES.get(List.of(), RegionalFactVersion.of(columns), () -> columns);
                })));
        // All parts are completed shared immutable projections. Cache lookup
        // hashes their identities; it never hashes occupied cells or field slots.
        return VIEW.get(new ArrayList<Object>(parts), "land", () -> RegionalColumnSet.union(parts));
    }
    private static RegionalColumnSet serviceColumns(FrontierWorldState state) {
        return SERVICE_INPUTS.get(List.of(state.bootstrap(), state.inventory().containers(), state.inventory().surfaces()), "services", () -> {
            var access = state.inventory().containers().values().stream().filter(container -> container.storage().isPresent())
                    .sorted(Comparator.comparing(ContainerRecord::id)).map(container -> container.storage().orElseThrow().endpoint())
                    .map(endpoint -> ServiceAccessCoordinator.boundary(state, endpoint.containerId())).toList();
            var version = RegionalFactVersion.of(new AccessImage(access));
            return SERVICE_VALUES.get(List.of(state.bootstrap()), version, () -> RegionalColumnSet.fromPositions(
                    access.stream().flatMap(value -> value.occupiedSurfaces().stream()).map(SurfaceAnchor::support).toList()));
        });
    }
    private LandUseExclusions() { }
}
