package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OwnedDepartureKnowledgeTest {
    @Test void exitUsesCurrentOutsideFloorWhenNominalApronsHaveLostTheirSupport() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:changed-exterior-floor"), 140L,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var building = home.structures().stream().filter(value -> !FrontierTraversalPlan.facilityPorts(value).isEmpty()).findFirst().orElseThrow();
        var ports = FrontierTraversalPlan.facilityPorts(building);
        var start = ports.getFirst().interiorConnector();
        var nominal = ports.stream().flatMap(port -> port.exteriorApproach().stream()).distinct().toList();
        var observations = new HashMap<BlockPosition, NavigationObservation>();
        for (var apron : nominal) {
            observations.put(apron.support(), NavigationObservation.known(NavigationCell.AIR));
            observations.put(apron.support().offset(0, -1, 0), NavigationObservation.known(NavigationCell.SOLID));
            observations.put(apron.support().offset(0, 1, 0), NavigationObservation.known(NavigationCell.AIR));
            observations.put(apron.support().offset(0, 2, 0), NavigationObservation.known(NavigationCell.AIR));
        }
        var changed = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(state.navigationGeometry().revision(), observations)));
        var departure = PedestrianLocalDeparture.departure(changed, start).forProfile(UnitNavigationProfile.VILLAGER);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> departure.plannedToAny(start, nominal));
        var route = departure.plannedToAny(start, PedestrianLocalDeparture.exteriorTargets(changed, home.id(), start, UnitNavigationProfile.VILLAGER));
        assertTrue(route.size() > 1);
        assertTrue(PedestrianLocalDeparture.publicPosition(changed, route.getLast()));
        assertTrue(departure.traversable(route), "the alternative still needs a connected permitted exit");
        var endpoint = route.getLast();
        var unknown = changed.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                changed.navigationGeometry().observe(changed.navigationGeometry().revision(), Map.of(
                        endpoint.support().offset(0, 1, 0), NavigationObservation.unavailable(NavigationObservation.Kind.CHUNK_UNAVAILABLE)))));
        assertTrue(PedestrianLocalDeparture.exteriorTargets(unknown, home.id(), start, UnitNavigationProfile.VILLAGER).contains(endpoint),
                "known support with unknown body clearance must remain a query, not disappear as a blocked exit");
        var wait = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> PedestrianLocalDeparture.departure(unknown, start).forProfile(UnitNavigationProfile.VILLAGER).plannedToAny(start, List.of(endpoint)));
        assertTrue(wait.awaitable(), "missing exit evidence must use the ordinary addressed geometry wait");

    }

    @Test void completedLowExitUsesTheActualBodyProfileInsteadOfHumanHeadroom() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:profiled-exterior"), 140L,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var exterior = home.structures().stream().flatMap(building -> FrontierTraversalPlan.facilityPorts(building).stream())
                .flatMap(port -> port.exteriorApproach().stream()).distinct()
                .filter(point -> !PedestrianLocalDeparture.publicPosition(state, point))
                .filter(point -> PedestrianLocalDeparture.departure(state, point).traversable(List.of(point)))
                .findFirst().orElseThrow();
        var samples = new HashMap<BlockPosition, NavigationObservation>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            samples.put(exterior.support().offset(dx, 0, dz), NavigationObservation.known(NavigationCell.SOLID));
            samples.put(exterior.support().offset(dx, 1, dz), NavigationObservation.known(NavigationCell.AIR));
            samples.put(exterior.support().offset(dx, 2, dz), NavigationObservation.known(new NavigationCell(
                    new NavigationShape(List.of(new NavigationShape.Box(0, .5, 0, 1, 1, 1))), true)));
        }
        var changed = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(state.navigationGeometry().revision(), samples)));
        assertFalse(PedestrianLocalDeparture.exteriorTargets(changed, home.id(), exterior).isEmpty(), "a tall body cannot claim this exterior");
        assertTrue(PedestrianLocalDeparture.exteriorTargets(changed, home.id(), exterior, UnitNavigationProfile.DONKEY).isEmpty(),
                "a low body already at a supported exterior must continue, not request another private exit");
    }

    @Test void aReachedExteriorCanContinueWithoutBecomingPublicParking() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:exterior-departure"), 140L,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var exterior = home.structures().stream().flatMap(building -> FrontierTraversalPlan.facilityPorts(building).stream())
                .flatMap(port -> port.exteriorApproach().stream()).distinct()
                .filter(point -> !PedestrianLocalDeparture.publicPosition(state, point))
                .filter(point -> PedestrianLocalDeparture.departure(state, point).traversable(List.of(point)))
                .findFirst().orElseThrow();
        assertTrue(FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(exterior.support()));
        assertTrue(PedestrianLocalDeparture.exteriorTargets(state, home.id(), exterior).isEmpty(),
                "a completed exit must continue into transit instead of walking to itself again");
        assertFalse(PedestrianLocalDeparture.publicPosition(state, exterior), "departure cannot grant idle parking");
        var unavailable = NavigationObservation.unavailable(NavigationObservation.Kind.CHUNK_UNAVAILABLE);
        var unknown = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry()
                .observe(0, Map.of(exterior.support(), unavailable, exterior.support().offset(0, 1, 0), unavailable))));
        assertFalse(PedestrianLocalDeparture.exteriorTargets(unknown, home.id(), exterior).isEmpty(),
                "declared exterior membership cannot replace current support evidence");
    }

    @Test void serviceParkingWaitsWhenTheOwnedDepartureLosesBlockEvidence() {
        var world = new WorldId("frontier:unobserved-parking");
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var bounds = state.bootstrap().bounds();
        var origin = SurfaceAnchor.at(bounds.minX() + 16, state.bootstrap().terrain().baselineSupportY(), bounds.minZ() + 16);
        var unknown = NavigationObservation.unavailable(NavigationObservation.Kind.CHUNK_UNAVAILABLE);
        state = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                state.navigationGeometry().observe(0, Map.of(origin.support(), unknown, origin.support().offset(0, 1, 0), unknown))));
        var actor = new SubjectId("resident:owned-contact");
        var facts = new ActorActuationFacts(world, actor, ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                Optional.empty(), Optional.empty(), false);
        var departure = KnownPedestrianRouteKnowledge.forFrontier(state);
        var clearance = ServiceClearanceRoutes.fromOwned(state, facts, departure, Set.of());
        var unavailable = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> clearance.knowledge().localMovementRoutes(origin));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, unavailable.status());
        assertTrue(ServiceAreaDestinations.select(clearance, actor, origin, Set.of(), surface -> true, surface -> true).isEmpty());
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, Set.of(), surface -> true, surface -> true).isEmpty());
    }

    @Test void onlySupportedPublicParkingCanFinishClearanceAndAnInteriorSidestepCannot() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:public-clearance"), 139L,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var building = home.structures().stream().filter(value -> value.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var interior = new SurfaceAnchor(building.placement().world(new BlockPosition(13, 1, 11)));
        assertFalse(ServiceClearanceRoutes.publicParkingPosition(state, UnitNavigationProfile.VILLAGER, interior),
                "a declared interior corridor may be transit but cannot acknowledge public parking clearance");
        var bounds = state.bootstrap().bounds();
        var open = SurfaceAnchor.at(bounds.minX() + 8, state.bootstrap().terrain().baselineSupportY(), bounds.minZ() + 8);
        assertTrue(ServiceClearanceRoutes.publicParkingPosition(state, UnitNavigationProfile.VILLAGER, open));
        assertFalse(ServiceClearanceRoutes.publicParkingPosition(state, UnitNavigationProfile.VILLAGER,
                new SurfaceAnchor(open.support().offset(0, 1, 0))), "unknown floating support cannot complete an exit");
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(open.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:public-support-lost"));
        assertFalse(ServiceClearanceRoutes.publicParkingPosition(damaged, UnitNavigationProfile.VILLAGER, open),
                "authored/public membership cannot hide a lost support");
    }
    @Test void currentOwnedContactLeavesAnOffCentrePoseWithoutOpeningCentredArrivalOrAStaleIncarnation() {
        var world = new WorldId("frontier:owned-departure");
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var bounds = state.bootstrap().bounds();
        var start = SurfaceAnchor.at(bounds.minX() + 16, state.bootstrap().terrain().baselineSupportY(), bounds.minZ() + 16);
        var target = SurfaceAnchor.at(start.x() + 1, start.y(), start.z());
        var samples = new HashMap<BlockPosition, NavigationObservation>();
        for (int dx = -2; dx <= 3; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 3; dy++)
            samples.put(start.support().offset(dx, dy, dz), NavigationObservation.known(dy == 0 ? NavigationCell.SOLID : NavigationCell.AIR));
        samples.put(start.support().offset(0, 1, 0), NavigationObservation.known(new NavigationCell(
                new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, .4, 1, 1))), true)));
        state = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(0, samples)));
        var actor = new SubjectId("resident:owned-contact"); var bodyId = new ActorBodyId(actor, 1);
        var pose = new ActorDeparturePose(bodyId, new NavigationContact(start, start.x() + .8, start.y() + 1, start.z() + .5));
        var location = new ActorLocation(start.standingBody(), ActorCondition.HEALTHY, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER, Optional.of(pose));
        var body = new ActorBodyState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor), location,
                FencedRecoveryState.empty()).prepare(bodyId).running(bodyId);
        var binding = Optional.of(body.require(bodyId));
        var facts = new ActorActuationFacts(world, actor, location, binding, Optional.empty(), false);
        var geometry = KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(UnitNavigationProfile.VILLAGER);
        var order = new MovementOrder(actor, actor, 0, 1, List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> geometry.path(start, order), "centred departure really is obstructed");
        var owned = geometry.forOwnedActor(facts);
        assertEquals(List.of(start, target), owned.path(start, order));
        assertFalse(owned.clearStation(start), "an observed first edge grants no centred destination");
        var withoutPose = new ActorActuationFacts(world, actor, ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                binding, Optional.empty(), false);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> owned.forOwnedActor(withoutPose).path(start, order),
                "reusing the same geometry must drop the prior actor contact when current facts have none");
        var stale = new ActorLocation(start.standingBody(), ActorCondition.HEALTHY, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER,
                Optional.of(new ActorDeparturePose(new ActorBodyId(actor, 2), pose.contact())));
        assertThrows(IllegalArgumentException.class, () -> geometry.forOwnedActor(new ActorActuationFacts(world, actor, stale, binding, Optional.empty(), false)));
    }
    @Test void coldWideContactCanLeaveAndCheckpointWithoutRecenteringOrInventingNativeEvidence() {
        var world = new WorldId("frontier:cold-wide-contact");
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var bounds = state.bootstrap().bounds();
        var start = SurfaceAnchor.at(bounds.minX() + 16, state.bootstrap().terrain().baselineSupportY(), bounds.minZ() + 16);
        var target = SurfaceAnchor.at(start.x() + 1, start.y(), start.z());
        var samples = new HashMap<BlockPosition, NavigationObservation>();
        for (int dx = -2; dx <= 3; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 4; dy++)
            samples.put(start.support().offset(dx, dy, dz), NavigationObservation.known(dy == 0 ? NavigationCell.SOLID : NavigationCell.AIR));
        samples.put(start.support().offset(0, 1, 0), NavigationObservation.known(new NavigationCell(
                new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, .4, .625, 1))), true)));
        state = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(0, samples)));
        var actor = new SubjectId("pack:cold-contact");
        var contact = new NavigationContact(start, start.x() + 1.15, start.y() + 1, start.z() + .5);
        var location = ActorLocation.standingOn(start, ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY).withColdContact(contact);
        var facts = new ActorActuationFacts(world, actor, location, Optional.empty(), Optional.empty(), false);
        var base = KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(UnitNavigationProfile.DONKEY);
        var duty = new SubjectId("transport:cold-contact");
        var order = new MovementOrder(duty, actor, 1, 1, List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> base.path(start, order));
        assertTrue(PedestrianVerticalSettlement.confirmed(location.body(), base.geometry(), location.navigationProfile()).isPresent(),
                "the nominal cell alone would incorrectly settle the body onto the higher partial block");
        var owned = base.forOwnedActor(facts);
        assertTrue(PedestrianVerticalSettlement.confirmed(location, base.geometry()).isEmpty(), "the current exact contact is already valid");
        var route = owned.path(start, order);
        assertEquals(List.of(start, target), route);
        assertFalse(owned.clearStation(start), "a departure is not a centred receiving station");
        var centred = new ActorActuationFacts(world, actor, ActorLocation.standingOn(start, ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY),
                Optional.empty(), Optional.empty(), false);
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> owned.forOwnedActor(centred).path(start, order),
                "a cached contact cannot survive removal of its owner fact");
        var unknown = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry()
                .observe(1, Map.of(start.support().offset(1, 1, 0), NavigationObservation.unavailable(NavigationObservation.Kind.CHUNK_UNAVAILABLE)))));
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> KnownPedestrianRouteKnowledge.forFrontier(unknown)
                .forOwnedActor(facts).path(start, order), "a retained COLD pose cannot supply missing current footprint geometry");
        var bodyOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, location, FencedRecoveryState.empty()), Optional.empty());
        var controller = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.TRANSPORT, duty);
        var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, duty, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(request, request.successor());
        var vacancy = new ActorColdTravel.Vacancy(bodyOwner, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var travel = new ActorColdTravel(grant, new TimedKnownRoute(order, route, 100, 4, grant.execution().generation()), vacancy);
        body = body.apply(new ActorBodyOwnerEvent(bodyOwner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.TravelStarted(travel)), bounds);
        body = io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec.snapshot(body));
        assertEquals(contact, ((ActorBodyPose.Supported) body.poseAt(100)).contact());
        assertEquals(contact, ((ActorBodyPose.Supported) body.poseAt(103)).contact());
        assertEquals(target.x() + .5, body.poseAt(104).point().x());
        body = body.apply(new ActorBodyOwnerEvent(bodyOwner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.TravelCheckpointed(travel, 103, 0)), bounds);
        assertEquals(contact, body.body().location().contact());
        assertTrue(body.body().location().departurePose().isEmpty());
    }

}
