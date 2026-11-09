package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exact maximum-level restaurant fixtures, never native outcome evidence. */
class FurnishedMealTurnoverTest {
    private static final long START = 48_000;
    private static FrontierWorldState prepared() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:furnished-meal-turnover"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var home = state.bootstrap().settlements().getFirst();
        return AutomaticStationProductionTest.supply(state, state.inventory().containers().get(
                CommunalDiningPlan.initialFoodStorage(state.bootstrap(), home.id())), "minecraft:bread", 64, "furnished-meal");
    }
    private static FrontierWorldState reserve(FrontierWorldState state, SubjectId actor, String localSeat, long tick) {
        state = state.withHumanPopulation(state.humanPopulation().accrueHunger(actor, tick));
        var started = ResidentMealProcess.selectSourceAtYield(state, actor, tick).orElseThrow();
        state = ResidentMealProcess.reduceStarted(state, actor, started);
        var meal = started.meal();
        var building = state.bootstrap().settlements().getFirst().structures().stream().filter(b -> b.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var place = SeatPlace.authored(meal.settlementId(), building, building.definition().seats().get(localSeat));
        // Initial unit fixture: retain the actual acquired claim/execution while
        // declaring which of the real authored chairs the two residents reserve.
        var selected = new ResidentMeal(meal.residentId(), meal.settlementId(), meal.source(), meal.clearingSurface(), new MealDestination.Seat(place.id()),
                meal.actorAccountId(), meal.portion(), meal.claimId(), meal.retainedWorkOwner(), meal.phase(), meal.startedAtTick(),
                meal.waitReason(), meal.pendingPhysicalStep(), meal.coldTravel(), meal.executionId());
        return state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, selected).withSeats(
                state.humanPopulation().seats().without(actor).reserve(SeatUse.reserve(meal.executionId(), place, tick))));
    }
    private static FrontierWorldState acquired(FrontierWorldState state, SubjectId actor) {
        var driver = new ModelEventDriver(); long tick = START;
        for (int i = 0; state.humanPopulation().meals().get(actor).phase() != ResidentMeal.Phase.MOVE_TO_DINING && i < 100; i++) {
            var meal = state.humanPopulation().meals().get(actor);
            tick = Math.max(tick + 1, meal.coldTravel().map(travel -> travel.arrivalTick()).orElse(tick + 1));
            state = driver.apply(state, ResidentMealProcess.planProgress(state, ResidentMealProcess.progress(meal, tick), tick), tick);
        }
        assertEquals(ResidentMeal.Phase.MOVE_TO_DINING, state.humanPopulation().meals().get(actor).phase());
        return state;
    }
    @Test void sharedApproachLetsItsArrivedMealEnterBeforeYieldingToTheOtherChair() {
        var state = prepared(); var home = state.bootstrap().settlements().getFirst(); var first = home.residents().getFirst().id(); var second = home.residents().get(1).id();
        state = acquired(reserve(state, first, "furnished_14", START), first);
        state = reserve(state, second, "furnished_15", START + 10_000);
        var meal = state.humanPopulation().meals().get(first); var seat = ResidentMealSeating.use(state, meal).orElseThrow();
        assertEquals(seat.place().approach(), state.humanPopulation().seats().uses().get(second).place().approach());
        state = state.withActorBody(first, seat.place().approach().standingBody());
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertTrue(SeatAccessClearance.requestedAt(state, first).isPresent());
        var inventory = state.inventory(); var claim = state.humanPopulation().meals().get(second).claimId(); var driver = new ModelEventDriver(); long tick = START + 10_001;
        var events = ResidentMealProcess.planProgress(state, ResidentMealProcess.progress(meal, tick), tick);
        assertTrue(events.stream().noneMatch(e -> e.payload() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted), "the arrived diner must not restart a courtesy loop");
        state = driver.apply(state, events, tick);
        assertEquals(ResidentMeal.Phase.CONSUME, state.humanPopulation().meals().get(first).phase());
        for (int i = 0; state.humanPopulation().meals().containsKey(first) && i < 20; i++) {
            var current = state.humanPopulation().meals().get(first); tick += 200;
            state = driver.apply(state, ResidentMealProcess.planProgress(state, ResidentMealProcess.progress(current, tick), tick), tick);
        }
        assertFalse(state.humanPopulation().meals().containsKey(first));
        assertTrue(state.inventory().fungibleResources().claims().containsKey(claim), "the other diner retains its own exact portion");
        assertEquals(inventory.fungibleResources().totalQuantity(home.id(), "minecraft:bread") - meal.portion().quantity(), state.inventory().fungibleResources().totalQuantity(home.id(), "minecraft:bread"));
    }
    @Test void upperDiningFloorSupportsOrdinaryYieldWithoutParkingOnFurnitureOrInventingSupport() {
        var state = prepared(); var home = state.bootstrap().settlements().getFirst(); var eater = home.residents().getFirst().id(); var blocker = home.residents().get(1).id();
        state = acquired(reserve(state, eater, "furnished_19", START), eater);
        var meal = state.humanPopulation().meals().get(eater); var seat = ResidentMealSeating.use(state, meal).orElseThrow();
        state = state.withHumanPopulation(state.humanPopulation().consumeResidentFood(blocker, START + 10_000, 1000, state.bootstrap().ruleset().residentLife()));
        state = state.withActorBody(blocker, seat.place().approach().standingBody());
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        var inventory = state.inventory(); var health = state.actorLocations().get(blocker).condition().health();
        var events = FrontierWorldRuntimeDefinition.planScheduled(state, ResidentActivityProcess.review(blocker, START + 10_001), new SimInstant(START + 10_001));
        state = new ModelEventDriver().apply(state, events, START + 10_001);
        var movement = state.actorMovements().get(blocker); assertNotNull(movement, "structural upper floor is an explicitly declared dining-room floor");
        var goal = movement.order().legalStations().getFirst();
        assertTrue(SeatAccessClearance.parkingFloor(state, seat.place(), goal)); assertFalse(SeatAccessClearance.furnitureContact(state, goal));
        var provider = ActorMovementProviders.require(movement); var route = provider.route(state, movement, seat.place().approach()); provider.requireRoute(state, movement, route);
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(goal.support(), PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:upper-floor-lost"));
        assertThrows(RuntimeException.class, () -> provider.requireRoute(damaged, movement, route));
        assertFalse(SeatAccessClearance.parkingFloor(state, seat.place(), new SurfaceAnchor(goal.support().offset(0, 1, 0))), "a room volume does not declare furniture tops or floating upper planes as floor");
        assertEquals(inventory, state.inventory()); assertEquals(health, state.actorLocations().get(blocker).condition().health());
    }
}
