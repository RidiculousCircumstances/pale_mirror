package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import java.util.function.BiFunction;
import static org.junit.jupiter.api.Assertions.*;

/** The same production planner/profile/receipt boundary must distinguish vertically stacked routes. */
class LayeredPedestrianNavigationTest {
    @Test void buriedRockDoesNotDisableShortLocalRoutesOrTheProofOfAnIsolatedRaisedGoal() {
        var raised = SurfaceAnchor.at(20, 147, 1);
        var map = geometry(new WorldBounds(0, 0, 48, 3), (x, z) -> {
            var levels = new ArrayList<>(java.util.stream.IntStream.range(0, 144)
                    .mapToObj(y -> SurfaceAnchor.at(x, y, z)).toList());
            if (x == raised.x() && z == raised.z()) levels.add(raised);
            return levels;
        }, Set.of(), UnitNavigationProfile.VILLAGER);
        var start = SurfaceAnchor.at(1, 143, 1);
        var reachable = SurfaceAnchor.at(12, 143, 1);
        var found = finish(map, start, reachable);
        assertEquals(PedestrianRouteResult.Status.FOUND, found.status());
        assertEquals(0, found.regions(), "buried supporting blocks must not force regional expansion for a short open route");
        KnownPedestrianNavigation.requireRoute(map, found.route());
        var isolated = finish(map, start, raised);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, isolated.status());
        assertEquals(0, isolated.regions(), "a fully known isolated goal is proved by the local reverse search");
    }
    @Test void genuinelyExcessiveWalkableStoreysStillRespectTheLayeredGraphBound() {
        var map = geometry(new WorldBounds(0, 0, 48, 1), (x, z) -> java.util.stream.IntStream.rangeClosed(0, PedestrianRegionBuild.MAX_LEVELS)
                .mapToObj(y -> SurfaceAnchor.at(x, y * 3, z)).toList(), Set.of(), UnitNavigationProfile.VILLAGER);
        var request = PedestrianRouteRequest.of(map, SurfaceAnchor.at(1, 0, 0), SurfaceAnchor.at(46, 0, 0), PedestrianRouteExtent.ESTIMATE);
        assertEquals(PedestrianRouteResult.Status.SAFETY_LIMIT,
                finish(new HierarchicalPedestrianSearch(request, new PedestrianRegionCache(), null, null)).status());
    }
    @Test void hostYieldRetainsRegionConstructionAndFairPeerWithoutReportingNoPath() {
        var map = geometry(new WorldBounds(0, 0, 32, 16),
                (x, z) -> List.of(SurfaceAnchor.at(x, 63, z)), Set.of(), UnitNavigationProfile.VILLAGER);
        var start = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(30, 63, 1);
        var peerStart = SurfaceAnchor.at(20, 63, 5); var peerTarget = SurfaceAnchor.at(21, 63, 5);
        try (var planner = new CooperativePedestrianPlanner()) {
            planner.query(map, start, target); planner.query(map, peerStart, peerTarget);
            long previous = planner.workUnits();
            var admitted = new java.util.concurrent.atomic.AtomicInteger();
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2,
                    () -> admitted.incrementAndGet() <= 40);
            assertTrue(planner.workUnits() > previous);
            assertTrue(planner.workUnits() - previous <= 40, "yield must reach the region builder, not just its outer search");
            assertEquals(2, (planner.pendingCount() + planner.deferredCount()));
            for (int turn = 0; (planner.pendingCount() + planner.deferredCount()) > 0 && turn < 1000; turn++)
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(map, start, target).orElseThrow().status());
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(map, peerStart, peerTarget).orElseThrow().status());
            KnownPedestrianNavigation.requireRoute(map, planner.peek(map, start, target).orElseThrow().route());
        }
    }
    private static PedestrianRouteGeometry geometry(WorldBounds bounds,
            BiFunction<Integer, Integer, List<SurfaceAnchor>> levels, Set<BlockPosition> obstacles, UnitNavigationProfile profile) {
        var revision = PedestrianGeometryRevision.initial();
        var raw = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return bounds; }
            public List<SurfaceAnchor> surfacesAt(int x, int z) { return levels.apply(x, z); }
            public SurfaceAnchor supportAt(int x, int z) { var all = surfacesAt(x, z); return all.isEmpty() ? null : all.getLast(); }
            public boolean supportAvailable(SurfaceAnchor surface) { return knowsSupport(surface) && !obstacles.contains(surface.support()); }
            public boolean blocked(SurfaceAnchor surface) { return !supportAvailable(surface); }
        };
        return new ProfiledPedestrianGeometry(raw, profile, obstacles::contains);
    }
    private static PedestrianRouteResult finish(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return finish(new HierarchicalPedestrianSearch(geometry, start, target));
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch search) {
        PedestrianRouteResult result;
        int turns = 0, budget = HierarchicalPedestrianSearch.MIN_SLICE_WORK;
        do {
            long before = search.workUnits(); result = search.advance(budget);
            assertTrue(search.workUnits() - before <= budget, "layer count cannot exceed the common per-turn budget");
            assertTrue(++turns < 1000, "bounded small fixture cannot remain pending forever");
        } while (result.status() == PedestrianRouteResult.Status.PLANNING);
        return result;
    }
    @Test void tunnelAndBridgeCrossChunkBordersIndependentlyWithoutAnInventedVerticalEdge() {
        var map = geometry(new WorldBounds(0, 0, 48, 1),
                (x, z) -> List.of(SurfaceAnchor.at(x, 58, z), SurfaceAnchor.at(x, 63, z)), Set.of(), UnitNavigationProfile.VILLAGER);
        for (int y : new int[]{58, 63}) {
            var start = SurfaceAnchor.at(1, y, 0); var target = SurfaceAnchor.at(46, y, 0);
            var result = finish(map, start, target);
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertTrue(result.route().stream().allMatch(surface -> surface.y() == y));
            KnownPedestrianNavigation.requireRoute(map, result.route());
        }
        assertEquals(PedestrianRouteResult.Status.NO_PATH,
                finish(map, SurfaceAnchor.at(1, 58, 0), SurfaceAnchor.at(1, 63, 0)).status());
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                finish(map, SurfaceAnchor.at(1, 60, 0), SurfaceAnchor.at(46, 63, 0)).status());
    }
    @Test void severalIsolatedTargetsDoNotFloodTheLargeGroundComponent() {
        // The first two points have incoming portals across a region seam,
        // but every directed predecessor remains on the same raised island.
        var isolated = List.of(SurfaceAnchor.at(15, 70, 1), SurfaceAnchor.at(16, 70, 1), SurfaceAnchor.at(35, 70, 1));
        var map = geometry(new WorldBounds(0, 0, 256, 256), (x, z) -> {
            var raised = SurfaceAnchor.at(x, 70, z);
            var ground = SurfaceAnchor.at(x, 63, z);
            return isolated.contains(raised) ? List.of(ground, raised) : List.of(ground);
        }, Set.of(), UnitNavigationProfile.VILLAGER);
        var start = SurfaceAnchor.at(1, 63, 1);
        var request = PedestrianRouteRequest.toAny(map, start, isolated, PedestrianRouteExtent.ACTIVITY_SEGMENT);
        var denied = finish(new HierarchicalPedestrianSearch(request, new PedestrianRegionCache(), null, null));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, denied.status());
        assertTrue(denied.regions() < 24, "isolated goal components should not expand across the whole known plain");

        var reachable = SurfaceAnchor.at(30, 63, 1);
        var mixed = new ArrayList<>(isolated);
        mixed.add(reachable);
        var found = finish(new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(map, start, mixed,
                PedestrianRouteExtent.ACTIVITY_SEGMENT), new PedestrianRegionCache(), null, null));
        assertEquals(PedestrianRouteResult.Status.FOUND, found.status());
        assertEquals(Optional.of(reachable), found.destination());
        KnownPedestrianNavigation.requireRoute(map, found.route());
    }
    @Test void unknownAccessToSeveralContactsRequestsOnlyTheirMissingApproach() {
        var bounds = new WorldBounds(0, 0, 256, 256);
        var start = SurfaceAnchor.at(2, 63, 1);
        var first = SurfaceAnchor.at(15, 70, 1);
        var second = SurfaceAnchor.at(16, 70, 1);
        var missing = new BlockPosition(17, 70, 1);
        var map = geometry(bounds, (x, z) -> {
            if (x == missing.x() && z == missing.z()) return List.of();
            var floor = SurfaceAnchor.at(x, 63, z);
            if (x == first.x() && z == first.z()) return List.of(floor, first);
            if (x == second.x() && z == second.z()) return List.of(floor, second);
            return List.of(floor);
        }, Set.of(), UnitNavigationProfile.VILLAGER);
        var request = PedestrianRouteRequest.toAny(map, start, List.of(first, second), PedestrianRouteExtent.ESTIMATE);
        var waiting = finish(new HierarchicalPedestrianSearch(request, new PedestrianRegionCache(), null, null));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, waiting.status());
        assertTrue(waiting.missingGeometry().contains(missing));
        assertTrue(waiting.regions() < 24, "an unsurveyed warehouse entrance must not flood the ground component");

        var reachable = SurfaceAnchor.at(35, 63, 1);
        var alternative = PedestrianRouteRequest.toAny(map, start,
                List.of(first, second, reachable), PedestrianRouteExtent.ESTIMATE);
        var ready = finish(new HierarchicalPedestrianSearch(alternative, new PedestrianRegionCache(), null, null));
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, ready.status());
        assertEquals(reachable, ready.estimate().orElseThrow().destination());
    }
    @Test void shortCombatManeuversUseRealStairRoutesAndRejectTheDamagedConnection(){
        var origin=SurfaceAnchor.at(0,58,0);var enemy=SurfaceAnchor.at(5,63,0);
        var execution=new ActorExecutionId(new SubjectId("resident:test"),ActorActivityKind.GUARD,new SubjectId("guard:test"),1);
        var target=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(1,2),"minecraft:overworld");
        var order=new CombatOrder(execution,1,new SubjectId("item:sword"),
                new CombatPartyId(new SubjectId("party:test")),new CombatEnvelope(target,CombatEnvelope.Kind.AREA_DEFENCE,origin,32),enemy,1,100,origin,UnitNavigationProfile.VILLAGER,Optional.empty(),
                new CombatStyle(new CombatStyleId("test:mechanics"),"Mechanics",2200000,1,1,1,0,1,0,0,0),combatProfile(),
                        new io.farfrontier.palemirror.frontier.v3.model.combat.CombatUse.Melee(io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE,CombatSkillId.SWORD,java.util.EnumSet.allOf(MeleeAttack.class),
                        MeleeAttack.BASIC_CUT));
        var landing=SurfaceAnchor.at(2,60,0);
        var ranked=MeleeManeuvers.rank(order,MeleeManeuver.Kind.BURST,List.of(landing),ManeuverRules.initial());assertEquals(List.of(landing),ranked);
        BiFunction<Integer,Integer,List<SurfaceAnchor>> levels=(x,z)->List.of(SurfaceAnchor.at(x,58+x,z));
        var map=geometry(new WorldBounds(0,0,6,1),levels,Set.of(),UnitNavigationProfile.VILLAGER);
        assertEquals(PedestrianRouteResult.Status.FOUND,finish(map,origin,ranked.getFirst()).status());
        var damaged=geometry(new WorldBounds(0,0,6,1),levels,Set.of(new BlockPosition(1,59,0)),UnitNavigationProfile.VILLAGER);
        assertEquals(PedestrianRouteResult.Status.NO_PATH,finish(damaged,origin,landing).status());
        assertTrue(MeleeManeuvers.rank(order,MeleeManeuver.Kind.BURST,List.of(SurfaceAnchor.at(2,66,0)),ManeuverRules.initial()).isEmpty());
    }
    @Test void onlyRealAscendingSurfacesConnectLevelsAndADamagedStepClosesTheConnection() {
        BiFunction<Integer, Integer, List<SurfaceAnchor>> stairs = (x, z) -> List.of(SurfaceAnchor.at(x, 58 + x, z));
        var bounds = new WorldBounds(0, 0, 6, 1);
        var start = SurfaceAnchor.at(0, 58, 0); var target = SurfaceAnchor.at(5, 63, 0);
        var map = geometry(bounds, stairs, Set.of(), UnitNavigationProfile.VILLAGER);
        var route = finish(map, start, target).route(); assertEquals(6, route.size());
        KnownPedestrianNavigation.requireRoute(map, route);
        var damaged = geometry(bounds, stairs, Set.of(new BlockPosition(3, 62, 0)), UnitNavigationProfile.VILLAGER);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(damaged, start, target).status());
        assertThrows(IllegalArgumentException.class, () -> KnownPedestrianNavigation.requireRoute(damaged, route));
    }
    @Test void upperSupportIsACeilingOnlyWhereItIntersectsTheDeclaredBody() {
        var bounds = new WorldBounds(0, 0, 32, 1);
        BiFunction<Integer, Integer, List<SurfaceAnchor>> lowRoof = (x, z) -> List.of(SurfaceAnchor.at(x, 58, z), SurfaceAnchor.at(x, 60, z));
        var start = SurfaceAnchor.at(1, 58, 0); var target = SurfaceAnchor.at(30, 58, 0);
        var shortBody = new UnitNavigationProfile(600_000, 900_000, 1, 1, Set.of(TraversalCapability.PEDESTRIAN));
        assertEquals(PedestrianRouteResult.Status.FOUND, finish(geometry(bounds, lowRoof, Set.of(), shortBody), start, target).status());
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(geometry(bounds, lowRoof, Set.of(), UnitNavigationProfile.VILLAGER), start, target).status());
    }
    @Test void asymmetricDropDoesNotTurnAOneWayEdgeIntoATwoWayComponent() {
        var profile = new UnitNavigationProfile(600_000, 1_950_000, 0, 1, Set.of(TraversalCapability.PEDESTRIAN));
        var map = geometry(new WorldBounds(0, 0, 2, 1), (x, z) -> List.of(SurfaceAnchor.at(x, x == 0 ? 64 : 63, z)), Set.of(), profile);
        var high = SurfaceAnchor.at(0, 64, 0); var low = SurfaceAnchor.at(1, 63, 0);
        assertEquals(PedestrianRouteResult.Status.FOUND, finish(map, high, low).status());
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(map, low, high).status());
        assertEquals(PedestrianRouteResult.Status.ESTIMATED, finish(new HierarchicalPedestrianSearch(map, high, low,
                new PedestrianRegionCache(), null, PedestrianRouteExtent.ESTIMATE)).status());
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(new HierarchicalPedestrianSearch(map, low, high,
                new PedestrianRegionCache(), null, PedestrianRouteExtent.ESTIMATE)).status(),
                "regional pruning must retain directed links between distinct mutual components");
    }
    @Test void unavailableHistoricalBirthAllowsClearLocalPlacementButNeverWalking() {
        var map = geometry(new WorldBounds(0, 0, 4, 1), (x, z) -> List.of(SurfaceAnchor.at(x, 63, z)),
                Set.of(new BlockPosition(0, 64, 0)), UnitNavigationProfile.VILLAGER);
        var retained = SurfaceAnchor.at(0, 63, 0); var adjacent = SurfaceAnchor.at(1, 63, 0);
        assertTrue(map.canProjectPlacement(retained, adjacent));
        assertFalse(map.canTraverse(retained, adjacent));
        assertFalse(map.canProjectPlacement(retained, SurfaceAnchor.at(3, 63, 0)));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(map, retained, adjacent).status());
    }
    @Test void denseLayeredConstructionYieldsWithoutBlockingAFairPeer() {
        var dense = geometry(new WorldBounds(0, 0, 16, 16), (x, z) -> {
            var levels = new ArrayList<SurfaceAnchor>();
            for (int y = 0; y < 16; y++) levels.add(SurfaceAnchor.at(x, 3 * y, z));
            return List.copyOf(levels);
        }, Set.of(), UnitNavigationProfile.VILLAGER);
        var flat = geometry(new WorldBounds(0, 0, 16, 16), (x, z) -> List.of(SurfaceAnchor.at(x, 63, z)), Set.of(), UnitNavigationProfile.VILLAGER);
        try (var planner = new CooperativePedestrianPlanner()) {
            var denseStart = SurfaceAnchor.at(1, 0, 1); var denseEnd = SurfaceAnchor.at(14, 0, 14);
            var flatStart = SurfaceAnchor.at(1, 63, 1); var flatEnd = SurfaceAnchor.at(2, 63, 1);
            planner.query(dense, denseStart, denseEnd); planner.query(flat, flatStart, flatEnd);
            int budget = HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2;
            for (int turn = 0; turn < 4; turn++) {
                long before = planner.workUnits(); planner.advance(budget); assertTrue(planner.workUnits() - before <= budget);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(flat, flatStart, flatEnd).orElseThrow().status());
            // A positive local proof may now avoid surveying unrelated levels;
            // faster completion is valid, not an obligation to remain pending.
            for (int turn = 0; (planner.pendingCount() + planner.deferredCount()) > 0 && turn < 1000; turn++) planner.advance(budget);
            assertEquals(PedestrianRouteResult.Status.FOUND, planner.peek(dense, denseStart, denseEnd).orElseThrow().status());
            KnownPedestrianNavigation.requireRoute(dense, planner.peek(dense, denseStart, denseEnd).orElseThrow().route());
        }
    }
    private static CombatProfile combatProfile(){
        var attributes=new CombatAttributes(50,50,50,50,50);
        return new CombatProfile(attributes,java.util.Map.of(
            CombatSkillId.SWORD,100,
            CombatSkillId.EVASION,100,
            CombatSkillId.WEAPON_DEFENCE,100));
    }
}
