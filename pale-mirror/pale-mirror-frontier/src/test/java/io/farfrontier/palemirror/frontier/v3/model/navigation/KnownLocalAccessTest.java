package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KnownLocalAccessTest {
    @Test void fixedRejectedQueryConsidersQueuedCapacityContactsOnceAndDoesNotRestartItsCompletedWork() {
        var geometry=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(-32,-32,65,65);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor surface){return false;}
        };
        var attempts=new java.util.HashMap<SurfaceAnchor,Integer>();
        var owner=new PedestrianOpportunitySearch(geometry,SurfaceAnchor.at(0,63,0),32,ignored->true,route->{
            attempts.merge(route.getLast(),1,Integer::sum);return false;
        });
        PedestrianOpportunitySearch.Slice result=null;
        for(int turn=0;turn<256;turn++) {
            result=owner.advance();if(result.status()!=PedestrianOpportunitySearch.Status.CONTINUE)break;
        }
        assertNotNull(result);assertEquals(PedestrianOpportunitySearch.Status.CAPACITY,result.status());
        assertTrue(result.result().isEmpty(),"bounded capacity is not proof of an accepted destination");
        assertEquals(4095,attempts.size(),"all retained contacts, including queued contacts at capacity, must be considered");
        assertTrue(attempts.values().stream().allMatch(count->count==1),"unchanged rejection cannot repeatedly consume the worker budget");
        var before=Map.copyOf(attempts);owner.advance();assertEquals(before,attempts);
    }
    @Test void saturatedFrontierStaysBoundedAndRetainsDiscoveredCandidatesWithoutClaimingDisconnection() {
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32,-32,65,65); }
            public SurfaceAnchor supportAt(int x,int z) { return SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var start = geometry.supportAt(0,0);
        var frontier = LocalOpportunitySearch.Frontier.start(start);
        for(int turn=0; turn<8 && !frontier.saturated(); turn++) {
            var slice = LocalOpportunitySearch.advance(geometry,start,32,4096,frontier,ignored->false,ignored->true);
            assertTrue(slice.result().isEmpty()); frontier = slice.frontier();
            assertTrue(frontier.parents().size() <= 4096);
        }
        assertTrue(frontier.saturated(), "a memory-bound unfinished query remains explicitly incomplete");
        assertEquals(frontier.parents().size(), frontier.visited().size(), "queued discovered candidates must survive saturation too");
        var target = frontier.visited().getLast();
        assertEquals(target, LocalOpportunitySearch.advance(geometry,start,32,4096,frontier,target::equals,ignored->true)
                .result().orElseThrow().route().getLast(), "saturation must not become a cached negative destination answer");
    }

    @Test void unfinishedLayeredSearchResumesAfterItsEdgeBudgetAndRechecksCurrentPermissions() {
        var edges = new java.util.concurrent.atomic.AtomicInteger();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63 + Math.floorDiv(x, 8), z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                return new AbstractList<>() {
                    public int size() { return 4; }
                    public SurfaceAnchor get(int at) {
                        edges.incrementAndGet(); return SurfaceAnchor.at(x, supportAt(x,z).y() + 8 * at, z);
                    }
                };
            }
        };
        var start = geometry.supportAt(0,0); var target = geometry.supportAt(16,16);
        assertTrue(KnownLocalAccess.opportunity(geometry, start, 32, target::equals, ignored -> true).isEmpty(),
                "the legal goal is beyond the first slice, not disconnected");
        assertEquals(4096, edges.get());
        Optional<PedestrianRouteReceipt> found = Optional.empty();
        for (int turn = 0; turn < 16 && found.isEmpty(); turn++) {
            int before = edges.get();
            found = KnownLocalAccess.opportunity(geometry, start, 32, target::equals, ignored -> true);
            assertTrue(edges.get() - before <= 4096, "resumption must preserve the per-call edge budget");
        }
        var route = found.orElseThrow().route();
        assertEquals(start, route.getFirst()); assertEquals(target, route.getLast());
        assertTrue(route.stream().map(SurfaceAnchor::y).distinct().count() > 1, "the receipt traverses the ramp");
        for (int i=1; i<route.size(); i++) assertTrue(geometry.canTraverse(route.get(i-1),route.get(i)));
        assertTrue(KnownLocalAccess.opportunity(geometry, start, 32, target::equals, ignored -> false).isEmpty(),
                "a retained positive walking prefix is not the next owner's permission");
        assertEquals(route, KnownLocalAccess.opportunity(geometry, start, 32, target::equals, ignored -> true).orElseThrow().route());
    }

    @Test void unfinishedOwnerCursorSurvivesRealSharedOpportunityEvictionWithoutReplayingItsFirstSlice() {
        var checks = new java.util.concurrent.atomic.AtomicInteger();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds(){ return new WorldBounds(-32,-32,65,65); }
            public SurfaceAnchor supportAt(int x,int z){ return SurfaceAnchor.at(x,63+Math.floorDiv(x,8),z); }
            public boolean blocked(SurfaceAnchor surface){ return false; }
            public List<SurfaceAnchor> surfacesAt(int x,int z){
                return new AbstractList<>() {
                    public int size(){ return 4; }
                    public SurfaceAnchor get(int at){checks.incrementAndGet();return SurfaceAnchor.at(x,supportAt(x,z).y()+8*at,z);}
                };
            }
        };
        var start=geometry.supportAt(0,0);var target=geometry.supportAt(16,16);
        var owner=new PedestrianOpportunitySearch(geometry,start,32,target::equals,ignored->true);
        var slice=owner.advance();
        assertTrue(slice.result().isEmpty());assertEquals(PedestrianOpportunitySearch.Status.CONTINUE,slice.status());
        assertTrue(checks.get()>0 && checks.get()<=512,"one fixed query turn bounds candidate and edge work");
        for(int i=0;i<80;i++) {
            var unrelated=flat(new java.util.concurrent.atomic.AtomicInteger(),Set.of());
            KnownLocalAccess.opportunity(unrelated,SurfaceAnchor.at(2,63,2),8,ignored->false,ignored->true);
        }
        // Preserve the earlier 16*4096 total work allowance while each owner
        // turn now admits only 512 edges. This changes scheduling, not search scope.
        for(int turn=0;turn<16*4096/512&&slice.result().isEmpty();turn++) {
            int before=checks.get();slice=owner.advance();
            assertTrue(checks.get()-before<=512);
        }
        assertEquals(target,slice.result().orElseThrow().route().getLast());
        assertEquals(PedestrianOpportunitySearch.Status.FOUND,slice.status());
        // This cursor owns fixed snapshot inputs, not current movement permission.
        // Current publication is checked by the service owner; the dynamic
        // shared opportunity checks below retain their changed-permission case.
    }

    @Test void exhaustedOpportunityReusesOnlyWalkingFactsWhileRecheckingCurrentAvailabilityAndPermission() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var geometry = flat(calls, Set.of()); var start = SurfaceAnchor.at(2, 63, 2);
        var target = SurfaceAnchor.at(3, 63, 2);
        assertTrue(KnownLocalAccess.opportunity(geometry, start, 8, ignored -> false, ignored -> true).isEmpty());
        int searched = calls.get(); assertTrue(searched > 0 && searched <= 4096);
        assertTrue(KnownLocalAccess.opportunity(geometry, start, 8, target::equals, ignored -> false).isEmpty(),
                "changed owner permission is evaluated even when walking geometry is retained");
        var route = KnownLocalAccess.opportunity(geometry, start, 8, target::equals, ignored -> true).orElseThrow().route();
        assertEquals(List.of(start, target), route, "a formerly unavailable destination may become the current positive opportunity");
        assertEquals(searched, calls.get(), "an exhausted optional scan must not redo the same geometry on every resident review");
    }

    @Test void changedImmutableGeometryCannotReuseThePredecessorsExplorationEvenWithAnEqualVersionLabel() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var start = SurfaceAnchor.at(2, 63, 2); var target = SurfaceAnchor.at(3, 63, 2);
        var open = flat(calls, Set.of());
        assertTrue(KnownLocalAccess.opportunity(open, start, 8, ignored -> false, ignored -> true).isEmpty());
        var blocked = flat(calls, Set.of(target));
        assertEquals(open.version(), blocked.version());
        assertTrue(KnownLocalAccess.opportunity(blocked, start, 8, target::equals, ignored -> true).isEmpty(),
                "a version/hash label is not the complete captured geometry");
        assertEquals(target, KnownLocalAccess.opportunity(open, start, 8, target::equals, ignored -> true).orElseThrow().route().getLast(),
                "a successor's obstruction cannot poison its predecessor's immutable facts");
    }

    private static PedestrianRouteGeometry flat(java.util.concurrent.atomic.AtomicInteger calls, Set<SurfaceAnchor> blocked) {
        return new PedestrianRouteGeometry() {
            public Object version() { return "same-label"; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 8, 8); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return blocked.contains(surface); }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                calls.incrementAndGet(); return !blocked(from) && !blocked(to);
            }
        };
    }

    @Test void distantGoalsDoNotReadGeometryAndAnExhaustedShortcutLeavesCompleteRoutingAvailable() {
        var calls = new int[1];
        var map = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-64, -64, 128, 128); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) { calls[0]++; return true; }
        };
        var start = SurfaceAnchor.at(0, 63, 0);
        assertTrue(KnownLocalAccess.nearest(map, start, Set.of(SurfaceAnchor.at(173, 63, 0)), 16).isEmpty());
        assertEquals(0, calls[0]);
        var nearby = SurfaceAnchor.at(1, 63, 0);
        assertEquals(nearby, KnownLocalAccess.nearest(map, start, Set.of(nearby), 16).orElseThrow().route().getLast());
        calls[0] = 0;
        var farther = SurfaceAnchor.at(16, 63, 16);
        assertTrue(KnownLocalAccess.nearest(map, start, Set.of(farther), 16).isEmpty());
        assertTrue(calls[0] <= 128);
        var complete = PedestrianRoutePlanning.calculate(map, start, farther);
        assertEquals(PedestrianRouteResult.Status.FOUND, complete.status());
        KnownPedestrianNavigation.requireRoute(map, complete.route());
    }
}
