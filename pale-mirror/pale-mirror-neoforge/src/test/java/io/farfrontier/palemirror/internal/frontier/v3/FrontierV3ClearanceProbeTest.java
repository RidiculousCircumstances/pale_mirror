package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ClearanceProbeTest {
    @Test void exhaustedClearanceDependsOnExaminedContactsAndHardBodiesRatherThanEveryNearbyClaim() {
        var exit = SurfaceAnchor.at(1, 63, 0); var unrelated = exit.offset(8, 0, 8);
        var contacts = java.util.Set.of(exit);
        var ancestor = new FrontierV3OwnedCourtesy.NativeOccupant(new java.util.UUID(0, 1), new net.minecraft.world.phys.AABB(0, 64, 0, 1, 66, 1));
        var previous = new FrontierV3OwnedCourtesy.PhysicalInputs(java.util.Set.of(exit, unrelated), java.util.Set.of(),
                java.util.Set.of(unrelated), java.util.List.of(ancestor));
        var unrelatedMove = new FrontierV3OwnedCourtesy.PhysicalInputs(java.util.Set.of(exit, unrelated.offset(1, 0, 0)), java.util.Set.of(),
                java.util.Set.of(), java.util.List.of(ancestor));
        assertEquals(previous.atContacts(contacts), unrelatedMove.atContacts(contacts),
                "an unused nearby claim must not destroy an exhausted child's result");
        var freed = new FrontierV3OwnedCourtesy.PhysicalInputs(java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), java.util.List.of(ancestor));
        assertNotEquals(previous.atContacts(contacts), freed.atContacts(contacts), "freeing a rejected contact must reopen the search");
        var moved = new FrontierV3OwnedCourtesy.NativeOccupant(ancestor.entity(), ancestor.bounds().move(1, 0, 0));
        assertNotEquals(previous.atContacts(contacts), new FrontierV3OwnedCourtesy.PhysicalInputs(previous.claims(), previous.demanded(),
                previous.courtesy(), java.util.List.of(moved)).atContacts(contacts), "a native blocking ancestor remains a dependency");
        assertNotEquals(previous.atContacts(contacts), new FrontierV3OwnedCourtesy.PhysicalInputs(previous.claims(), java.util.Set.of(new SubjectId("point:exit")),
                previous.courtesy(), previous.bodies()).atContacts(contacts), "service permissions are still checked across the search");
    }
    @Test void unfinishedNativeReadDoesNotBecomeARejectedDestination() {
        var actor=new SubjectId("resident:native-read");
        var authority=new ActorActuationId(new ActorBodyId(actor,1),new ActorExecutionId(actor,ActorActivityKind.PRESENCE,actor,1));
        var origin=SurfaceAnchor.at(0,63,0);var station=origin.offset(3,0,0);
        var search=new FrontierV3ClearanceProbe(authority,origin,new Object());search.nextTurn(1);
        assertThrows(FrontierV3ClearanceProbe.Pending.class,()->search.test(station,()->{throw new FrontierV3ClearanceProbe.Pending("native-path-planning");}));
        assertFalse(search.rejected(station));assertEquals(0,search.rejectedCount());
        search.nextTurn(2);assertTrue(search.test(station,()->true));
    }
    @Test void acceptedButLaterStalledDestinationIsNotSelectedAgainInTheSamePass() {
        var actor = new SubjectId("resident:clearance");
        var execution = new ActorExecutionId(actor, ActorActivityKind.PRESENCE, actor, 1);
        var search = new FrontierV3ClearanceProbe(new ActorActuationId(new ActorBodyId(actor, 1), execution),
                SurfaceAnchor.at(0, 63, 0), new Object());
        var blocked = SurfaceAnchor.at(1, 63, 0); var next = SurfaceAnchor.at(2, 63, 0);
        assertTrue(search.test(blocked, () -> true));
        search.reject(blocked); search.nextTurn(1);
        assertFalse(search.test(blocked, () -> { fail("stalled destination cannot win again before the next pass"); return true; }));
        assertTrue(search.test(next, () -> true));
    }
    @Test void ninthReachableDestinationSurvivesBudgetYieldAndOldGenerationCannotReuseThePass() {
        var actor = new SubjectId("resident:test");
        var execution = new ActorExecutionId(actor, ActorActivityKind.PRESENCE, actor, 1);
        var authority = new ActorActuationId(new ActorBodyId(actor, 1), execution);
        var origin = SurfaceAnchor.at(0, 63, 0); var geometry = new Object();
        var search = new FrontierV3ClearanceProbe(authority, origin, geometry);
        var calls = new AtomicInteger();
        for (int i = 1; i <= 8; i++) assertFalse(search.test(SurfaceAnchor.at(i, 63, 0), () -> { calls.incrementAndGet(); return false; }));
        var ninth = SurfaceAnchor.at(9, 63, 0);
        assertThrows(FrontierV3ClearanceProbe.Pending.class, () -> search.test(ninth, () -> { calls.incrementAndGet(); return true; }));
        assertEquals(8, calls.get()); assertEquals(8, search.rejectedCount());
        search.nextTurn(40);
        // Same native tick cannot replenish quota through a second caller callback.
        for (int i = 10; i < 17; i++) assertFalse(search.test(SurfaceAnchor.at(i, 63, 0), () -> false));
        assertTrue(search.test(ninth, () -> true));
        search.nextTurn(40);
        assertThrows(FrontierV3ClearanceProbe.Pending.class, () -> search.test(SurfaceAnchor.at(18, 63, 0), () -> true));
        search.nextTurn(41);
        for (int i = 1; i <= 8; i++) assertFalse(search.test(SurfaceAnchor.at(i, 63, 0), () -> { fail("must resume beyond tested candidates"); return true; }));
        assertTrue(search.test(ninth, () -> { calls.incrementAndGet(); return true; }));
        assertEquals(9, calls.get()); assertEquals(1, search.probes());
        assertTrue(search.matches(authority, origin, geometry));
        assertFalse(search.matches(authority, ninth, geometry));
        assertFalse(search.matches(authority, origin, new Object()));
        assertFalse(search.matches(new ActorActuationId(new ActorBodyId(actor, 2), execution), origin, geometry));
        assertFalse(search.matches(new ActorActuationId(authority.body(), new ActorExecutionId(actor, ActorActivityKind.PRESENCE, actor, 2)), origin, geometry));
    }
    @Test void detachedRejectionsRemainImmutableAndOnlyRelevantGeometryChangesRetireTheirPass() {
        var actor=new SubjectId("resident:local-clearance");
        var authority=new ActorActuationId(new ActorBodyId(actor,1),new ActorExecutionId(actor,ActorActivityKind.PRESENCE,actor,1));
        var origin=SurfaceAnchor.at(0,63,0);
        var revision=io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.initial();
        java.util.function.Function<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> geometry=r->new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry() {
            public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision> regionalRevision(){return java.util.Optional.of(r);}
            public io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds(){return new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-64,-64,512,512);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor p){return false;}
        };
        var search=new FrontierV3ClearanceProbe(authority,origin,geometry.apply(revision));
        var rejected=origin.offset(1,0,0);search.reject(rejected);var detached=search.rejections();search.reject(origin.offset(2,0,0));
        assertEquals(java.util.Set.of(rejected),detached);assertThrows(UnsupportedOperationException.class,()->detached.clear());
        var remote=revision.changed(java.util.Set.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(12,12)));
        assertTrue(search.matchesLocalGeometry(authority,origin,geometry.apply(remote),34));
        var local=remote.changed(java.util.Set.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(0,0)));
        assertFalse(search.matchesLocalGeometry(authority,origin,geometry.apply(local),34));
        assertFalse(search.matchesLocalGeometry(new ActorActuationId(new ActorBodyId(actor,2),authority.execution()),origin,geometry.apply(remote),34));
    }

}
