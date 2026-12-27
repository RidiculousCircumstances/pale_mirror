package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianVerticalSettlementTest {
    private final SurfaceAnchor floor = SurfaceAnchor.at(0, 63, 0);
    private final BodyPosition airborne = new BodyPosition(0, 65, 0);
    private PedestrianRouteGeometry geometry(Map<BlockPosition, Optional<NavigationCell>> edits, boolean upperFloor) { return geometry(edits, upperFloor, Set.of()); }
    private PedestrianRouteGeometry geometry(Map<BlockPosition, Optional<NavigationCell>> edits, boolean upperFloor, Set<SurfaceAnchor> furniture) {
        return new PedestrianRouteGeometry() {
            @Override public WorldBounds bounds() { return new WorldBounds(-16, -16, 32, 32); }
            @Override public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            @Override public List<SurfaceAnchor> surfacesAt(int x, int z) {
                return upperFloor ? List.of(supportAt(x,z), SurfaceAnchor.at(x,64,z)) : List.of(supportAt(x,z));
            }
            @Override public boolean blocked(SurfaceAnchor surface) { return false; }
            @Override public boolean supportExcluded(SurfaceAnchor surface) { return furniture.contains(surface); }
            @Override public boolean clearStation(SurfaceAnchor surface) {
                return knowsSupport(surface) && !NavigationBodyGeometry.contacts(collisions().orElseThrow(),
                        surface, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty();
            }
            @Override public Optional<NavigationCollisionView> collisions() {
                return Optional.of(position -> edits.getOrDefault(position,
                        Optional.of(position.y() == 63 ? NavigationCell.SOLID : NavigationCell.AIR)));
            }
        };
    }
    @Test void settlesAirbornePoseWithoutInventingSupportOrCrossingColumns() {
        var geometry = geometry(Map.of(), false);
        assertEquals(Optional.of(floor), PedestrianVerticalSettlement.confirmed(airborne, geometry, UnitNavigationProfile.VILLAGER));
        assertFalse(geometry.knowsSupport(airborne.supportingSurface()));
        assertEquals(Optional.of(floor), PedestrianVerticalSettlement.confirmed(new BodyPosition(0,66,0), geometry, UnitNavigationProfile.VILLAGER),
                "gravity is not limited by the step a resident would willingly walk down");
        assertTrue(PedestrianVerticalSettlement.confirmed(new BodyPosition(0,68,0), geometry, UnitNavigationProfile.VILLAGER).isEmpty(),
                "a harmful fall is not a silent settling");
    }
    private ActorLocation inTheAir(double x, double y, double z) {
        return new ActorLocation(airborne, ActorCondition.HEALTHY, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER)
                .withColdTransit(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(x, y, z));
    }
    @Test void bodyCaughtAtTheTopOfAJumpLandsUnderItself() {
        var geometry = geometry(Map.of(), false);
        assertEquals(Optional.of(new NavigationContact(floor, .3, 64, .7)),
                PedestrianVerticalSettlement.spatialContact(inTheAir(.3, 65.2522, .7), geometry));
        assertTrue(PedestrianVerticalSettlement.spatialContact(inTheAir(.3, 67.01, .7), geometry).isEmpty(), "a harmful fall stays physical");
        assertTrue(PedestrianVerticalSettlement.spatialContact(inTheAir(.3, 65.2522, .7),
                geometry(Map.of(new BlockPosition(0, 64, 0), Optional.empty()), false)).isEmpty(), "an unknown block below is not empty space");
    }
    @Test void bodyCaughtOverAnEdgeLandsOnTheEdge() {
        // The centre has left the raised block at x=0, but the footprint still overlaps it.
        var raised = SurfaceAnchor.at(0, 64, 0);
        var geometry = geometry(Map.of(raised.support(), Optional.of(NavigationCell.SOLID)), true);
        var landed = PedestrianVerticalSettlement.spatialContact(inTheAir(1.2, 65.9, .5), geometry).orElseThrow();
        assertEquals(new NavigationContact(raised, 1.2, 65, .5), landed);
        assertEquals(landed, inTheAir(1.2, 65.9, .5).withColdContact(landed).contact());
    }
    @Test void bodyLeftOnABedStepsOffBesideItButNotThroughAWall() {
        var mattress = Optional.of(new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .5625, 1))), true));
        var head = SurfaceAnchor.at(0, 64, 0); var foot = SurfaceAnchor.at(0, 64, 1); var edits = new HashMap<BlockPosition, Optional<NavigationCell>>();
        edits.put(head.support(), mattress); edits.put(foot.support(), mattress);
        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 1; z++) for (int y = 64; y <= 66; y++) if (x < 0 || z < 0) edits.put(new BlockPosition(x, y, z), Optional.of(NavigationCell.SOLID));
        var onTheBed = new ActorLocation(new BodyPosition(0, 64, 0), ActorCondition.HEALTHY, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER)
                .withColdTransit(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(.5, 64.6875, .5));
        var beside = PedestrianVerticalSettlement.spatialContact(onTheBed, geometry(edits, true, Set.of(head, foot))).orElseThrow();
        assertEquals(new NavigationContact(SurfaceAnchor.at(1, 63, 0), 1.5, 64, .5), beside, "the only free side of the bed");
        assertEquals(beside, onTheBed.withColdContact(beside).contact());
        for (int z = -1; z <= 1; z++) for (int y = 64; y <= 66; y++) edits.put(new BlockPosition(1, y, z), Optional.of(NavigationCell.SOLID));
        assertTrue(PedestrianVerticalSettlement.spatialContact(onTheBed, geometry(edits, true, Set.of(head, foot))).isEmpty(), "walled in on every side");
    }
    @Test void onlyASupersededPhysicalContactCanSettleToTheKnownFloorBelow() {
        var id = new ActorBodyId(new SubjectId("resident:settling"), 1);
        var contact = new NavigationContact(airborne.supportingSurface(), .5, airborne.y(), .5);
        var location = new ActorLocation(airborne, ActorCondition.HEALTHY, ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER, Optional.of(new ActorDeparturePose(id, contact)));
        assertEquals(Optional.of(floor), PedestrianVerticalSettlement.confirmed(location, geometry(Map.of(), false)));
        assertTrue(PedestrianVerticalSettlement.confirmed(location,
                geometry(Map.of(airborne.supportingSurface().support(), Optional.of(NavigationCell.SOLID)), true)).isEmpty());
    }
    @Test void neverSettlesThroughKnownFloorUnknownBlocksFluidsOrObstructions() {
        assertTrue(PedestrianVerticalSettlement.confirmed(airborne, geometry(Map.of(),true), UnitNavigationProfile.VILLAGER).isEmpty());
        for (var cell : List.of(Optional.<NavigationCell>empty(), Optional.of(NavigationCell.SOLID),
                Optional.of(new NavigationCell(NavigationShape.EMPTY,false)))) {
            assertTrue(PedestrianVerticalSettlement.confirmed(airborne,
                    geometry(Map.of(new BlockPosition(0,64,0),cell),false), UnitNavigationProfile.VILLAGER).isEmpty());
        }
    }
    @Test void refinesPartialContactInsideTheRetainedSpatialCellWithoutCrossingItsCeiling() {
        var pose = floor.standingBody();
        var partial = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0,0,0,1,.625,1))), true);
        var support = SurfaceAnchor.at(pose.x(), pose.y(), pose.z());
        var view = geometry(Map.of(support.support(), Optional.of(partial)), true);
        assertFalse(view.clearStation(floor), "the old integer feet point intersects the partial block");
        assertEquals(Optional.of(support), PedestrianVerticalSettlement.confirmed(pose, view, UnitNavigationProfile.VILLAGER));
        for (var replacement : List.of(Optional.<NavigationCell>empty(), Optional.of(NavigationCell.SOLID),
                Optional.of(new NavigationCell(partial.shape(), false)))) {
            assertTrue(PedestrianVerticalSettlement.confirmed(pose,
                    geometry(Map.of(support.support(), replacement), true), UnitNavigationProfile.VILLAGER).isEmpty(),
                    "unknown, full-height or wet cells cannot acquire an upward placement");
        }
        assertTrue(PedestrianVerticalSettlement.confirmed(pose, geometry(Map.of(support.support(), Optional.of(partial),
                new BlockPosition(pose.x(),pose.y()+1,pose.z()), Optional.of(NavigationCell.SOLID)), true), UnitNavigationProfile.VILLAGER).isEmpty());
        var noStep = new UnitNavigationProfile(600_000,1_950_000,0,1,UnitNavigationProfile.VILLAGER.capabilities());
        assertTrue(PedestrianVerticalSettlement.confirmed(pose,view,noStep).isEmpty());
        var broad = new UnitNavigationProfile(1_300_000,1_950_000,1,1,UnitNavigationProfile.VILLAGER.capabilities());
        var narrow = geometry(Map.of(support.support(), Optional.of(partial),
                new BlockPosition(1,pose.y(),0), Optional.of(NavigationCell.SOLID)), true);
        assertTrue(PedestrianVerticalSettlement.confirmed(pose,narrow,broad).isEmpty(), "the actual declared footprint still needs clearance");
    }
}
