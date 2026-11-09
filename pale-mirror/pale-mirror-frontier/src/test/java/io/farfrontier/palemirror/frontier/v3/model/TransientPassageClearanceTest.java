package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TransientPassageClearanceTest {
    @Test void crowdedRestaurantAllowsOneBriefSidestepWithoutAdmittingIdleParkingOrAnUnsafeRoute() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:transient-passage"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        var building = home.structures().stream().filter(b -> b.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var actor = home.residents().getFirst().id(); var other = home.residents().get(1).id();
        // Real template corridor from the recorded queue; fixture placement is relative to its authored origin.
        var origin = new SurfaceAnchor(building.placement().world(new BlockPosition(14, 1, 12)));
        var goal = new SurfaceAnchor(building.placement().world(new BlockPosition(13, 1, 11)));
        state = state.withActorBody(actor, origin.standingBody()).withActorBody(other,
                new SurfaceAnchor(building.placement().world(new BlockPosition(13, 1, 12))).standingBody());
        var clearance = ServiceClearanceRoutes.from(state, actor, origin);
        var excluded = ServiceDestinationClaims.excludedFor(state, actor);
        assertFalse(clearance.publicDestination(goal), "a corridor is not permanent idle parking");
        assertFalse(ServiceAreaDestinations.hasStandingClearance(goal, excluded), "crowded room lacks an optional parking apron");
        assertTrue(ServiceAreaDestinations.select(clearance, actor, origin, excluded, goal::equals, surface -> true).isEmpty());
        assertEquals(Optional.of(goal), ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, excluded, goal::equals, surface -> true));
        assertTrue(clearance.allowsLocal(clearance.knowledge().localMovementRoutes(origin).get(goal)));
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, Set.of(goal), goal::equals, surface -> true).isEmpty(), "actual occupied/committed destinations stay exclusive");
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, excluded, surface -> false, surface -> true).isEmpty(), "the exact requested passage cannot be used for yielding");
        assertTrue(ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, excluded, goal::equals, surface -> false).isEmpty(), "no native route proof means no sidestep");
        var crowded = new HashSet<>(excluded);
        var immediate = clearance.knowledge().localMovementRoutes(origin).keySet();
        crowded.addAll(immediate);
        var farther = ServiceAreaDestinations.selectTransientClearance(clearance, actor, origin, crowded,
                surface -> !clearance.publicDestination(surface), surface -> true);
        assertTrue(farther.isPresent(), "a crowded immediate pocket may yield to a farther declared interior floor");
        assertFalse(immediate.contains(farther.orElseThrow()), "the shared bounded search must leave the occupied immediate pocket");
        assertTrue(clearance.transientDestination(farther.orElseThrow()), "extended yielding retains the same declared floor policy");
        for (var declaration : building.definition().seats().values()) {
            var seat = SeatPlace.authored(home.id(), building, declaration);
            assertFalse(clearance.transientDestination(new SurfaceAnchor(seat.chair())));
            seat.table().ifPresent(table -> assertFalse(clearance.transientDestination(new SurfaceAnchor(table.position()))));
        }
        assertFalse(clearance.transientDestination(new SurfaceAnchor(goal.support().offset(0, 1, 0))), "no invented floating floor");
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(goal.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:passage-support-lost"));
        var obstructed = ServiceClearanceRoutes.from(damaged, actor, origin);
        assertTrue(ServiceAreaDestinations.selectTransientClearance(obstructed, actor, origin, excluded, goal::equals, surface -> true).isEmpty(), "authored floor cannot override current collision/support evidence");
    }
}
