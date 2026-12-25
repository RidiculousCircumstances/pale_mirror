package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OwnedCourtesyGeometryTest {
    @Test void independentBodyCanLeaveARealInteriorWithoutAnAggregateActorAndCannotUseOccupiedOrDestroyedFloor() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:owned-courtesy"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var building = home.structures().stream().filter(value -> value.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var actor = new SubjectId("resident:independent-courtesy"); var other = new SubjectId("resident:independent-neighbour");
        var origin = new SurfaceAnchor(building.placement().world(new BlockPosition(14, 1, 12)));
        var target = new SurfaceAnchor(building.placement().world(new BlockPosition(13, 1, 11)));
        assertFalse(state.actorLocations().containsKey(actor));
        var facts = new ActorActuationFacts(state.bootstrap().worldId(), actor, ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                Optional.empty(), Optional.empty(), false);
        var passage = List.of(new KnownPedestrianRouteKnowledge.SettlementPassage(home.id(),
                new KnownPedestrianRouteKnowledge.Passage(building, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
        var clearance = ServiceClearanceRoutes.fromOwned(state, facts, KnownPedestrianRouteKnowledge.forJourney(state, passage), Set.of());
        assertFalse(clearance.publicDestination(target), "a brief sidestep cannot become idle parking");
        assertTrue(ServiceAreaDestinations.select(clearance, actor, origin, Set.of(), target::equals, ignored -> true).isEmpty());
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, Set.of(), target::equals, ignored -> false).isEmpty(),
                "a valid floor is insufficient without the native route proof");
        var immediate = clearance.knowledge().localMovementRoutes(origin).keySet();
        var farther = ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, immediate,
                surface -> !clearance.publicDestination(surface), ignored -> true).orElseThrow();
        assertFalse(immediate.contains(farther), "crowded immediate space still permits a finite farther interior sidestep");
        for (var declaration : building.definition().seats().values()) {
            var seat = io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.authored(home.id(), building, declaration);
            assertFalse(clearance.transientDestination(new SurfaceAnchor(seat.chair())));
            seat.table().ifPresent(table -> assertFalse(clearance.transientDestination(new SurfaceAnchor(table.position()))));
        }
        assertFalse(clearance.transientDestination(target.offset(0, 1, 0)), "room volume never creates a floating floor");
        var positions = new HashMap<>(Map.of(actor, origin)); var destinations = new HashMap<SubjectId, Set<SurfaceAnchor>>();
        var open = new ServiceDestinationClaims.Owned(positions, destinations).excludedFor(actor);
        assertEquals(Optional.of(target), ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, open, target::equals, ignored -> true));
        destinations.put(other, new HashSet<>(Set.of(target)));
        var committed = new ServiceDestinationClaims.Owned(positions, destinations);
        destinations.get(other).clear(); positions.clear();
        assertTrue(committed.excludedFor(actor).contains(target), "a detached input must keep the peer's committed endpoint");
        assertFalse(committed.excludedFor(other).contains(target), "a body's own declaration is not a competing claimant");
        assertFalse(open.contains(target), "a newer publication cannot mutate a running preparation");
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, committed.excludedFor(actor), target::equals, ignored -> true).isEmpty());
        var occupied = new ServiceDestinationClaims.Owned(Map.of(actor, origin, other, target), Map.of());
        assertTrue(occupied.excludedFor(actor).contains(target));
        var shared = new ServiceDestinationClaims.Owned(Map.of(actor, target, other, target), Map.of());
        assertTrue(shared.excludedFor(actor).contains(target), "removing one's own contact must retain another body at the same position");
        var area = new WorldBounds(origin.x() - 4, origin.z() - 4, 9, 9);
        var remote = origin.offset(100, 0, 100); var remoteActor = new SubjectId("resident:remote");
        var withRemote = new ServiceDestinationClaims.Owned(Map.of(actor, origin, other, target, remoteActor, remote), Map.of());
        assertEquals(occupied.in(area), withRemote.in(area), "remote motion must not invalidate local negative evidence");
        var cleared = new ServiceDestinationClaims.Owned(Map.of(actor, origin, other, remote), Map.of());
        assertNotEquals(occupied.in(area), cleared.in(area), "a neighbour freeing the pocket must reopen an exhausted local search");
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(target.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:clearance-floor-lost"));
        var changed = ServiceClearanceRoutes.fromOwned(damaged, facts, KnownPedestrianRouteKnowledge.forJourney(damaged, passage), Set.of());
        assertTrue(ServiceAreaDestinations.selectTransientClearance(changed, actor, origin, open, target::equals, ignored -> true).isEmpty());
    }
    @Test void upperDiningFloorAllowsOwnedYieldButRejectsFurnitureFloatingOrDestroyedSupport() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:owned-upper-floor"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var building = home.structures().stream().filter(value -> value.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var seat = io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.authored(home.id(), building, building.definition().seats().get("furnished_19"));
        var origin = seat.approach(); var actor = new SubjectId("resident:independent-upper-floor");
        assertTrue(building.placement().local(origin.support()).y() > 1, "the selected authored chair must exercise the upper storey");
        var facts = new ActorActuationFacts(state.bootstrap().worldId(), actor, ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                Optional.empty(), Optional.empty(), false);
        var passages = List.of(new KnownPedestrianRouteKnowledge.SettlementPassage(home.id(),
                new KnownPedestrianRouteKnowledge.Passage(building, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
        var clearance = ServiceClearanceRoutes.fromOwned(state, facts, KnownPedestrianRouteKnowledge.forJourney(state, passages), Set.of());
        var target = ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, Set.of(),
                surface -> surface.y() == origin.y() && SeatAccessClearance.parkingFloor(state, seat, surface), ignored -> true).orElseThrow();
        assertTrue(clearance.transientDestination(target));
        assertFalse(SeatAccessClearance.furnitureContact(state, target));
        assertFalse(clearance.transientDestination(target.offset(0, 1, 0)));
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(target.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:upper-floor-lost"));
        var blocked = ServiceClearanceRoutes.fromOwned(damaged, facts, KnownPedestrianRouteKnowledge.forJourney(damaged, passages), Set.of());
        assertTrue(ServiceAreaDestinations.selectTransientClearance(blocked, actor, origin, Set.of(), target::equals, ignored -> true).isEmpty(),
                "current physical support evidence overrides an authored upper floor");
        assertFalse(state.actorLocations().containsKey(actor), "owned route preparation must not create a global resident body");
    }

    @Test void currentEgressSearchUsesTheResidentEnvelopeBesidePartialShapesAndRejectsNewObstructionsAndClaims() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:owned-partial-egress"), 41));
        var home = initial.bootstrap().settlements().getFirst();
        int x = initial.bootstrap().bounds().minX() + 16, z = initial.bootstrap().bounds().minZ() + 16;
        var start = SurfaceAnchor.at(x, initial.bootstrap().terrain().supportYAt(x, z), z); var exit = start.offset(2, 0, 0);
        var id = new SubjectId("container:upper-partial-egress");
        var endpoint = new ShipmentEndpoint.Storage(home.id(), id, start.offset(0, 5, 0), Optional.empty(), start);
        var state = new ResourceStorageDeclared(ContainerRecord.storage(id, home.id(), 27, StorageBlockKind.RACK,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)),
                start.support().offset(0, 6, 0)).apply(initial, home.id());
        var post = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, 1, .25))), true);
        var floor = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .5, 1))), true);
        var observations = new HashMap<BlockPosition, NavigationObservation>();
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
            observations.put(start.support().offset(dx, 0, dz), NavigationObservation.known(floor));
            observations.put(start.support().offset(dx, 1, dz), NavigationObservation.known(NavigationCell.AIR));
            observations.put(start.support().offset(dx, 2, dz), NavigationObservation.known(NavigationCell.AIR));
        }
        for (int dx = -5; dx <= 5; dx++) {
            observations.put(start.support().offset(dx, 1, 0), NavigationObservation.known(post));
            observations.put(start.support().offset(dx, 2, 0), NavigationObservation.known(post));
        }
        state = new NavigationGeometryObserved(state.navigationGeometry().revision(), observations).apply(state, NavigationGeometryObserved.OWNER);
        var boundary = ServiceBoundaryComposition.declaration(state, id).boundary();
        var publicKnowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state, home.id(), List.of());
        assertTrue(boundary.occupied(start.standingBody())); assertTrue(boundary.cleared(exit.standingBody()));
        assertFalse(new ServiceClearanceTargets.EgressSearch(boundary, publicKnowledge).advance(PreparationSliceBudget.inline()).orElseThrow().contains(exit));
        var profiled = publicKnowledge.forProfile(UnitNavigationProfile.VILLAGER);
        var region = new ServiceClearanceTargets.EgressSearch(boundary, profiled).advance(PreparationSliceBudget.inline()).orElseThrow();
        assertTrue(region.contains(exit), "the current body envelope fits beside the narrow post on its partial floor");
        assertFalse(ServiceClearanceTargets.exits(boundary, start, profiled, Set.of(exit)).contains(exit), "a fresh claim excludes its destination");
        var blocked = state.recordPhysicalDelta(new PhysicalDelta(exit.support().offset(0, 1, 0), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:partial-egress-unknown"));
        var changed = KnownPedestrianRouteKnowledge.forPublicJourney(blocked, home.id(), List.of()).forProfile(UnitNavigationProfile.VILLAGER);
        assertFalse(new ServiceClearanceTargets.EgressSearch(boundary, changed).advance(PreparationSliceBudget.inline()).orElseThrow().contains(exit),
                "old derived geometry cannot authorize newly unknown physical clearance");
        var actors = state.actorLocations();
        assertTrue(home.residents().stream().noneMatch(person -> actors.containsKey(person.id())), "the geometry check has no aggregate resident authority");
    }

}
