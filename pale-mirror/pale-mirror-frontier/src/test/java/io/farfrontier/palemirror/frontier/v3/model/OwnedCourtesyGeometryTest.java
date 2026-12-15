package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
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
}
