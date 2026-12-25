package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class UnitNavigationProfileTest {
    @Test void overlappingSupportBoxesKeepDistinctDescendingClearContacts() {
        var support = SurfaceAnchor.at(0,63,0);
        var shape = new NavigationShape(java.util.List.of(
                new NavigationShape.Box(0,0,0,1,.5,1), new NavigationShape.Box(0,0,0,1,1.5,1),
                new NavigationShape.Box(0,0,0,.75,1.5,1), new NavigationShape.Box(0,0,0,1,1,1)));
        NavigationCollisionView view = point -> Optional.of(new NavigationCell(shape,true));
        var contacts = NavigationBodyGeometry.contacts(view,support,UnitNavigationProfile.VILLAGER,.5,.5,
                (x,y,z) -> y==64 ? NavigationBodyGeometry.Clearance.BLOCKED : NavigationBodyGeometry.Clearance.CLEAR);
        assertEquals(java.util.List.of(64.5,63.5),contacts.stream().map(NavigationContact::feetY).toList());
        var cube = NavigationBodyGeometry.contacts(point -> Optional.of(NavigationCell.SOLID),support,
                UnitNavigationProfile.VILLAGER,.5,.5,(x,y,z)->NavigationBodyGeometry.Clearance.CLEAR);
        assertEquals(java.util.List.of(64.0),cube.stream().map(NavigationContact::feetY).toList());
    }

    @Test void overhangingDepartureNeedsActualFootprintAndSurvivesCheckpointWithoutRecentering() {
        var support = SurfaceAnchor.at(0, 67, 2447);
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(support, .5, 68, 2448.0814755005763);
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView geometry = position -> Optional.of(
                position.equals(support.support()) ? io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID
                        : io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR);
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.supports(geometry, UnitNavigationProfile.VILLAGER, contact));
        var beyondFootprint = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(support, .5, 68, 2448.31);
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.supports(geometry, UnitNavigationProfile.VILLAGER, beyondFootprint));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.supports(ignored -> Optional.empty(), UnitNavigationProfile.VILLAGER, contact));
        var pose = Optional.of(new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:edge"), 1), contact));
        assertEquals(pose, io.farfrontier.palemirror.frontier.v3.persistence.ActorDeparturePoseCodec.decode(
                io.farfrontier.palemirror.frontier.v3.persistence.ActorDeparturePoseCodec.encode(pose)));
    }
    @Test void observedFenceSideCanDepartButCannotCrossFenceReenterOrBecomeCentredArrival() {
        var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:departure"), 7);
        var origin = floor(0, 0); var east = floor(1, 0); var west = floor(-1, 0);
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(origin, .925000011921, 65, .5);
        var pose = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(body, contact);
        var base = fenceDepartureGeometry(Optional.empty(), false);
        assertTrue(base.blocked(origin), "the graph's centred/component node is unavailable");
        var observed = new ObservedDepartureGeometry(base, UnitNavigationProfile.VILLAGER, pose);
        assertFalse(observed.blocked(origin));
        assertTrue(observed.canTraverse(origin, east), "actual east-side body can leave to its adjacent clear cell");
        assertFalse(observed.canTraverse(origin, west), "one voxel cannot join the disconnected sides");
        assertFalse(observed.canTraverse(east, origin), "departure evidence never grants reentry");
        assertFalse(observed.clearStation(origin));
        assertFalse(observed.canProjectPlacement(east, origin));
        var otherSide = new ObservedDepartureGeometry(base, UnitNavigationProfile.VILLAGER,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(body,
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(origin, .074999988079, 65, .5)));
        assertTrue(otherSide.canTraverse(origin, west));
        assertFalse(otherSide.canTraverse(origin, east));
        assertNotEquals(observed.version(), otherSide.version());
        for (boolean unknown : new boolean[]{false, true}) {
            var changed = new ObservedDepartureGeometry(fenceDepartureGeometry(Optional.of(new BlockPosition(1, 65, 0)), unknown),
                    UnitNavigationProfile.VILLAGER, pose);
            assertTrue(changed.blocked(origin), "changed or unknown current footprint invalidates the old pose");
            assertFalse(changed.canTraverse(origin, east));
            assertEquals(!unknown, changed.clearanceKnown(origin), "unknown actual footprint is a wait, not a known blocked centre");
            if (unknown) assertTrue(changed.missingGeometry(origin).contains(new BlockPosition(1, 65, 0)),
                    "the missing first-edge fact must have a concrete survey wakeup");
        }
    }
    @Test void aLoweredSupportCanDepartAfterGravityOrFromTheSameOverhangingFootprint() {
        var origin = floor(0, 0); var east = floor(1, 0);
        for (double z : new double[]{.5, .2677638929035}) {
            var contact = new NavigationContact(origin, .5705705586156, 65, z);
            var geometry = new ObservedDepartureGeometry(loweredDepartureGeometry(.9375, Optional.empty(), false),
                    UnitNavigationProfile.VILLAGER, contact);
            assertFalse(geometry.blocked(origin), "a lowered farm top must not strand the prior physical pose");
            assertTrue(geometry.clearanceKnown(origin));
            assertTrue(geometry.missingGeometry(origin).isEmpty());
            assertTrue(geometry.canTraverse(origin, east), "the first edge proves the same X/Z and any required descent");
            assertFalse(geometry.canTraverse(east, origin), "resolving departure cannot grant reentry");
            KnownPedestrianNavigation.requireRoute(geometry, java.util.List.of(origin, east));
        }
    }
    @Test void aLoweredDepartureStillRejectsUnknownOrBlockedDescentAndNeverMovesUp() {
        var origin = floor(0, 0); var east = floor(1, 0);
        var contact = new NavigationContact(origin, .5705705586156, 65, .5);
        var overhead = new BlockPosition(0, 66, 0);
        for (boolean unknown : new boolean[]{false, true}) {
            var geometry = new ObservedDepartureGeometry(loweredDepartureGeometry(.9375, Optional.of(overhead), unknown),
                    UnitNavigationProfile.VILLAGER, contact);
            assertTrue(geometry.blocked(origin));
            assertFalse(geometry.canTraverse(origin, east));
            assertEquals(!unknown, geometry.clearanceKnown(origin));
            if (unknown) assertTrue(geometry.missingGeometry(origin).contains(overhead),
                    "a missing descent fact needs its actual survey wakeup, not a final NO_PATH");
        }
        var raised = new ObservedDepartureGeometry(loweredDepartureGeometry(1.125, Optional.empty(), false),
                UnitNavigationProfile.VILLAGER, contact);
        assertTrue(raised.blocked(origin), "changed ground cannot lift a body through its old feet");
        assertFalse(raised.canTraverse(origin, east));
    }
    private static ProfiledPedestrianGeometry loweredDepartureGeometry(double top, Optional<BlockPosition> changed, boolean unknown) {
        NavigationCollisionView collision = position -> {
            if (changed.filter(position::equals).isPresent()) return unknown ? Optional.empty() : Optional.of(NavigationCell.SOLID);
            if (position.equals(new BlockPosition(0, 64, 0))) return Optional.of(new NavigationCell(
                    new NavigationShape(java.util.List.of(new NavigationShape.Box(0, 0, 0, 1, top, 1))), true));
            return Optional.of(position.y() == 64 ? NavigationCell.SOLID : NavigationCell.AIR);
        };
        var raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return floor(x, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(collision); }
        };
        return new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
    }
    @Test void compiledDeparturesPreserveActualFenceSidesAndShareTheUnaffectedTerrain() {
        var base = fenceDepartureGeometry(Optional.empty(), false); var origin = floor(0, 0);
        var cache = new PedestrianRegionCache(); var tile = new PedestrianRegion.Tile(0, 0);
        var common = cache.topology(base, tile, 100_000, () -> true).region(); assertNotNull(common);
        for (double x : new double[]{.925000011921, .074999988079}) {
            var observed = new ObservedDepartureGeometry(base, UnitNavigationProfile.VILLAGER,
                    new NavigationContact(origin, x, 65, .5));
            var target = floor(x > .5 ? 1 : -1, 0);
            var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.of(observed, origin, target), cache, null, null);
            PedestrianRouteResult result = null;
            for (int n = 0; n < 4096; n++) {
                result = search.advance(256);
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            KnownPedestrianNavigation.requireRoute(observed, result.route());
            assertEquals(1, result.route().stream().filter(origin::equals).count());
            assertSame(common, cache.completed(base, tile));
            assertEquals(base.regionalRevision().orElseThrow().at(-1, 0), observed.regionalRevision().orElseThrow().at(-1, 0),
                    "the neighbour's internal terrain does not depend on this individual's pose");
        }
    }
    private static ProfiledPedestrianGeometry fenceDepartureGeometry(Optional<BlockPosition> changed, boolean unknown) {
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView collision = position -> {
            if (changed.filter(position::equals).isPresent()) return unknown ? Optional.empty()
                    : Optional.of(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID);
            if (position.equals(new BlockPosition(0, 65, 0)))
                return Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape(java.util.List.of(
                                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.Box(.375, 0, 0, .625, 1.5, 1))), true));
            return Optional.of(position.y() == 64 ? io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID
                    : io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR);
        };
        var revision = PedestrianGeometryRevision.initial();
        var raw = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return floor(x, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView> collisions() { return Optional.of(collision); }
        };
        return new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
    }
    @Test void repeatedAreaCertificatesAndTheirAbsenceStayWithinOneImmutableCapture() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var area = new WorldBounds(0, 0, 16, 16);
        for (boolean known : new boolean[]{true, false}) {
            var raw = new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
                public SurfaceAnchor supportAt(int x, int z) { return floor(x, z); }
                public boolean blocked(SurfaceAnchor surface) { return false; }
                public java.util.OptionalInt uniformSupport(WorldBounds requested) {
                    calls.incrementAndGet(); return known ? java.util.OptionalInt.of(64) : java.util.OptionalInt.empty();
                }
            };
            var geometry = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER,
                    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(Set.of()));
            var result = geometry.uniformSupport(area); int first = calls.get();
            assertEquals(known, result.isPresent());
            assertEquals(result, geometry.uniformSupport(area));
            assertEquals(first, calls.get(), "one capture cannot repeatedly resurvey the same area");
            var blocked = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER,
                    io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(Set.of(new BlockPosition(0, 65, 0))));
            assertTrue(blocked.uniformSupport(area).isEmpty(), "another physical capture cannot borrow the clear certificate");
            assertEquals(result, geometry.uniformSupport(area));
        }
    }

    @Test void repeatedKnownAndUnknownClearanceQueriesStayLocalToTheirImmutableObservation() {
        for (boolean known : new boolean[]{false, true}) {
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
                public SurfaceAnchor supportAt(int x, int z) { return floor(x, z); }
                public boolean blocked(SurfaceAnchor surface) { return false; }
                public boolean blockKnown(BlockPosition position) { reads.incrementAndGet(); return known; }
            };
            var geometry = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.DONKEY, ignored -> false);
            assertEquals(known, geometry.clearanceKnown(floor(0, 0))); int first = reads.get();
            assertTrue(first > 0);
            for (int repeat = 0; repeat < 20; repeat++) {
                assertEquals(known, geometry.clearanceKnown(floor(0, 0)));
                assertEquals(known, geometry.clearBody(floor(0, 0)));
            }
            assertEquals(first, reads.get(), "edge expansion must not reread the same captured footprint");
        }
    }
    @Test void cachedWideNeighbourFactsAndAbsenceRemainExactAcrossEvictionDamageAndMaterialization() {
        var raw = PedestrianGeometryRevision.initial().changed(Set.of(new PedestrianGeometryRevision.Region(0, 0),
                new PedestrianGeometryRevision.Region(1, 0)));
        var wide = raw.profiled(UnitNavigationProfile.DONKEY);
        var original = wide.at(0, 0); var absent = wide.at(-20, -20);
        for (int i = 0; i < 300; i++) assertEquals(absent, wide.at(100 + i, -100));
        assertEquals(original, wide.at(0, 0), "eviction only recomputes the same complete neighbour tuple");
        var changed = raw.changed(Set.of(new PedestrianGeometryRevision.Region(-19, -19))).profiled(UnitNavigationProfile.DONKEY);
        assertNotEquals(absent, changed.at(-20, -20), "new knowledge in the footprint cannot inherit cached absence");
        assertEquals(absent, wide.at(-20, -20), "the predecessor stays immutable");
        assertEquals(original, wide.revisions().get(new PedestrianGeometryRevision.Region(0, 0)), "full hash/ingress and lazy reads describe the same facts");
        assertEquals(original, wide.at(0, 0));
    }
    @Test void rebuildingWideFootprintTokensCannotDiscardAnUnchangedAcceptedRouteButRealLocalDamageDoes() {
        var source = PedestrianGeometryRevision.initial().changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)))
                .changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
        var equalProfile = new UnitNavigationProfile(UnitNavigationProfile.DONKEY.widthMicros(),
                UnitNavigationProfile.DONKEY.heightMicros(), 1, 1, UnitNavigationProfile.DONKEY.capabilities());
        assertSame(source.profiled(UnitNavigationProfile.DONKEY), source.profiled(equalProfile),
                "equal declared body envelopes reuse the complete immutable revision");
        var distant = source.changed(Set.of(new PedestrianGeometryRevision.Region(20, 20)));
        var original = new ProfiledPedestrianGeometry(terrain(Set.of(), source, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, ignored -> false);
        var rebuilt = new ProfiledPedestrianGeometry(terrain(Set.of(), distant, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, ignored -> false);
        assertFalse(rebuilt.regionalRevision().orElseThrow().changesSince(original.regionalRevision().orElseThrow())
                .contains(new PedestrianGeometryRevision.Region(0, 0)));
        var start = floor(0, 0); var target = floor(2, 0);
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.query(original, start, target);
            while ((planner.pendingCount() + planner.deferredCount()) > 0) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            long work = planner.workUnits();
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.query(rebuilt, start, target).status());
            assertEquals(work, planner.workUnits(), "unchanged composite evidence must not start the same search again");
            var wall = Set.of(new BlockPosition(2, 65, 0));
            var changed = new ProfiledPedestrianGeometry(terrain(wall,
                    distant.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), UnitNavigationProfileTest::floor),
                    UnitNavigationProfile.DONKEY, wall::contains);
            assertNotEquals(PedestrianRouteResult.Status.FOUND, planner.query(changed, start, target).status());
        }
    }
    @Test void repeatedSweptBodyQueriesReuseOnlyTheirCapturedGeometryAndChangedKnowledgeClosesTheEdge() {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var raw = terrain(Set.of(), PedestrianGeometryRevision.initial(), (x, z) -> {
            reads.incrementAndGet(); return floor(x, z);
        });
        var geometry = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.DONKEY, ignored -> false);
        var from = floor(0, 0); var to = floor(1, 0);
        assertTrue(geometry.canTraverse(from, to)); int first = reads.get();
        for (int repeat = 0; repeat < 20; repeat++) assertTrue(geometry.canTraverse(from, to));
        assertEquals(first, reads.get(), "identical profile volumes must not survey terrain again per graph edge");
        var blocked = Set.of(new BlockPosition(1, 65, 0));
        var changed = raw.regionalRevision().orElseThrow().changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)));
        var next = new ProfiledPedestrianGeometry(terrain(blocked, changed, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, blocked::contains);
        assertFalse(next.canTraverse(from, to), "an old clear volume cannot authorize a changed geometry view");
        assertTrue(geometry.canTraverse(from, to), "retained immutable evidence is not mutated in place");
    }
    private static SurfaceAnchor floor(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
    private static PedestrianRouteGeometry terrain(Set<BlockPosition> obstacles, PedestrianGeometryRevision revision,
                                                  java.util.function.BiFunction<Integer, Integer, SurfaceAnchor> supports) {
        return new PedestrianRouteGeometry() {
            @Override public Object version() { return revision; }
            @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            @Override public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            @Override public SurfaceAnchor supportAt(int x, int z) { return supports.apply(x, z); }
            @Override public boolean supportAvailable(SurfaceAnchor surface) { return !obstacles.contains(surface.support()); }
            @Override public boolean blocked(SurfaceAnchor surface) {
                return !supportAvailable(surface) || obstacles.contains(surface.support().offset(0, 1, 0))
                        || obstacles.contains(surface.support().offset(0, 2, 0));
            }
        };
    }
    @Test void oneBlockDoorIsPassableForResidentButNotPackBodyAndCannotShareItsRouteKey() {
        var walls = new java.util.HashSet<BlockPosition>();
        for (int x : new int[]{-1, 1}) for (int z = -3; z <= 3; z++) for (int y = 65; y <= 66; y++)
            walls.add(new BlockPosition(x, y, z));
        var raw = terrain(walls, PedestrianGeometryRevision.initial(), UnitNavigationProfileTest::floor);
        var resident = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, walls::contains);
        var animal = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.DONKEY, walls::contains);
        assertFalse(resident.blocked(floor(0, 0))); assertTrue(animal.blocked(floor(0, 0)));
        assertNotEquals(resident.version(), animal.version());
        assertEquals(PedestrianRouteResult.Status.FOUND, PedestrianRoutePlanning.calculate(resident, floor(0, -2), floor(0, 2)).status());
        assertNotEquals(PedestrianRouteResult.Status.FOUND, PedestrianRoutePlanning.calculate(animal, floor(0, -2), floor(0, 2)).status());
    }
    @Test void reconstructedEdgesPreserveAnswersAcrossRemoteChangesButObserveLocalAndNeighbourDamage() {
        var revision = new PedestrianGeometryRevision(new Object(), new Object(), new String("baseline"), java.util.Map.of());
        var from = floor(0, 0); var to = floor(1, 0);
        var original = new ProfiledPedestrianGeometry(terrain(Set.of(), revision, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, ignored -> false);
        assertTrue(original.canTraverse(from, to));
        var distant = revision.changed(Set.of(new PedestrianGeometryRevision.Region(1000, 1000)));
        var reconstructed = new ProfiledPedestrianGeometry(terrain(Set.of(), distant, UnitNavigationProfileTest::floor), UnitNavigationProfile.DONKEY, ignored -> false);
        assertTrue(reconstructed.canTraverse(from, to));
        var otherQuery = new PedestrianGeometryRevision(new Object(), revision.geometryScope(), revision.baseline(), java.util.Map.of());
        var sameDeclaredLocalGeometry = new ProfiledPedestrianGeometry(terrain(Set.of(), otherQuery, UnitNavigationProfileTest::floor), UnitNavigationProfile.DONKEY, ignored -> false);
        assertTrue(sameDeclaredLocalGeometry.canTraverse(from, to));
        var wall = Set.of(new BlockPosition(1, 65, 0), new BlockPosition(1, 66, 0));
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)));
        var obstructed = new ProfiledPedestrianGeometry(terrain(wall, changed, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, wall::contains);
        assertFalse(obstructed.canTraverse(from, to));
        assertTrue(original.canTraverse(from, to));
        var foreignEpoch = new ProfiledPedestrianGeometry(terrain(wall, PedestrianGeometryRevision.initial(),
                UnitNavigationProfileTest::floor), UnitNavigationProfile.DONKEY, wall::contains);
        assertFalse(foreignEpoch.canTraverse(from, to));
        var otherBaseline = new PedestrianGeometryRevision(new Object(), revision.geometryScope(), new String("baseline"), java.util.Map.of());
        var resetBaseline = new ProfiledPedestrianGeometry(terrain(wall, otherBaseline, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, wall::contains);
        assertFalse(resetBaseline.canTraverse(from, to), "equal labels cannot replace the exact baseline epoch");
        var cleared = new ProfiledPedestrianGeometry(terrain(Set.of(), changed.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))),
                UnitNavigationProfileTest::floor), UnitNavigationProfile.DONKEY, ignored -> false);
        assertTrue(cleared.canTraverse(from, to), "an old negative result cannot survive local clearance");
        var boundary = PedestrianGeometryRevision.initial(); var leftWall = new java.util.HashSet<BlockPosition>();
        for (int z = -2; z <= 3; z++) for (int y = 65; y <= 66; y++) leftWall.add(new BlockPosition(14, y, z));
        var openBoundary = new ProfiledPedestrianGeometry(terrain(leftWall, boundary, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, leftWall::contains);
        assertTrue(openBoundary.canTraverse(floor(15, 0), floor(15, 1)));
        var bothWalls = new java.util.HashSet<>(leftWall);
        for (int z = -2; z <= 3; z++) for (int y = 65; y <= 66; y++) bothWalls.add(new BlockPosition(16, y, z));
        var changedNeighbour = new ProfiledPedestrianGeometry(terrain(bothWalls,
                boundary.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0))), UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, bothWalls::contains);
        assertFalse(changedNeighbour.canTraverse(floor(15, 0), floor(15, 1)), "wide-body facts include the neighbouring region");
    }

    @Test void wideBodyCanApproachAndStepOntoRoadWithoutMakingAdjacentLowColumnACentredStation() {
        var raw = terrain(Set.of(), PedestrianGeometryRevision.initial(), (x, z) -> SurfaceAnchor.at(x, x >= 1 ? 65 : 64, z));
        var animal = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.DONKEY, ignored -> false);
        assertFalse(animal.blocked(floor(0, 0)), "there is a clear offset body pose before the rise");
        assertFalse(animal.clearStation(floor(0, 0)), "the centred body would intersect the rise");
        assertTrue(animal.canTraverse(floor(0, 0), SurfaceAnchor.at(1, 65, 0)));
        var noStep = new UnitNavigationProfile(1_396_485, 1_500_000, 0, 1, Set.of(TraversalCapability.PEDESTRIAN));
        var dropOnly = new ProfiledPedestrianGeometry(raw, noStep, ignored -> false);
        for (int repeat = 0; repeat < 2; repeat++) {
            assertFalse(dropOnly.canTraverse(floor(0, 0), SurfaceAnchor.at(1, 65, 0)));
            assertTrue(dropOnly.canTraverse(SurfaceAnchor.at(1, 65, 0), floor(0, 0)), "the reverse edge has its own drop policy");
        }
        var wall = Set.of(new BlockPosition(1, 66, 0), new BlockPosition(1, 67, 0));
        var changed = new ProfiledPedestrianGeometry(terrain(wall, PedestrianGeometryRevision.initial(),
                (x, z) -> SurfaceAnchor.at(x, x >= 1 ? 65 : 64, z)), UnitNavigationProfile.DONKEY, wall::contains);
        assertFalse(changed.canTraverse(floor(0, 0), SurfaceAnchor.at(1, 65, 0)), "a newly obstructed geometry cannot reuse an accepted edge");
        assertTrue(animal.canTraverse(floor(0, 0), SurfaceAnchor.at(1, 65, 0)), "the predecessor remains immutable");
    }
    @Test void heightUnknownFootprintAndNeighbourRegionChangesAreNotSilentlyIgnored() {
        var roof = Set.of(new BlockPosition(0, 66, 0));
        var initial = PedestrianGeometryRevision.initial();
        var raw = terrain(roof, initial, UnitNavigationProfileTest::floor);
        var shortBody = new UnitNavigationProfile(600_000, 900_000, 1, 1, Set.of(TraversalCapability.PEDESTRIAN));
        assertFalse(new ProfiledPedestrianGeometry(raw, shortBody, roof::contains).blocked(floor(0, 0)));
        assertTrue(new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, roof::contains).blocked(floor(0, 0)));
        var unknown = terrain(Set.of(), initial, (x, z) -> x == 0 ? floor(x, z) : null);
        assertTrue(new ProfiledPedestrianGeometry(unknown, UnitNavigationProfile.DONKEY, ignored -> false).blocked(floor(0, 0)));
        var prior = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.DONKEY, roof::contains).regionalRevision().orElseThrow();
        var changed = initial.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
        var next = new ProfiledPedestrianGeometry(terrain(roof, changed, UnitNavigationProfileTest::floor),
                UnitNavigationProfile.DONKEY, roof::contains).regionalRevision().orElseThrow();
        assertTrue(next.changesSince(prior).contains(new PedestrianGeometryRevision.Region(0, 0)));
        assertFalse(next.changesSince(prior).contains(new PedestrianGeometryRevision.Region(-1, 0)));
    }
    @Test void canonicalPoseUpdatesPreserveExplicitEnvelopeAndGroupUsesIntersectionOfCapabilities() {
        var location = ActorLocation.standingOn(floor(0, 0), ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY);
        assertEquals(location.navigationProfile(), location.withBody(floor(3, 2).standingBody()).navigationProfile());
        assertEquals(location.navigationProfile(), location.deadAt(location.body()).navigationProfile());
        var group = UnitNavigationProfile.enclosing(java.util.List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.DONKEY));
        assertFalse(group.operatesPassages(), "a companion's capability cannot grant an independently moving member door operation");
        assertTrue(UnitNavigationProfile.enclosing(java.util.List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.VILLAGER)).operatesPassages());
        assertEquals(UnitNavigationProfile.DONKEY.widthMicros(), group.widthMicros());
        assertEquals(UnitNavigationProfile.VILLAGER.heightMicros(), group.heightMicros());
        assertEquals(Set.of(TraversalCapability.PEDESTRIAN), group.capabilities());
        assertThrows(NullPointerException.class, () -> ActorLocation.standingOn(floor(0, 0), ActorKind.RESIDENT, null));
    }
}
