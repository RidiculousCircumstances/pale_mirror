package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Forest geometry provider only. No routes, extraction progress, resource issue or native chunk reads. */
final class ForestryKnownGeometry implements KnownSpatialGeometry.Provider {
    @Override public Optional<Object> adoptionInputs(FrontierWorldState state, Set<Region> regions) {
        var inputs = new ArrayList<Object>();
        for (var region : regions.stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList()) {
            var trees = state.forest().touching(new ForestRegion(region.x(), region.z()));
            inputs.add(trees.stream().map(PreparedNavigationGeometry::identity).toList());
        }
        return Optional.of(List.copyOf(inputs));
    }
    private final ImmutableResultView<String, KnownSpatialGeometry.Snapshot> snapshots = new ImmutableResultView<>(4);
    private final ImmutableInputView<Set<NavigationBlockState>> palettes = new ImmutableInputView<>();
    @Override public KnownSpatialGeometry.Key key() { return KnownSpatialGeometry.Key.FOREST; }
    @Override public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        return snapshots.get(List.of(state.bootstrap(), state.forest().regions()), "forest", () -> new Snapshot(state.bootstrap(), state.forest()));
    }
    @Override public Set<NavigationBlockState> palette(FrontierWorldState state) {
        return palettes.get(List.of(state.bootstrap().ruleset().forestry()), () -> paletteFor(state));
    }
    private Set<NavigationBlockState> paletteFor(FrontierWorldState state) {
        if (!state.bootstrap().ruleset().forestry().enabled()) return Set.of();
        var values = new HashSet<NavigationBlockState>();
        for (var rule : state.bootstrap().ruleset().forestry().harvests()) for (var axis : List.of("x", "y", "z"))
            values.add(new NavigationBlockState(rule.logKind(), Map.of("axis", axis)));
        for (int distance = 1; distance <= 7; distance++) values.add(new NavigationBlockState("minecraft:oak_leaves",
                Map.of("distance", Integer.toString(distance), "persistent", "false", "waterlogged", "false")));
        return Set.copyOf(values);
    }
    private record Cell(NavigationCell value, boolean aftermath) { }
    private record Image(Map<BlockPosition, Cell> cells, Map<TerrainColumn, List<BlockPosition>> columns) { }
    private static final Image EMPTY = new Image(Map.of(), Map.of());
    private static final class Snapshot implements KnownSpatialGeometry.Snapshot {
        private final FrontierBootstrap bootstrap;
        private final ForestState forest;
        private final GrayboxForestPlan plan;
        private final ImmutableRegionMap.RegionKeys dynamicCoverage;
        private final BoundedValueMemo<Region, Optional<Object>> tokens = new BoundedValueMemo<>(128);
        @Override public Set<Region> potentialSupportRegions() {
            var result = new HashSet<>(plan.potentialSupportRegions()); result.addAll(dynamicCoverage); return Set.copyOf(result);
        }
        @Override public Set<Region> regions() {
            return dynamicCoverage;
        }
        @Override public Optional<Object> token(Region region) {
            return tokens.get(region, () -> {
                var trees = forest.touching(new ForestRegion(region.x(), region.z()));
                return trees.isEmpty() ? Optional.empty()
                        : Optional.of(new RegionalReadVersion(new ArrayList<Object>(trees), Map.of()));
            });
        }
        private final BoundedValueMemo<ForestRegion, Image> images = new BoundedValueMemo<>(128);
        Snapshot(FrontierBootstrap bootstrap, ForestState forest) {
            this.bootstrap = bootstrap; this.forest = forest;
            this.plan = GrayboxForestPlan.compile(bootstrap);
            var coverage = new HashMap<Region, Boolean>();
            forest.geometryRegions().forEach(region -> coverage.put(new Region(region.x(), region.z()), Boolean.TRUE));
            dynamicCoverage = ImmutableRegionMap.copyOf(coverage).keySet();
        }
        private Image image(ForestRegion region) {
            if (!plan.mayTouch(region) && !dynamicCoverage.containsRegion(region.x(), region.z())) return EMPTY;
            var retained = images.getIfPresent(region);
            if (retained != null) return retained;
            return images.get(region, () -> {
                var cells = new HashMap<BlockPosition, Cell>();
                plan.blocksIn(region).forEach((position, block) -> cells.put(position, new Cell(new NavigationCell(NavigationShape.FULL, true,
                        Optional.of(new NavigationBlockState(block.kind(), block.properties()))), false)));
                var changedTrees = forest.touching(region);
                // Withdraw the old generation first. Its tombstone may share a position
                // with a newly captured tree and must never erase the successor image.
                for (var tree : changedTrees) for (int i = 0; i < tree.declaration().logs().size(); i++)
                    if (!tree.present(i) && !tree.extracted(i)) cells.remove(tree.declaration().logs().position(tree.declaration().origin(), i));
                for (var tree : changedTrees) {
                    var declaration = tree.declaration();
                    for (var position : tree.cleared().keySet()) if (ForestRegion.containing(position).equals(region))
                        cells.put(position, new Cell(NavigationCell.AIR, true));
                    for (int i = 0; i < declaration.logs().size(); i++) {
                        var position = declaration.logs().position(declaration.origin(), i);
                        if (!ForestRegion.containing(position).equals(region)) continue;
                        if (tree.present(i)) {
                            var block = declaration.logs().block(i);
                            cells.put(position, new Cell(new NavigationCell(NavigationShape.FULL, true,
                                    Optional.of(new NavigationBlockState(block.kind(), block.properties()))), false));
                        } else if (tree.extracted(i)) cells.put(position, new Cell(NavigationCell.AIR, true));
                    }
                }
                var columns = new HashMap<TerrainColumn, List<BlockPosition>>();
                cells.keySet().forEach(position -> columns.computeIfAbsent(new TerrainColumn(position.x(), position.z()), ignored -> new ArrayList<>()).add(position));
                columns.replaceAll((key, values) -> List.copyOf(values));
                return new Image(Collections.unmodifiableMap(cells), Collections.unmodifiableMap(columns));
            });
        }
        @Override public BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base) {
            if (!bootstrap.ruleset().forestry().enabled()) return base;
            return KnownBlockSurfaceOverlay.apply(base, position -> {
                var value = image(ForestRegion.containing(position)).cells().get(position);
                return value == null ? Optional.empty() : Optional.of(new KnownBlockSurfaceOverlay.Cell(value.value(),
                        value.aftermath() ? KnownBlockSurfaceOverlay.Precedence.DECLARATION_FIRST
                                : KnownBlockSurfaceOverlay.Precedence.OBSERVATION_FIRST));
            }, column -> image(new ForestRegion(column.x() >> 4, column.z() >> 4)).columns().getOrDefault(column, List.of()),
                    area -> plan.mayTouch(area) || dynamicCoverage.intersects(area));
        }

        @Override public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            if (!(previous instanceof Snapshot old) || old.bootstrap != bootstrap)
                throw new IllegalArgumentException("natural geometry comparison requires one captured world lineage");
            if (forest.regions() == old.forest.regions()) return Set.of();
            var regions = new HashSet<>(forest.regions().keySet()); regions.addAll(old.forest.regions().keySet());
            var changed = new HashSet<Region>();
            for (var region : regions) {
                var before = old.forest.regions().getOrDefault(region, Map.of()); var after = forest.regions().getOrDefault(region, Map.of());
                if (before == after) continue;
                var ids = new HashSet<>(before.keySet()); ids.addAll(after.keySet());
                for (var id : ids) if (!Objects.equals(before.get(id), after.get(id))) {
                    var tree = after.containsKey(id) ? after.get(id) : before.get(id); var declaration = tree.declaration();
                    var touched = new ArrayList<>(tree.cleared().keySet());
                    for (int i = 0; i < declaration.logs().size(); i++) touched.add(declaration.logs().position(declaration.origin(), i));
                    for (var p : touched) {
                        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) changed.add(Region.at(p.offset(dx, 0, dz)));
                    }
                }
            }
            return Set.copyOf(changed);
        }
    }
}
