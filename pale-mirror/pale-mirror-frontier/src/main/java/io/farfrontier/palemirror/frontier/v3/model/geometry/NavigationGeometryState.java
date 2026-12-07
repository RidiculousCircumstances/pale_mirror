package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;

/** Retained observation overlay, never a second world writer. Unknown entries fence stale bootstrap facts. */
public record NavigationGeometryState(long revision, Map<BlockPosition, NavigationObservation> cells,
        Map<NavigationBlockState, NavigationObservation> definitions,
        Surveys surveys, Set<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea> passages) {
    public NavigationGeometryState(long revision, Map<BlockPosition, NavigationObservation> cells,
            Map<NavigationBlockState, NavigationObservation> definitions, Surveys surveys) {
        this(revision, cells, definitions, surveys, Set.of());
    }
    public static final int MAX_CHANGE = 512;
    public static final int MAX_DEFINITIONS = 4_096;
    public NavigationGeometryState(long revision, Map<BlockPosition, NavigationObservation> cells) { this(revision, cells, Map.of()); }
    public NavigationGeometryState(long revision, Map<BlockPosition, NavigationObservation> cells,
            Map<NavigationBlockState, NavigationObservation> definitions) { this(revision, cells, definitions, Surveys.EMPTY); }
    public NavigationGeometryState {
        // Like KnownBlockExclusions, these are spatially bounded retained facts,
        // including fences against stale baseline geometry, not an evictable cache.
        // A lifetime observation count must not crash an otherwise valid world.
        if (revision < 0 || definitions.size() > MAX_DEFINITIONS) throw new IllegalArgumentException("invalid navigation knowledge");
        cells = RegionalBlockMap.copyOf(cells);
        definitions = Map.copyOf(definitions);
        Objects.requireNonNull(surveys); passages = Set.copyOf(passages);
        if (passages.size() > io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SPATIAL_REGIONS)
            throw new IllegalArgumentException("navigation refinement catalogue exceeds world capacity");
        definitions.forEach((block, observation) -> {
            if (!observation.dependencies().isEmpty()) throw new IllegalArgumentException("a global block definition cannot depend on a position");
            var cell = observation.cell();
            if (cell.isPresent() && !cell.orElseThrow().observedState().filter(block::equals).isPresent())
                throw new IllegalArgumentException("geometry definition differs from its block declaration");
        });
    }
    public static NavigationGeometryState empty() { return new NavigationGeometryState(0, Map.of()); }
    public void requireWithin(io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds) {
        for (var passage : passages) if (!bounds.contains(passage.attemptedFrom().support()) || !bounds.contains(passage.attemptedTo().support()))
            throw new IllegalArgumentException("local passage leaves world bounds");
        for (var region : surveys.keySet()) Surveys.requireColumnWithin(region, bounds);
        var indexed = RegionalBlockMap.copyOf(cells);
        for (var region : indexed.regions()) {
            int x = region.x() << 4, z = region.z() << 4;
            if (bounds.contains(new BlockPosition(x, 0, z)) && bounds.contains(new BlockPosition(x + 15, 0, z + 15))) continue;
            if (indexed.in(region).keySet().stream().anyMatch(position -> !bounds.contains(position)))
                throw new IllegalArgumentException("navigation knowledge crosses world bounds");
        }
    }
    public NavigationGeometryState observe(long expected, Map<BlockPosition, NavigationObservation> observations) {
        return observe(expected, observations, Map.of());
    }
    public NavigationGeometryState observe(long expected, Map<BlockPosition, NavigationObservation> observations,
            Map<NavigationBlockState, NavigationObservation> declarations) {
        if (expected != revision) throw new IllegalArgumentException("stale navigation observation revision");
        if (observations.isEmpty() && declarations.isEmpty() || observations.size() + declarations.size() > MAX_CHANGE)
            throw new IllegalArgumentException("unbounded navigation observation batch");
        observations.forEach((position, observation) -> observation.requireAt(position));
        var next = RegionalBlockMap.copyOf(cells).with(observations);
        var catalog = new HashMap<>(definitions); catalog.putAll(declarations);
        if (next == cells && catalog.equals(definitions)) return this;
        return new NavigationGeometryState(Math.addExact(revision, 1), next, catalog.equals(definitions) ? definitions : catalog, surveys, passages);
    }
    public NavigationGeometryState learn(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea passage) {
        if (passages.stream().anyMatch(prior -> prior.geography().equals(passage.geography()) && prior.area().equals(passage.area())
                && prior.observedProfile().equals(passage.observedProfile()))) return this;
        var next = new HashSet<>(passages); next.add(passage);
        return new NavigationGeometryState(Math.incrementExact(revision), cells, definitions, surveys, next);
    }
    /** Derived compact native baseline. Explicit cell observations keep priority;
     * this cache can be reconstructed from Minecraft after a server restart. */
    public NavigationGeometryState surveyed(SurveyedTerrain survey) {
        if (survey.tiles().size() != 1) throw new IllegalArgumentException("one native column per publication");
        var region = survey.tiles().keySet().iterator().next();
        var next = surveys.with(region, survey);
        return next == surveys ? this : new NavigationGeometryState(Math.addExact(revision, 1), cells, definitions, next, passages);
    }
    /** Validated once per added tile, never a rescan of the atlas for every
     * nearby cell observation. Spatial sharing and indexing stay in the existing map. */
    public static final class Surveys extends AbstractMap<Region, SurveyedTerrain> {
        private static final Surveys EMPTY = new Surveys(ImmutableRegionMap.copyOf(Map.of()));
        private final ImmutableRegionMap<SurveyedTerrain> index;
        private Surveys(ImmutableRegionMap<SurveyedTerrain> index) { this.index = index; }
        public ImmutableRegionMap<SurveyedTerrain> index() { return index; }
        private Surveys with(Region region, SurveyedTerrain survey) {
            if (survey.tiles().size() != 1 || !survey.tiles().containsKey(region))
                throw new IllegalArgumentException("runtime terrain sample must describe its exact column");
            // MAX_TILES bounds one survey payload, not the lifetime union of
            // independently admitted columns in this world's spatial atlas.
            var next = index.with(Map.of(region, Optional.of(survey)));
            return next == index ? this : new Surveys(next);
        }
        public static long columnsWithin(io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds) {
            long firstX = -Math.floorDiv(-(long) bounds.minX(), 16);
            long firstZ = -Math.floorDiv(-(long) bounds.minZ(), 16);
            long endX = Math.floorDiv((long) bounds.maxXExclusive(), 16);
            long endZ = Math.floorDiv((long) bounds.maxZExclusive(), 16);
            return Math.multiplyExact(Math.max(0, endX - firstX), Math.max(0, endZ - firstZ));
        }
        public static void requireColumnWithin(Region region, io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds) {
            long x = (long) region.x() * 16, z = (long) region.z() * 16;
            if (x < bounds.minX() || z < bounds.minZ() || x + 16 > bounds.maxXExclusive() || z + 16 > bounds.maxZExclusive())
                throw new IllegalArgumentException("terrain sample crosses world bounds");
        }
        @Override public SurveyedTerrain get(Object region) { return index.get(region); }
        @Override public boolean containsKey(Object region) { return index.containsKey(region); }
        @Override public int size() { return index.size(); }
        @Override public Set<Region> keySet() { return index.keySet(); }
        @Override public Set<Entry<Region, SurveyedTerrain>> entrySet() { return index.entrySet(); }
        @Override public int hashCode() { return index.hashCode(); }
    }

}
