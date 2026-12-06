package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Shared observation overlay. No knowledge is inferred from the job asking for a route. */
final class RetainedNavigationGeometry {
    private record Index(Map<TerrainColumn, List<BlockPosition>> columns, Set<TerrainColumn> detailed) { }
    private record Projection(RegionalBlockMap<Optional<NavigationCell>> cells, ImmutableRegionMap<Index> index) { }
    /** Keys retain local immutable parts only, never a world image or reader.
     * Dependency reads distinguish an absent source from explicit block facts. */
    private record RegionBasis(Region region, Object observed, Object sources,
            Map<NavigationBlockState, Optional<NavigationObservation>> definitions,
            Map<BlockPosition, Optional<NavigationBlockState>> dependencies, long inputBytes) { }
    private record RegionProjection(Map<BlockPosition, Optional<NavigationCell>> cells, Index index) { }
    private static final long REGION_CACHE_BYTES = 64L * 1024 * 1024;
    private static final java.util.concurrent.atomic.LongAdder BUILDS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder BUILD_NANOS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder DUPLICATE_BUILDS = new java.util.concurrent.atomic.LongAdder();
    private static final com.google.common.cache.Cache<RegionBasis, RegionProjection> REGIONS =
            com.google.common.cache.CacheBuilder.newBuilder().maximumWeight(REGION_CACHE_BYTES)
                    .weigher((RegionBasis key, RegionProjection value) -> (int) Math.min(Integer.MAX_VALUE,
                            512L + key.inputBytes() + key.definitions().size() * 160L + key.dependencies().size() * 96L
                                    + value.cells().size() * 96L + (value.index() == null ? 0L
                                    : value.index().columns().size() * 128L + value.index().detailed().size() * 64L)))
                    .recordStats().build();
    static Map<String, Object> diagnostic() {
        var stats = REGIONS.stats();
        return Map.of("retainedRegions", REGIONS.size(), "estimatedByteLimit", REGION_CACHE_BYTES,
                "hits", stats.hitCount(), "misses", stats.missCount(), "builds", BUILDS.sum(),
                "evictions", stats.evictionCount(), "buildElapsedNanos", BUILD_NANOS.sum(), "duplicateBuilds", DUPLICATE_BUILDS.sum());
    }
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
            @Override public NavigationBlockFacts blockFacts(BlockPosition position) {
                var cell = cells.get(position);
                if (cell == null) {
                    var source = sourceBlocks.get(position);
                    if (source == null) return base.blockFacts(position);
                    cell = KnownBlockCollision.resolve(observations, source);
                }
                return new NavigationBlockFacts(cell, cell.isPresent(), cell.isPresent()
                        && (!cell.orElseThrow().supportSafe() || cell.orElseThrow().shape().boxes().isEmpty()));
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
        var preparedIndices = new HashMap<Region, Index>();
        for (var region : changed) {
            var definitions = new HashMap<NavigationBlockState, Optional<NavigationObservation>>();
            for (var type : working.sourceTypes.getOrDefault(region, Set.of()))
                definitions.put(type, Optional.ofNullable(observations.definitions().get(type)));
            var dependencies = new HashMap<BlockPosition, Optional<NavigationBlockState>>();
            long inputBytes = (observed.in(region).size() + (long) sources.in(region).size()) * 128L;
            for (var definition : definitions.values()) if (definition.isPresent() && definition.orElseThrow().cell().isPresent())
                inputBytes += shapeBytes(definition.orElseThrow().cell().orElseThrow());
            for (var evidence : observed.in(region).values()) {
                // Each observation owns its dependency entries even when many
                // observations share the same few neighboring coordinates.
                inputBytes += evidence.dependencies().size() * 64L;
                if (evidence.cell().isPresent()) inputBytes += shapeBytes(evidence.cell().orElseThrow());
                evidence.dependencies().keySet().forEach(point -> dependencies.put(point, Optional.ofNullable(sources.get(point))));
            }
            var key = new RegionBasis(region, observed.token(region), sources.token(region), Map.copyOf(definitions),
                    Map.copyOf(dependencies), inputBytes);
            var result = REGIONS.getIfPresent(key);
            if (result == null) {
                // Native callers must never await a worker's in-flight build.
                // Race only on completed immutable values; concurrent misses
                // may compute independently, without retaining futures/loaders.
                long began = System.nanoTime();
                var built = projectRegion(key, observed.in(region), sources.in(region),
                        projected.cells().in(region), projected.index().get(region));
                BUILDS.increment(); BUILD_NANOS.add(System.nanoTime() - began);
                var winner = REGIONS.asMap().putIfAbsent(key, built);
                if (winner != null) DUPLICATE_BUILDS.increment();
                result = winner == null ? built : winner;
            }
            updates.put(region, result.cells());
            if (result.index() != null) preparedIndices.put(region, result.index());
        }
        var cells = projected.cells().replace(updates);
        var index = new HashMap<Region, Optional<Index>>();
        for (var region : cells.changesFrom(projected.cells())) {
            // The index describes positions, not cell contents. Keep it when
            // collision/source evidence changes on the same footprint; fresh
            // cells above still own the exact current collision observations.
            if (cells.in(region).keySet().equals(projected.cells().in(region).keySet())) continue;
            if (cells.in(region).isEmpty()) { index.put(region, Optional.empty()); continue; }
            index.put(region, Optional.of(Objects.requireNonNull(preparedIndices.get(region))));
        }
        working.priorObserved = observed; working.priorSources = sources; working.priorDefinitions = observations.definitions();
        working.projected = new Projection(cells, projected.index().with(index));
        return working.projected;
    }
    private static long shapeBytes(NavigationCell cell) {
        return 64L * (cell.shape().boxes().size() + cell.passageShape().map(shape -> shape.boxes().size()).orElse(0));
    }
    private static RegionProjection projectRegion(RegionBasis basis, Map<BlockPosition, NavigationObservation> observed,
            Map<BlockPosition, NavigationBlockState> sources, Map<BlockPosition, Optional<NavigationCell>> priorCells, Index priorIndex) {
        var result = new HashMap<BlockPosition, Optional<NavigationCell>>();
        sources.forEach((position, block) -> {
            var evidence = basis.definitions().get(block).orElse(null);
            var definition = evidence == null ? null : evidence.cell();
            if (definition != null && (definition.isEmpty() || !definition.orElseThrow().dry()
                    || !definition.orElseThrow().shape().equals(NavigationShape.FULL)
                        && !definition.orElseThrow().shape().equals(NavigationShape.EMPTY))) result.put(position, definition);
        });
        observed.forEach((position, evidence) -> {
            var cell = evidence.cell(); var current = sources.get(position);
            if (current != null && cell.isPresent() && !cell.orElseThrow().observedState().filter(current::equals).isPresent()) return;
            for (var dependency : evidence.dependencies().entrySet()) {
                var currentDependency = basis.dependencies().get(dependency.getKey()).orElse(null);
                if (currentDependency != null && !dependency.getValue().filter(currentDependency::equals).isPresent()) {
                    cell = Optional.empty(); break;
                }
            }
            if (current == null || cell.isEmpty() || cell.orElseThrow().observedState().filter(current::equals).isPresent()) result.put(position, cell);
        });
        // The regional payload is already columnar/immutable: assembly must not
        // copy it into fresh columns when another worker reuses this result.
        var cells = RegionalBlockMap.copyOf(result).in(basis.region());
        if (cells.isEmpty()) return new RegionProjection(cells, null);
        if (priorIndex != null && cells.keySet().equals(priorCells.keySet())) return new RegionProjection(cells, priorIndex);
        var columns = new HashMap<TerrainColumn, List<BlockPosition>>(); var detailed = new HashSet<TerrainColumn>();
        for (var position : cells.keySet()) columns.computeIfAbsent(new TerrainColumn(position.x(), position.z()), ignored -> new ArrayList<>()).add(position);
        for (var column : columns.keySet())
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) detailed.add(new TerrainColumn(column.x() + dx, column.z() + dz));
        columns.replaceAll((key, values) -> List.copyOf(values));
        return new RegionProjection(cells, new Index(Map.copyOf(columns), Set.copyOf(detailed)));
    }
}
