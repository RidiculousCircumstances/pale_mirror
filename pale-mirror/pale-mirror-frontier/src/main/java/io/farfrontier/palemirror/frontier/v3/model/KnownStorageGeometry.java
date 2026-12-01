package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Rebuildable physical footprint only; stock, filters and access status are not terrain. */
final class KnownStorageGeometry {
    private static final class Working {
        FrontierBootstrap bootstrap;
        Map<SubjectId, ContainerRecord> records;
        Map<SubjectId, ContainerSurface> surfaces;
        Set<BlockPosition> obstacles = Set.of();
        Set<BlockPosition> fixedSupports = Set.of();
    }
    private static final ThreadLocal<Working> CURRENT = ThreadLocal.withInitial(Working::new);
    private static final ImmutableResultView<String, Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region, java.util.List<SubjectId>>> DIRECTORIES = new ImmutableResultView<>(4);
    private record PhysicalSurface(BlockPosition position, ContainerSurfaceStatus status,
                                   ContainerPurpose purpose, java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState> machine) { }
    static void prepareAdoption(FrontierWorldState state) {
        DIRECTORIES.get(java.util.List.of(state.inventory().surfaces()), "fixed-storage", () -> {
            var regions = new java.util.HashMap<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region, java.util.List<SubjectId>>();
            for (var surface : state.inventory().surfaces().values()) if (surface.fixed())
                regions.computeIfAbsent(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region.at(surface.position()), ignored -> new java.util.ArrayList<>()).add(surface.containerId());
            regions.replaceAll((region, ids) -> ids.stream().sorted().toList());
            return Map.copyOf(regions);
        });
    }
    /** The directory is prepared once per surface catalogue. Slot reservations and
     * stock changes never rebuild it or fence unrelated native movement. */
    static java.util.Optional<Object> adoptionInputs(FrontierWorldState state,
            Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions) {
        return DIRECTORIES.find(java.util.List.of(state.inventory().surfaces()), "fixed-storage").map(directory -> {
            var ids = new java.util.TreeSet<SubjectId>();
            for (var region : regions) ids.addAll(directory.getOrDefault(region, java.util.List.of()));
            var result = new java.util.ArrayList<PhysicalSurface>();
            for (var id : ids) {
                var surface = state.inventory().surfaces().get(id); var record = state.inventory().containers().get(id);
                result.add(new PhysicalSurface(surface.position(), surface.status(), record.purpose(), record.productionStation()
                        .map(spec -> ProductionEquipment.installation(spec.equipmentType(), spec.facing()))));
            }
            return java.util.List.copyOf(result);
        });
    }
    private KnownStorageGeometry() { }

    static Set<BlockPosition> forState(FrontierWorldState state) {
        var working = CURRENT.get();
        var currentRecords = state.inventory().containers();
        var currentSurfaces = state.inventory().surfaces();
        if (working.bootstrap == state.bootstrap() && working.records == currentRecords && working.surfaces == currentSurfaces) return working.obstacles;
        var projected = new HashSet<BlockPosition>();
        var contacts = new HashSet<BlockPosition>();
        currentSurfaces.values().stream().filter(ContainerSurface::fixed)
                .filter(surface -> surface.status() != ContainerSurfaceStatus.RETIRED)
                .forEach(surface -> {
                    contacts.add(surface.position());
                    // Authored containers belong to structural occupancy. Separate
                    // storage and installed machines also occupy their physical cell;
                    // permission to visit a port cannot clear a sibling machine.
                    var purpose = currentRecords.get(surface.containerId()).purpose();
                    if (purpose == ContainerPurpose.RESOURCE_STORAGE || purpose == ContainerPurpose.PRODUCTION_STATION)
                        projected.add(surface.position());
                });
        if (working.bootstrap != state.bootstrap() || !working.obstacles.equals(projected)) working.obstacles = Set.copyOf(projected);
        if (working.bootstrap != state.bootstrap() || !working.fixedSupports.equals(contacts)) working.fixedSupports = Set.copyOf(contacts);
        working.bootstrap = state.bootstrap(); working.records = currentRecords; working.surfaces = currentSurfaces;
        return working.obstacles;
    }
    /** Physical contact does not depend on the container's economic purpose. */
    static Set<BlockPosition> fixedSupports(FrontierWorldState state) {
        forState(state);
        return CURRENT.get().fixedSupports;
    }
}
