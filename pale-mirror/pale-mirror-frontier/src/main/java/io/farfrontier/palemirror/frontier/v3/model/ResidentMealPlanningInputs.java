package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import java.util.*;

/** Food-owner facts for mayPlan's boolean, not an inventory, source selection or
 * path result. Rechecking compares local availability without allocating a meal
 * portion, sorting pantries/seats or requesting a route. */
record ResidentMealPlanningInputs(ActorLocation actor, boolean blocked, boolean wantsPortion, boolean homeFood,
        Optional<UnitInventoryPresentation.View> inventory, Map<SubjectId, Personal> personal,
        Map<SubjectId, Pantry> pantries, Map<MealDestination.DiningArea, Map<SeatPlace.Id, Boolean>> seats) {
    private record Personal(boolean unclaimed, Set<String> food, boolean custody) { }
    private record Pantry(ContainerRecord record, Set<String> food, boolean custody,
            Optional<ServiceAccessCoordinator.AvailabilityInputs> service, boolean clearance) { }

    static ResidentMealPlanningInputs capture(FrontierWorldState state, SubjectId id, long at) {
        var resident = Objects.requireNonNull(state.humanPopulation().resident(id));
        var actor = state.actorLocations().get(id);
        boolean blocked = actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                || state.humanPopulation().meals().containsKey(id) || state.actorMovements().containsKey(id)
                || state.humanPopulation().migration(id) != null;
        boolean wanted = state.humanPopulation().nutrition(id).accrueThrough(at, state.bootstrap().ruleset().residentLife(),
                resident.characteristics().effectiveMetabolismPermille(at)).nutritionWanted(state.bootstrap().ruleset().residentLife()) > 0;
        if (blocked || !wanted) return new ResidentMealPlanningInputs(actor, blocked, wanted, false, Optional.empty(), Map.of(), Map.of(), Map.of());
        boolean homeFood = ActivityExecutionCapabilities.permitsHomeFood(state, HumanAssignmentProjection.compile(state).assignment(id));
        var view = UnitInventoryPresentation.view(state, id);
        var personal = new HashMap<SubjectId, Personal>();
        for (var account : UnitInventory.personalAccounts(state, id)) {
            var source = new ResidentFoodSource.Personal(id, account.id(), view.inventory().get(account.id()).slot());
            personal.put(account.id(), new Personal(account.claimQuantities().isEmpty(), food(state, account.id(), resident.settlementId(), Optional.empty()),
                    ResidentMealOpportunity.sourceCustodyAvailable(state, source)));
        }
        var seats = new HashMap<MealDestination.DiningArea, Map<SeatPlace.Id, Boolean>>();
        if (homeFood) for (var area : ResidentDiningPlaces.in(state, resident.settlementId())) {
            var facility = ResidentDiningPlaces.facility(state, resident.settlementId(), area);
            var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state, resident.settlementId(),
                    ResidentDiningPlaces.passages(state, resident.settlementId(), area)).forActor(state, id);
            var available = new HashMap<SeatPlace.Id, Boolean>();
            for (var declaration : facility.definition().seats().values()) if (declaration.zoneId().equals(area.zoneId())) {
                var place = SeatPlace.authored(resident.settlementId(), facility, declaration);
                available.put(place.id(), state.humanPopulation().seats().free(place.id())
                        && knowledge.clearStation(place.approach()) && knowledge.clearStation(place.egress()));
            }
            seats.put(area, Map.copyOf(available));
        }
        var pantries = new HashMap<SubjectId, Pantry>();
        if (homeFood && view.freeSlot().isPresent()) {
            for (var container : ResourceStorageSelection.declaredContainers(state.inventory(), resident.settlementId(), ResidentMealOpportunity.FOOD_STORAGE)) {
                if (!ResidentDiningPlaces.pantry(state, resident.settlementId(), container)) continue;
                var record = state.inventory().containers().get(container);
                var account = FungibleResourceCustodySupport.accountAtContainer(state, container);
                var food = account.map(value -> food(state, value.id(), resident.settlementId(), Optional.of(container))).orElse(Set.of());
                boolean custody = false, clearance = false;
                var service = Optional.<ServiceAccessCoordinator.AvailabilityInputs>empty();
                if (!food.isEmpty()) {
                    var source = new ResidentFoodSource.Storage(resident.settlementId(), container, account.orElseThrow().id(), view.freeSlot().orElseThrow());
                    custody = !ReferenceContainerCustody.blocksCanonicalUse(state, container) && ResidentMealOpportunity.sourceCustodyAvailable(state, source);
                    if (custody) {
                        service = Optional.of(ServiceAccessCoordinator.availabilityInputs(state,
                                new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.MEAL, id, id, container)));
                        clearance = ServiceAccessCoordinator.mayPlanMealClearance(state, id, container);
                    }
                }
                pantries.put(container, new Pantry(record, food, custody, service, clearance));
            }
        }
        return new ResidentMealPlanningInputs(actor, false, true, homeFood, Optional.of(view), Map.copyOf(personal), Map.copyOf(pantries), Map.copyOf(seats));
    }
    private static Set<String> food(FrontierWorldState state, SubjectId account, SubjectId owner, Optional<SubjectId> container) {
        var food = new HashSet<String>();
        for (var kind : state.bootstrap().ruleset().residentLife().foods().foods().keySet()) {
            if (container.filter(id -> !ResourceStorageSelection.permits(state.inventory(), id, owner, kind, ResidentMealOpportunity.FOOD_STORAGE)).isPresent()) continue;
            if (state.inventory().fungibleResources().unclaimedQuantity(account, owner, kind) > 0) food.add(kind);
        }
        return Set.copyOf(food);
    }
}
