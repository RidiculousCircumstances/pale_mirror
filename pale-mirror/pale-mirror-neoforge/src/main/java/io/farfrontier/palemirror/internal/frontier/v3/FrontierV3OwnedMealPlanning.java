package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import java.util.concurrent.CompletableFuture;

/** Meal policy composes the common stock-source cursor and a bounded dining-route cursor. */
final class FrontierV3OwnedMealPlanning {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            PersistentResourceStock.Indexed stock, Map<SubjectId,ResourceStockGenesis.Source> sources, ResidentNutrition nutrition, Set<SurfaceAnchor> occupied,
            Map<SubjectId, Map<SubjectId, Integer>> pendingPortions) { }
    record DiningInput(FrontierWorldState geometry, CanonicalOwnerId controller, ActorActuationFacts body,
            Map<SubjectId, ResourceStockGenesis.Source> sources, Set<SurfaceAnchor> occupied, Set<SeatPlace.Id> reservedSeats) {
        DiningInput { reservedSeats = Set.copyOf(reservedSeats); occupied = Set.copyOf(occupied); }
    }
    private final FrontierV3OwnedSupplyPlanning supply;
    private final Runnable ready;
    private record Result(Optional<SettlementMealReview.DiningUpdate.Choice> choice) { }
    private static final class Planning {
        private final DiningInput basis;
        private final ActorExecutionId execution;
        private final ActorContainerItemOrder order;
        private final SurfaceAnchor origin;
        private final Set<SurfaceAnchor> excludedDining;
        private volatile Set<SurfaceAnchor> occupied;
        private final PedestrianPreparationWaitIndex.Key key;
        private KnownPedestrianRouteKnowledge knowledge;
        private volatile FrontierWorldState geometry, latestGeometry;
        private List<MealDestination.DiningArea> areas;
        private PedestrianAlternativeRoutes<MealDestination.DiningArea> alternatives;
        private Set<SurfaceAnchor> planningOccupancy;
        private Map<SurfaceAnchor, List<SeatPlace>> candidateSeats = Map.of();
        private int area;
        private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        private boolean waiting;
        private Result completed;
        Planning(DiningInput basis, SettlementActivityState.Meal meal, Set<SurfaceAnchor> excludedDining) {
            this.basis = basis; geometry = basis.geometry(); latestGeometry = geometry;
            this.excludedDining = Set.copyOf(excludedDining); occupied = Set.copyOf(basis.occupied());
            execution = meal.activity().executionId(); order = meal.supply();
            origin = meal.activity().clearingSurface();
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, basis.controller().subject()),
                    new CommandId("executor:meal-dining/" + execution.activityOwnerId().value().replace(':', '/')));
        }
        private Optional<Result> plan() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
                geometry = latest; knowledge = null;
                alternatives = null;
            }
            if (areas == null) {
                var source = basis.sources().get(order.containerEndpoint().containerId());
                var facility = source == null ? Optional.<SubjectId>empty() : ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(),
                        basis.controller().subject(), ((ActorContainerItemOrder.Portion.Fungible) order.portion()).sourceCustody(), true)
                        .flatMap(endpoint -> ShipmentEndpointComposition.supportingFacility(geometry, endpoint)).map(SettlementStructure::id);
                if (source == null) return Optional.of(new Result(Optional.empty()));
                areas = ResidentDiningPlaces.nearby(geometry, basis.controller().subject(), origin, facility);
            }
            var budget = PreparationSliceBudget.bounded(8);
            while (area < areas.size()) {
                var destination = areas.get(area);
                if (knowledge == null) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, basis.controller().subject(),
                        java.util.stream.Stream.concat(diningSourcePassages(basis, geometry, order).stream(), ResidentDiningPlaces.passages(geometry, basis.controller().subject(),
                                destination).stream()).distinct().toList()).forProfile(basis.body().location().navigationProfile());
                    // Completed prefix, retained before yielding; do not recharge
                    // area setup before the first station on the next CPU grant.
                    return Optional.empty();
                }
                try {
                    if (alternatives == null) {
                        var building = ResidentDiningPlaces.facility(geometry, basis.controller().subject(), destination);
                        var declared = building.definition().seats().values().stream().filter(seat -> seat.zoneId().equals(destination.zoneId()))
                                .sorted(Comparator.comparing(BuildingSeat::id)).map(seat -> SeatPlace.authored(basis.controller().subject(), building, seat)).toList();
                        var grouped = new LinkedHashMap<SurfaceAnchor, List<SeatPlace>>();
                        declared.stream().filter(place -> !basis.reservedSeats().contains(place.id()))
                                .filter(place -> SeatContacts.furnitureKnowledge(geometry, place) == SeatContacts.FurnitureKnowledge.PRESENT)
                                .filter(place -> knowledge.clearStation(place.approach()) && knowledge.clearStation(place.egress()))
                                .forEach(place -> grouped.computeIfAbsent(place.approach(), ignored -> new ArrayList<>()).add(place));
                        candidateSeats = Map.copyOf(grouped);
                        var points = declared.isEmpty() ? ResidentDiningPlaces.authoredStations(geometry, basis.controller().subject(), destination) : List.copyOf(grouped.keySet());
                        alternatives = new PedestrianAlternativeRoutes<>(List.of(destination), candidate -> points, 1);
                        planningOccupancy = occupied;
                    }
                    var boundary = StorageInteractionStations.boundary(
                            basis.sources().get(order.containerEndpoint().containerId()).surface().position());
                    var choice = alternatives.advance((start, targets) -> knowledge.localPlaceRequest(basis.controller().subject(), start, targets, PedestrianRouteExtent.ACTIVITY_SEGMENT), origin,
                            point -> !planningOccupancy.contains(point) && !excludedDining.contains(point)
                                    && boundary.cleared(point.standingBody())
                                    && (candidateSeats.containsKey(point) || ResidentDiningPlaces.stationEligible(geometry, basis.controller().subject(), destination, point, knowledge)),
                            budget);
                    if (choice.isEmpty()) return Optional.empty();
                    if (choice.orElseThrow().isPresent()) {
                        var point = choice.orElseThrow().orElseThrow().route().destination().orElseThrow();
                        return Optional.of(new Result(Optional.of(new SettlementMealReview.DiningUpdate.Choice(destination, point, origin,
                                Optional.ofNullable(candidateSeats.get(point)).flatMap(places -> places.stream().findFirst())))));
                    }
                    alternatives = null;
                    if (!planningOccupancy.equals(occupied)) return Optional.empty();
                    area++;
                    knowledge = null;
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (!unavailable.awaitable()) { area++; alternatives = null; knowledge = null; continue; }
                    return Optional.empty();
                }
            }
            return area >= areas.size() ? Optional.of(new Result(Optional.empty())) : Optional.empty();
        }
    }
    private Planning task;
    private final FrontierV3OwnedServiceParking parking = new FrontierV3OwnedServiceParking();
    private String gate = "NOT_VISITED";
    private Map<String, Object> sourceEvidence = Map.of();
    Map<String, Object> sourceEvidence() { return sourceEvidence; }
    private boolean preparing;
    boolean preparing() { return preparing; }
    String diagnostic() {
        return ",\"mealPlanningGate\":\"" + gate + "\",\"mealPlanningArea\":" + (task == null ? -1 : task.area)
                + ",\"mealPlanningStation\":" + (task == null || task.alternatives == null ? -1 : task.alternatives.progress().next())
                + ",\"mealPlanningFutureState\":" + JSON.toJson(task == null || task.future == null ? "ABSENT" : task.future.isDone() ? "COMPLETED" : "RUNNING")
                + ",\"mealPlanningPendingContacts\":" + (task == null || task.alternatives == null ? 0 : task.alternatives.progress().pending())
                + ",\"mealPlanningRejectedSources\":" + rejectedSources.size() + ",\"mealPlanningRejectedDining\":" + rejectedDining.size()
                + ",\"mealPlanningLastReset\":" + JSON.toJson(lastReset)
                + ",\"mealParking\":" + JSON.toJson(parking.diagnostic())
                + ",\"mealPlanningRouteWait\":" + JSON.toJson(supply.diagnostic())
                + ",\"mealPlanningDiningWait\":" + JSON.toJson(task == null || task.key == null ? Map.of("registered", false)
                        : FrontierV3ResidentNavigation.diagnostic(task.key));
    }
    // Rejections range only over this resident's finite declared source/dining contacts.
    // A new geometry/profile discards the evidence; workers receive immutable copies.
    private record SourceRefusal(SurfaceAnchor origin, UnitNavigationProfile profile, FrontierV3RejectedApproach evidence) { }
    private final Map<SurfaceAnchor, SourceRefusal> rejectedSources = new HashMap<>();
    private final Set<SurfaceAnchor> rejectedDining = new HashSet<>();
    private DiningInput rejectionBasis;
    private String lastReset = "NONE";
    FrontierV3OwnedMealPlanning(Runnable ready) { this.ready = ready; supply = new FrontierV3OwnedSupplyPlanning(ready, true); }
    Optional<SettlementMealReview.Offer> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        clearDining();
        refreshSourceRejections(input, tick);
        var authority = input.authority(); var controller = input.controller(); var actor = authority.owner().subject();
        var life = input.geometry().bootstrap().ruleset().residentLife();
        var food = life.foods().require(FoodCatalog.BREAD);
        long sequence = authority.acceptedSequences().getOrDefault(controller, 0L) + 1;
        var claim = new SubjectId("claim:household-meal-" + actor.value().replace(':', '-') + "-" + sequence);
        var execution = new ActorExecutionId(actor, ActorActivityKind.MEAL, claim, authority.generation() + 1);
        var found = supply.advanceAssigned(environment, new FrontierV3OwnedSupplyPlanning.Input(input.geometry(), controller.subject(), execution,
                FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1, new SubjectId("custody:household-food-" + actor.value().replace(':', '-')), FoodCatalog.BREAD,
                input.body(), input.stock(), input.sources(), current -> PedestrianLocalDeparture.forOwnedResident(current, authority.profile().orElseThrow(),
                        input.body(), sourcePassages(input, current)), food.portionFor(input.nutrition().nutritionWanted(life), 64), 1,
                rejectedSources.keySet(), List.of(), Optional.empty(), input.pendingPortions(), true, false, Optional.of(authority.profile().orElseThrow())), tick);
        gate = found.gate();
        preparing = found.selected().isEmpty() && !found.complete();
        return found.selected().map(selection -> {
            sourceEvidence = selection.evidence().facts();
            var order = selection.order();
            var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
            var current = authority.current();
            var admission = current.isEmpty() ? ResidentAuthorityChange.Admission.VACANT
                    : current.orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                        ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE;
            var request = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                    authority.generation(), current.map(ResidentAuthorityState.Grant::execution),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                    admission, Optional.empty());
            var returnTo = input.body().location().supportingSurface();
            var source = input.sources().get(order.containerEndpoint().containerId());
            var clearance = ShipmentEndpointComposition.withdrawal(input.geometry().bootstrap(), source.container(), controller.subject(), portion.sourceCustody(), true)
                    .map(endpoint -> ShipmentEndpointComposition.exteriorApproach(input.geometry(), endpoint))
                    .filter(point -> StorageInteractionStations.boundary(source.surface().position()).cleared(point.standingBody())).orElse(returnTo);
            var meal = new ResidentMeal(actor, controller.subject(),
                    new ResidentFoodSource.Storage(controller.subject(), order.containerEndpoint().containerId(), portion.sourceAccountId(), order.actorSlot()),
                    clearance, new MealDestination.Pending(), portion.destinationAccountId(), new FoodPortion(portion.itemKind(), food.nutritionPerItem(), portion.lotQuantities()),
                    claim, current.map(value -> value.execution().activityOwnerId()), ResidentMeal.Phase.MOVE,
                    tick, Optional.empty(), Optional.empty(), Optional.empty(), execution);
            gate = "SOURCE_OFFERED";
            return new SettlementMealReview.Offer(request, meal, order, clearance, returnTo);
        });
    }

    private void refreshSourceRejections(Input input, long tick) {
        var origin = input.body().location().supportingSurface();
        var profile = input.body().location().navigationProfile();
        rejectedSources.entrySet().removeIf(entry -> !entry.getValue().origin().equals(origin)
                || !entry.getValue().profile().equals(profile) || entry.getValue().evidence().expired(input.geometry(), tick));
    }

    /** An admitted pickup keeps its exact lot promise while another contact of
     * that source is prepared. Other sources are considered only after the owner
     * has retired this attempt and released its authority. */
    Optional<SettlementMealReview.PickupRecovery> recoverPickup(FrontierV3ResidentEnvironment environment, Input input,
            SettlementActivityState.Meal meal, PedestrianRouteResult.Status failure, long tick) {
        refreshSourceRejections(input, tick);
        rejectSource(meal.supply().station(), input.geometry(), input.body(), tick);
        clearDining();
        var grant = input.authority().current().orElseThrow();
        var order = meal.supply();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var source = input.sources().get(order.containerEndpoint().containerId());
        var origin = input.body().location().supportingSurface();
        if (source == null) return Optional.of(new SettlementMealReview.PickupRecovery(grant, meal.pickupMovement(), origin, failure, Optional.empty()));
        var pending = new HashMap<>(input.pendingPortions());
        var otherPromises = new HashMap<>(pending.getOrDefault(portion.sourceAccountId(), Map.of()));
        portion.lotQuantities().forEach((lot, count) -> otherPromises.computeIfPresent(lot, (ignored, total) -> total > count ? total - count : null));
        pending.put(portion.sourceAccountId(), Map.copyOf(otherPromises));
        var localSources = Map.of(source.container().id(), source);
        var result = supply.advanceAssigned(environment, new FrontierV3OwnedSupplyPlanning.Input(input.geometry(), input.controller().subject(),
                grant.execution(), FrontierWireTags.tag(ResidentMeal.Phase.TAKE), Math.incrementExact(meal.routeRevision()), portion.destinationAccountId(),
                portion.itemKind(), input.body(), input.stock(), localSources,
                current -> PedestrianLocalDeparture.forOwnedResident(current, input.authority().profile().orElseThrow(), input.body(),
                        ShipmentEndpointComposition.withdrawal(current.bootstrap(), source.container(), input.controller().subject(), portion.sourceCustody(), true)
                            .stream().flatMap(endpoint -> ShipmentEndpointComposition.passages(current, endpoint).stream()).toList()),
                portion.quantity(), portion.quantity(), rejectedSources.keySet(), List.of(), Optional.empty(), pending, true, true, Optional.of(input.authority().profile().orElseThrow())), tick);
        gate = "PICKUP_RECOVERY/" + result.gate();
        preparing = !result.complete();
        if (!result.complete()) return Optional.empty();
        sourceEvidence = result.selected().map(selection -> selection.evidence().facts()).orElse(Map.of());
        return Optional.of(new SettlementMealReview.PickupRecovery(grant, meal.pickupMovement(), origin, failure,
                result.selected().map(selection -> selection.order().station())));
    }

    Optional<SettlementMealReview.DiningUpdate> dining(FrontierV3ResidentEnvironment environment, DiningInput input, SettlementActivityState.Meal meal) {
        supply.clear();
        if (task != null && (!task.execution.equals(meal.activity().executionId())
                || !task.origin.equals(meal.activity().clearingSurface()) || !task.basis.reservedSeats().equals(input.reservedSeats()))) clearDining();
        if (rejectionBasis != null && (!KnownPedestrianRouteKnowledge.sameGeometryInputs(rejectionBasis.geometry(), input.geometry())
                || !rejectionBasis.body().location().navigationProfile().equals(input.body().location().navigationProfile()))) rejectedDining.clear();
        rejectionBasis = input;
        if (task == null) task = new Planning(input, meal, rejectedDining);
        var cursor = task;
        if (cursor.future == null || cursor.future.isDone()) cursor.latestGeometry = input.geometry();
        cursor.occupied = Set.copyOf(input.occupied());
        if (cursor.completed != null) {
            var choice = cursor.completed.choice();
            boolean changed = !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latestGeometry)
                    || (choice.isPresent() ? cursor.occupied.contains(choice.orElseThrow().station())
                        : !cursor.occupied.equals(cursor.planningOccupancy));
            if (!changed) return diningUpdate(cursor.completed);
            clearDining();
            task = new Planning(input, meal, rejectedDining);
            ready.run();
            return Optional.empty();
        }
        gate = "PREPARING_DINING";
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latestGeometry)) {
            gate = "WAITING_DINING_ROUTE";
            return Optional.empty();
        }
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty();
            var step = cursor.future.join();
            cursor.future = null;
            if (step.observation().result().isEmpty()) {
                cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready);
                return Optional.empty();
            }
            var outcome = step.observation().result().orElseThrow();
            var choice = outcome.choice();
            if (choice.filter(candidate -> input.occupied().contains(candidate.station())).isPresent()) {
                cursor.alternatives = null;
                gate = "DINING_CONTACT_TAKEN";
                ready.run();
                return Optional.empty();
            }
            FrontierV3ResidentNavigation.releaseNative(cursor.key);
            cursor.completed = outcome;
            cursor.planningOccupancy = cursor.occupied;
            gate = choice.isPresent() ? "DINING_OFFERED" : "NO_DINING_CONTACT";
            return diningUpdate(outcome);
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY, () ->
                PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::plan)))))
                .ifPresent(value -> { cursor.future = value; value.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    Optional<SettlementMealReview.DiningUpdate> parking(FrontierV3ResidentEnvironment environment, FrontierWorldState geometry,
            ResidentAuthorityState authority, ActorActuationFacts body, SettlementActivityState.Meal job, ResourceStockGenesis.Source source, Runnable parkingReady) {
        clearDiningRoute();
        var meal = job.activity();
        var from = body.location().supportingSurface();
        var previous = job.stage() == SettlementActivityState.Stage.CLEARING ? job.returnTo() : meal.clearingSurface();
        gate = job.stage() == SettlementActivityState.Stage.CLEARING ? "PARKING_AFTER_CANCELLATION" : "PARKING_AFTER_PICKUP";
        return parking.select(environment, geometry, authority, body, meal.executionId(), previous, () -> {
            if (source == null || job.storageSupply().isEmpty()) return List.of();
            var portion = (ActorContainerItemOrder.Portion.Fungible) job.supply().portion();
            return ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(),
                    meal.settlementId(), portion.sourceCustody(), true).map(endpoint -> ShipmentEndpointComposition.passages(geometry, endpoint)).orElse(List.of());
        }, point -> FrontierV3MealContact.safeParking(geometry, body.location().navigationProfile(), source, point), parkingReady)
                .map(point -> new SettlementMealReview.DiningUpdate.Clearance(from, previous, point));
    }
    Map<String, Object> parkingDiagnostic() { return parking.diagnostic(); }
    boolean parkingSelected(SettlementActivityState.Meal job, FrontierWorldState geometry, UnitNavigationProfile profile, ResourceStockGenesis.Source source) {
        var target = job.stage() == SettlementActivityState.Stage.CLEARING ? job.returnTo() : job.activity().clearingSurface();
        return parking.selected(job.activity().executionId(), target, geometry,
                point -> FrontierV3MealContact.safeParking(geometry, profile, source, point));
    }
    private static Optional<SettlementMealReview.DiningUpdate> diningUpdate(Result result) {
        return Optional.of(result.choice().<SettlementMealReview.DiningUpdate>map(value -> value)
                .orElseGet(SettlementMealReview.DiningUpdate.Unreachable::new));
    }
    private static List<KnownPedestrianRouteKnowledge.SettlementPassage> diningSourcePassages(DiningInput input, FrontierWorldState current, ActorContainerItemOrder order) {
        var source = input.sources().get(order.containerEndpoint().containerId());
        if (source == null) return List.of();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        return ShipmentEndpointComposition.withdrawal(current.bootstrap(), source.container(), input.controller().subject(), portion.sourceCustody(), true).stream()
                .flatMap(endpoint -> ShipmentEndpointComposition.passages(current, endpoint).stream()).toList();
    }
    private static List<KnownPedestrianRouteKnowledge.SettlementPassage> sourcePassages(Input input, FrontierWorldState current) {
        return input.stock().state().resources().accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container)
                .flatMap(account -> {
                    var custody = (ResourceCustody.Container) account.custody(); var source = input.sources().get(custody.containerId());
                    return source == null ? java.util.stream.Stream.<ShipmentEndpoint>empty()
                            : ShipmentEndpointComposition.withdrawal(current.bootstrap(), source.container(), input.controller().subject(), custody, true).stream();
                }).distinct().flatMap(endpoint -> ShipmentEndpointComposition.passages(current, endpoint).stream()).distinct().toList();
    }
    void clearDining() {
        parking.clear();
        clearDiningRoute();
    }
    void suspendHomeSupply() {
        supply.clear();
        preparing = false;
        gate = "MISSION_PROVISIONS";
        lastReset = "HOME_SUPPLY_NOT_PERMITTED";
    }
    private void clearDiningRoute() {
        var previous = task;
        task = null;
        if (previous != null) {
            if (previous.future != null) previous.future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(previous.key);
        }
    }
    void rejectSource(SurfaceAnchor station, FrontierWorldState geometry, ActorActuationFacts body, long tick) {
        lastReset = "PICKUP_SOURCE:" + station;
        if (rejectedSources.containsKey(station)) return;
        var origin = body.location().supportingSurface();
        var regions = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(origin, station), 4);
        long reconsiderAt = SettlementDailySchedule.from(geometry.bootstrap().ruleset().residentLife()).nextWindowBoundaryAfter(tick);
        rejectedSources.put(station, new SourceRefusal(origin, body.location().navigationProfile(), new FrontierV3RejectedApproach(geometry, regions, reconsiderAt)));
        supply.clear();
    }
    void rejectDining(SurfaceAnchor station) {
        lastReset = "NATIVE_DINING:" + station;
        rejectedDining.add(station);
        clearDining();
    }
}
