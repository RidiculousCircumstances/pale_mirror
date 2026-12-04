package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ServiceAreaDestinationPlanningTest {
    @Test void aSharedDepartureGraphCannotDropTheOuterServicePermission() {
        var origin = SurfaceAnchor.at(1, 63, 1); var forbidden = origin.offset(1, 0, 0);
        var revision = PedestrianGeometryRevision.initial();
        var raw = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public java.util.Optional<PedestrianGeometryRevision> regionalRevision() { return java.util.Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public java.util.Optional<NavigationCollisionView> collisions() {
                return java.util.Optional.of(at -> java.util.Optional.of(at.y() == 63 ? NavigationCell.SOLID : NavigationCell.AIR));
            }
        };
        var profile = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
        var observed = new ObservedDepartureGeometry(profile, UnitNavigationProfile.VILLAGER,
                new NavigationContact(origin, 1.5, 64, 1.5));
        assertTrue(observed.canTraverse(origin, forbidden));
        var outward = OutwardServiceGeometry.constrain(observed, Set.of(new ServiceAccessBoundary(Set.of(forbidden))));
        assertFalse(outward.canTraverse(origin, forbidden));
        assertFalse(outward.sharedGeometry().canTraverse(origin, forbidden));
        var search = new HierarchicalPedestrianSearch(outward, origin, forbidden);
        PedestrianRouteResult result = null;
        for (int n = 0; n < 1024; n++) {
            result = search.advance(256);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
        }
        assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status());
    }
    @Test void longerLegalExitIsNotHiddenByAShorterRouteThatReentersTheThroat() {
        var start=SurfaceAnchor.at(0,63,0);var target=SurfaceAnchor.at(4,63,1);
        var inside=Set.of(start,SurfaceAnchor.at(0,63,-1),SurfaceAnchor.at(1,63,-1),
                SurfaceAnchor.at(2,63,-1),SurfaceAnchor.at(2,63,0),SurfaceAnchor.at(2,63,1),SurfaceAnchor.at(3,63,1));
        var supports=new java.util.HashSet<>(inside);supports.add(target);supports.add(SurfaceAnchor.at(1,63,0));
        var geometry=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(-1,-2,7,5);}
            public SurfaceAnchor supportAt(int x,int z){var s=SurfaceAnchor.at(x,63,z);return supports.contains(s)?s:null;}
            public boolean blocked(SurfaceAnchor surface){return !supports.contains(surface);}
        };
        var boundary=new ServiceAccessBoundary(inside);
        assertTrue(KnownLocalAccess.opportunity(geometry,start,8,target::equals,boundary::allowsWaitingRoute).isEmpty(),
                "this fixture has a shorter physically clear parent chain that violates outward permission");
        var outward=OutwardServiceGeometry.constrain(geometry,Set.of(boundary));
        var route=KnownLocalAccess.opportunity(outward,start,8,target::equals,boundary::allowsWaitingRoute).orElseThrow().route();
        assertEquals(start,route.getFirst());assertEquals(target,route.getLast());
        assertTrue(route.size()>6,"the permitted escape must retain its longer interior detour");
        assertTrue(boundary.allowsWaitingRoute(route));
        for(int i=1;i<route.size();i++)assertTrue(geometry.canTraverse(route.get(i-1),route.get(i)));
        var outside=SurfaceAnchor.at(1,63,0);var entry=SurfaceAnchor.at(2,63,0);
        assertTrue(outward.canTraverse(start,outside));assertFalse(outward.canTraverse(outside,entry));
        assertTrue(KnownLocalAccess.opportunity(outward,outside,8,target::equals,boundary::allowsWaitingRoute).isEmpty(),
                "an actor already outside cannot borrow the incumbent's interior detour");
    }
    @Test void overlappingExitPermissionsRequireEveryEnteredFootprintToContainThePreviousContact() {
        var a=SurfaceAnchor.at(0,63,0);var b=SurfaceAnchor.at(1,63,0);var c=SurfaceAnchor.at(2,63,0);
        var geometry=new PedestrianRouteGeometry() {
            public WorldBounds bounds(){return new WorldBounds(-1,-1,5,3);}
            public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor surface){return false;}
        };
        var outward=OutwardServiceGeometry.constrain(geometry,Set.of(new ServiceAccessBoundary(Set.of(a,b)),new ServiceAccessBoundary(Set.of(b,c))));
        assertTrue(outward.canTraverse(b,a));assertTrue(outward.canTraverse(b,c));
        assertFalse(outward.canTraverse(a,b));assertFalse(outward.canTraverse(c,b));
        assertTrue(geometry.canTraverse(a,b),"service permissions cannot rewrite the underlying physical geometry");
    }
    @Test void sealedLocalComponentDoesNotRequestEveryExteriorParkingRouteAndReopensNormally() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:sealed-parking"), 421L));
        var actor = initial.bootstrap().settlements().getFirst().residents().getFirst().id();
        var start = SurfaceAnchor.at(3, 63, 1);
        initial = initial.withActorBody(actor, start.standingBody());
        var observations = new java.util.HashMap<BlockPosition, NavigationObservation>();
        for (var offset : List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1}))
            for (int dy = 1; dy <= 2; dy++) observations.put(start.support().offset(offset[0], dy, offset[1]),
                    NavigationObservation.known(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID));
        var sealed = new NavigationGeometryObserved(0, observations).apply(initial, NavigationGeometryObserved.OWNER);
        var queries = new AtomicInteger();
        try (var binding = PedestrianRoutePlanning.bind((geometry, from, to) -> {
            queries.incrementAndGet();
            return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
        })) {
            assertTrue(ServiceAreaDestinations.select(ServiceClearanceRoutes.from(sealed, actor, start), actor, start,
                    Set.of(), candidate -> candidate.manhattanDistance(start) > 4, candidate -> true).isEmpty());
            assertEquals(0, queries.get(), "a known sealed component cannot request one route per exterior cell");
            var opened = initial;
            assertTrue(ServiceAreaDestinations.select(ServiceClearanceRoutes.from(opened, actor, start), actor, start, Set.of(),
                    candidate -> candidate.manhattanDistance(start) > 4, candidate -> true).isPresent());
            assertEquals(0, queries.get(), "changed geometry reopens a proved local opportunity without a global route wait");
            assertEquals(start, opened.actorLocations().get(actor).supportingSurface());
        }
    }
    @Test void authoredNoParkingFloorRemainsLegalTransitForItsServiceExit() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:authored-service-exit"), 139L,
                FrontierRulesets.installed("frontier-v3-leisure-seats-r37")));
        var home = state.bootstrap().settlements().getFirst();
        var actor = home.residents().getFirst().id();
        // Exact authored floor from the Northwatch stalled review. This is a
        // public transit contact inside a no-parking interior, not a stock grant.
        var start = SurfaceAnchor.at(-1489, 64, -1419);
        var target = SurfaceAnchor.at(-1489, 63, -1402);
        state = state.withActorBody(actor, start.standingBody());
        var point = ServiceBoundaryComposition.declaration(state, FrontierWorldState.depotId(home.id()));
        var clearance = ServiceClearanceRoutes.fromService(state, actor, start, point.identity());
        assertTrue(FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(start.support()));
        assertTrue(KnownPedestrianRouteKnowledge.forFrontier(state).forActor(state, actor).traversable(List.of(start)));
        assertFalse(clearance.publicDestination(start));
        var route = clearance.knowledge().plannedBetween(start, target);
        assertTrue(point.boundary().allowsWaitingRoute(route));
        assertTrue(clearance.allows(route), "an idle-placement restriction cannot delay the transit exit threshold");
        assertTrue(ServiceClearanceRoutes.selectedParkingExitAvailable(state,actor,start,point.identity(),PedestrianPathProof.from(route)),
                "current publication validates only this exact declared exit, without global destination search");
        assertFalse(clearance.allows(List.of(start)), "transit permission does not grant parking");
        var reentry = new java.util.ArrayList<>(route); reentry.addAll(route.reversed()); reentry.addAll(route);
        assertFalse(clearance.allows(reentry), "an incumbent exit still grants no re-entry");
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(route.get(2).support().offset(0, 1, 0),
                PhysicalDeltaKind.UNKNOWN_SCAR, java.util.Optional.empty(), java.util.Optional.empty(), "test:changed-service-exit"));
        assertFalse(ServiceClearanceRoutes.fromService(damaged, actor, start, point.identity()).allows(route));
        assertFalse(ServiceClearanceRoutes.selectedParkingExitAvailable(damaged,actor,start,point.identity(),PedestrianPathProof.from(route)),
                "scoped validation retains current changed-geometry refusal");
    }
    @Test void occupiedServiceCanClearWithoutAcquiringAnotherTurnOrReentering() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:private-clearance"), 421L));
        var settlement = state.bootstrap().settlements().getFirst();
        var actor = settlement.residents().getFirst().id();
        var structure = settlement.structures().stream().filter(s -> s.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
        var depotId = FrontierWorldState.depotId(settlement.id());
        var point=ServiceBoundaryComposition.declaration(state,depotId).identity();
        var boundary = ServiceAccessCoordinator.boundary(state,depotId);
        var start = state.inventory().containers().get(depotId).storage().orElseThrow().endpoint().station();
        state = state.withActorBody(actor, start.standingBody());
        var beforeInventory = state.inventory();
        var beforeAccess = ServiceAccessCapabilities.current(state, depotId);
        var clearance = ServiceClearanceRoutes.fromService(state, actor, start,point);
        assertFalse(clearance.publicDestination(start));
        assertTrue(boundary.occupied(start.standingBody()));
        var probes = new AtomicInteger();
        var target = ServiceAreaDestinations.select(clearance, actor, start, Set.of(), p -> true,
                p -> { probes.incrementAndGet(); return true; }).orElseThrow();
        var route = clearance.knowledge().plannedBetween(start, target);
        assertTrue(boundary.allowsWaitingRoute(route), "an incumbent may clear its held boundary without another entrance turn");
        assertTrue(clearance.allows(route));
        assertEquals(1, probes.get(), "route permission is resolved before spending a native feasibility probe");
        assertFalse(clearance.temporary(target));
        assertTrue(clearance.evaluatedPointCount() < ServiceBoundaryComposition.operationalDeclarations(state).size(),
                "one local departure must not instantiate every settlement's service geometry");
        assertSame(beforeInventory, state.inventory()); assertEquals(beforeAccess, ServiceAccessCapabilities.current(state, depotId));
        assertFalse(clearance.allows(List.of(start, start)), "clearing cannot end at service");
        var reentry = new java.util.ArrayList<>(route);
        for (int i = route.size() - 2; i >= 0; i--) reentry.add(route.get(i));
        reentry.addAll(route.subList(1, route.size()));
        assertFalse(clearance.allows(reentry), "a completed outward crossing grants no later re-entry");
        var movement=new ActorMovement(new MovementOrder(actor,actor,0,1,List.of(target),TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION),1,new ActorMovementContext.ServiceExit(point),
                state.actorExecutions().next(actor,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.SERVICE_EXIT,actor));
        var provider=new io.farfrontier.palemirror.frontier.v3.process.ServiceExitMovementProvider();
        var current=state;
        assertDoesNotThrow(()->provider.requireRoute(current,movement,route));
        assertThrows(IllegalArgumentException.class,()->provider.requireRoute(current,movement,reentry),
                "the actual movement owner must reject a physically clear route that re-enters its released throat");
        int firstExit=boundary.firstExit(route);var left=route.get(firstExit);var inner=route.get(firstExit-1);
        var narrowed=clearance.knowledge().withTaskExclusions(Set.of(SurfaceAnchor.at(-900,10,-900)));
        assertTrue(narrowed.geometry().canTraverse(inner,left));assertFalse(narrowed.geometry().canTraverse(left,inner),
                "task exclusions must preserve the outgoing edge permission");

        var outsider = ServiceClearanceRoutes.fromService(state, actor, target,point);
        var intrusion = new java.util.ArrayList<>(route.reversed()); intrusion.addAll(route.subList(1, route.size()));
        assertFalse(outsider.allows(intrusion), "an outside actor cannot claim another actor's private escape");
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(start.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(), java.util.Optional.empty(), "test:lost-threshold"));
        assertFalse(ServiceClearanceRoutes.fromService(damaged, actor, start,point).allows(route), "departure permission never invents missing support");
    }
    @Test void completedExitSurvivesRebuiltViewsButCannotBorrowChangedOutgoingPermission() throws Exception {
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:async-service-exit"),421L));
        var actor=state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var point=ServiceBoundaryComposition.declaration(state,FrontierWorldState.depotId(state.bootstrap().settlements().getFirst().id()));
        var start=state.inventory().containers().get(point.pointId()).storage().orElseThrow().endpoint().station();
        state=state.withActorBody(actor,start.standingBody());
        var first=ServiceClearanceRoutes.fromService(state,actor,start,point.identity());
        var target=ServiceAreaDestinations.select(first,actor,start,Set.of(),p->true,p->true).orElseThrow();
        try(var planner=new CooperativePedestrianPlanner()) {
            var result=planner.query(first.knowledge().geometry(),start,target);
            for(int turn=0;turn<256 && result.awaitable();turn++) {
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);result=planner.query(first.knowledge().geometry(),start,target);
            }
            assertEquals(PedestrianRouteResult.Status.FOUND,result.status());
            var read=planner.readView();
            var rebuilt=ServiceClearanceRoutes.fromService(state,actor,start,point.identity());
            assertNotSame(first.knowledge().geometry(),rebuilt.knowledge().geometry());
            assertTrue(read.peek(rebuilt.knowledge().geometry(),start,target,PedestrianRouteExtent.COMPLETE).isPresent(),
                    "a rebuilt immutable permission view must still deliver its completed calculation");
            var movement=new ActorMovement(new MovementOrder(actor,actor,0,1,List.of(target),TraversalCapability.PEDESTRIAN,
                    MovementOrder.ArrivalPolicy.EXACT_STATION),1,new ActorMovementContext.ServiceExit(point.identity()),
                    state.actorExecutions().next(actor,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.SERVICE_EXIT,actor));
            var provider=new io.farfrontier.palemirror.frontier.v3.process.ServiceExitMovementProvider();
            try(var binding=PedestrianRoutePlanning.bind(read)) {
                var route=provider.route(state,movement,start);provider.requireRoute(state,movement,route);
                assertEquals(target,route.getLast());assertTrue(point.boundary().allowsWaitingRoute(route));
            }
            var changed=OutwardServiceGeometry.constrain(rebuilt.knowledge().geometry(),Set.of(new ServiceAccessBoundary(Set.of(target))));
            assertTrue(read.peek(changed,start,target,PedestrianRouteExtent.COMPLETE).isEmpty(),"a new forbidden entry cannot consume the old completed route");
        }
    }
    @Test void unusedNeighbouringInventoryAllowsTransitButNeverAnUnprovenPhysicalRoute() {
        var initial=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:storage-aisle"),421));
        var home=initial.bootstrap().settlements().getFirst().id();var state=initial;
        for(int x:List.of(0,5)) {
            var id=new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:aisle-"+x);
            var endpoint=new ShipmentEndpoint.Storage(home,id,SurfaceAnchor.at(x+1,63,1),java.util.Optional.empty(),SurfaceAnchor.at(x+1,63,1));
            var record=ContainerRecord.storage(id,home,27,StorageBlockKind.CHEST,
                    new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
            state=new ResourceStorageDeclared(record,new BlockPosition(x,64,0)).apply(state,home);
        }
        var actor=state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var route=java.util.stream.IntStream.rangeClosed(1,10).mapToObj(x->SurfaceAnchor.at(x,63,1)).toList();
        var clearance=ServiceClearanceRoutes.from(state,actor,route.getFirst());
        assertTrue(clearance.allows(route),"an unused neighbouring interaction envelope is not a transit wall");
        assertTrue(ServiceAccessCapabilities.current(state,new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:aisle-5")).isEmpty());
        var point = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:aisle-5");
        var visitor = state.bootstrap().settlements().getFirst().residents().get(1).id();
        var claim = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("claim:busy-aisle");
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(visitor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, claim, 1);
        var meal = new ResidentMeal(visitor, home, point, SurfaceAnchor.at(10,63,1),
                new MealDestination.DiningArea(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:1-kitchen"), "dining"),
                ReferenceContainerCustody.scopeId(point), new io.farfrontier.palemirror.frontier.v3.api.SubjectId("custody:busy-aisle"),
                new FoodPortion(FoodCatalog.BREAD, 1000, java.util.Map.of(
                        new io.farfrontier.palemirror.frontier.v3.api.SubjectId("lot:busy-aisle"),1)), claim,
                java.util.Optional.empty(), ResidentMeal.Phase.MOVE, 0, java.util.Optional.empty(), execution);
        var busy = state.withChanges(FrontierWorldStateUpdate.begin()
                .humanPopulation(state.humanPopulation().withMeal(meal))
                .actorExecutions(state.actorExecutions().begin(execution, 0)));
        var protectedClearance = ServiceClearanceRoutes.from(busy, actor, route.getFirst());
        assertFalse(protectedClearance.knowledge().traversable(List.of(SurfaceAnchor.at(6,63,1))),
                "the shared search itself excludes the demanded unheld throat before choosing a shortcut");
        assertFalse(protectedClearance.allows(route));
        assertTrue(ServiceClearanceRoutes.from(state, actor, route.getFirst()).knowledge()
                .traversable(List.of(SurfaceAnchor.at(6,63,1))), "releasing the actual demand restores ordinary transit");
        var damaged=state.recordPhysicalDelta(new PhysicalDelta(route.get(4).support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(),java.util.Optional.empty(),"test:aisle-obstruction"));
        assertFalse(ServiceClearanceRoutes.from(damaged,actor,route.getFirst()).allows(route),"shared transit retains real geometry checks");
    }
    @Test void boundedDestinationOpportunityUsesSharedWalkingEdgesWithoutAGlobalWait() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:parking-planning"), 421L));
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var start = state.actorLocations().get(actor).supportingSurface();
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var queries = new AtomicInteger();
        try (var binding = PedestrianRoutePlanning.bind((g, from, to) -> {
            queries.incrementAndGet();
            return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 1, 1, "pending");
        })) {
            var observed = PedestrianRoutePlanning.observe(() -> ServiceAreaDestinations.select(
                    ServiceClearanceRoutes.from(state,actor,start),actor,start,Set.of(),
                    candidate -> Math.abs(candidate.x()-start.x())+Math.abs(candidate.z()-start.z())>4,candidate -> true));
            assertTrue(observed.result().isPresent());
            assertEquals(0, queries.get(), "a local optional opportunity cannot hold a global canonical predecessor");
            assertTrue(observed.requests().isEmpty());
            assertEquals(start, state.actorLocations().get(actor).supportingSurface());
        }
        var selected = ServiceAreaDestinations.select(ServiceClearanceRoutes.from(state,actor,start),actor,start,Set.of(start),candidate -> true,candidate -> true).orElseThrow();
        assertTrue(ServiceAreaDestinations.hasStandingClearance(selected, Set.of(start)));
        knowledge.requireRoute(knowledge.plannedBetween(start, selected));
    }
    @Test void localEscapeDoesNotQueueGlobalPlanningAndRejectedPlacesNeverQueueARoute() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:local-escape"), 421L));
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var start = state.actorLocations().get(actor).supportingSurface();
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var queries = new AtomicInteger();
        try (var binding = PedestrianRoutePlanning.bind((g, from, to) -> {
            queries.incrementAndGet();
            return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 1, 1, "pending");
        })) {
            var selected = ServiceAreaDestinations.select(ServiceClearanceRoutes.from(state,actor,start),actor,start,Set.of(),candidate -> true,candidate -> true).orElseThrow();
            knowledge.requireRoute(knowledge.localMovementRoutes(start).get(selected));
            assertEquals(0, queries.get(), "a known local sidestep must not depend on the global planner queue");
            assertTrue(ServiceAreaDestinations.select(ServiceClearanceRoutes.from(state,actor,start),actor,start,Set.of(),candidate -> false,candidate -> true).isEmpty());
            assertEquals(0, queries.get(), "a place rejected by the physical/passage policy must not start a route");
        }
    }
}
