package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRegionalReachabilityTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(193, 63, 200), GOAL = SurfaceAnchor.at(114, 63, 200);
    private static PedestrianRouteGeometry ring(PedestrianGeometryRevision revision, int west, boolean open, boolean missing, boolean outwardOnly) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 400, 400); }
            public SurfaceAnchor supportAt(int x, int z) {
                return missing && (x == west && z == 200 || x == 320 && z == 200) ? null : SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor at) {
                if ((open || missing) && at.x() == west && at.z() == 200) return false;
                return ((at.x() == west || at.x() == 140) && at.z() >= 170 && at.z() <= 230)
                        || ((at.z() == 170 || at.z() == 230) && at.x() >= west && at.x() <= 140);
            }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                // Only leave the ring. west=90 exercises intra-region directed
                // components; west=95 exercises a directed regional seam too.
                if (outwardOnly && from.z() == 200 && to.z() == 200 && from.x() <= west && to.x() > west) return false;
                return PedestrianRouteGeometry.super.canTraverse(from, to);
            }
        };
    }
    private static PedestrianRouteResult finish(HierarchicalPedestrianSearch search) {
        PedestrianRouteResult result = null;
        for (int i = 0; i < 20_000; i++) {
            long before = search.workUnits();
            result = search.advance(257);
            assertTrue(search.workUnits() - before <= 257, "both fronts and reconstruction must yield under the same slice");
            if (result.status() != PedestrianRouteResult.Status.PLANNING) return result;
        }
        fail("eligible search must finish rather than repeatedly restart a frontier"); return result;
    }
    private static void requireRoute(PedestrianRouteGeometry geometry, PedestrianRouteResult result, SurfaceAnchor start, SurfaceAnchor target) {
        assertEquals(PedestrianRouteResult.Status.FOUND, result.status(), result::reason);
        assertEquals(start, result.route().getFirst()); assertEquals(target, result.route().getLast());
        for (int i = 1; i < result.route().size(); i++) assertTrue(geometry.canTraverse(result.route().get(i - 1), result.route().get(i)),
                "every returned edge must be legal in its original direction");
    }
    @Test void aLargeClosedGoalDoesNotFloodTheExteriorAndTheProofIsSharedUntilAPassageChanges() {
        var revision = PedestrianGeometryRevision.initial(); var cache = new PedestrianRegionCache();
        var closed = ring(revision, 90, false, false, false);
        var first = finish(new HierarchicalPedestrianSearch(closed, START, GOAL, cache));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, first.status());
        assertTrue(first.regions() < 100, "a 79-block query into a finite ring must not survey the 625-region exterior");
        assertTrue(first.workUnits() < 1_000_000, "the old one-sided search spent over 4.5 million work units");
        var otherScope = new PedestrianGeometryRevision(new Object(), revision.geometryScope(), revision.baseline(), revision.revisions());
        var shared = finish(new HierarchicalPedestrianSearch(ring(otherScope, 90, false, false, false), START.offset(1, 0, 0), GOAL.offset(1, 0, 0), cache));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, shared.status());
        assertEquals("SHARED_REGIONAL_CLOSURE", shared.reason());
        assertTrue(shared.workUnits() < 100, "different contacts and owners must reuse the confirmed closure");
        var openedRevision = otherScope.changed(Set.of(new PedestrianGeometryRevision.Region(5, 12)));
        var open = ring(openedRevision, 90, true, false, false);
        requireRoute(open, finish(new HierarchicalPedestrianSearch(open, START, GOAL, cache)), START, GOAL);
    }
    @Test void unknownBuriedSupportsCannotPreventASurfaceClosureOrRequestUndergroundFacts() {
        var known = ring(PedestrianGeometryRevision.initial(),90,false,false,false); var cache=new PedestrianRegionCache();
        var buried = new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() { return known.regionalRevision(); }
            public WorldBounds bounds() { return known.bounds(); }
            public SurfaceAnchor supportAt(int x,int z) { return known.supportAt(x,z); }
            public List<SurfaceAnchor> surfacesAt(int x,int z) { return List.of(SurfaceAnchor.at(x,-20,z),known.supportAt(x,z)); }
            public boolean blocked(SurfaceAnchor at) { return at.y()<0 || known.blocked(at); }
            public boolean clearanceKnown(SurfaceAnchor at) { return at.y()>=0; }
        };
        var result=finish(new HierarchicalPedestrianSearch(buried,START,GOAL,cache));
        assertEquals(PedestrianRouteResult.Status.NO_PATH,result.status()); assertTrue(result.missingGeometry().isEmpty());
        var repeated=finish(new HierarchicalPedestrianSearch(buried,START.offset(1,0,0),GOAL.offset(1,0,0),cache));
        assertEquals("SHARED_REGIONAL_CLOSURE",repeated.reason());
    }
    @Test void aFarEntranceRemainsReachableAndDirectedGatesAreNotReversed() {
        for (int west : List.of(90, 95)) {
            var open = ring(PedestrianGeometryRevision.initial(), west, true, false, false);
            var detour = finish(new HierarchicalPedestrianSearch(open, START, GOAL));
            requireRoute(open, detour, START, GOAL);
            assertTrue(detour.route().stream().anyMatch(point -> point.x() == west && point.z() == 200));
            var directed = ring(PedestrianGeometryRevision.initial(), west, true, false, true);
            var cache = new PedestrianRegionCache();
            var inward = finish(new HierarchicalPedestrianSearch(directed, START, GOAL, cache));
            assertEquals(PedestrianRouteResult.Status.NO_PATH, inward.status(), "an outward-only gate cannot admit an entering route");
            requireRoute(directed, finish(new HierarchicalPedestrianSearch(directed, GOAL, START, cache)), GOAL, START);
        }
    }
    @Test void aKnownGoalClosureSurvivesUnknownGeometryOnTheOtherFront() {
        var closed = ring(PedestrianGeometryRevision.initial(), 90, false, false, false);
        var unknownOutside = new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() { return closed.regionalRevision(); }
            public WorldBounds bounds() { return closed.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return x >= 180 && x < 192 ? null : closed.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor at) { return closed.blocked(at); }
        };
        var cache = new PedestrianRegionCache();
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(new HierarchicalPedestrianSearch(closed, START, GOAL, cache)).status());
        var search = new HierarchicalPedestrianSearch(unknownOutside, START, GOAL, cache);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, finish(search).status());
        assertTrue(search.progress().regions() < 100);
    }
    @Test void anUnknownGateOrAnAdditionalUnknownTargetCannotBecomeAClosedProof() {
        var revision = PedestrianGeometryRevision.initial(); var cache = new PedestrianRegionCache();
        var missing = ring(revision, 90, false, true, false);
        var blocked = finish(new HierarchicalPedestrianSearch(missing, START, GOAL, cache));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, blocked.status());
        assertFalse(blocked.missingGeometry().isEmpty());
        var unknownGoal = SurfaceAnchor.at(320, 63, 200);
        var closed = ring(PedestrianGeometryRevision.initial(), 90, false, false, false);
        var onlyUnknownGoal = new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() { return closed.regionalRevision(); }
            public WorldBounds bounds() { return closed.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return x == unknownGoal.x() && z == unknownGoal.z() ? null : closed.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor at) { return closed.blocked(at); }
        };
        var request = PedestrianRouteRequest.toAny(onlyUnknownGoal, START, List.of(GOAL, unknownGoal));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                finish(new HierarchicalPedestrianSearch(request, new PedestrianRegionCache(), null, null)).status(),
                "closing the known target basin does not decide reachability of an unobserved target");
        var known = ring(revision.changed(Set.of(new PedestrianGeometryRevision.Region(5, 12), new PedestrianGeometryRevision.Region(20, 12))), 90, true, false, false);
        requireRoute(known, finish(new HierarchicalPedestrianSearch(known, START, GOAL, cache)), START, GOAL);
    }
}
