package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianPreparationWaitIndexTest {
    @Test void repeatedRetentionInspectionDoesNotRevisitAnAcknowledgedImmutableGeometry() {
        var checks = new java.util.concurrent.atomic.AtomicInteger(); var version = new Object();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { checks.incrementAndGet(); return version; }
            public WorldBounds bounds() { return GROUND.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return GROUND.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var request = PedestrianRouteRequest.of(geometry, ORIGIN, TARGET);
        var read = PedestrianCalculationMemory.Read.conservative(request,
                new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "closed"));
        var waits = new PedestrianPreparationWaitIndex();
        waits.retain(key(1), new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false,
                List.of(request), PedestrianCalculationMemory.empty().including(read)), Map.of()));
        int before = checks.get();
        for (int turn = 0; turn < 100; turn++) assertTrue(waits.retainedKeys().isEmpty());
        assertEquals(before, checks.get(), "passive delivery retention cannot rescan fixed route evidence every host turn");
        waits.remove(key(1)); assertTrue(waits.retainedKeys().isEmpty());
    }
    @Test void independentCpuWorkKeepsItsRouteSubscriptionWithoutParkingOrErasingAnEarlierWait() throws Exception {
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var request = PedestrianRouteRequest.of(GROUND, ORIGIN, TARGET);
            var runnable = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(), () ->
                    PedestrianRoutePlanning.prefetchWhileRunnable(() -> {
                        PedestrianRoutePlanning.query(GROUND, ORIGIN, TARGET);
                        PedestrianRoutePlanning.await(request); return false;
                    }));
            assertFalse(runnable.observation().awaitsDependency(), "unrelated catalog CPU work remains runnable");
            assertEquals(List.of(request), runnable.observation().requests());
            runnable.acquire();
            assertTrue(planner.hasCalculation(GROUND, ORIGIN, TARGET, PedestrianRouteExtent.COMPLETE));
            var blocked = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(), () -> {
                PedestrianRoutePlanning.await(request);
                return PedestrianRoutePlanning.prefetchWhileRunnable(() -> {
                    PedestrianRoutePlanning.await(request); return false;
                });
            });
            assertTrue(blocked.observation().awaitsDependency(), "the lexical phase cannot erase a preceding real wait");
            var finishedProducer = step(planner);
            assertTrue(finishedProducer.observation().awaitsDependency(), "ordinary waiting resumes when independent CPU work finishes");
        }
        assertThrows(IllegalStateException.class, () -> PedestrianRoutePlanning.prefetchWhileRunnable(() -> false));
    }
    private static final SurfaceAnchor ORIGIN=SurfaceAnchor.at(0,63,0), TARGET=SurfaceAnchor.at(3,64,0);
    private static final PedestrianRouteGeometry GROUND=new PedestrianRouteGeometry() {
        public WorldBounds bounds(){return new WorldBounds(-16,-16,48,48);}
        public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,x>=2?64:63,z);}
        public boolean blocked(SurfaceAnchor p){return false;}
    };
    private static PedestrianPreparationWaitIndex.Key key(int n){return new PedestrianPreparationWaitIndex.Key(
            new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:"+n)),new CommandId("test:wait-"+n));}
    private static PedestrianRoutePlanning.Prepared<Boolean> step(CooperativePedestrianPlanner planner) {
        return PedestrianRoutePlanning.prepare(planner.readView(),PedestrianCalculationMemory.empty(),()->{
            var request=PedestrianRouteRequest.of(GROUND,ORIGIN,TARGET);
            PedestrianRoutePlanning.query(GROUND,ORIGIN,TARGET);PedestrianRoutePlanning.await(request);return false;
        });
    }
    @Test void oneRouteDemandAcrossARefreshFindsTheReachableAlternativeAndWakesItsOwner() throws Exception {
        var start = SurfaceAnchor.at(2, 63, 0);
        var unknown = SurfaceAnchor.at(0, 63, 0);
        var reachable = SurfaceAnchor.at(1100, 63, 0);
        var revision = PedestrianGeometryRevision.initial();
        java.util.function.Function<PedestrianGeometryRevision, PedestrianRouteGeometry> view = version -> new PedestrianRouteGeometry() {
            public Object version() { return version; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(version); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1120, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return z == 0 ? SurfaceAnchor.at(x, 63, z) : null; }
            public boolean blocked(SurfaceAnchor at) { return at.equals(unknown); }
            public boolean clearanceKnown(SurfaceAnchor at) { return !at.equals(unknown); }
            public boolean supportColumnKnown(int x, int z) { return true; }
        };
        var old = view.apply(revision);
        var refreshed = view.apply(revision.changed(Set.of(new PedestrianGeometryRevision.Region(5, 30))));
        var request = PedestrianRouteRequest.toAny(old, start, List.of(unknown, reachable));
        var sameGoals = PedestrianRouteRequest.toAny(refreshed, start, List.of(reachable, unknown));
        var otherGoals = PedestrianRouteRequest.toAny(refreshed, start, List.of(unknown, reachable.offset(-1, 0, 0)));
        var waits = new PedestrianPreparationWaitIndex();
        var owner = key(1);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner.readView(), waits.reads(owner), () -> {
                assertEquals(PedestrianRouteResult.Status.PLANNING, PedestrianRoutePlanning.query(request).status());
                PedestrianRoutePlanning.await(request);
                return Optional.empty();
            });
            waits.retain(owner, prepared);
            prepared.acquire();
            assertEquals(1, planner.queueSnapshot().entries().size());
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK);
            planner.query(sameGoals, PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION);
            assertTrue(planner.hasCalculation(sameGoals));
            assertFalse(planner.hasCalculation(otherGoals));
            assertEquals(1, planner.queueSnapshot().entries().size());

            for (int n = 0; n < 200 && (planner.pendingCount() + planner.deferredCount()) > 0; n++)
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            waits.changed(planner.drainChanges(), planner::readFact);
            assertTrue(waits.ready(owner));
            var result = PedestrianRoutePlanning.prepare(planner.readView(), waits.reads(owner),
                    () -> PedestrianRoutePlanning.query(sameGoals)).observation().result();
            assertEquals(PedestrianRouteResult.Status.FOUND, result.status());
            assertEquals(start, result.route().getFirst());
            assertEquals(reachable, result.route().getLast());
            assertTrue(planner.peek(otherGoals).isEmpty());
            assertTrue(waits.retainedKeys().isEmpty());
        }
    }

    @Test void replacingAnAwaitedCandidateCancelsItOnlyAfterItsLastConsumerLeaves() throws Exception {
        var waits = new PedestrianPreparationWaitIndex(); var a = key(1); var b = key(2);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var first = step(planner); var old = first.observation().requests().getFirst();
            waits.retain(a, first); waits.retain(b, first); first.acquire();
            var next = PedestrianRouteRequest.of(GROUND, ORIGIN, TARGET.offset(1, 0, 0));
            var replacement = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false, List.of(next)), Map.of());
            waits.retain(a, replacement).forEach(planner::discardUnobserved); replacement.acquire();
            assertTrue(planner.hasCalculation(old.geometry(), old.start(), old.target(), old.extent()), "another continuation still needs the first route");
            waits.retain(b, replacement).forEach(planner::discardUnobserved);
            assertFalse(planner.hasCalculation(old.geometry(), old.start(), old.target(), old.extent()), "abandoned work cannot consume capacity behind the replacement");
            assertEquals(0, planner.unobservedCalculationCount(waits.retainedKeys()));
            for (int n = 0; n < 100 && (planner.pendingCount() + planner.deferredCount()) > 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            waits.changed(planner.drainChanges(), planner::readFact);
            assertTrue(waits.ready(a)); assertTrue(waits.ready(b));
            assertEquals(PedestrianRouteResult.Status.FOUND, waits.reads(a).find(next).orElseThrow().result().status());
        }
    }
    @Test void completionBeforeRegistrationAndSharedSubscriberRetirementCannotLoseTheRemainingWake() throws Exception {
        var waits=new PedestrianPreparationWaitIndex();var a=key(1);var b=key(2);
        try(var planner=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(planner)) {
            var prepared=step(planner);
            waits.retain(a,prepared);waits.retain(b,prepared);prepared.acquire();
            var demand = PedestrianDemandKey.of(prepared.observation().requests().getFirst());
            assertEquals(Set.of(a, b), Set.copyOf(waits.pendingConsumers(demand)));
            assertEquals(a.owner(), waits.firstPendingOwner(demand));
            var capturedOwners = waits.pendingOwners();
            assertEquals(a.owner(), capturedOwners.get(demand));
            waits.changed(List.of(new PedestrianPlanningChange(prepared.observation().requests().getFirst(),
                    PedestrianPlanningChange.Kind.INVALIDATED)), ignored -> Optional.empty());
            assertEquals(a.owner(), waits.firstPendingOwner(demand), "a notification without a fact cannot rotate the first consumer");
            var abandoned=waits.remove(a);
            assertEquals(b.owner(), waits.firstPendingOwner(demand), "retirement transfers service to the remaining consumer");
            assertEquals(b.owner(), waits.pendingOwners().get(demand));
            assertEquals(a.owner(), capturedOwners.get(demand), "a background scheduling image remains immutable during handoff");
            assertEquals(1,abandoned.size());assertEquals(Set.of(PedestrianDemandKey.of(abandoned.getFirst())),waits.retainedKeys(),
                    "one owner's retirement cannot cancel the other's shared query");
            for(int n=0;n<100 && (planner.pendingCount() + planner.deferredCount())>0;n++)planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK*2);
            assertEquals(0,(planner.pendingCount() + planner.deferredCount()));
            // Deliberately register a third reader after search completion.
            var c=key(3);waits.retain(c,prepared);
            waits.changed(prepared.acquire(waits.reads(c)),planner::readFact);
            assertTrue(waits.ready(b));assertTrue(waits.ready(c));assertFalse(waits.ready(a));
            assertTrue(waits.pendingConsumers(demand).isEmpty());
            assertNull(waits.firstPendingOwner(demand));
            assertTrue(waits.retainedKeys().isEmpty());
            assertEquals(PedestrianRouteResult.Status.FOUND,PedestrianRoutePlanning.prepare(planner.readView(),waits.reads(b),
                    ()->PedestrianRoutePlanning.query(GROUND,ORIGIN,TARGET)).observation().result().status());
            waits.remove(b);waits.changed(planner.drainChanges(),planner::readFact);assertFalse(waits.ready(b));
        }
    }
    @Test void invalidationWakesAnExactPendingDemandButDoesNotInventACompletedRoute() throws Exception {
        var waits=new PedestrianPreparationWaitIndex();var a=key(1);
        try(var planner=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(planner)) {
            var prepared=step(planner);waits.retain(a,prepared);
            var request=prepared.observation().requests().getFirst();
            var other=PedestrianRouteRequest.of(GROUND,ORIGIN,TARGET.offset(0,0,1));
            waits.changed(List.of(new PedestrianPlanningChange(other,PedestrianPlanningChange.Kind.RESULT_AVAILABLE)),ignored->Optional.empty());
            assertFalse(waits.ready(a));
            waits.changed(List.of(new PedestrianPlanningChange(request,PedestrianPlanningChange.Kind.INVALIDATED)),ignored->Optional.empty());
            assertTrue(waits.ready(a));assertFalse(waits.reads(a).holdsReadFor(request));
            assertEquals(Set.of(PedestrianDemandKey.of(request)),waits.retainedKeys());
            assertEquals(a.owner(), waits.firstPendingOwner(PedestrianDemandKey.of(request)));
            waits.clear();assertFalse(waits.ready(a));assertTrue(waits.retainedKeys().isEmpty());
            assertNull(waits.firstPendingOwner(PedestrianDemandKey.of(request)));
        }
    }
    @Test void readdressingRejectsAnotherDestinationOrBodyScope() throws Exception {
        try(var planner=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(planner)) {
            var prepared=step(planner);
            assertThrows(IllegalArgumentException.class,()->prepared.readdress(request->PedestrianRouteRequest.of(
                    GROUND,request.start(),TARGET.offset(1,0,0))));
            assertEquals(prepared.observation().requests(),prepared.readdress(request->request).observation().requests());
        }
    }
    @Test void anAcknowledgedOldRevisionCannotReleaseTheReplacementGeometryDemand() {
        var revision=PedestrianGeometryRevision.initial();
        java.util.function.Function<PedestrianGeometryRevision,PedestrianRouteGeometry> view=r->new PedestrianRouteGeometry() {
            public Object version(){return r;}
            public Optional<PedestrianGeometryRevision> regionalRevision(){return Optional.of(r);}
            public WorldBounds bounds(){return GROUND.bounds();}
            public SurfaceAnchor supportAt(int x,int z){return GROUND.supportAt(x,z);}
            public boolean blocked(SurfaceAnchor p){return false;}
        };
        var old=PedestrianRouteRequest.of(view.apply(revision),ORIGIN,TARGET);
        var next=PedestrianRouteRequest.of(view.apply(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0,0)))),ORIGIN,TARGET);
        assertTrue(old.sameDemand(next));
        var read=PedestrianCalculationMemory.Read.conservative(old,new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"old-obstacle"));
        var waits=new PedestrianPreparationWaitIndex();var key=key(1);
        waits.retain(key,new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false,List.of(next),
                PedestrianCalculationMemory.empty().including(read)),Map.of()));
        assertTrue(waits.reads(key).holdsReadFor(next),"same demand identity alone does not prove current geometry");
        assertTrue(waits.reads(key).find(next).isEmpty());
        assertEquals(Set.of(PedestrianDemandKey.of(next)),waits.retainedKeys(),"the replacement query needs protection until its own result arrives");

        // A fresh result can acknowledge the new view while making older-view
        // readers pending again. Their original subscription order survives.
        var mixed = new PedestrianPreparationWaitIndex();
        var oldReaders = java.util.stream.IntStream.rangeClosed(1, 32).mapToObj(PedestrianPreparationWaitIndexTest::key).toList();
        for (var reader : oldReaders) mixed.retain(reader, new PedestrianRoutePlanning.Prepared<>(
                new PedestrianRoutePlanning.Observation<>(false, List.of(old), PedestrianCalculationMemory.empty().including(read)), Map.of()));
        var fresh = key(33);
        mixed.retain(fresh, new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false, List.of(next)), Map.of()));
        var demand = PedestrianDemandKey.of(next);
        assertEquals(List.of(fresh), mixed.pendingConsumers(demand));
        var freshRead = PedestrianCalculationMemory.Read.conservative(next,
                new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "new-obstacle"));
        mixed.changed(List.of(new PedestrianPlanningChange(next, PedestrianPlanningChange.Kind.RESULT_AVAILABLE)), ignored -> Optional.of(freshRead));
        assertEquals(oldReaders, mixed.pendingConsumers(demand));
        assertEquals(oldReaders.getFirst().owner(), mixed.firstPendingOwner(demand));
        mixed.remove(oldReaders.getFirst());
        assertEquals(oldReaders.get(1).owner(), mixed.firstPendingOwner(demand));
    }

    @Test void manyPhysicalWaitersKeepSharedDeliveryAndReplacementDoesNotReceiveTheOldWake() throws Exception {
        var waits = new PedestrianPreparationWaitIndex();
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var prepared = step(planner); var request = prepared.observation().requests().getFirst();
            var demand = PedestrianDemandKey.of(request);
            var keys = java.util.stream.IntStream.range(0, 128).mapToObj(n -> new PedestrianPreparationWaitIndex.Key(
                    new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.BODY, new SubjectId("resident:" + n)), new CommandId("test:body-" + n))).toList();
            keys.forEach(key -> waits.retain(key, prepared));
            waits.remove(keys.getFirst());
            var replacement = PedestrianRouteRequest.of(GROUND, ORIGIN, TARGET.offset(1, 0, 0));
            waits.retain(keys.get(1), new PedestrianRoutePlanning.Prepared<>(
                    new PedestrianRoutePlanning.Observation<>(false, List.of(replacement)), Map.of()));
            assertEquals(keys.get(2).owner(), waits.firstPendingOwner(demand));
            assertEquals(keys.get(1).owner(), waits.firstPendingOwner(PedestrianDemandKey.of(replacement)));
            waits.changed(List.of(new PedestrianPlanningChange(request, PedestrianPlanningChange.Kind.INVALIDATED)), ignored -> Optional.empty());
            assertFalse(waits.ready(keys.getFirst())); assertFalse(waits.ready(keys.get(1)));
            assertTrue(keys.subList(2, keys.size()).stream().allMatch(waits::ready));
            waits.clear();
            waits.changed(List.of(new PedestrianPlanningChange(request, PedestrianPlanningChange.Kind.RESULT_AVAILABLE)), ignored -> Optional.empty());
            assertTrue(waits.retainedKeys().isEmpty()); assertTrue(keys.stream().noneMatch(waits::ready));
        }
    }

}
