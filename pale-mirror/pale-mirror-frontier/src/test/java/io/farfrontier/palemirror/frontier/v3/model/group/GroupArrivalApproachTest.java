package io.farfrontier.palemirror.frontier.v3.model.group;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroupArrivalApproachTest {
    private record Versioned(PedestrianRouteGeometry source, PedestrianGeometryRevision revision) implements PedestrianRouteGeometry {
        public WorldBounds bounds() { return source.bounds(); }
        public Object version() { return revision; }
        public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
        public SurfaceAnchor supportAt(int x, int z) { return source.supportAt(x, z); }
        public boolean supportColumnKnown(int x, int z) { return source.supportColumnKnown(x, z); }
        public boolean blocked(SurfaceAnchor at) { return source.blocked(at); }
        public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) { return source.canTraverse(from, to); }
    }
    @Test void localApproachRetainsRemoteProgressButCannotReuseAChangedEntrance() {
        var revision = PedestrianGeometryRevision.initial("test:arrival-area");
        var area = new WorldBounds(-1, -1, 13, 3); var from = SurfaceAnchor.at(0, 64, 0); var target = SurfaceAnchor.at(10, 64, 0);
        var before = new BoundedPedestrianGeometry(new Versioned(incoming(false), revision), area);
        assertEquals(target, KnownPedestrianNavigation.plannedToAny(PedestrianRouteRequest.of(before, from, target)).getLast());
        var remote = revision.changed(Set.of(new PedestrianGeometryRevision.Region(100, 100)));
        var afterRemote = new BoundedPedestrianGeometry(new Versioned(incoming(false), remote), area);
        assertEquals(before.version(), afterRemote.version(), "a foreign field mutation cannot discard a local route's preparation");
        var entrance = remote.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)));
        var blocked = new BoundedPedestrianGeometry(new Versioned(incoming(true), entrance), area);
        assertNotEquals(afterRemote.version(), blocked.version());
        var failure = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> KnownPedestrianNavigation.plannedToAny(PedestrianRouteRequest.of(blocked, from, target)));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, failure.status(), "a ready local route cannot survive an actual entrance obstruction");
        assertNotEquals(before.regionalRevision().orElseThrow().scope(), revision.scope(), "bounded topology must not contaminate full-world caches");
    }
    private static PedestrianRouteGeometry incoming(boolean obstruction) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-2, -2, 16, 5); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) {
                return at.z() != 0 || at.x() < 0 || at.x() > 10 || obstruction && at.x() == 5;
            }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                return !blocked(from) && !blocked(to) && to.x() == from.x() + 1;
            }
        };
    }
    @Test void wideLowCarrierCanUseItsPortWhileTheTallGuideWaitsOutside() {
        var mission = new SubjectId("transport:low-port");
        var carrier = new UnitGroup.Member(new SubjectId("actor:pack/test"), UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, mission);
        var guide = new UnitGroup.Member(new SubjectId("resident:test"), UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, mission);
        var members = List.of(carrier, guide);
        var outside = SurfaceAnchor.at(0, 64, 0); var port = SurfaceAnchor.at(10, 64, 0);
        var pack = lowPort(UnitNavigationProfile.DONKEY); var person = lowPort(UnitNavigationProfile.VILLAGER);
        var composite = lowPort(UnitNavigationProfile.enclosing(List.of(UnitNavigationProfile.DONKEY, UnitNavigationProfile.VILLAGER)));
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> GroupFormation.atApproach(members, outside, port, composite, 3));
        assertEquals(port, GroupFormation.terminalRoute(outside, port, pack).getLast());
        var stations = GroupFormation.atStaging(members, outside, member -> member.equals(carrier) ? pack : person, 2,
                (member, point) -> point.x() != 2);
        assertEquals(2, new HashSet<>(stations.values()).size());
        assertNotEquals(port, stations.get(carrier.actorId()));
        assertTrue(pack.clearStation(stations.get(carrier.actorId())));
        assertTrue(person.clearStation(stations.get(guide.actorId())));
        assertEquals(3, stations.get(guide.actorId()).x(), "the first clear separated point is a service throat, not public parking");
        assertEquals(1, GroupFormation.atStaging(List.of(carrier), outside, member -> pack, 2,
                (member, point) -> point.x() > 0).get(carrier.actorId()).x(), "the seed itself must obey the public-space rule");
        assertEquals(stations.get(guide.actorId()), KnownPedestrianNavigation.plannedToAny(
                PedestrianRouteRequest.of(person, outside, stations.get(guide.actorId()))).getLast());
    }
    private static PedestrianRouteGeometry lowPort(UnitNavigationProfile profile) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-2, -2, 16, 5); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 64, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public boolean blocked(SurfaceAnchor at) {
                return at.z() != 0 || at.x() < 0 || at.x() > 10 || at.x() >= 4 && profile.height() > 1.5;
            }
            public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                return !blocked(from) && !blocked(to) && to.x() == from.x() + 1;
            }
        };
    }
    @Test void arrivalUsesIncomingAccessWithoutReversingOrInventingTraversal() {
        var mission = new SubjectId("transport:directed-arrival");
        var carrier = new UnitGroup.Member(new SubjectId("actor:pack/test"), UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, mission);
        var guide = new UnitGroup.Member(new SubjectId("resident:test"), UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, mission);
        var members = List.of(carrier, guide); var outside = SurfaceAnchor.at(0, 64, 0); var target = SurfaceAnchor.at(10, 64, 0);
        var geometry = incoming(false);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> GroupFormation.stations(members, List.of(target), 0, geometry, 3),
                "outward search at a one-way arrival cannot establish incoming waiting space");
        var stations = GroupFormation.atApproach(members, outside, target, geometry, 3);
        assertEquals(target, stations.get(carrier.actorId()));
        assertNotEquals(target, stations.get(guide.actorId()));
        assertTrue(stations.values().stream().allMatch(geometry::clearStation));
        for (var station : stations.values())
            assertEquals(station, KnownPedestrianNavigation.plannedToAny(PedestrianRouteRequest.of(geometry, outside, station)).getLast(),
                    "every member must retain a real incoming approach");
        var blocked = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> GroupFormation.atApproach(members, outside, target, incoming(true), 3));
        assertEquals(PedestrianRouteResult.Status.NO_PATH, blocked.status(), "forecast arrival cannot bypass an actual obstruction");
    }
}
