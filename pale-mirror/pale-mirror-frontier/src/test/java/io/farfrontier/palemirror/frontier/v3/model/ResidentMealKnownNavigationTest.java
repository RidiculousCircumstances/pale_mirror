package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResidentMealKnownNavigationTest {
    @Test void warehouseMealsPreferNearbyZonesAndKeepEveryDeclaredFallback() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:dining-order"),
                139L, FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst().id(); var areas = ResidentDiningPlaces.in(state, home);
        var preferred = areas.getFirst().facilityId();
        var other = areas.stream().filter(area -> !area.equals(areas.getFirst())).findFirst().orElseThrow();
        var origin = ResidentDiningPlaces.hint(state, home, other);
        var atSourceFacility = ResidentDiningPlaces.nearby(state, home, origin, Optional.of(preferred));
        assertEquals(preferred, atSourceFacility.getFirst().facilityId());
        assertEquals(new java.util.HashSet<>(areas), new java.util.HashSet<>(atSourceFacility), "a full kitchen must retain every declared fallback");
        assertEquals(other, ResidentDiningPlaces.nearby(state, home, origin, Optional.empty()).getFirst(),
                "generic warehouse meals prefer nearby dining, not the first facility identifier");
        var warehouse = state.bootstrap().settlements().getFirst().structures().stream()
                .filter(building -> areas.stream().noneMatch(area -> area.facilityId().equals(building.id()))).findFirst().orElseThrow();
        assertEquals(other, ResidentDiningPlaces.nearby(state, home, origin, Optional.of(warehouse.id())).getFirst(),
                "a source building without dining keeps the nearest real dining-zone fallback");
    }
    @Test void anOccupiedReservedApproachRemainsAHotGoalButCannotBecomeAColdArrival() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:occupied-dining-goal"),
                139L, FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = initial.bootstrap().settlements().getFirst(); var actor = home.residents().getFirst().id();
        var other = home.residents().get(1).id(); var depot = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), home.id());
        var area = ResidentDiningPlaces.in(initial, home.id()).getFirst();
        var destination = (MealDestination.Seat) ResidentDiningPlaces.available(initial, actor, home.id(), area).orElseThrow();
        var place = io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.place(initial, home.id(), destination.id());
        var template = testMeal(initial, home, actor, depot, place.egress());
        var meal = new ResidentMeal(actor, home.id(), depot, template.clearingSurface(), destination,
                template.sourceAccountId(), template.actorAccountId(), template.portion(), template.claimId(),
                Optional.empty(), ResidentMeal.Phase.MOVE_TO_DINING, template.startedAtTick(), Optional.empty(), template.executionId());
        var state = withMeal(initial.withActorBody(other, place.approach().standingBody()), meal);
        state = state.withHumanPopulation(ResidentMealSeating.reserve(state, state.humanPopulation(), meal));
        var knowledge = ResidentMealKnownNavigation.departureKnowledge(state, meal, state.actorLocations().get(actor).supportingSurface());
        assertEquals(List.of(), ResidentMealKnownNavigation.diningStations(state, meal, knowledge), "COLD final destinations stay exclusive");
        assertEquals(List.of(place.approach()), ResidentMealKnownNavigation.diningGoals(state, meal, knowledge),
                "native traffic must receive the exact owned approach so it can ask its occupant to yield");
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(meal.claimId(), actor,
                FrontierWireTags.tag(meal.phase()), ResidentMealSeating.goalRevision(state, meal), List.of(place.approach()),
                TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
        assertTrue(ActorExecutionComposition.CAPABILITIES.require(meal.executionId().activityKind())
                .permitsNavigationOrder(state, meal.executionId(), order));
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(place.approach().support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:occupied-approach-support-lost"));
        var unknown = ResidentMealKnownNavigation.departureKnowledge(damaged, meal, damaged.actorLocations().get(actor).supportingSurface());
        assertTrue(ResidentMealKnownNavigation.diningGoals(damaged, meal, unknown).isEmpty(), "a soft pedestrian never overrides missing terrain");
    }

    @Test void interruptedWorkerCanLeaveASecondaryPrivateEntranceForFoodAndStorage() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:secondary-exit"),
                139L, FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var home = initial.bootstrap().settlements().get(1);
        var actor = home.residents().getFirst().id();
        var workshop = home.structures().stream().filter(f -> f.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow();
        var secondary = FrontierTraversalPlan.facilityPorts(workshop).get(1);
        var start = secondary.thresholdSurface();
        assertFalse(FrontierTraversalPlan.facilityPort(workshop).orElseThrow().ingressSurfaces().contains(start));
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(initial).traversable(List.of(start)),
                "a private entrance stays unavailable to unrelated through traffic");
        var pantry = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), home.id());
        var meal = testMeal(initial, home, actor, pantry, start);
        var state = withMeal(initial.withActorBody(actor, start.standingBody()), meal);
        var route = ResidentMealKnownNavigation.pathFrom(state, meal, start);
        assertEquals(start, route.getFirst());
        ResidentMealKnownNavigation.requireMovementRoute(state, meal, route);
        var endpoint = ResourceStorageAccess.at(state, pantry).endpoint();
        var storageRoute = ResourceStorageNavigation.plannedPath(state, start, UnitNavigationProfile.VILLAGER, endpoint);
        try (var planner = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(planner)) {
            ResourceStorageNavigation.requireAcceptedDestination(state, start, UnitNavigationProfile.VILLAGER, endpoint,
                    Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt(storageRoute)));
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "acceptance uses exact geometry, not another route search");
        }
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(start.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:secondary-exit-floor-loss"));
        assertThrows(IllegalArgumentException.class,
                () -> ResidentMealKnownNavigation.requireMovementRoute(damaged, meal, route));
        assertThrows(IllegalArgumentException.class, () -> ResourceStorageNavigation.requireAcceptedDestination(damaged,
                start, UnitNavigationProfile.VILLAGER, endpoint,
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt(storageRoute))));
    }
    @Test void admittedVisitorInsideTheActualFacilityDoesNotReturnToExteriorWaiting() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:indoor-meal-approach"), 41L,
                FrontierRulesets.installed("frontier-v3-simulation-terrain-r31")));
        var home = state.bootstrap().settlements().get(5);
        var actor = home.residents().getFirst().id();
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), home.id());
        var port = ResourceStorageAccess.at(state, pantry);
        var facility = ShipmentEndpointComposition.supportingFacility(state, port.endpoint()).orElseThrow();
        var entrance = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(facility).primaryEntrance();
        var inside = entrance.interiorConnector();
        var exterior = entrance.exteriorApproach().getFirst();
        assertTrue(Math.abs(inside.x() - exterior.x()) + Math.abs(inside.z() - exterior.z()) > 3,
                "the actual authored entrance extends beyond the old exterior proximity heuristic");
        var meal = testMeal(state, home, actor, pantry, exterior);
        state = withMeal(state.withActorBody(actor, inside.standingBody()), meal);
        assertTrue(ResidentMealServiceAccess.available(state, pantry, actor));
        assertEquals(List.of(port.interactionStation(state)),
                ResidentMealKnownNavigation.approachStations(state, meal, inside, ignored -> true));
        var route = ResidentMealKnownNavigation.pathFrom(state, meal, inside);
        assertEquals(inside, route.getFirst());
        assertEquals(port.interactionStation(state), route.getLast());
        ResidentMealKnownNavigation.requireMovementRoute(state, meal, route);

        var other = home.residents().get(1).id();
        var occupied = withMeal(state.withActorBody(other, port.interactionStation(state).standingBody()),
                testMeal(state, home, other, pantry, exterior));
        assertFalse(ResidentMealServiceAccess.available(occupied, pantry, actor),
                "being inside the facility never overrides another visitor's service turn");
        assertFalse(ResidentMealKnownNavigation.approachStations(occupied, meal, inside, ignored -> true)
                .contains(port.interactionStation(occupied)));
    }

    @Test void capturedChestDepartureUsesTheSameBodyGeometryDuringPlanningAndReplay() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-chest-departure"), 91L));
        var home = initial.bootstrap().settlements().getFirst();
        var actor = home.residents().getFirst().id();
        var ground = DeclaredRouteFixtures.openStreet(initial, home);
        var container = new SubjectId("container:meal-departure");
        var endpoint = new ShipmentEndpoint.Storage(home.id(), container, ground, Optional.empty(), ground);
        var block = ground.support().offset(0, 1, 0);
        var state = new ResourceStorageDeclared(ContainerRecord.storage(container, home.id(), 27, io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.CHEST, new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0,
                        ResourceStorageRole.WAREHOUSE)), block).apply(initial, home.id());
        var chest = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape(List.of(
                        new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.Box(
                                .0625, 0, .0625, .9375, .875, .9375))), true);
        var captured = new java.util.LinkedHashMap<BlockPosition, NavigationObservation>();
        captured.put(block, NavigationObservation.known(chest));
        for (var neighbor : List.of(ground.support().offset(1, 0, 0), ground.support().offset(-1, 0, 0),
                ground.support().offset(0, 0, 1), ground.support().offset(0, 0, -1))) {
            captured.put(neighbor, NavigationObservation.known(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID));
            captured.put(neighbor.offset(0, 1, 0), NavigationObservation.known(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR));
        }
        state = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(0,
                captured).apply(state,
                io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        var start = new SurfaceAnchor(block);
        var meal = testMeal(state, home, actor, CommunalDiningPlan.initialFoodStorage(state.bootstrap(), home.id()), ground);
        state = withMeal(state.withActorBody(actor, start.standingBody()), meal);
        var step = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.planColdStep(state, actor, 24_001L).orElseThrow();
        assertTrue(step.plannedRoute().isPresent());
        var codecs = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        var decoded = (ResidentMealColdStep) codecs.decode(step.type(), codecs.encode(step));
        try (var empty = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(empty)) {
            var advanced = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(state, actor, decoded);
            assertTrue(advanced.humanPopulation().meals().get(actor).coldTravel().isPresent());
            assertEquals(0, (empty.pendingCount() + empty.deferredCount()), "route acceptance must not launch another search");
        }
    }

    @Test void courtesyDepartureFromPrivateDepotStationHasTheSamePlanningAndReplayPermissions() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:r29-courtesy-meal"), 20260918065L));
        var settlement = initial.bootstrap().settlements().get(6);
        var actor = new SubjectId("resident:7-12");
        var start = SettlementServiceAccessPoints.depotPort(initial, settlement.id()).thresholdSurface();
        var meal = testMeal(initial, settlement, actor, CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id()), start);
        var state = withMeal(initial.withActorBody(actor, start.standingBody()), meal);
        var step = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .planColdStep(state, actor, 90_596L).orElseThrow();
        assertEquals(start, step.plannedRoute().orElseThrow().route().getFirst());
        var codecs = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        var decoded = (ResidentMealColdStep) codecs.decode(step.type(), codecs.encode(step));
        try (var empty = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(empty)) {
            var retained = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(state, actor, decoded);
            assertTrue(retained.humanPopulation().meals().get(actor).coldTravel().isPresent());
            assertEquals(0, (empty.pendingCount() + empty.deferredCount()));
        }
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(start.support(),
                PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:departure-floor-loss"));
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .reduceColdStep(damaged, actor, decoded));
        // An incumbent makes this an exit followed by a waiting approach, not a direct entrance.
        var other = new SubjectId("resident:7-6");
        var port = mealPoint(state, settlement);
        var incumbent = testMeal(state, settlement, other, meal.depotId(), port.waitingSurfaces().getFirst());
        var waiting = withMeal(state.withActorBody(other, port.station().standingBody()), incumbent);
        assertTrue(!ResidentMealServiceAccess.available(waiting, meal.depotId(), actor));
        var waitingStep = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .planColdStep(waiting, actor, 90_596L).orElseThrow();
        var accepted = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .reduceColdStep(waiting, actor, waitingStep);
        assertTrue(accepted.humanPopulation().meals().get(actor).coldTravel().isPresent());
        var route = waitingStep.plannedRoute().orElseThrow().route();
        assertTrue(port.boundary().cleared(route.getLast().standingBody()));
        assertTrue(port.boundary().allowsWaitingRoute(PedestrianLocalDeparture.publicContinuation(waiting, route).orElseThrow()));
        var reentry = new java.util.ArrayList<>(route);
        reentry.add(port.station());
        reentry.add(route.getLast());
        assertThrows(IllegalArgumentException.class,
                () -> ResidentMealKnownNavigation.requireMovementRoute(waiting, meal, reentry));
    }

    @Test void raisedWorkshopMealDepartureCanBeAcceptedAndReplayedWithoutInventingSupport() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:r28-workshop-meal"), 20260918065L));
        var settlement = initial.bootstrap().settlements().get(1);
        var actor = new SubjectId("resident:2-9");
        var workshop = settlement.structures().stream().filter(value -> value.kind() == StructureKind.WORKSHOP)
                .findFirst().orElseThrow();
        var port = SettlementWorkshopServicePort.forWorkshop(workshop);
        var meal = testMeal(initial, settlement, actor, CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id()), port.workStation());
        var state = withMeal(initial.withActorBody(actor, port.workStation().standingBody()), meal);
        var step = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .planColdStep(state, actor, 45_136L).orElseThrow();
        assertEquals(port.workStation(), step.plannedRoute().orElseThrow().route().getFirst());
        var codecs = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        var decoded = (ResidentMealColdStep) codecs.decode(step.type(), codecs.encode(step));
        try (var empty = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(empty)) {
            var retained = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(state, actor, decoded);
            assertTrue(retained.humanPopulation().meals().get(actor).coldTravel().isPresent());
            assertEquals(0, (empty.pendingCount() + empty.deferredCount()), "replay validates the accepted route without starting a new search");
        }
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(step.plannedRoute().orElseThrow().route().get(1).support(),
                PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:workshop-input-floor-loss"));
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .reduceColdStep(damaged, actor, decoded));
        var moved = state.withActorBody(actor, port.inputStation().standingBody());
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .reduceColdStep(moved, actor, decoded));
    }

    @Test void distantReturnedCourierGetsADeferredRouteAndReplayNeedsNoPlannerCache() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:distant-meal"), 20260918065L));
        var settlement = state.bootstrap().settlements().get(6);
        var actor = new SubjectId("resident:7-12");
        var depot = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        var destination = mealPoint(state, settlement).waitingSurfaces().getFirst();
        var remote = state.bootstrap().settlements().getFirst();
        var origin = DeclaredRouteFixtures.networkSurface(state.bootstrap(), state.routeTopology(), remote.id());
        var meal = testMeal(state, settlement, actor, depot, destination);
        state = withMeal(state.withActorBody(actor, new SurfaceAnchor(origin).standingBody()), meal);
        var directState = state;
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> ResidentMealKnownNavigation.path(directState, meal));
        ResidentMealColdStep step;
        try (var planner = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(planner)) {
            assertTrue(io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.planColdStep(state, actor, 24_001L).isEmpty());
            Optional<ResidentMealColdStep> candidate = Optional.empty();
            for (int i = 0; i < 256 && candidate.isEmpty(); i++) {
                planner.advance(io.farfrontier.palemirror.frontier.v3.model.navigation.HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
                candidate = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.planColdStep(state, actor, 24_001L);
            }
            step = candidate.orElseThrow();
            assertTrue(step.plannedRoute().isPresent());
            assertTrue(step.plannedRoute().orElseThrow().route().size() > 200);
        }
        var codecs = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        var decoded = (ResidentMealColdStep) codecs.decode(step.type(), codecs.encode(step));
        assertEquals(step, decoded);
        // A cold/empty new calculation owner cannot make replay depend on search readiness.
        try (var empty = new io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner();
             var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(empty)) {
            var retained = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(state, actor, decoded);
            assertTrue(retained.humanPopulation().meals().get(actor).coldTravel().isPresent());
            assertEquals(0, (empty.pendingCount() + empty.deferredCount()));
            var travel = retained.humanPopulation().meals().get(actor).coldTravel().orElseThrow();
            var arrival = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.planColdStep(retained, actor, travel.arrivalTick()).orElseThrow();
            var arrived = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(retained, actor, arrival);
            assertEquals(travel.route().getLast(), arrived.actorLocations().get(actor).supportingSurface());
            var changed = state.recordPhysicalDelta(new PhysicalDelta(step.plannedRoute().orElseThrow().route().get(3).support(),
                    PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:changed-route"));
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(changed, actor, decoded));
            var moved = state.withActorBody(actor, step.plannedRoute().orElseThrow().route().get(1).standingBody());
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess.reduceColdStep(moved, actor, decoded));
        }
    }
    @Test void idleDestinationsCannotBuildADenseRingAroundAnotherResident() {
        var occupied = java.util.Set.of(SurfaceAnchor.at(128, 63, 12));
        assertTrue(!ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(129, 63, 12), occupied));
        assertTrue(!ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(129, 64, 13), occupied));
        assertTrue(ServiceAreaDestinations.hasStandingClearance(SurfaceAnchor.at(130, 63, 12), occupied));
    }
    @Test void concurrentFutureMealReservationsCannotHoldTheServiceExitHostage() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:concurrent-meal-exit"), 20260918065L));
        var settlement = initial.bootstrap().settlements().get(6);
        var depot = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id());
        var port = mealPoint(initial, settlement);
        var actor = new SubjectId("resident:7-13");
        var state = initial.withActorBody(actor, port.station().standingBody());
        var clearing = testMeal(state, settlement, actor, depot, SurfaceAnchor.at(135, 63, 11))
                .advance(ResidentMeal.Phase.TAKE).advance(ResidentMeal.Phase.CLEAR_ACCESS);
        state = withMeal(state, clearing);
        var actualExits = KnownServiceExitNavigation.exitStations(state, settlement.id(), depot, actor, port.station());
        assertTrue(!actualExits.isEmpty());
        int index = 0;
        for (var exit : actualExits) {
            SubjectId waiter = settlement.residents().stream().map(Resident::id)
                    .filter(id -> !id.equals(actor)).toList().get(index++);
            var meal = testMeal(state, settlement, waiter, depot, exit);
            state = withMeal(state, meal);
        }
        assertTrue(!KnownServiceExitNavigation.exitStations(state, settlement.id(), depot, actor, port.station()).isEmpty(),
                "future eating targets are not committed passage permits");
        var route = ResidentMealKnownNavigation.returnPath(state, clearing);
        assertTrue(port.boundary().cleared(route.getLast().standingBody()));
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id())).identity());
        assertTrue(point.egressSurfaces().contains(route.getLast()));
        assertTrue(ServiceAreaDestinations.temporary(point, route.getLast()),
                "a resident must clear the escape perimeter after eating");
        assertTrue(point.waitingSurfaces().stream().noneMatch(point.egressSurfaces()::contains));
        assertTrue(!ResidentMealServiceAccess.available(state, depot, settlement.residents().getFirst().id()));
        state = state.withActorBody(actor, route.getLast().standingBody());
        assertTrue(ResidentMealServiceAccess.available(state, depot, settlement.residents().getFirst().id()),
                "a witnessed exit, not home arrival, releases the turn");
        // COLD applicants waiting for this incumbent are transit, not physical
        // occupants or final parking claims. Otherwise this is a circular wait.
        var blocked = state.withActorBody(actor, port.station().standingBody());
        for (int i = 0; i < actualExits.size(); i++) {
            var waiter = settlement.residents().stream().map(Resident::id).filter(id -> !id.equals(actor)).toList().get(i);
            blocked = blocked.withActorBody(waiter, actualExits.get(i).standingBody());
        }
        assertTrue(!KnownServiceExitNavigation.exitStations(blocked, settlement.id(), depot, actor, port.station()).isEmpty());
        assertEquals(actualExits, KnownServiceExitNavigation.supportedExitStations(blocked,
                settlement.id(), depot, actor, port.station()),
                "HOT exposes supported goals to traffic/courtesy; incoming COLD transit cannot reserve the incumbent's exit");
        var damaged = blocked;
        for (var exit : actualExits) {
            damaged = damaged.recordPhysicalDelta(new PhysicalDelta(exit.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                    Optional.empty(), Optional.empty(), "test:damaged-service-exit"));
        }
        assertTrue(KnownServiceExitNavigation.supportedExitStations(damaged,
                settlement.id(), depot, actor, port.station()).isEmpty(),
                "courtesy must not turn a damaged physical exit into a traversable goal");
    }

    @Test void authoredThresholdAndEscapeSupportsRemainTraversableBeneathTheRoof() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-egress-geometry"), 20260918065L));
        var settlement = state.bootstrap().settlements().get(6);
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        var access = ResourceStorageAccess.at(state, pantry);
        var facility = ShipmentEndpointComposition.supportingFacility(state, access.endpoint()).orElseThrow();
        var port = mealPoint(state, settlement);
        var entrance = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(facility).primaryEntrance();
        var knowledge = KnownPedestrianRouteKnowledge.forSettlement(state, settlement.id(), List.of(
                new KnownPedestrianRouteKnowledge.Passage(facility, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
        assertTrue(knowledge.traversable(List.of(entrance.thresholdSurface())), "the declared threshold remains traversable beneath an authored roof");
        var exits = ServiceClearanceTargets.egressRegion(port.boundary(), knowledge);
        assertTrue(exits.stream().allMatch(surface -> knowledge.traversable(List.of(surface))));
        var socket = new SurfaceAnchor(state.inventory().surfaces().get(pantry).position());
        assertTrue(exits.stream().noneMatch(surface -> surface.equals(socket)),
                "an interior chest socket cannot be an exit station");
    }

    @Test void protectedExitReplacesAStalePublicWaitingPocketInBothModes() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-stale-public-pocket"), 20260918065L));
        var settlement = initial.bootstrap().settlements().get(6);
        // No unrelated incumbent is part of this isolated access-turn fixture.
        var ground = settlement.layout().paving().stream().map(SurfaceAnchor::new)
                .filter(surface -> PedestrianLocalDeparture.publicPosition(initial, surface))
                .filter(surface -> initial.actorLocations().values().stream()
                        .noneMatch(body -> body.supportingSurface().manhattanDistance(surface) < 14))
                .filter(surface -> initial.inventory().surfaces().values().stream()
                        .noneMatch(store -> store.fixed() && store.position().equals(surface.support().offset(1, 1, 0))))
                .sorted(java.util.Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z))
                .findFirst().orElseThrow();
        var pantry = new SubjectId("container:stale-public-meal-pocket");
        var endpoint = new ShipmentEndpoint.Storage(settlement.id(), pantry, ground, Optional.empty(), ground);
        var record = ContainerRecord.storage(pantry, settlement.id(), 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var state = new ResourceStorageDeclared(record, ground.support().offset(1, 1, 0)).apply(initial, settlement.id());
        var declaration = ServiceBoundaryComposition.declaration(state, pantry);
        var port = ServiceBoundaryComposition.geometry(state, declaration.identity());
        var exits = port.egressSurfaces();
        var actor = new SubjectId("resident:7-1");
        var stalePocket = KnownServiceExitNavigation.plannedClearancePathFrom(state, settlement.id(), pantry,
                actor, actor, 0, 1L, port.station()).getLast();
        assertTrue(exits.contains(stalePocket));
        state = state.withActorBody(actor, stalePocket.standingBody());
        var meal = testMeal(state, settlement, actor, pantry, stalePocket);
        assertTrue(!ResidentMealKnownNavigation.atWaitingPocket(state, meal), "COLD must not hold an obsolete escape-blocking pocket");
        assertTrue(ResidentMealKnownNavigation.waitingStationAvailable(state, meal, port.station()),
                "an authorized entrance may use intermediate boundary stations without parking there");
        var occupant = new SubjectId("resident:7-13");
        var first = testMeal(state, settlement, occupant, meal.depotId(), stalePocket);
        state = withMeal(state.withActorBody(occupant, port.station().standingBody()), first);
        assertTrue(!ResidentMealKnownNavigation.waitingStationAvailable(state, meal, stalePocket), "HOT must invalidate its cached pocket without an entrance turn");
        var route = ResidentMealKnownNavigation.path(state, meal);
        assertTrue(!route.getLast().equals(stalePocket));
        assertTrue(!exits.contains(route.getLast()));
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, pantry).identity());
        var rest = ServiceAreaDestinations.select(ServiceClearanceRoutes.fromService(state,actor,stalePocket,
                ServiceBoundaryComposition.declaration(state,meal.depotId()).identity()),actor,stalePocket,java.util.Set.of(),candidate -> true,candidate -> true).orElseThrow();
        assertTrue(!ServiceAreaDestinations.temporary(point, rest));
    }

    @Test void occupiedExitIsNotTheOnlyGoalAndParkingDoesNotOwnClearance() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:exit-region"), 20260918065L));
        var settlement = initial.bootstrap().settlements().get(6);
        var actor = settlement.residents().getFirst().id();
        var other = settlement.residents().get(1).id();
        var depot = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id());
        var port = mealPoint(initial, settlement);
        var state = initial.withActorBody(actor, port.station().standingBody());
        var exits = KnownServiceExitNavigation.exitStations(state, settlement.id(), depot, actor, port.station());
        assertTrue(exits.size() > 1, "the service is an exit region, not one exact parking cell");
        var blocked = state.withActorBody(other, exits.getFirst().standingBody());
        var alternatives = KnownServiceExitNavigation.exitStations(blocked, settlement.id(), depot, actor, port.station());
        assertTrue(!alternatives.contains(exits.getFirst()));
        assertTrue(!alternatives.isEmpty());
        assertTrue(alternatives.stream().allMatch(surface -> port.boundary().cleared(surface.standingBody())));
        var arbitraryParking = SurfaceAnchor.at(130, 63, 30);
        var moving = testMeal(blocked, settlement, actor, depot, arbitraryParking);
        var clearing = new ResidentMeal(actor,
                 settlement.id(),
                 depot,
                 arbitraryParking,
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), moving.sourceAccountId(), moving.actorAccountId(), moving.portion(), moving.claimId(), moving.retainedWorkOwner(),
                 ResidentMeal.Phase.CLEAR_ACCESS, moving.startedAtTick(), Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(actor,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, moving.claimId(), 1L));
        var path = ResidentMealKnownNavigation.clearancePathFrom(blocked, clearing, port.station());
        assertTrue(port.boundary().cleared(path.getLast().standingBody()));
        assertTrue(!path.getLast().equals(arbitraryParking));
        // A legitimate detour may cross an occupied outside cell. It is transit space,
        // not an admissible stop: truncating there used to make the producer's own receipt fail.
        var occupiedExit = exits.getFirst();
        var crossed = new java.util.concurrent.atomic.AtomicBoolean();
        try (var ignored = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind(
                (geometry, from, target) -> {
                    var prefix = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.calculate(
                            geometry, from, occupiedExit);
                    var tail = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.calculate(
                            geometry, occupiedExit, target);
                    if (prefix.status() != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FOUND
                            || tail.status() != io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FOUND)
                        return tail;
                    var combined = new java.util.ArrayList<>(prefix.route());
                    combined.addAll(tail.route().subList(1, tail.route().size()));
                    crossed.set(true);
                    return new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult(
                            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FOUND,
                            List.copyOf(combined), prefix.workUnits() + tail.workUnits(),
                            prefix.regions() + tail.regions(), "supported detour through occupied transit space");
                })) {
            var detour = KnownServiceExitNavigation.plannedClearancePathFrom(blocked, settlement.id(), depot,
                    clearing.claimId(), actor, 0, 1, port.station());
            assertTrue(crossed.get());
            assertTrue(detour.contains(occupiedExit), "exercise the occupied first outside cell, not merely another goal");
            assertFalse(ServiceDestinationClaims.forImmediateExit(blocked, actor).contains(detour.getLast()));
            ServiceBoundaryComposition.knowledge(blocked,
                    ServiceBoundaryComposition.declaration(blocked, depot).identity()).forActor(blocked, actor).requireRoute(detour);
        }
    }
    @Test void waitingApproachCannotOccupyAnotherMealsReservedClearanceAndHotCanRejectOccupiedPockets() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:meal-waiting-clearance"), 20260918065L));
        Settlement settlement = state.bootstrap().settlements().get(6);
        SubjectId resident = settlement.residents().getFirst().id();
        SubjectId other = settlement.residents().get(1).id();
        SubjectId depot = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        ResidentMeal meal = testMeal(state, settlement, resident, depot,
                state.actorLocations().get(resident).supportingSurface());
        SurfaceAnchor originalPocket = ResidentMealKnownNavigation.path(state, meal).getLast();
        var navigationState = withMeal(state, meal);
        var capability = new MealActivityCapability();
        var issuedOrder = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(meal.claimId(), resident,
                FrontierWireTags.tag(meal.phase()), meal.startedAtTick() + 1L, List.of(originalPocket), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        assertTrue(capability.permitsNavigationOrder(navigationState, meal.executionId(), issuedOrder));
        assertFalse(capability.permitsNavigationOrder(navigationState, meal.executionId(),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(resident, resident,
                        issuedOrder.goalOrdinal(), issuedOrder.goalRevision(), issuedOrder.legalStations(), issuedOrder.capability(), issuedOrder.arrivalPolicy())),
                "the resident is not the retained portion's activity owner");
        assertFalse(capability.permitsNavigationOrder(navigationState, meal.executionId(),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(meal.claimId(), resident,
                        issuedOrder.goalOrdinal(), issuedOrder.goalRevision() + 1L, issuedOrder.legalStations(), issuedOrder.capability(), issuedOrder.arrivalPolicy())),
                "a matching destination cannot borrow another meal generation");
        ResidentMeal departing = testMeal(state, settlement, other, depot, originalPocket);
        FrontierWorldState reserved = state.withChanges(FrontierWorldStateUpdate.begin()
                .humanPopulation(state.humanPopulation().withMeal(departing))
                .actorExecutions(state.actorExecutions().begin(departing.executionId(), 0L)));
        assertTrue(!ResidentMealKnownNavigation.waitingStationAvailable(reserved, meal, originalPocket));
        assertFalse(capability.permitsNavigationOrder(withMeal(reserved, meal), meal.executionId(), issuedOrder),
                "a new exit reservation revokes an already-issued native approach immediately");
        SurfaceAnchor alternative = ResidentMealKnownNavigation.path(reserved, meal).getLast();
        assertTrue(!alternative.equals(originalPocket), "arrival must not steal a reserved departure destination");
        assertTrue(!ResidentMealKnownNavigation.pathFrom(reserved, meal,
                reserved.actorLocations().get(resident).supportingSurface(), station -> !station.equals(alternative))
                .getLast().equals(alternative), "HOT physical availability must choose another waiting point");
        assertThrows(io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable.class,
                () -> ResidentMealKnownNavigation.pathFrom(reserved, meal,
                        reserved.actorLocations().get(resident).supportingSurface(), station -> false));

        var origin = DeclaredRouteFixtures.openStreet(state, settlement);
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(resident, resident,
                FrontierWireTags.tag(meal.phase()), 1L, List.of(originalPocket), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        var route = ResidentMealKnownNavigation.departureKnowledge(state, meal, origin).plannedPath(origin, order);
        var travel = new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, route, 24_001L, 20L, 1L);
        FrontierWorldState inFlight = reserved.withActorBody(resident, origin.standingBody()).withChanges(FrontierWorldStateUpdate.begin()
                .humanPopulation(reserved.humanPopulation().withMeal(meal.withColdTravel(travel)))
                .actorExecutions(reserved.actorExecutions().begin(meal.executionId(), 0L)));
        var interrupted = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .planColdStep(inFlight, resident, travel.departedAtTick() + 1L).orElseThrow();
        assertTrue(interrupted.nextSurface().isEmpty(), "new exit claim invalidates an in-flight waiting destination");
        FrontierWorldState replannable = io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess
                .reduceColdStep(inFlight, resident, interrupted);
        assertTrue(replannable.humanPopulation().meals().get(resident).coldTravel().isEmpty());
        assertEquals(meal.claimId(), replannable.humanPopulation().meals().get(resident).claimId(),
                "replanning preserves the portion claim, it does not cancel or duplicate a meal");
    }

    private static ServiceAccessPoint mealPoint(FrontierWorldState state, Settlement settlement) {
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        return ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, pantry).identity());
    }

    private static ResidentMeal testMeal(FrontierWorldState state, Settlement settlement,
                                         SubjectId resident, SubjectId depot, SurfaceAnchor clearing) {
        return new ResidentMeal(resident,
                 settlement.id(),
                 depot,
                 clearing,
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), ReferenceContainerCustody.scopeId(depot), new SubjectId("custody:resident-meal-" + resident.value().replace(':',
                 '-')), new FoodPortion(FoodCatalog.BREAD, 1_000, java.util.Map.of(new SubjectId("lot:meal-waiting"), 1)),
                 new SubjectId("claim:meal-waiting-" + resident.value().replace(':', '-')), Optional.empty(), ResidentMeal.Phase.MOVE,
                 24_000L, Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL,
                        new SubjectId("claim:meal-waiting-" + resident.value().replace(':', '-')), 1L));
    }

    private static FrontierWorldState withMeal(FrontierWorldState state, ResidentMeal meal) {
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .humanPopulation(state.humanPopulation().withMeal(meal))
                .actorExecutions(state.actorExecutions().begin(meal.executionId(), meal.executionId().generation() - 1L)));
    }

    @Test void admittedShortEntranceStillRespectsAChangedPhysicalServiceCell() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-meal-changed-service"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId resident = settlement.residents().getFirst().id();
        SubjectId depot = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id());
        var port = mealPoint(initial, settlement);
        var access = ResourceStorageAccess.at(initial, depot);
        var facility = ShipmentEndpointComposition.supportingFacility(initial, access.endpoint()).orElseThrow();
        var inside = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(facility).primaryEntrance().interiorConnector();
        FrontierWorldState atEntrance = initial.withActorBody(resident, inside.standingBody());
        ResidentMeal meal = new ResidentMeal(resident,
                 settlement.id(),
                 depot,
                 inside,
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), ReferenceContainerCustody.scopeId(depot), new SubjectId("custody:resident-meal-changed-service"),
                 new FoodPortion(FoodCatalog.BREAD, 1_000, java.util.Map.of(new SubjectId("lot:meal-changed-service"), 1)),
                 new SubjectId("claim:meal-changed-service"), Optional.empty(), ResidentMeal.Phase.MOVE, 24_000L, Optional.empty(),
                 new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL,
                 new SubjectId("claim:meal-changed-service"), 1L));
        var route = ResidentMealKnownNavigation.path(atEntrance, meal);
        assertEquals(port.station(), route.getLast());
        ResidentMealKnownNavigation.requireMovementRoute(atEntrance, meal, route);
        FrontierWorldState blocked = atEntrance.recordPhysicalDelta(new PhysicalDelta(
                port.station().support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:changed-depot-service"));
        assertThrows(IllegalArgumentException.class,
                () -> ResidentMealKnownNavigation.requireMovementRoute(blocked, meal, route));
    }

    @Test void residentReleasedAtDepotSideStationCanCompleteColdMealApproach() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-meal-side-station"), 20260918065L));
        Settlement settlement = initial.bootstrap().settlements().get(6);
        SubjectId resident = new SubjectId("resident:7-21");
        SubjectId depot = CommunalDiningPlan.initialFoodStorage(initial.bootstrap(), settlement.id());
        SettlementDepotServicePort port = SettlementDepotServicePort.forDepot(settlement.structures().stream()
                .filter(value -> value.kind() == StructureKind.DEPOT).findFirst().orElseThrow());
        SurfaceAnchor side = port.stations().get(3);
        assertTrue(KnownPedestrianRouteKnowledge.forPublicJourney(initial, settlement.id(), List.of()).traversable(List.of(side)));
        var actors = new java.util.LinkedHashMap<>(initial.actorLocations());
        actors.put(resident, ActorLocation.standingOn(side, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER));
        FrontierWorldState state = initial.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors));
        ResidentMeal meal = new ResidentMeal(resident,
                 settlement.id(),
                 depot,
                 side,
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), ReferenceContainerCustody.scopeId(depot), new SubjectId("custody:resident-meal-side"), new FoodPortion(FoodCatalog.BREAD,
                 1_000, java.util.Map.of(new SubjectId("lot:resident-meal-side"), 1)), new SubjectId("claim:resident-meal-side"),
                 Optional.empty(), ResidentMeal.Phase.MOVE, 22_639L, Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, new SubjectId("claim:resident-meal-side"),
                 1L));

        List<SurfaceAnchor> route = ResidentMealKnownNavigation.path(state, meal);

        assertEquals(side, route.getFirst());
        var point = mealPoint(state, settlement);
        assertTrue(route.getLast().equals(point.station()) || point.waitingSurfaces().contains(route.getLast()));
        var near = state.withActorBody(resident, route.getLast().standingBody());
        var entry = ResidentMealKnownNavigation.path(near, meal);
        assertEquals(point.station(), entry.getLast());
        ResidentMealKnownNavigation.requireMovementRoute(near, meal, entry);
        assertTrue(route.size() > 1);
    }

    @Test void sixthSettlementResidentHasKnownRouteToItsFoodStorage() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-meal-route-six"), 41L));
        Settlement settlement = state.bootstrap().settlements().get(5);
        SubjectId resident = settlement.residents().getFirst().id();
        SubjectId depot = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        ResidentMeal meal = new ResidentMeal(resident, settlement.id(), depot, state.actorLocations().get(resident).supportingSurface(),
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), ReferenceContainerCustody.scopeId(depot), new SubjectId("custody:resident-meal-six"), new FoodPortion(FoodCatalog.BREAD,
                 1_000, java.util.Map.of(new SubjectId("lot:resident-meal-six"), 1)), new SubjectId("claim:resident-meal-six"),
                 Optional.empty(), ResidentMeal.Phase.MOVE, 6_000L, Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, new SubjectId("claim:resident-meal-six"),
                 1L));
        List<SurfaceAnchor> route = ResidentMealKnownNavigation.path(state, meal);
        assertEquals(state.actorLocations().get(resident).supportingSurface(), route.getFirst());
        var port = mealPoint(state, settlement);
        assertTrue(port.boundary().cleared(route.getLast().standingBody()));
        var waitingActors = new java.util.LinkedHashMap<>(state.actorLocations());
        waitingActors.put(resident, ActorLocation.standingOn(route.getLast(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER));
        List<SurfaceAnchor> shortEntry = ResidentMealKnownNavigation.path(
                state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(waitingActors)), meal);
        assertEquals(port.station(), shortEntry.getLast());
        var arrived = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(waitingActors));
        var calculation = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.prepare(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.readView(),
                () -> ResidentMealKnownNavigation.path(arrived, meal));
        assertEquals(shortEntry, calculation.observation().result());
        assertTrue(route.size() > 1);
    }

    @Test void idleResidentAndWorkshopWorkerUseSameKnownFoodGoal() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-meal-route"), 422L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SubjectId resident = settlement.residents().getFirst().id();
        SubjectId depot = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        ResidentMeal meal = new ResidentMeal(resident, settlement.id(), depot, state.actorLocations().get(resident).supportingSurface(),
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), ReferenceContainerCustody.scopeId(depot), new SubjectId("custody:resident-meal-route"), new FoodPortion(FoodCatalog.BREAD,
                 1_000, java.util.Map.of(new SubjectId("lot:resident-meal-route"), 1)), new SubjectId("claim:resident-meal-route"),
                 Optional.empty(), ResidentMeal.Phase.MOVE, 24_000L, Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, new SubjectId("claim:resident-meal-route"),
                 1L));
        var point = mealPoint(state, settlement);
        SurfaceAnchor service = point.station();
        List<SurfaceAnchor> fromIdle = ResidentMealKnownNavigation.path(state, meal);
        assertEquals(state.actorLocations().get(resident).supportingSurface(), fromIdle.getFirst());
        assertTrue(point.boundary()
                .cleared(fromIdle.getLast().standingBody()));
        assertTrue(fromIdle.size() > 1);
        ResidentMeal returning = new ResidentMeal(resident, settlement.id(), depot, state.actorLocations().get(resident).supportingSurface(),
                 new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + settlement.id().value().substring("settlement:".length()) + "-kitchen"),
                 "dining"), meal.sourceAccountId(), meal.actorAccountId(), meal.portion(), meal.claimId(), meal.retainedWorkOwner(),
                 ResidentMeal.Phase.CLEAR_ACCESS, meal.startedAtTick(), Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(resident,
                 io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, meal.claimId(), 1L));
        var serviceActors = new java.util.LinkedHashMap<>(state.actorLocations());
        serviceActors.put(resident, ActorLocation.standingOn(service, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER));
        List<SurfaceAnchor> exit = ResidentMealKnownNavigation.returnPath(
                state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(serviceActors)), returning);
        assertEquals(service, exit.getFirst());
        assertTrue(point.boundary().cleared(exit.getLast().standingBody()),
                "clearance ends at a safe exit, not at the resident's former parking point");
        SettlementStructure workshop = settlement.structures().stream()
                .filter(value -> value.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow();
        SurfaceAnchor work = SettlementWorkshopServicePort.forWorkshop(workshop).workStation();
        List<SurfaceAnchor> fromWorkshop = ResidentMealKnownNavigation.pathFrom(state, meal, work);
        assertEquals(work, fromWorkshop.getFirst());
        assertTrue(point.boundary()
                .cleared(fromWorkshop.getLast().standingBody()));
        assertTrue(fromWorkshop.size() > 1);
    }
}
