package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationBodyFactsTest {
    private static final UnitNavigationProfile PERSON = UnitNavigationProfile.VILLAGER;
    private static final SurfaceAnchor FLOOR = SurfaceAnchor.at(0, 63, 0);
    private static final class Frozen implements NavigationCollisionView {
        final Map<BlockPosition, Optional<NavigationCell>> cells;
        final AtomicInteger reads = new AtomicInteger();
        final NavigationBodyFacts.Reader facts;
        Frozen(Object epoch, PedestrianGeometryRevision revision, Map<BlockPosition, Optional<NavigationCell>> cells) {
            this.cells = Map.copyOf(cells); facts = new NavigationBodyFacts.Reader(revision, epoch);
        }
        public Optional<NavigationCell> cell(BlockPosition p) {
            reads.incrementAndGet(); return cells.getOrDefault(p, Optional.of(p.y() == 63 ? NavigationCell.SOLID : NavigationCell.AIR));
        }
        public NavigationBodyFacts.Reader bodyFacts() { return facts; }
    }
    @Test void aNeighbourEditInvalidatesTheHaloButRemoteEditsKeepTheCompletedClearance() {
        var epoch = new Object(); var revision = PedestrianGeometryRevision.initial();
        var before = new Frozen(epoch, revision, Map.of());
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR, NavigationBodyGeometry.clearance(before, PERSON, 15.5, 64, 15.5));
        var remote = new Frozen(epoch, revision.changed(Set.of(new PedestrianGeometryRevision.Region(20, 20))), Map.of());
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR, NavigationBodyGeometry.clearance(remote, PERSON, 15.5, 64, 15.5));
        assertEquals(0, remote.reads.get(), "another immutable view may use the same exact local result");
        var protrusion = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(-1,0,0,0,1,1))), true);
        var changed = new Frozen(epoch, revision.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0))),
                Map.of(new BlockPosition(16, 64, 15), Optional.of(protrusion)));
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED, NavigationBodyGeometry.clearance(changed, PERSON, 15.5, 64, 15.5));
        assertTrue(changed.reads.get() > 0, "a halo edit cannot reuse a cached clear volume");
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR, NavigationBodyGeometry.clearance(before, PERSON, 15.5, 64, 15.5));
        var foreign = new Frozen(new Object(), revision, Map.of(new BlockPosition(15,64,15), Optional.of(NavigationCell.SOLID)));
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED, NavigationBodyGeometry.clearance(foreign, PERSON, 15.5, 64, 15.5));
    }
    private static ProfiledPedestrianGeometry profiled(Frozen view) {
        var raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32,-32,64,64); }
            public SurfaceAnchor supportAt(int x,int z) { return SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor p) { return false; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(view); }
        };
        return new ProfiledPedestrianGeometry(raw, PERSON, NavigationObstacleView.indexed(Set.of()));
    }
    @Test void sharedOperatedClearanceCannotMakeAClosedDoorAStationaryPose() {
        var closed = new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.of(NavigationShape.EMPTY));
        var epoch = new Object(); var revision = PedestrianGeometryRevision.initial();
        var cells = Map.of(new BlockPosition(0,64,0), Optional.of(closed));
        var first = profiled(new Frozen(epoch, revision, cells));
        assertFalse(first.blocked(FLOOR), "an operator may transit a known operable door");
        assertFalse(first.clearStation(FLOOR));
        var second = profiled(new Frozen(epoch, revision, cells));
        assertTrue(second.clearanceKnown(FLOOR), "known blocked clearance is still known");
        assertFalse(second.clearStation(FLOOR));
        assertFalse(second.blocked(FLOOR), "the plain answer cannot poison transit after a shared hit");
        var third = profiled(new Frozen(epoch, revision, cells));
        assertFalse(third.blocked(FLOOR));
        assertFalse(third.clearStation(FLOOR), "reversing query order cannot combine passage policies");
    }
    @Test void unknownFactsRemainAvailableToMissingEvidenceAndCustomContactPolicies() {
        var epoch = new Object(); var revision = PedestrianGeometryRevision.initial();
        var frozen = new Frozen(epoch, revision, Map.of(new BlockPosition(0,65,0), Optional.empty()));
        assertFalse(NavigationBodyGeometry.known(frozen, FLOOR, PERSON));
        assertTrue(NavigationBodyGeometry.missing(frozen, FLOOR, PERSON).contains(new BlockPosition(0,65,0)),
                "a shared UNKNOWN cannot bypass the recording wrapper");
        var observed = new Frozen(epoch, revision.changed(Set.of(new PedestrianGeometryRevision.Region(0,0))), Map.of());
        assertTrue(NavigationBodyGeometry.known(observed, FLOOR, PERSON), "new knowledge must unblock a previously unknown volume");
        assertFalse(NavigationBodyGeometry.known(frozen, FLOOR, PERSON), "an observation cannot mutate the old immutable view");
        var clear = new Frozen(new Object(), PedestrianGeometryRevision.initial(), Map.of());
        assertFalse(NavigationBodyGeometry.contacts(clear,FLOOR,PERSON,.5,.5).isEmpty());
        assertTrue(NavigationBodyGeometry.contacts(clear,FLOOR,PERSON,.5,.5,(x,y,z)->NavigationBodyGeometry.Clearance.BLOCKED).isEmpty(),
                "a custom clearance callback must run even after the ordinary query is cached");
    }
    @Test void bodyDimensionsAndUnversionedPhysicalReadsDoNotInheritAnotherAnswer() {
        var frozen = new Frozen(new Object(), PedestrianGeometryRevision.initial(),
                Map.of(new BlockPosition(1,64,0),Optional.of(NavigationCell.SOLID),new BlockPosition(0,66,0),Optional.of(NavigationCell.SOLID)));
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR,NavigationBodyGeometry.clearance(frozen,PERSON,.5,64,.5));
        var wide = new UnitNavigationProfile(2_000_000,1_950_000,1,1,PERSON.capabilities(),true);
        var tall = new UnitNavigationProfile(600_000,3_000_000,1,1,PERSON.capabilities(),true);
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED,NavigationBodyGeometry.clearance(frozen,wide,.5,64,.5));
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED,NavigationBodyGeometry.clearance(frozen,tall,.5,64,.5));
        var blocked = new java.util.concurrent.atomic.AtomicBoolean();
        NavigationCollisionView physical = p -> Optional.of(p.y()==63 || blocked.get() && p.equals(new BlockPosition(0,64,0)) ? NavigationCell.SOLID : NavigationCell.AIR);
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR,NavigationBodyGeometry.clearance(physical,PERSON,.5,64,.5));
        blocked.set(true);
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED,NavigationBodyGeometry.clearance(physical,PERSON,.5,64,.5));
    }
}
