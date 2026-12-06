package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativePedestrianRegionBuildTest {
    private static SurfaceAnchor p(int x, int y, int z) { return SurfaceAnchor.at(x, y, z); }
    private static PedestrianRouteGeometry fixture(WorldBounds bounds, Map<BlockPosition, NavigationCell> changes,
            Set<BlockPosition> unknown, BiFunction<Integer, Integer, List<SurfaceAnchor>> levels) {
        var obstacles = NavigationObstacleView.indexed(RegionalBlockSet.copyOf(Set.of()));
        var collisions = new NavigationCollisionView() {
            public Optional<NavigationCell> cell(BlockPosition at) {
                return !bounds.contains(at) || unknown.contains(at) ? Optional.empty()
                        : Optional.of(changes.getOrDefault(at, at.y() <= 0 ? NavigationCell.SOLID : NavigationCell.AIR));
            }
            public boolean detailedAt(int x, int z) { return true; }
        };
        PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return bounds; }
            public SurfaceAnchor supportAt(int x, int z) { return p(x, 0, z); }
            public List<SurfaceAnchor> surfacesAt(int x, int z) { return bounds.contains(new BlockPosition(x, 0, z)) ? levels.apply(x, z) : List.of(); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public boolean supportAvailable(SurfaceAnchor at) { return true; }
            public boolean blockKnown(BlockPosition at) { return bounds.contains(at) && !unknown.contains(at); }
            public boolean clearanceKnown(SurfaceAnchor at) { return blockKnown(at.support()); }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(collisions); }
            public Optional<PedestrianGeometryExport> nativeInput() { return Optional.of(PedestrianGeometryExport.raw(this, obstacles)); }
        };
        return new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, obstacles);
    }
    private static <T> T backend(String selected, java.util.function.Supplier<T> action) {
        var prior = System.getProperty("pale_mirror.navigation.backend");
        try { System.setProperty("pale_mirror.navigation.backend", selected); return action.get(); }
        finally { if (prior == null) System.clearProperty("pale_mirror.navigation.backend"); else System.setProperty("pale_mirror.navigation.backend", prior); }
    }
    private static PedestrianRegion build(PedestrianRouteGeometry geometry, PedestrianRegion.Tile tile, String selected) {
        return backend(selected, () -> {
            try (var build = new PedestrianRegionBuild(geometry, tile, OptionalInt.empty())) {
                for (int turn = 0; build.result() == null && !build.limited() && turn < 100_000; turn++) build.advance(17, () -> true);
                assertFalse(build.limited()); assertNotNull(build.result()); return build.result();
            }
        });
    }
    private static void sameGraph(PedestrianRegion expected, PedestrianRegion actual) {
        assertEquals(expected.unknown(), actual.unknown()); assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.surface(i), actual.surface(i));
            assertEquals(new HashSet<>(expected.outgoing(i)), new HashSet<>(actual.outgoing(i)));
            for (int j = 0; j < expected.size(); j++)
                assertEquals(expected.componentAt(i) == expected.componentAt(j), actual.componentAt(i) == actual.componentAt(j));
        }
    }
    @Test void independentUnknownAndBlockedProbesSurviveOneUnitSlicesAndCancellation() {
        var geometry = fixture(new WorldBounds(-16, -16, 32, 32), Map.of(new BlockPosition(1, 1, 0), NavigationCell.SOLID),
                Set.of(new BlockPosition(-2, 1, 0)), (x, z) -> List.of(p(x, 0, z)));
        var probes = List.of(NativePedestrianGeometryBatch.Probe.support(p(-2, 0, 0)),
                NativePedestrianGeometryBatch.Probe.edge(p(-2, 0, 0), p(-1, 0, 0)),
                NativePedestrianGeometryBatch.Probe.edge(p(1, 0, 0), p(2, 0, 0)),
                NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0)));
        try (var batch = new NativePedestrianGeometryBatch(geometry.nativeInput().orElseThrow(), probes)) {
            for (int i = 0; !batch.finished() && i < 100_000; i++) batch.advance(1, () -> true);
            assertTrue(batch.finished()); assertFalse(batch.answer(0).known()); assertTrue(batch.answer(1).unknown());
            assertFalse(batch.answer(2).unknown(), "a prior UNKNOWN cannot contaminate a known wall");
            assertFalse(batch.answer(2).open()); assertTrue(batch.answer(3).known()); assertTrue(batch.answer(3).open());
        }
        var cancelled = new NativePedestrianGeometryBatch(geometry.nativeInput().orElseThrow(), probes);
        cancelled.advance(1, () -> true); cancelled.close();
        assertFalse(cancelled.finished()); assertThrows(IllegalStateException.class, () -> cancelled.advance(100, () -> true));
    }
    @Test void readyCollisionProbeDoesNotWaitForAnUnavailableSupportCatalogue() {
        var geometry = fixture(new WorldBounds(-16, -16, 32, 32), Map.of(), Set.of(),
                (x, z) -> { throw new AssertionError("the support catalogue is unavailable while collision facts are ready"); });
        try (var batch = new NativePedestrianGeometryBatch(geometry.nativeInput().orElseThrow(),
                List.of(NativePedestrianGeometryBatch.Probe.edge(p(3, 0, 0), p(4, 0, 0))))) {
            for (int i = 0; !batch.finished() && i < 100_000; i++) batch.advance(1, () -> true);
            assertTrue(batch.finished()); assertTrue(batch.answer(0).open());
        }
    }
    @Test void sequentialBatchesKeepTheirOwnUnknownEvidenceAndInputLifetime() {
        var bounds = new WorldBounds(-16, -16, 32, 32);
        var geometry = fixture(bounds, Map.of(), Set.of(new BlockPosition(-2, 1, 0)), (x, z) -> List.of(p(x, 0, z)));
        try (var session = new NativePedestrianGeometryBatch.Session(geometry.nativeInput().orElseThrow())) {
            for (int turn = 0; turn < 3; turn++) {
                var probes = List.of(NativePedestrianGeometryBatch.Probe.support(p(-2, 0, 0)),
                        NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0)),
                        NativePedestrianGeometryBatch.Probe.edge(p(3, 0, 0), p(4, 0, 0)));
                try (var batch = new NativePedestrianGeometryBatch(session, probes)) {
                    for (int i = 0; !batch.finished() && i < 100_000; i++) batch.advance(1, () -> true);
                    assertTrue(batch.finished()); assertFalse(batch.answer(0).known());
                    assertTrue(batch.answer(1).known()); assertTrue(batch.answer(1).open()); assertTrue(batch.answer(2).open());
                }
            }
            var cancelled = new NativePedestrianGeometryBatch(session, List.of(NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0)),
                    NativePedestrianGeometryBatch.Probe.edge(p(3, 0, 0), p(4, 0, 0))));
            cancelled.advance(1, () -> true); assertFalse(cancelled.finished());
            try (var overlap = new NativePedestrianGeometryBatch(session, List.of(NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0))))) {
                assertThrows(IllegalStateException.class, () -> overlap.advance(10, () -> true));
            }
            cancelled.close();
            try (var afterCancel = new NativePedestrianGeometryBatch(session, List.of(NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0))))) {
                assertThrows(IllegalStateException.class, () -> afterCancel.advance(10, () -> true));
            }
        }
        var changed = fixture(bounds, Map.of(new BlockPosition(3, 1, 0), NavigationCell.SOLID), Set.of(), (x, z) -> List.of(p(x, 0, z)));
        try (var batch = new NativePedestrianGeometryBatch(changed.nativeInput().orElseThrow(), List.of(NativePedestrianGeometryBatch.Probe.support(p(3, 0, 0))))) {
            for (int i = 0; !batch.finished() && i < 100_000; i++) batch.advance(1, () -> true);
            assertTrue(batch.finished()); assertTrue(batch.answer(0).known()); assertFalse(batch.answer(0).open());
        }
    }
    @Test void partialBoundsNegativeCoordinatesAndUnknownHeadroomKeepTheSameGraph() {
        var changes = Map.of(new BlockPosition(-4, 0, -4), new NavigationCell(new NavigationShape(List.of(
                        new NavigationShape.Box(0, 0, 0, 1, .5, 1))), true),
                new BlockPosition(-3, 1, -4), new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.of(NavigationShape.EMPTY), true));
        var geometry = fixture(new WorldBounds(-8, -8, 16, 16), changes, Set.of(new BlockPosition(-2, 1, -4)), (x, z) -> List.of(p(x, 0, z)));
        var tile = new PedestrianRegion.Tile(-1, -1);
        sameGraph(build(geometry, tile, "java"), build(geometry, tile, "rust"));
    }
    @Test void buriedRawSupportsDoNotExhaustTheWalkableLevelLimit() {
        var geometry = fixture(new WorldBounds(-4, -4, 9, 9), Map.of(), Set.of(), (x, z) ->
                x == 0 && z == 0 ? java.util.stream.IntStream.rangeClosed(-100, 0).mapToObj(y -> p(x, y, z)).toList()
                        : List.of(p(x, 0, z)));
        assertTrue(geometry.clearanceKnown(p(0, 0, 0)), "the top needs a fully known collision halo");
        var java = build(geometry, new PedestrianRegion.Tile(0, 0), "java");
        var rust = build(geometry, new PedestrianRegion.Tile(0, 0), "rust");
        sameGraph(java, rust); assertEquals(List.of(p(0, 0, 0)), rust.surfaces(0, 0));
    }
    private static Set<PedestrianRegionFrontiers.Gap> frontier(PedestrianRouteGeometry geometry, PedestrianRegion region, String selected, boolean reverse) {
        return backend(selected, () -> {
            var owner = new PedestrianRegionFrontiers();
            try (var cursor = owner.cursor(geometry, region, region.component(p(0, 0, 0)), reverse)) {
                for (int turn = 0; turn < 100_000; turn++) {
                    var next = cursor.advance(13, () -> true);
                    assertFalse(next.limited()); if (next.result() != null) return Set.copyOf(next.result().gaps());
                }
                throw new AssertionError("frontier did not progress");
            } finally { owner.clear(); }
        });
    }
    @Test void frontierKeepsReachableUnknownButIgnoresOtherFloorUncertaintyInBothDirections() {
        var geometry = fixture(new WorldBounds(0, 0, 3, 1), Map.of(new BlockPosition(1, 3, 0), NavigationCell.SOLID),
                Set.of(new BlockPosition(1, 6, 0)), (x, z) -> x == 1 ? List.of(p(x, 0, z), p(x, 3, z)) : List.of(p(x, 0, z)));
        var region = build(geometry, new PedestrianRegion.Tile(0, 0), "java");
        for (boolean reverse : List.of(false, true))
            assertEquals(frontier(geometry, region, "java", reverse), frontier(geometry, region, "rust", reverse));
    }
}
