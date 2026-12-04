package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Shared observation overlay. No knowledge is inferred from the job asking for a route. */
final class RetainedNavigationGeometry {
    private record Index(Map<TerrainColumn, List<BlockPosition>> columns, Set<TerrainColumn> detailed) { }
    private record Projection(RegionalBlockMap<Optional<NavigationCell>> cells, ImmutableRegionMap<Index> index) { }
    private static final class Working {
        RegionalBlockMap<NavigationObservation> priorObserved = RegionalBlockMap.copyOf(Map.of());
        RegionalBlockMap<NavigationBlockState> priorSources = RegionalBlockMap.copyOf(Map.of());
        Map<NavigationBlockState, NavigationObservation> priorDefinitions = Map.of();
        Projection projected = new Projection(RegionalBlockMap.copyOf(Map.of()), ImmutableRegionMap.copyOf(Map.of()));
        final Set<Region> contextualRegions = new HashSet<>();
        final Map<Region, Set<NavigationBlockState>> sourceTypes = new HashMap<>();
        final com.google.common.collect.SetMultimap<NavigationBlockState, Region> typeRegions =
                com.google.common.collect.HashMultimap.create();

        void indexTypes(Region region, Collection<NavigationBlockState> blocks) {
            var types = new HashSet<>(blocks);
            var prior = sourceTypes.getOrDefault(region, Set.of());
            if (types.equals(prior)) return;
            for (var block : prior) if (!types.contains(block)) typeRegions.remove(block, region);
            for (var block : types) if (!prior.contains(block)) typeRegions.put(block, region);
            if (types.isEmpty()) sourceTypes.remove(region); else sourceTypes.put(region, Set.copyOf(types));
        }
    }
    private static final ThreadLocal<Working> CURRENT = ThreadLocal.withInitial(Working::new);
    private RetainedNavigationGeometry() { }
    /** Exact collision facts used by both the geometry reader and its version proof. */
    static RegionalBlockMap<Optional<NavigationCell>> facts(NavigationGeometryState observations,
                                                           Map<BlockPosition, NavigationBlockState> sourceBlocks) {
        return project(observations, RegionalBlockMap.copyOf(sourceBlocks)).cells();
    }
    static BoundedPedestrianApproach.SurveyedSurface overlay(BoundedPedestrianApproach.SurveyedSurface base,
                                                           NavigationGeometryState observations,
                                                           Map<BlockPosition, NavigationBlockState> sourceBlocks) {
        if (observations.cells().isEmpty() && observations.definitions().isEmpty() && sourceBlocks.isEmpty()) return base;
        var projection = project(observations, RegionalBlockMap.copyOf(sourceBlocks));
        var cells = projection.cells();
        if (cells.isEmpty() && sourceBlocks.isEmpty()) return base;
        var index = projection.index();
        return new BoundedPedestrianApproach.SurveyedSurface() {
            private final Map<TerrainColumn, List<SurfaceAnchor>> columns = new LinkedHashMap<>(128, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<TerrainColumn, List<SurfaceAnchor>> eldest) {
                    return size() > 8192;
                }
            };
            @Override public OptionalInt uniformSupport(WorldBounds area) {
                // Same three-cell contextual-shape halo as detailedCollisionAt.
                return NavigationRegionCoverage.intersects(cells.regions(), NavigationRegionCoverage.expanded(area, 3))
                        ? OptionalInt.empty() : base.uniformSupport(area);
            }
            @Override public SurfaceAnchor at(int x, int z) { var all = surfacesAt(x, z); return all.isEmpty() ? null : all.getLast(); }
            @Override public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var column = new TerrainColumn(x, z);
                synchronized (columns) { var cached = columns.get(column); if (cached != null) return cached; }
                var result = readSurfaces(x, z);
                synchronized (columns) {
                    columns.put(column, result);
                }
                return result;
            }
            private List<SurfaceAnchor> readSurfaces(int x, int z) {
                var part = index.get(x >> 4, z >> 4);
                var positions = part == null ? null : part.columns().get(new TerrainColumn(x, z));
                if (positions == null) return base.surfacesAt(x, z);
                var levels = new TreeSet<SurfaceAnchor>(Comparator.comparingInt(SurfaceAnchor::y));
                levels.addAll(base.surfacesAt(x, z));
                for (var position : positions) {
                    var surface = new SurfaceAnchor(position); levels.remove(surface);
                    var cell = cells.get(position);
                    if (cell.isPresent() && cell.orElseThrow().supportSafe() && !cell.orElseThrow().shape().boxes().isEmpty()) levels.add(surface);
                }
                return List.copyOf(levels);
            }
            @Override public boolean excluded(SurfaceAnchor surface) {
                var cell = cells.get(surface.support());
                if (cell == null && sourceBlocks.containsKey(surface.support())) cell = collisionAt(surface.support());
                return cell == null ? base.excluded(surface)
                        : cell.isPresent() && (!cell.orElseThrow().supportSafe() || cell.orElseThrow().shape().boxes().isEmpty());
            }
            @Override public boolean supportColumnKnown(int x,int z) {
                return base.supportColumnKnown(x,z) && cells.in(new Region(x>>4,z>>4)).entrySet().stream()
                        .noneMatch(entry -> entry.getKey().x()==x && entry.getKey().z()==z && entry.getValue().isEmpty());
            }
            @Override public boolean blockKnown(BlockPosition position) {
                var cell = cells.get(position);
                if (cell == null && sourceBlocks.containsKey(position)) cell = collisionAt(position);
                return cell == null ? base.blockKnown(position) : cell.isPresent();
            }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) {
                for (int y = 0; y <= 2; y++) if (!blockKnown(surface.support().offset(0, y, 0))) return false;
                return true;
            }
            @Override public Optional<NavigationCell> collisionAt(BlockPosition position) {
                var observed = cells.get(position);
                if (observed != null) return observed;
                var source = sourceBlocks.get(position);
                // Full cubes and AIR need no extra regional index, but their current owner facts
                // must still precede the pristine surveyed terrain after COLD extraction.
                return source == null ? base.collisionAt(position) : KnownBlockCollision.resolve(observations, source);
            }
            @Override public boolean detailedCollisionAt(int x, int z) {
                var column = new TerrainColumn(x, z);
                for (int rx = (x - 3) >> 4; rx <= (x + 3) >> 4; rx++)
                    for (int rz = (z - 3) >> 4; rz <= (z + 3) >> 4; rz++) {
                        var part = index.get(rx, rz);
                        if (part != null && part.detailed().contains(column)) return true;
                    }
                return base.detailedCollisionAt(x, z);
            }
        };
    }
    private static Projection project(NavigationGeometryState observations, RegionalBlockMap<NavigationBlockState> sources) {
        var working = CURRENT.get();
        var priorObserved = working.priorObserved; var priorSources = working.priorSources;
        var priorDefinitions = working.priorDefinitions; var projected = working.projected;
        var contextualRegions = working.contextualRegions;
        var observed = RegionalBlockMap.copyOf(observations.cells());
        var changed = new HashSet<>(observed.changesFrom(priorObserved));
        for (var region : changed) {
            if (observed.in(region).values().stream().anyMatch(value -> !value.dependencies().isEmpty())) contextualRegions.add(region);
            else contextualRegions.remove(region);
        }
        var changedSources = sources.changesFrom(priorSources);
        for (var region : changedSources) working.indexTypes(region, sources.in(region).values());
        changed.addAll(changedSources);
        // Contextual shapes can read a neighbouring region. Recompute only this
        // bounded halo; captured neighbour identities also validate after recovery.
        for (var region : Set.copyOf(changed)) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            if (contextualRegions.contains(new Region(region.x() + dx, region.z() + dz)))
                changed.add(new Region(region.x() + dx, region.z() + dz));
        // A newly observed block type elsewhere cannot invalidate every retained
        // building. Compare complete definitions only for types actually used
        // by current sources; explicit unknown and absent definitions differ.
        if (priorDefinitions != observations.definitions()) working.typeRegions.asMap().forEach((block, regions) -> {
            if (!Objects.equals(priorDefinitions.get(block), observations.definitions().get(block)))
                changed.addAll(regions);
        });
        if (changed.isEmpty()) {
            // Equal facts still acknowledge the complete current input basis;
            // otherwise later reads repeatedly compare an older immutable image.
            working.priorObserved = observed; working.priorSources = sources;
            working.priorDefinitions = observations.definitions();
            return projected;
        }
        var updates = new HashMap<Region, Map<BlockPosition, Optional<NavigationCell>>>();
        for (var region : changed) {
            var result = new HashMap<BlockPosition, Optional<NavigationCell>>();
            sources.in(region).forEach((position, block) -> {
                var evidence = observations.definitions().get(block);
                var definition = evidence == null ? null : evidence.cell();
                if (definition != null && (definition.isEmpty() || !definition.orElseThrow().dry()
                        || !definition.orElseThrow().shape().equals(NavigationShape.FULL)
                            && !definition.orElseThrow().shape().equals(NavigationShape.EMPTY))) result.put(position, definition);
            });
            observed.in(region).forEach((position, evidence) -> {
                var cell = evidence.cell();
                var current = sources.get(position);
                // Validate the sampled block itself before its neighbours: a
                // stale contextual shape must not fence a newer COLD source.
                if (current != null && cell.isPresent()
                        && !cell.orElseThrow().observedState().filter(current::equals).isPresent()) return;
                for (var dependency : evidence.dependencies().entrySet()) {
                    var currentDependency = sources.get(dependency.getKey());
                    if (currentDependency != null && !dependency.getValue().filter(currentDependency::equals).isPresent()) {
                        cell = Optional.empty(); break;
                    }
                }
                // A retained native sample cannot resurrect a source block already mined in COLD.
                if (current == null || cell.isEmpty() || cell.orElseThrow().observedState().filter(current::equals).isPresent())
                    result.put(position, cell);
            });
            updates.put(region, result);
        }
        var cells = projected.cells().replace(updates);
        var index = new HashMap<Region, Optional<Index>>();
        for (var region : cells.changesFrom(projected.cells())) {
            // The index describes positions, not cell contents. Keep it when
            // collision/source evidence changes on the same footprint; fresh
            // cells above still own the exact current collision observations.
            if (cells.in(region).keySet().equals(projected.cells().in(region).keySet())) continue;
            if (cells.in(region).isEmpty()) { index.put(region, Optional.empty()); continue; }
            var columns = new HashMap<TerrainColumn, List<BlockPosition>>(); var detailed = new HashSet<TerrainColumn>();
            for (var position : cells.in(region).keySet()) {
                columns.computeIfAbsent(new TerrainColumn(position.x(), position.z()), ignored -> new ArrayList<>()).add(position);
            }
            // Contextual collision is indexed horizontally. Multiple observed
            // heights in one column share this same halo; expand it only once.
            for (var column : columns.keySet())
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
                    detailed.add(new TerrainColumn(column.x() + dx, column.z() + dz));
            columns.replaceAll((key, values) -> List.copyOf(values));
            index.put(region, Optional.of(new Index(Map.copyOf(columns), Set.copyOf(detailed))));
        }
        working.priorObserved = observed; working.priorSources = sources; working.priorDefinitions = observations.definitions();
        working.projected = new Projection(cells, projected.index().with(index));
        return working.projected;
    }
}
