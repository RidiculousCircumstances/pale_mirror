package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativePedestrianLocalSearchTest {
    @Test void oversizedColumnIsATypedLimitOnlyWhenTheFrontierActuallyReadsIt() {
        for (int oversizedX : List.of(16, 31)) {
            var geometry = fixture(Map.of(), Set.of(), true, (x, z) -> p(x, z), (x, z) -> x == oversizedX && z == 0
                    ? java.util.stream.IntStream.range(0, 4097).mapToObj(y -> SurfaceAnchor.at(x, y, z)).toList() : List.of(p(x, z)));
            var build = new PedestrianRegionBuild(geometry, new PedestrianRegion.Tile(0, 0));
            while (build.result() == null && !build.limited()) build.advance(1024);
            var region = Objects.requireNonNull(build.result());
            try (var query = new NativePedestrianFrontier(geometry.nativeInput().orElseThrow(), region, region.component(p(8, 8)), false)) {
                for (int n = 0; query.result() == null && !query.limited() && n < 100000; n++) query.advance(17, () -> true);
                assertEquals(oversizedX == 16, query.limited());
                if (oversizedX == 31) assertNotNull(query.result(), "an unused column in the same exported tile cannot poison the query");
            }
        }
    }
    @Test void cancellationClosesAnUnversionedFrontierWithoutWaitingForJavaGc() {
        var geometry = fixture(Map.of(), Set.of(), true);
        var build = new PedestrianRegionBuild(geometry, new PedestrianRegion.Tile(0, 0));
        while (build.result() == null && !build.limited()) build.advance(1024);
        var region = Objects.requireNonNull(build.result());
        var previous = System.getProperty("pale_mirror.navigation.frontier.rust");
        long active = NativePedestrianFrontier.diagnostic().get("nativeFrontierActive");
        System.setProperty("pale_mirror.navigation.frontier.rust", "true");
        try (var cursor = new PedestrianRegionFrontiers().cursor(geometry, region, region.component(p(8, 8)), false)) {
            cursor.advance(1, () -> true);
            assertEquals(active + 1, NativePedestrianFrontier.diagnostic().get("nativeFrontierActive"));
            cursor.close(); cursor.close();
            assertEquals(active, NativePedestrianFrontier.diagnostic().get("nativeFrontierActive"));
        } finally {
            if (previous == null) System.clearProperty("pale_mirror.navigation.frontier.rust");
            else System.setProperty("pale_mirror.navigation.frontier.rust", previous);
        }
    }
    @Test void wholeFrontierKeepsUnknownEvidenceAcrossTinySlicesInBothDirections() {
        for (boolean detailed : List.of(false, true)) for (boolean reverse : List.of(false, true)) {
            var geometry = fixture(Map.of(), Set.of(new BlockPosition(16, 0, 8), new BlockPosition(16, 1, 5),
                    new BlockPosition(16, 12, 9)), detailed);
            var build = new PedestrianRegionBuild(geometry, new PedestrianRegion.Tile(0, 0));
            for (int n = 0; build.result() == null && !build.limited() && n < 10000; n++) build.advance(127);
            var region = Objects.requireNonNull(build.result());
            var component = region.component(p(8, 8));
            assertTrue(component >= 0);
            var javaCursor = new PedestrianRegionFrontiers().cursor(geometry, region, component, reverse);
            PedestrianRegionFrontiers.Lookup expected = null;
            for (int n = 0; n < 100000; n++) {
                expected = javaCursor.advance(7, () -> true);
                if (expected.result() != null || expected.limited()) break;
            }
            assertNotNull(expected.result()); assertFalse(expected.result().gaps().isEmpty());
            try (var query = new NativePedestrianFrontier(geometry.nativeInput().orElseThrow(), region, component, reverse)) {
                assertEquals(0, query.advance(17, () -> false));
                for (int n = 0; query.result() == null && !query.limited() && n < 100000; n++) query.advance(1, () -> true);
                assertFalse(query.limited()); assertNotNull(query.result());
                assertEquals(expected.result(), query.result(), "native frontier must preserve typed column and edge gaps");
            }
        }
    }
    private record Answer(List<SurfaceAnchor> path, boolean disconnected, boolean unknown, Set<BlockPosition> missing) { }
    private static SurfaceAnchor p(int x, int z) { return SurfaceAnchor.at(x, 0, z); }
    private static PedestrianRouteGeometry fixture(Map<BlockPosition, NavigationCell> changes, Set<BlockPosition> unknown, boolean detailed) {
        return fixture(changes, unknown, detailed, (x, z) -> p(x, z));
    }
    private static PedestrianRouteGeometry fixture(Map<BlockPosition, NavigationCell> changes, Set<BlockPosition> unknown, boolean detailed,
            java.util.function.BiFunction<Integer, Integer, SurfaceAnchor> surface) {
        return fixture(changes, unknown, detailed, surface, (x, z) -> List.of(surface.apply(x, z)));
    }
    private static PedestrianRouteGeometry fixture(Map<BlockPosition, NavigationCell> changes, Set<BlockPosition> unknown, boolean detailed,
            java.util.function.BiFunction<Integer, Integer, SurfaceAnchor> surface,
            java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> catalog) {
        var bounds = new WorldBounds(-32, -32, 96, 96);
        var view = new NavigationCollisionView() {
            @Override public Optional<NavigationCell> cell(BlockPosition at) {
                return !bounds.contains(at) || unknown.contains(at) ? Optional.empty()
                        : Optional.of(changes.getOrDefault(at, at.y() == 0 ? NavigationCell.SOLID : NavigationCell.AIR));
            }
            @Override public boolean detailedAt(int x, int z) { return detailed; }
        };
        var obstacles = NavigationObstacleView.indexed(RegionalBlockSet.copyOf(changes.entrySet().stream()
                .filter(e -> !e.getValue().shape().boxes().isEmpty()).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet())));
        PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
            @Override public WorldBounds bounds() { return bounds; }
            @Override public SurfaceAnchor supportAt(int x, int z) { return surface.apply(x, z); }
            @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return catalog.apply(x, z); }
            @Override public boolean supportColumnKnown(int x, int z) { return true; }
            @Override public boolean blocked(SurfaceAnchor support) { return false; }
            @Override public boolean supportAvailable(SurfaceAnchor support) { return true; }
            @Override public boolean blockKnown(BlockPosition position) { return !unknown.contains(position); }
            @Override public boolean clearanceKnown(SurfaceAnchor support) { return !unknown.contains(support.support()); }
            @Override public Optional<NavigationCollisionView> collisions() { return Optional.of(view); }
            @Override public Optional<PedestrianGeometryExport> nativeInput() { return Optional.of(PedestrianGeometryExport.raw(this, obstacles)); }
        };
        return new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, obstacles);
    }
    private static Answer java(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor goal, boolean reverse) {
        try (var query = new PedestrianLocalSearch(geometry, start, List.of(goal), ignored -> {}, reverse, 500_000, 8192)) {
            for (int slices = 0; !query.finished() && slices < 100_000; slices++) query.advance(17, () -> true);
            assertTrue(query.finished()); return new Answer(query.result(), query.disconnected(), query.knowledgeBlocked(), query.missingGeometry());
        }
    }
    private static Answer rust(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor goal, boolean reverse) {
        try (var query = new NativePedestrianLocalSearch(geometry.nativeInput().orElseThrow(), start, List.of(goal), ignored -> {}, reverse, 500_000, 8192)) {
            for (int slices = 0; !query.finished() && slices < 100_000; slices++) query.advance(17, () -> true);
            assertTrue(query.finished()); return new Answer(query.result(), query.disconnected(), query.knowledgeBlocked(), query.missingGeometry());
        }
    }
    @Test void retainedSlicesCrossSectionsAndAvoidPhysicalObstacles() {
        var wall = new HashMap<BlockPosition, NavigationCell>();
        for (int z = -4; z < 5; z++) for (int y = 1; y <= 3; y++) wall.put(new BlockPosition(16, y, z), NavigationCell.SOLID);
        for (boolean detailed : List.of(false, true)) {
            var geometry = fixture(wall, Set.of(), detailed);
            var expected = java(geometry, p(8, 0), p(24, 0), false);
            var actual = rust(geometry, p(8, 0), p(24, 0), false);
            assertNotNull(actual.path()); assertEquals(expected.path(), actual.path());
            assertTrue(actual.path().stream().noneMatch(at -> at.x() == 16 && Math.abs(at.z()) < 5));
            assertEquals(java(geometry, p(24, 0), p(8, 0), true).path(), rust(geometry, p(24, 0), p(8, 0), true).path());
        }
    }
    @Test void UnknownCollisionWaitsInsteadOfClaimingDisconnected() {
        var bounds = new WorldBounds(0, 0, 8, 1);
        var geometry = new BoundedPedestrianGeometry(fixture(Map.of(), Set.of(new BlockPosition(4, 1, 0)), true), bounds);
        var actual = rust(geometry, p(1, 0), p(6, 0), false);
        var expected = java(geometry, p(1, 0), p(6, 0), false);
        assertNull(actual.path()); assertFalse(actual.disconnected()); assertTrue(actual.unknown());
        assertEquals(expected.unknown(), actual.unknown()); assertTrue(actual.missing().contains(new BlockPosition(4, 1, 0)));
    }
    @Test void PassageCapabilityAndPrivateDepartureKeepTheirMeaning() {
        var door = new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.of(NavigationShape.EMPTY), true);
        var geometry = new BoundedPedestrianGeometry(fixture(Map.of(new BlockPosition(16, 1, 0), door), Set.of(), true), new WorldBounds(8, 0, 17, 1));
        var actual = rust(geometry, p(8, 0), p(24, 0), false);
        assertNotNull(actual.path()); assertEquals(java(geometry, p(8, 0), p(24, 0), false).path(), actual.path());
        var profiled = (ProfiledPedestrianGeometry) fixture(Map.of(), Set.of(), true);
        var departure = new ObservedDepartureGeometry(profiled, UnitNavigationProfile.VILLAGER, new NavigationContact(p(8, 0), 8.25, 1, .5));
        assertEquals(java(departure, p(8, 0), p(24, 0), false).path(), rust(departure, p(8, 0), p(24, 0), false).path());
        var refused = rust(departure, p(9, 0), p(8, 0), false);
        assertNull(refused.path()); assertFalse(refused.unknown());
    }
    @Test void UnknownOnPhysicallyUnreachableLevelDoesNotRequestSurvey() {
        var geometry = new BoundedPedestrianGeometry(fixture(Map.of(new BlockPosition(1, 0, 0), NavigationCell.AIR,
                new BlockPosition(1, 3, 0), NavigationCell.SOLID), Set.of(new BlockPosition(1, 5, 0)), true,
                (x, z) -> SurfaceAnchor.at(x, x == 1 ? 3 : 0, z)), new WorldBounds(0, 0, 2, 1));
        var start = p(0, 0); var goal = SurfaceAnchor.at(1, 3, 0);
        var expected = java(geometry, start, goal, false); var actual = rust(geometry, start, goal, false);
        assertTrue(expected.disconnected(), "Java reference: " + expected); assertTrue(actual.disconnected(), "Rust: " + actual);
        assertFalse(actual.unknown()); assertTrue(actual.missing().isEmpty());
    }

    @Test void PartialPositiveContactsDoNotHideAnUnknownAlternativeOnRefusal() {
        var ledges = new NavigationCell(new NavigationShape(List.of(
                new NavigationShape.Box(0, 0, 0, .3, 1, 1), new NavigationShape.Box(.7, 0, 0, 1, 1.8, 1))), true);
        var lip = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(-.1, 0, 0, .1, .5, 1))), true);
        var geometry = new BoundedPedestrianGeometry(fixture(Map.of(new BlockPosition(0, 0, 0), ledges,
                new BlockPosition(1, 1, 0), lip), Set.of(new BlockPosition(0, 4, 0)), true), new WorldBounds(0, 0, 2, 1));
        var expected = java(geometry, p(0, 0), p(1, 0), false);
        var actual = rust(geometry, p(0, 0), p(1, 0), false);
        assertTrue(expected.unknown()); assertNull(expected.path());
        assertTrue(actual.unknown()); assertNull(actual.path());
        assertTrue(actual.missing().contains(new BlockPosition(0, 4, 0)));
    }

    @Test void GoalReachedAtWorkLimitStillPublishesCompletePath() {
        var geometry = fixture(Map.of(), Set.of(), true);
        var start = p(8, 0);
        try (var query = new NativePedestrianLocalSearch(geometry.nativeInput().orElseThrow(), start, List.of(start),
                ignored -> {}, false, 1, 1024)) {
            for (int slice = 0; !query.finished() && slice < 64; slice++) query.advance(1, () -> true);
            assertTrue(query.finished()); assertEquals(List.of(start), query.result());
        }
    }

    @Test void readyCollisionWitnessDoesNotWaitForAnUnavailableSupportCatalogue() {
        var geometry = fixture(Map.of(), Set.of(), true,
                (x, z) -> { throw new AssertionError("the support catalogue is unavailable while collision facts are ready"); });
        var path = List.of(p(3, 0), p(4, 0), p(5, 0));
        try (var query = NativePedestrianLocalSearch.witness(geometry.nativeInput().orElseThrow(), path, ignored -> {})) {
            for (int slice = 0; !query.finished() && slice < 256; slice++) query.advance(1, () -> true);
            assertTrue(query.finished()); assertFalse(query.refused()); assertEquals(path, query.result());
        }
    }

    @Test void CandidateWitnessNeverPublishesItsUnprovedSuffix() {
        var wall = Map.of(new BlockPosition(2, 1, 0), NavigationCell.SOLID);
        var geometry = fixture(wall, Set.of(), true);
        try (var query = NativePedestrianLocalSearch.witness(geometry.nativeInput().orElseThrow(),
                List.of(p(0, 0), p(1, 0), p(2, 0), p(3, 0)), ignored -> {})) {
            for (int slice = 0; !query.finished() && slice < 64; slice++) query.advance(1, () -> true);
            assertTrue(query.finished()); assertTrue(query.refused());
            assertEquals(List.of(p(0, 0), p(1, 0)), query.result());
            assertTrue(query.missingGeometry().isEmpty());
        }
    }

}
