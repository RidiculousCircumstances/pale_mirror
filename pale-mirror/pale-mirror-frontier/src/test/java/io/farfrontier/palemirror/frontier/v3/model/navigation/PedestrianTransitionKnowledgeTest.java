package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianTransitionKnowledgeTest {
    private static final SurfaceAnchor LOW = SurfaceAnchor.at(0,63,0), HIGH = SurfaceAnchor.at(1,64,0);
    private static final BlockPosition SWEEP = new BlockPosition(-1,67,0);
    private static ProfiledPedestrianGeometry step(Optional<NavigationCell> swept) {
        NavigationCollisionView cells = point -> point.equals(SWEEP) ? swept : Optional.of(
                point.equals(LOW.support()) || point.equals(HIGH.support()) ? NavigationCell.SOLID : NavigationCell.AIR);
        return new ProfiledPedestrianGeometry(new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-16,-16,32,32); }
            public SurfaceAnchor supportAt(int x,int z) { return x == 1 ? HIGH : SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public boolean supportColumnKnown(int x,int z) { return true; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(cells); }
        }, UnitNavigationProfile.VILLAGER, point -> false);
    }
    @Test void refusedCachedHopRetainsMissingSweptFactsEvenWhenBothEndpointsAreKnown() {
        var unknown = step(Optional.empty());
        assertTrue(unknown.clearanceKnown(LOW)); assertTrue(unknown.clearanceKnown(HIGH));
        assertFalse(unknown.canTraverse(LOW,HIGH)); assertFalse(unknown.canTraverse(LOW,HIGH));
        var edge = unknown.transitionKnowledge(LOW,HIGH);
        assertEquals(PedestrianTransitionKnowledge.State.UNKNOWN,edge.state()); assertTrue(edge.missing().contains(SWEEP));
        assertEquals(PedestrianTransitionKnowledge.State.OPEN, step(Optional.of(NavigationCell.AIR)).transitionKnowledge(LOW,HIGH).state());
        var protruding = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0,-1,0,2,0,1))),true);
        var blocked = step(Optional.of(protruding));
        assertTrue(blocked.clearanceKnown(LOW)); assertTrue(blocked.clearanceKnown(HIGH));
        assertEquals(PedestrianTransitionKnowledge.State.BLOCKED,blocked.transitionKnowledge(LOW,HIGH).state());
    }

    @Test void aKnownUnusedLedgeCannotEraseMissingFactsFromTheActuallyAllowedSweepOrDeparture() {
        var profile = new UnitNavigationProfile(100_000,1_950_000,1,1,UnitNavigationProfile.VILLAGER.capabilities());
        var ledge = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(.4,0,0,1,1,1),
                new NavigationShape.Box(0,-.5,0,.4,0,1))),true);
        NavigationCollisionView cells = point -> point.equals(SWEEP) ? Optional.empty() : Optional.of(
                point.equals(LOW.support()) ? NavigationCell.SOLID : point.equals(HIGH.support()) ? ledge : NavigationCell.AIR);
        var raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-16,-16,32,32); }
            public SurfaceAnchor supportAt(int x,int z) { return x==1 ? HIGH : SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(cells); }
        };
        var regular = new ProfiledPedestrianGeometry(raw,profile,point->false);
        assertTrue(regular.clearanceKnown(LOW)); assertTrue(regular.clearanceKnown(HIGH));
        assertFalse(regular.canTraverse(LOW,HIGH));
        assertEquals(PedestrianTransitionKnowledge.State.UNKNOWN,regular.transitionKnowledge(LOW,HIGH).state());
        assertTrue(regular.transitionKnowledge(LOW,HIGH).missing().contains(SWEEP));
        var actual = new ObservedDepartureGeometry(regular,profile,new NavigationContact(LOW,.5,64,.5));
        assertFalse(actual.canTraverse(LOW,HIGH));
        assertEquals(PedestrianTransitionKnowledge.State.UNKNOWN,actual.transitionKnowledge(LOW,HIGH).state());
        assertTrue(actual.transitionKnowledge(LOW,HIGH).missing().contains(SWEEP));
        assertEquals(PedestrianTransitionKnowledge.State.BLOCKED,actual.transitionKnowledge(HIGH,LOW).state(),"no reentry even with missing sweep facts");
    }
    @Test void aForbiddenIncomingColumnDoesNotAcquireGeometryInEitherSearchDirection() {
        var reached=SurfaceAnchor.at(0,63,0);var absent=new BlockPosition(1,63,0);
        var geometry=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(0,0,2,1);}
            public SurfaceAnchor supportAt(int x,int z){return x==1?null:reached;}
            public boolean blocked(SurfaceAnchor at){return false;}
            public boolean potentialTransition(SurfaceAnchor from,SurfaceAnchor to){return to.x()!=1&&PedestrianRouteGeometry.super.potentialTransition(from,to);}
            public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor from,int x,int z,boolean reverse){return Set.of(absent);}
        };
        assertTrue(PedestrianTransitionKnowledge.missingColumn(geometry,reached,1,0,false).isEmpty());
        assertEquals(Set.of(absent),PedestrianTransitionKnowledge.missingColumn(geometry,reached,1,0,true),"the same edge in its original incoming direction remains admissible");
    }

    private static PedestrianRouteGeometry gap(PedestrianGeometryRevision revision, boolean observed) {
        var lower = new BlockPosition(1,62,0);
        NavigationCollisionView cells = point -> !observed && point.equals(lower) ? Optional.empty() : Optional.of(
                point.equals(lower) || point.z()==0 && point.y()==63 && point.x()!=1
                        || point.equals(new BlockPosition(1,90,0)) ? NavigationCell.SOLID : NavigationCell.AIR);
        var terrain = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0,0,4,1); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x,int z) { return x==1 ? observed ? SurfaceAnchor.at(x,62,z) : SurfaceAnchor.at(x,90,z) : SurfaceAnchor.at(x,63,z); }
            public List<SurfaceAnchor> surfacesAt(int x,int z) { return x==1 && observed ? List.of(SurfaceAnchor.at(1,62,0),SurfaceAnchor.at(1,90,0)) : List.of(supportAt(x,z)); }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public boolean supportColumnKnown(int x,int z) { return x!=1 || observed; }
            public boolean blockKnown(BlockPosition at) { return cells.cell(at).isPresent(); }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(cells); }
        };
        return new ProfiledPedestrianGeometry(terrain,UnitNavigationProfile.VILLAGER,point->false);
    }
    @Test void theSameRetainedDemandResumesAfterTheMissingLowerSupportArrives() {
        var revision = PedestrianGeometryRevision.initial(); var initial = gap(revision,false);
        var from = SurfaceAnchor.at(0,63,0); var to = SurfaceAnchor.at(3,63,0); var missing = new BlockPosition(1,62,0);
        assertEquals(Set.of(missing),initial.missingColumnGeometry(from,1,0,false),"reference height is already AIR; request the unknown support");
        var request = PedestrianRouteRequest.of(initial,from,to); var demand = PedestrianDemandKey.of(request);
        try(var planner=new CooperativePedestrianPlanner()) {
            planner.retainDemandKeys(Set.of(demand)); planner.query(request,PedestrianPlanningService.ORDINARY);
            PedestrianRouteResult result=null;
            for(int i=0;i<256;i++) { planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK); result=planner.query(request,PedestrianPlanningService.ORDINARY); if(result.status()!=PedestrianRouteResult.Status.PLANNING) break; }
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,result.status()); assertTrue(result.awaitable());
            assertTrue(planner.knowledgeDemands(Set.of(demand)).contains(missing));
            planner.geometryObserved(Set.of(missing));
            var ready=request.readdress(gap(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0,0))),true));
            assertEquals(demand,PedestrianDemandKey.of(ready));
            for (int i = 0; i < 256; i++) {
                planner.query(ready, PedestrianPlanningService.ORDINARY);
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
                result = planner.query(ready, PedestrianPlanningService.ORDINARY);
                if (result.status() == PedestrianRouteResult.Status.FOUND) break;
            }
            assertEquals(PedestrianRouteResult.Status.FOUND,result.status()); assertEquals(to,result.route().getLast());
            planner.discardUnobserved(ready); assertTrue(planner.knowledgeDemands(Set.of(demand)).isEmpty());
        }
    }
}
