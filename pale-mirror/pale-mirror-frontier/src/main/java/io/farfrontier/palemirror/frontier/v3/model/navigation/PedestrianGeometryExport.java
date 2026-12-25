package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;

/** Captured raw facts and explicit query policy. No body tests or edges are
 * precomputed here. A native exporter visits only requested immutable sections. */
public final class PedestrianGeometryExport {
    private static final Cache<Object, Object> OBSTACLE_EPOCHS = CacheBuilder.newBuilder()
            .weakKeys().maximumSize(256).build();
    private record SectionIdentity(Object cells, Object obstacles) { }
    private record ColumnIdentity(Object cells) { }
    private final PedestrianRouteGeometry terrain;
    private final SectionNavigationCells cells;
    private final NavigationObstacleView occupied;
    private final Object obstacleEpoch;
    private final WorldBounds bounds;
    private final Optional<UnitNavigationProfile> profile;
    private final Optional<NavigationContact> departure;
    private final Map<SurfaceAnchor, Set<SurfaceAnchor>> incoming;
    public static PedestrianGeometryExport raw(PedestrianRouteGeometry terrain, NavigationObstacleView occupied) {
        return raw(terrain, occupied, null);
    }
    public static PedestrianGeometryExport raw(PedestrianRouteGeometry terrain, NavigationObstacleView occupied,
            java.util.function.Function<BlockPosition, NavigationBlockFacts> blockRead) {
        var collision = terrain.collisions().orElseThrow();
        java.util.function.Function<BlockPosition, NavigationBlockFacts> read = blockRead == null
                ? position -> new NavigationBlockFacts(collision.cell(position), terrain.blockKnown(position),
                        terrain.supportExcluded(new SurfaceAnchor(position)), terrain.supportAvailable(new SurfaceAnchor(position)))
                : blockRead;
        var cells = terrain.regionalRevision().map(revision -> new SectionNavigationCells(read, revision, terrain.bounds()))
                .orElseGet(() -> new SectionNavigationCells(read));
        return indexed(terrain, occupied, cells);
    }
    static PedestrianGeometryExport indexed(PedestrianRouteGeometry terrain, NavigationObstacleView occupied,
            SectionNavigationCells cells) {
        return new PedestrianGeometryExport(terrain, cells, occupied, terrain.bounds(), Optional.empty(),
                Optional.empty(), Map.of());
    }
    private PedestrianGeometryExport(PedestrianRouteGeometry terrain, SectionNavigationCells cells,
            NavigationObstacleView occupied, WorldBounds bounds, Optional<UnitNavigationProfile> profile,
            Optional<NavigationContact> departure, Map<SurfaceAnchor, Set<SurfaceAnchor>> incoming) {
        this.terrain = Objects.requireNonNull(terrain); this.cells = cells; this.occupied = occupied;
        this.bounds = bounds; this.profile = profile; this.departure = departure;
        this.incoming = incoming;
        try { obstacleEpoch = OBSTACLE_EPOCHS.get(occupied.identity(), Object::new); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
    }
    public PedestrianGeometryExport withProfile(UnitNavigationProfile value, NavigationObstacleView obstacles) {
        return new PedestrianGeometryExport(terrain, cells, obstacles, bounds, Optional.of(value), departure, incoming);
    }
    public PedestrianGeometryExport withDeparture(NavigationContact contact) {
        return new PedestrianGeometryExport(terrain, cells, occupied, bounds, profile, Optional.of(contact), incoming);
    }
    public PedestrianGeometryExport withBounds(WorldBounds value) {
        return new PedestrianGeometryExport(terrain, cells, occupied, value, profile, departure, incoming);
    }
    public PedestrianGeometryExport withIncoming(Map<SurfaceAnchor, Set<SurfaceAnchor>> rules) {
        var combined = new HashMap<>(incoming);
        rules.forEach((target, origins) -> combined.merge(target, Set.copyOf(origins), (old, added) -> {
            var allowed = new HashSet<>(old); allowed.retainAll(added); return Set.copyOf(allowed);
        }));
        return new PedestrianGeometryExport(terrain, cells, occupied, bounds, profile, departure, Map.copyOf(combined));
    }
    public WorldBounds bounds() { return bounds; }
    public Optional<UnitNavigationProfile> profile() { return profile; }
    public Optional<NavigationContact> departure() { return departure; }
    public Map<SurfaceAnchor, Set<SurfaceAnchor>> incoming() { return incoming; }
    public NavigationBlockFacts blockFacts(BlockPosition position) {
        return cells.facts(position.x(), position.y(), position.z());
    }
    public NavigationGeometryBand band(int x, int y, int z) { return cells.band(x, y, z); }
    /** Raw provider knowledge is read only in legacy, non-collision columns. */
    public boolean legacyKnown(SurfaceAnchor position) { return terrain.clearanceKnown(position); }
    public boolean occupied(BlockPosition position) { return occupied.test(position); }
    public List<SurfaceAnchor> supports(int x, int z) { return terrain.surfacesAt(x, z); }
    public boolean detailed(int x, int z) { return terrain.collisions().orElseThrow().detailedAt(x, z); }
    public int penalty(SurfaceAnchor support) { return terrain.traversalPenalty(support); }
    /** Opaque payload-free identities do not retain a provider or historical world maps. */
    public Object sectionIdentity(int x, int y, int z) {
        return new SectionIdentity(cells.snapshotIdentity(x, y, z), occupied.regionalCacheIdentity(x >> 4, z >> 4).orElse(obstacleEpoch));
    }
    public Object columnIdentity(int x, int z) { return new ColumnIdentity(cells.snapshotIdentity(x, 0, z)); }
}
