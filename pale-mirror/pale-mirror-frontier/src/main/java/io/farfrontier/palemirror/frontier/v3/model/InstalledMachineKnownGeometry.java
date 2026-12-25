package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Declared physical machine cells, independent of work, workers and stock.
 * The closed initial equipment catalog uses full-cube blocks; current native
 * observations and write fences always supersede these pristine declarations. */
final class InstalledMachineKnownGeometry implements KnownSpatialGeometry.Provider {
    @Override public Optional<Object> adoptionInputs(FrontierWorldState state, Set<Region> regions) {
        return KnownStorageGeometry.adoptionInputs(state, regions);
    }
    private record Image(RegionalBlockMap<NavigationCell> cells, Map<TerrainColumn, List<BlockPosition>> columns) { }
    private final ImmutableInputView<Image> images = new ImmutableInputView<>();
    private final BoundedValueMemo<Image, Image> publishedImages = new BoundedValueMemo<>(4);
    private final ImmutableResultView<String, KnownSpatialGeometry.Snapshot> snapshots = new ImmutableResultView<>(4);
    private final ImmutableInputView<Set<NavigationBlockState>> palettes = new ImmutableInputView<>();
    public KnownSpatialGeometry.Key key() { return KnownSpatialGeometry.Key.INSTALLED_MACHINES; }
    public Set<NavigationBlockState> palette(FrontierWorldState state) {
        return palettes.getPublished(List.of(state.inventory().containers()), () -> state.inventory().containers().values().stream()
                .flatMap(record -> record.productionStation().stream()).map(spec -> ProductionEquipment.installation(spec.equipmentType(), spec.facing()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet()));
    }
    public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        var localImage = images.getPublished(List.of(state.bootstrap(), state.inventory().containers(), state.inventory().surfaces()), () -> image(state));
        // Stock/metadata publications may leave every installed cell unchanged.
        // Preserve that cutoff across workers as well as within one worker.
        var image = publishedImages.get(localImage, () -> localImage);
        return snapshots.get(List.of(state.bootstrap(), image, state.navigationGeometry(), state.physicalDeltas()), "machine-snapshot",
                () -> new Snapshot(state, image));
    }
    private static Image image(FrontierWorldState state) {
        var cells = new HashMap<BlockPosition, NavigationCell>();
        state.inventory().surfaces().values().stream().filter(ContainerSurface::fixed)
                .filter(surface -> surface.status() != ContainerSurfaceStatus.RETIRED).forEach(surface -> {
                    var record = state.inventory().containers().get(surface.containerId());
                    record.productionStation().ifPresent(spec -> {
                        var block = ProductionEquipment.installation(spec.equipmentType(), spec.facing());
                        cells.put(surface.position(), new NavigationCell(NavigationShape.FULL, true, Optional.of(block)));
                    });
                });
        var columns = new HashMap<TerrainColumn, List<BlockPosition>>();
        cells.keySet().forEach(position -> columns.computeIfAbsent(new TerrainColumn(position.x(), position.z()), ignored -> new ArrayList<>()).add(position));
        columns.replaceAll((column, positions) -> positions.stream().sorted(Comparator.comparingInt(BlockPosition::y)).toList());
        return new Image(RegionalBlockMap.copyOf(cells), Map.copyOf(columns));
    }
    private static final class Snapshot implements KnownSpatialGeometry.Snapshot {
        @Override public Set<Region> potentialSupportRegions() { return image.cells().regions(); }
        private final FrontierBootstrap bootstrap;
        private final NavigationGeometryState observations;
        private final Set<BlockPosition> deltas;
        private final Image image;
        Snapshot(FrontierWorldState state, Image image) {
            bootstrap = state.bootstrap(); observations = state.navigationGeometry(); deltas = state.physicalDeltas().keySet(); this.image = image;
        }
        public Set<Region> regions() { return image.cells().regions(); }
        public Optional<Object> token(Region region) {
            return image.cells().in(region).isEmpty() ? Optional.empty() : Optional.of(image.cells().token(region));
        }
        public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            if (!(previous instanceof Snapshot old) || bootstrap != old.bootstrap)
                throw new IllegalArgumentException("machine geometry requires one world lineage");
            return image.cells().changesFrom(old.image.cells());
        }
        public BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base) {
            if (image.cells().isEmpty()) return base;
            return KnownBlockSurfaceOverlay.apply(base,
                    position -> observations.cells().containsKey(position) || deltas.contains(position)
                            ? Optional.empty() : Optional.ofNullable(image.cells().get(position)).map(cell ->
                                new KnownBlockSurfaceOverlay.Cell(cell, KnownBlockSurfaceOverlay.Precedence.DECLARATION_FIRST)),
                    column -> image.columns().getOrDefault(column, List.of()),
                    area -> NavigationRegionCoverage.intersects(image.cells().regions(), area),
                    position -> observations.cells().containsKey(position) ? base.blockKnown(position)
                            : image.cells().containsKey(position) ? !deltas.contains(position) : base.blockKnown(position));
        }
    }
}
