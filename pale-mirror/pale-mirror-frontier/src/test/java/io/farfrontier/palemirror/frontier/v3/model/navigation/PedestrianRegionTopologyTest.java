package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRegionTopologyTest {
    @Test @SuppressWarnings("unchecked")
    void aSmallComponentFindsItsUnknownNeighbourWithoutSpendingGrantsOnUnrelatedFloors() {
        int count = 1024;
        var points = new ArrayList<SurfaceAnchor>();
        List<Integer>[] columns = (List<Integer>[]) new List<?>[PedestrianRegion.CELLS];
        List<Integer>[] edges = (List<Integer>[]) new List<?>[count];
        var components = new int[count];
        for (int i = 0; i < columns.length; i++) columns[i] = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var point = i < count - 2 ? SurfaceAnchor.at(8, 100 + i * 2, 8) : SurfaceAnchor.at(i - count + 3, 70, 1);
            points.add(point); columns[point.z() * 16 + point.x()].add(i);
            edges[i] = i < count - 2 ? List.of() : List.of(i == count - 2 ? count - 1 : count - 2);
            components[i] = Math.min(i, count - 2);
        }
        var raw = new PedestrianRegion(new PedestrianRegion.Tile(0, 0), points, columns, edges, components, new int[count], false);
        var builder = new PedestrianRegionTopology.Build(raw);
        for (int i = 0; builder.result() == null && i < 2048; i++) builder.advance(17, () -> true);
        var region = builder.result(); assertNotNull(region, "component indexing remains sliced with topology construction");
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return z == 1 && (x == 1 || x == 2) ? SurfaceAnchor.at(x, 70, z) : null; }
            public boolean supportColumnKnown(int x, int z) { return x != 3 || z != 1; }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        for (boolean reverse : new boolean[]{false, true}) {
            var cursor = new PedestrianRegionFrontiers().cursor(geometry, region, count - 2, reverse);
            PedestrianRegionFrontiers.Result result = null; int work = 0;
            for (int i = 0; result == null && i < 16; i++) {
                var step = cursor.advance(8, () -> true); work += step.work(); result = step.result();
            }
            assertNotNull(result, "two member nodes must not spend a thousand work units scanning other components");
            assertTrue(result.gaps().stream().anyMatch(gap -> gap.column() && gap.candidate().x() == 3 && gap.candidate().z() == 1));
            assertTrue(work < 128);
        }
    }
    @Test void compiledTravelAndEconomicEstimateUseTheSameDetourWithoutReadingTerrainAgain() {
        var reads = new AtomicInteger(); var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { reads.incrementAndGet(); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return at.x() == 8 && at.z() < 11; }
            public int traversalPenalty(SurfaceAnchor at) { return at.z() == 11 ? 3 : 0; }
        };
        var cache = new PedestrianRegionCache();
        var summary = cache.topology(geometry, new PedestrianRegion.Tile(0, 0), 100_000, () -> true).region();
        assertNotNull(summary);
        int before = reads.get();
        var from = SurfaceAnchor.at(2, 63, 2); var to = SurfaceAnchor.at(10, 63, 2);
        var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, from, to), cache, null, null);
        PedestrianRouteResult travel = null;
        for (int n = 0; n < 128; n++) {
            travel = search.advance(256);
            if (travel.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, travel.status());
        assertEquals(from, travel.route().getFirst()); assertEquals(to, travel.route().getLast());
        assertTrue(travel.route().size() > from.manhattanDistance(to) + 1);
        for (int n = 1; n < travel.route().size(); n++) {
            var a = travel.route().get(n - 1); var b = travel.route().get(n);
            assertTrue(PedestrianEdge.adjacent(a, b)); assertFalse(geometry.blocked(b));
        }
        var estimate = estimate(geometry, from, to, cache);
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, estimate.status());
        assertEquals(travel.route().size() - 1L, estimate.estimate().orElseThrow().estimatedEdges());
        assertEquals(before, reads.get(), "warm execution and planning must read their compiled connection, not terrain");
        assertSame(summary, cache.completed(geometry, new PedestrianRegion.Tile(0, 0)));
        assertEquals(4, summary.cost(summary.topologyIndex(SurfaceAnchor.at(7, 63, 11)),
                summary.topologyIndex(SurfaceAnchor.at(8, 63, 11))), "compiled traversal preferences remain intact");
    }
    @Test void warmingOnlyEndpointsCannotLoseALegalCorridorThroughAComplexMiddleTile() {
        var revision = PedestrianGeometryRevision.initial(); var crowded = new AtomicInteger();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                if (x != 31 || z != 15) return List.of(supportAt(x, z));
                crowded.incrementAndGet();
                return java.util.stream.IntStream.rangeClosed(0, PedestrianRegionBuild.MAX_LEVELS)
                        .mapToObj(y -> SurfaceAnchor.at(x, 63 + y, z)).toList();
            }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var cache = new PedestrianRegionCache();
        assertNotNull(cache.topology(geometry, new PedestrianRegion.Tile(0, 0), 100_000, () -> true).region());
        assertNotNull(cache.topology(geometry, new PedestrianRegion.Tile(2, 0), 100_000, () -> true).region());
        var from = SurfaceAnchor.at(1, 63, 1); var to = SurfaceAnchor.at(34, 63, 1);
        var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, from, to), cache, null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 512; n++) {
            result = search.advance(128);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        KnownPedestrianNavigation.requireRoute(geometry, result.route());
        assertEquals(to, result.route().getLast());
        assertEquals(0, crowded.get(), "an endpoint cache hit cannot force unrelated middle-tile geometry");
    }
    @Test void aDistantOverfullColumnCannotEraseAShortProvenLocalRoute() {
        var revision = PedestrianGeometryRevision.initial(); var overfullReads = new AtomicInteger();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                if (x != 15 || z != 15) return List.of(supportAt(x, z));
                overfullReads.incrementAndGet();
                return java.util.stream.IntStream.rangeClosed(0, PedestrianRegionBuild.MAX_LEVELS)
                        .mapToObj(y -> SurfaceAnchor.at(x, 63 + y, z)).toList();
            }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var from = SurfaceAnchor.at(1, 63, 1); var to = SurfaceAnchor.at(2, 63, 1);
        var query = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, from, to), new PedestrianRegionCache(), null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 1024; n++) {
            result = query.advance(64);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
        assertEquals(List.of(from, to), result.route());
        assertEquals(0, overfullReads.get(), "a short proof must not wait for an unrelated crowded column");
    }
    @Test void aLiveCompiledImageSurvivesStrongEvictionButNotRevisionOrScopeRetirement() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = wideGround(revision); var tile = new PedestrianRegion.Tile(0, 0);
        var image = new PedestrianRegionCache().topology(geometry, tile, 100_000, () -> true).region();
        assertNotNull(image); assertTrue(image.compiled());
        // Force real byte pressure without surveying thousands of unrelated tiles.
        var cache = new PedestrianRegionTopologyCache(2, 1);
        var scope = new Object(); var otherScope = new Object(); var baseline = new Object();
        var key = new PedestrianRegionTopologyCache.Key(scope,
                new PedestrianRegionCache.RegionalKey(tile, baseline, revision, geometry.bounds()));
        assertSame(image, cache.lookup(key, 1, () -> true,
                grant -> new PedestrianRegionCache.Lookup(image, 1, false)).region());
        assertEquals(0L, cache.diagnostic().get("entries"));
        assertEquals(0L, cache.diagnostic().get("retainedBytes"));
        assertSame(image, cache.completed(key), "an active cursor still owns this exact immutable image");
        assertSame(image, cache.lookup(key, 1, () -> true, grant -> {
            fail("a live evicted image must not invoke detailed geometry again"); return null;
        }).region());
        var changed = new PedestrianRegionTopologyCache.Key(scope,
                new PedestrianRegionCache.RegionalKey(tile, baseline, new Object(), geometry.bounds()));
        var rebuilds = new AtomicInteger();
        assertNull(cache.lookup(changed, 1, () -> true, grant -> {
            rebuilds.incrementAndGet(); return new PedestrianRegionCache.Lookup(null, 1, false);
        }).region(), "another local fact basis cannot borrow the old image");
        assertEquals(1, rebuilds.get());
        var unrelated = new PedestrianRegionTopologyCache.Key(otherScope, key.region());
        assertSame(image, cache.lookup(unrelated, 1, () -> true,
                grant -> new PedestrianRegionCache.Lookup(image, 1, false)).region());
        cache.forget(scope);
        assertNull(cache.completed(key), "retirement must revoke weak lookup as well as strong retention");
        assertSame(image, cache.completed(unrelated));
        cache.clear(); assertNull(cache.completed(unrelated));
        assertEquals(0L, cache.diagnostic().get("weakEntries"));
    }
    @Test void moreLiveProjectionsThanBuilderSlotsAllCompleteWithoutRestartingEachOther() {
        var cache = new PedestrianRegionCache();
        var revision = PedestrianGeometryRevision.initial();
        var geometry = wideGround(revision);
        for (int n = 0; n < 128; n++) assertNotNull(cache.region(geometry, new PedestrianRegion.Tile(n, 0), 100_000).region());
        var finished = new BitSet(128);
        // Forward/reverse travel witnesses now join the cooperative projection.
        for (int round = 0; round < 256 && finished.cardinality() < 128; round++) {
            for (int n = 0; n < 128; n++) if (!finished.get(n)) {
                var lookup = cache.topology(geometry, new PedestrianRegion.Tile(n, 0), 64, () -> true);
                assertTrue(lookup.work() <= 64);
                if (lookup.region() != null) {
                    assertEquals(n, lookup.region().tile.x()); finished.set(n);
                }
            }
        }
        assertEquals(128, finished.cardinality(), "retained projections must not be repeatedly discarded under fair polling");
        assertEquals(128L, cache.diagnostic().topologies().get("builds"));
    }
    @Test void withdrawnConsumersCannotPermanentlyOccupyAllProjectionSlots() {
        var cache = new PedestrianRegionCache(); var geometry = wideGround(PedestrianGeometryRevision.initial());
        for (int n = 0; n <= 64; n++) assertNotNull(cache.region(geometry, new PedestrianRegion.Tile(n, 0), 100_000).region());
        for (int n = 0; n < 64; n++) assertNull(cache.topology(geometry, new PedestrianRegion.Tile(n, 0), 2, () -> true).region());
        PedestrianRegion result = null;
        for (int n = 0; n < 4096 && result == null; n++)
            result = cache.topology(geometry, new PedestrianRegion.Tile(64, 0), 64, () -> true).region();
        assertNotNull(result, "a new caller can finish shared work without the original consumers polling");
        assertEquals(64, result.tile.x());
        assertTrue(cache.diagnostic().topologies().get("builders") <= 64);
    }
    private static PedestrianRouteGeometry wideGround(PedestrianGeometryRevision revision) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 4096, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
    }
    @Test void movementRefinesItsFirstSegmentWithoutFetchingEveryExploredDetailedGraph() {
        var geometry = ground(PedestrianGeometryRevision.initial(), false, new AtomicInteger());
        var cache = new PedestrianRegionCache();
        // Warm the reusable connectivity, as happens when estimates have already
        // examined this corridor. Movement needs exact cells only for its prefix.
        for (int x = 0; x < 82; x++)
            assertNotNull(cache.topology(geometry, new PedestrianRegion.Tile(x, 0), 100_000, () -> true).region());
        long before = cache.diagnostic().lookups();
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(1298, 63, 1);
        var search = new HierarchicalPedestrianSearch(
                PedestrianRouteRequest.of(geometry, start, target, new PedestrianRouteExtent(16)), cache, null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 4096; n++) {
            result = search.advance(65_536, () -> true, false);
            if (result.reason().equals("PLANNING_HEAVY_CAPACITY")) break;
            assertEquals(PedestrianRouteResult.Status.PLANNING, result.status());
        }
        assertEquals("PLANNING_HEAVY_CAPACITY", result.reason(), "exact refinement must explicitly request its memory reservation");
        long prepared = search.workUnits();
        for (int n = 0; n < 4096; n++) {
            result = search.advance(65_536, () -> true, true);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.SEGMENT_READY, result.status());
        assertTrue(search.workUnits() > prepared, "granting the reservation resumes the prepared search");
        assertEquals(start, result.route().getFirst());
        assertTrue(result.route().getLast().x() > start.x());
        for (int n = 1; n < result.route().size(); n++)
            assertTrue(geometry.canTraverse(result.route().get(n - 1), result.route().get(n)));
        assertTrue(cache.diagnostic().lookups() - before < 8,
                "a short movement prefix must not refetch dozens of detailed graphs for regional exploration");
    }
    @Test void compactEstimatesKeepDirectedDropsAndCannotInventTheReturnAscent() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1312, 4); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) { return List.of(supportAt(x, z), SurfaceAnchor.at(x, 64, z)); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                return from.y() >= to.y() && PedestrianRouteGeometry.super.canTraverse(from, to);
            }
        };
        var high = SurfaceAnchor.at(1, 64, 1); var low = SurfaceAnchor.at(1298, 63, 1);
        var cache = new PedestrianRegionCache();
        var outward = estimate(geometry, high, low, cache);
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, outward.status());
        assertEquals(low, outward.estimate().orElseThrow().destination());
        assertEquals(PedestrianRouteResult.Status.NO_PATH, estimate(geometry, low, high, cache).status());
        assertTrue(cache.diagnostic().topologies().get("hits") > 0);
    }
    private static PedestrianRouteResult estimate(PedestrianRouteGeometry geometry, SurfaceAnchor from,
            SurfaceAnchor to, PedestrianRegionCache cache) {
        var request = PedestrianRouteRequest.of(geometry, from, to, PedestrianRouteExtent.ESTIMATE);
        var search = new HierarchicalPedestrianSearch(request, cache, null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 4096; n++) {
            result = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK, () -> true, false);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        return result;
    }
    @Test void projectionYieldsAndReusesOnlyTheSameLocalFactsWithoutReadingTerrainAgain() {
        var reads = new AtomicInteger(); var revision = PedestrianGeometryRevision.initial();
        var geometry = ground(revision, false, reads); var cache = new PedestrianRegionCache(); var tile = new PedestrianRegion.Tile(0, 0);
        assertNotNull(cache.region(geometry, tile, 100_000).region());
        int before = reads.get(); int[] grant = {2};
        assertNull(cache.topology(geometry, tile, 7, () -> --grant[0] > 0).region());
        PedestrianRegion summary = null;
        for (int n = 0; n < 4096 && summary == null; n++) {
            var next = cache.topology(geometry, tile, 7, () -> true);
            assertTrue(next.work() <= 7); summary = next.region();
        }
        assertNotNull(summary); assertEquals(before, reads.get(), "projection must not survey the world again");
        assertTrue(summary.routingSummaryBytes() < 8_192, "a normal region retains compact primitive facts");
        var remote = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(5, 5))), false, reads);
        assertSame(summary, cache.topology(remote, tile, 1, () -> true).region());
        var changed = ground(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), true, reads);
        PedestrianRegion blocked = null;
        for (int n = 0; n < 128 && blocked == null; n++) blocked = cache.topology(changed, tile, 4096, () -> true).region();
        assertNotNull(blocked); assertTrue(blocked.component(SurfaceAnchor.at(8, 63, 8)) < 0);
        assertTrue(summary.component(SurfaceAnchor.at(8, 63, 8)) >= 0, "retained immutable branches remain independent");
        cache.clear(); assertEquals(0L, cache.diagnostic().topologies().get("entries"));
        assertEquals(0L, cache.diagnostic().topologies().get("builders"));
    }
    private static PedestrianRouteGeometry ground(PedestrianGeometryRevision revision, boolean wall, AtomicInteger reads) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1312, 16); }
            public SurfaceAnchor supportAt(int x, int z) { reads.incrementAndGet(); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return wall && surface.x() == 8; }
        };
    }
    @Test void occupiedFullGraphReservationsDoNotBlockASmallVersionedEstimate() {
        var longGeometry = new PedestrianRouteGeometry() {
            public Object version() { return this; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 200_000, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63 + x / 8 % 2, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var retained = new ArrayList<PedestrianRouteRequest>();
        try (var planner = new CooperativePedestrianPlanner()) {
            for (int n = 0; n < 12; n++) {
                int x = 190_000 + n * 16;
                var request = PedestrianRouteRequest.of(longGeometry, start, SurfaceAnchor.at(x, 63 + x / 8 % 2, 1), PedestrianRouteExtent.ESTIMATE);
                retained.add(request); planner.query(request, PedestrianPlanningService.ORDINARY);
            }
            planner.retainDemands(retained);
            for (int n = 0; n < 128 && planner.searchRetentionDiagnostic().get("heavy") < 9; n++) planner.advance(65_536);
            assertEquals(9L, planner.searchRetentionDiagnostic().get("heavy"), "full-graph admission must actually be occupied");
            var geometry = ground(PedestrianGeometryRevision.initial(), false, new AtomicInteger());
            var small = PedestrianRouteRequest.of(geometry, start, SurfaceAnchor.at(1298, 63, 1), PedestrianRouteExtent.ESTIMATE);
            retained.add(small); planner.retainDemands(retained); planner.query(small, PedestrianPlanningService.ORDINARY);
            PedestrianRouteResult answer = null;
            for (int n = 0; n < 512; n++) {
                planner.advance(65_536); answer = planner.peek(small).orElse(null);
                if (answer != null && answer.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertNotNull(answer); assertEquals(PedestrianRouteResult.Status.ESTIMATED, answer.status());
            assertTrue(planner.deferredCount() + planner.pendingCount() > 0, "the small estimate must not wait for the long searches to finish");
            assertEquals(0L, planner.searchRetentionDiagnostic().get("evictedSearchWorkUnits"));
        }
    }
    @Test void growingCompactEstimateWaitsBeforeExceedingItsAllowanceAndResumesTheSameSearch() {
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 12_000, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(11_998, 63, 1);
        var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(geometry, start, target, PedestrianRouteExtent.ESTIMATE),
                new PedestrianRegionCache(), null, null);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 4096; n++) {
            result = search.advance(65_536, () -> true, false);
            if (result.reason().equals("PLANNING_HEAVY_CAPACITY")) break;
        }
        assertEquals("PLANNING_HEAVY_CAPACITY", result.reason());
        var before = search.progress(); assertTrue(before.retainedTopologyBytes() > 0);
        assertTrue(before.retainedTopologyBytes() <= HierarchicalPedestrianSearch.LIGHT_TOPOLOGY_BYTES);
        search.advance(65_536, () -> true, false);
        assertEquals(before.regions(), search.progress().regions(), "waiting does not allocate the refused image");
        for (int n = 0; n < 4096; n++) {
            result = search.advance(65_536, () -> true, true);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, result.status());
        assertEquals(target, result.estimate().orElseThrow().destination());
        assertTrue(search.progress().workSinceReset() > before.workSinceReset(), "promotion keeps the prepared prefix");
        assertTrue(search.progress().retainedTopologyBytes() > HierarchicalPedestrianSearch.LIGHT_TOPOLOGY_BYTES);
    }
}
