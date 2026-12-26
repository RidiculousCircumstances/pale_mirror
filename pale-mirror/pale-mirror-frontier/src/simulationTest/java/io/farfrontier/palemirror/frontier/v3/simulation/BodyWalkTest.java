package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BodyWalkTest {
    private static final SubjectId ACTOR = new SubjectId("test:walker"), HOME = new SubjectId("test:home"), DUTY = new SubjectId("test:walk");
    private static final WorldId WORLD = new WorldId("test:shore-walk");
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
    private static final UnitNavigationProfile SWIMMER = new UnitNavigationProfile(600000, 1950000, 1, 1,
            Set.of(TraversalCapability.PEDESTRIAN, TraversalCapability.SWIMMING), true);
    private static final NavigationCell WATER = new NavigationCell(NavigationShape.EMPTY, false,
            Optional.of(new NavigationBlockState("minecraft:water", Map.of("level", "0"))));
    private static final int WIDTH = 6;
    private static final WorldBounds BOUNDS = new WorldBounds(-6, -2, WIDTH + 14, 5);

    private static PedestrianRouteGeometry river(boolean dammed) {
        var raw = new PedestrianRouteGeometry() {
            @Override public WorldBounds bounds() { return BOUNDS; }
            @Override public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, x > 0 && x <= WIDTH ? 62 : 63, z); }
            @Override public boolean supportColumnKnown(int x, int z) { return true; }
            @Override public boolean blocked(SurfaceAnchor at) { return false; }
            @Override public Optional<PedestrianGeometryExport> nativeInput() { return Optional.of(PedestrianGeometryExport.raw(this, at -> false)); }
            @Override public Optional<NavigationCollisionView> collisions() {
                return Optional.of(at -> Optional.of(dammed && at.x() == 3 && at.y() < 66 ? NavigationCell.SOLID
                        : at.y() < 63 ? NavigationCell.SOLID : at.y() > 63 ? NavigationCell.AIR
                        : at.x() > 0 && at.x() <= WIDTH ? WATER : NavigationCell.SOLID));
            }
        };
        return new ProfiledPedestrianGeometry(raw, SWIMMER, at -> false);
    }

    private static ActorBodyOwnerState apply(ActorBodyOwnerState state, ActorBodyOwnerEvent.Change change) {
        return state.apply(new ActorBodyOwnerEvent(OWNER, UUID.randomUUID(), state.sequence(), change), BOUNDS);
    }

    @Test void aWalkerReachesTheFarBankInSeparateDryAndWetLegs() {
        var start = SurfaceAnchor.at(-4, 63, 0);
        var goal = SurfaceAnchor.at(WIDTH + 4, 63, 0);
        var controller = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME);
        var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, DUTY, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(request, request.successor());
        var order = new MovementOrder(DUTY, ACTOR, 1, 1, List.of(goal), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var vacancy = new ActorBodyTravel.Vacancy(OWNER, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var state = new ActorBodyOwnerState(new ActorBodyState(OWNER, ActorLocation.standingOn(start, ActorKind.RESIDENT, SWIMMER),
                FencedRecoveryState.empty()), Optional.empty());
        var river = river(false);
        var legs = new ArrayList<String>();
        long tick = 100, dry = 0, wet = 0;
        while (!state.body().location().supportingSurface().equals(goal)) {
            assertTrue(legs.size() < 5, () -> "no progress over the river: " + legs);
            var location = state.body().location();
            var walk = BodyWalk.toward(PedestrianRouteRequest.of(river, location.supportingSurface(), goal), location, order, tick, 4,
                    grant.execution().generation(), vacancy);
            if (walk.settling().isPresent()) state = apply(state, walk.settling().orElseThrow());
            var travel = new ActorBodyTravel(grant, walk.journey(), vacancy);
            state = apply(state, new ActorBodyOwnerEvent.TravelStarted(travel));
            long arrival = walk.journey().arrivalTick();
            if (walk.journey() instanceof WaterJourney water) {
                legs.add("SWIM");
                wet += arrival - tick;
                assertThrows(UnsupportedOperationException.class, () -> BodyWalk.landing(travel, water, river(true), arrival));
                state = apply(state, BodyWalk.landing(travel, water, river, arrival));
            } else {
                legs.add("WALK");
                dry += arrival - tick;
                state = apply(state, new ActorBodyOwnerEvent.TravelCheckpointed(travel, arrival, ((TimedKnownRoute) walk.journey()).indexAt(arrival)));
            }
            tick = arrival;
        }
        assertEquals(List.of("WALK", "SWIM", "WALK"), legs);
        assertEquals(28, dry, "seven dry edges at four ticks each");
        assertTrue(wet > WIDTH * 4, "swimming is slower than walking");
    }
}
