package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Meal policy composes the common stock-source cursor and a bounded dining-route cursor. */
final class FrontierV3OwnedMealPlanning {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    record Input(FrontierWorldState geometry, CanonicalOwnerId controller, ResidentAuthorityState authority, ActorActuationFacts body,
            PersistentResourceStock.Indexed stock, Map<SubjectId,ResourceStockGenesis.Source> sources, ResidentNutrition nutrition, Set<SurfaceAnchor> occupied,
            Map<SubjectId, Map<SubjectId, Integer>> pendingPortions) { }
    private final FrontierV3OwnedSupplyPlanning supply;
    private final Runnable ready;
    private record Result(Optional<SettlementMealReview.Offer> offer) { }
    private static final class Planning {
    private final Input basis;
    private final Set<SurfaceAnchor> excludedDining;
    private volatile Set<SurfaceAnchor> occupied;
    private FrontierV3OwnedSupplyPlanning.Selection selected;
    private PedestrianPreparationWaitIndex.Key key;
    private KnownPedestrianRouteKnowledge knowledge;
    private volatile FrontierWorldState geometry, latestGeometry;
    private List<MealDestination.DiningArea> areas;
    private List<SurfaceAnchor> stations;
    private PedestrianRouteCandidates<SurfaceAnchor> alternatives;
    private int area, station;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
    private boolean waiting;
        Planning(Input basis, Set<SurfaceAnchor> excludedDining) {
            this.basis = basis; geometry = basis.geometry(); latestGeometry = geometry; this.excludedDining = Set.copyOf(excludedDining); occupied = Set.copyOf(basis.occupied());
        }
    private Optional<Result> plan(SubjectId claim, ActorExecutionId execution, long sequence, long tick) {
        var latest = latestGeometry;
        if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) {
            geometry = latest; knowledge = null;
            if (alternatives != null) alternatives.refreshDescriptions();
        }
        if (areas == null) {
            var order = selected.order();
            var source = basis.sources().get(order.containerEndpoint().containerId());
            var facility = source == null ? Optional.<SubjectId>empty() : ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(),
                    basis.controller().subject(), ((ActorContainerItemOrder.Portion.Fungible) order.portion()).sourceCustody(), true)
                    .flatMap(endpoint -> ShipmentEndpointComposition.supportingFacility(geometry, endpoint)).map(SettlementStructure::id);
            areas = ResidentDiningPlaces.nearby(geometry, basis.controller().subject(), order.station(), facility);
        }
        var budget = PreparationSliceBudget.bounded(8);
        while (area < areas.size()) {
            var destination = areas.get(area);
            if (knowledge == null) {
                if (!budget.tryAcquire()) return Optional.empty();
                knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, basis.controller().subject(),
                    java.util.stream.Stream.concat(sourcePassages(basis, geometry).stream(), ResidentDiningPlaces.passages(geometry, basis.controller().subject(),
                            destination).stream()).distinct().toList()).forProfile(basis.body().location().navigationProfile());
                // Completed prefix, retained before yielding; do not recharge
                // area setup before the first station on the next CPU grant.
                return Optional.empty();
            }
            try {
                if (stations == null) {
                    if (!budget.tryAcquire()) return Optional.empty();
                    stations = ResidentDiningPlaces.authoredStations(geometry, basis.controller().subject(), destination).stream()
                            .sorted(Comparator.comparingLong((SurfaceAnchor point) -> point.support().manhattanDistance(selected.order().station().support()))
                                    .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
                    alternatives = new PedestrianRouteCandidates<>(stations.size(), 8);
                    return Optional.empty();
                }
                var choice = alternatives.advance(index -> {
                    station = Math.toIntExact(index); var point = stations.get(station);
                    if (occupied.contains(point) || excludedDining.contains(point)
                            || !StorageInteractionStations.boundary(basis.sources().get(selected.order().containerEndpoint().containerId()).surface().position()).cleared(point.standingBody())
                            || !ResidentDiningPlaces.stationEligible(geometry, basis.controller().subject(), destination, point, knowledge)) return Optional.empty();
                    return Optional.of(new PedestrianRouteCandidates.Choice<>(point,
                            knowledge.routeRequest(selected.order().station(), point, PedestrianRouteExtent.COMPLETE)));
                }, budget);
                if (choice.isEmpty()) return Optional.empty();
                if (choice.orElseThrow().isPresent()) {
                    var point = choice.orElseThrow().orElseThrow().value();
                    var authority = basis.authority();
                    var admission = authority.current().isEmpty() ? ResidentAuthorityChange.Admission.VACANT
                            : authority.current().orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                                ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE;
                    var request = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(basis.controller(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                            authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution),
                            new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), admission, Optional.empty());
                    var order = selected.order(); var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                    var food = basis.geometry().bootstrap().ruleset().residentLife().foods().require(portion.itemKind());
                    var meal = new ResidentMeal(execution.actorId(), basis.controller().subject(),
                            new ResidentFoodSource.Storage(basis.controller().subject(), order.containerEndpoint().containerId(), portion.sourceAccountId(), order.actorSlot()),
                            point, destination, portion.destinationAccountId(), new FoodPortion(portion.itemKind(), food.nutritionPerItem(), portion.lotQuantities()), claim,
                            authority.current().map(value -> value.execution().activityOwnerId()), ResidentMeal.Phase.MOVE, tick, Optional.empty(), Optional.empty(), Optional.empty(), execution);
                    return Optional.of(new Result(Optional.of(new SettlementMealReview.Offer(request, meal, order, point, basis.body().location().supportingSurface()))));
                }
                area++; station = 0; stations = null; alternatives = null; knowledge = null;
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (!unavailable.awaitable()) { area++; station = 0; stations = null; alternatives = null; knowledge = null; continue; }
                return Optional.empty();
            }
        }
        return area >= areas.size() ? Optional.of(new Result(Optional.empty())) : Optional.empty();
    }
    }
    private Planning task;
    private Input negative;
    private long retryAfter;
    private String gate = "NOT_VISITED";
    private boolean preparing;
    boolean preparing() { return preparing; }
    String diagnostic() {
        return ",\"mealPlanningGate\":\"" + gate + "\",\"mealPlanningArea\":" + (task == null ? -1 : task.area)
                + ",\"mealPlanningStation\":" + (task == null ? -1 : task.station)
                + ",\"mealPlanningFutureState\":" + JSON.toJson(task == null || task.future == null ? "ABSENT" : task.future.isDone() ? "COMPLETED" : "RUNNING")
                + ",\"mealPlanningPendingContacts\":" + (task == null || task.alternatives == null ? 0 : task.alternatives.pendingCount())
                + ",\"mealPlanningRejectedSources\":" + rejectedSources.size() + ",\"mealPlanningRejectedDining\":" + rejectedDining.size()
                + ",\"mealPlanningLastReset\":" + JSON.toJson(lastReset)
                + ",\"mealPlanningRouteWait\":" + JSON.toJson(supply.diagnostic())
                + ",\"mealPlanningDiningWait\":" + JSON.toJson(task == null || task.key == null ? Map.of("registered", false)
                        : FrontierV3ResidentNavigation.diagnostic(task.key));
    }
    // Rejections range only over this resident's finite declared source/dining contacts.
    // A new geometry/profile discards the evidence; workers receive immutable copies.
    private final Set<SurfaceAnchor> rejectedSources = new HashSet<>(), rejectedDining = new HashSet<>();
    private Input rejectionBasis;
    private String lastReset = "NONE";
    FrontierV3OwnedMealPlanning(Runnable ready) { this.ready = ready; supply = new FrontierV3OwnedSupplyPlanning(ready, true); }
    Optional<SettlementMealReview.Offer> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        preparing = true;
        if (rejectionBasis != null && (!KnownPedestrianRouteKnowledge.sameGeometryInputs(rejectionBasis.geometry(), input.geometry())
                || !rejectionBasis.body().location().navigationProfile().equals(input.body().location().navigationProfile()))) {
            rejectedSources.clear(); rejectedDining.clear(); negative = null;
        }
        rejectionBasis = input;
        if (task != null && !matches(task.basis, input)) { lastReset = "INTENT_CHANGED"; clear(); }
        if (negative != null && matches(negative, input) && negative.pendingPortions().equals(input.pendingPortions()) && negative.stock().supply().equals(input.stock().supply())
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(negative.geometry(), input.geometry()) && tick < retryAfter) { preparing = false; return Optional.empty(); }
        preparing = true;
        if (task == null) task = new Planning(input, rejectedDining);
        var cursor = task;
        if (cursor.future == null) cursor.latestGeometry = input.geometry();
        cursor.occupied = Set.copyOf(input.occupied());
        var authority = input.authority(); var controller = input.controller(); var actor = authority.owner().subject();
        var life = input.geometry().bootstrap().ruleset().residentLife();
        var food = life.foods().require(FoodCatalog.BREAD);
        long sequence = authority.acceptedSequences().getOrDefault(controller, 0L) + 1;
        var claim = new SubjectId("claim:household-meal-" + actor.value().replace(':', '-') + "-" + sequence);
        var execution = new ActorExecutionId(actor, ActorActivityKind.MEAL, claim, authority.generation() + 1);
        if (cursor.selected == null) {
            var found = supply.advance(environment, new FrontierV3OwnedSupplyPlanning.Input(input.geometry(), controller.subject(), execution,
                    FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1, new SubjectId("custody:household-food-" + actor.value().replace(':', '-')), FoodCatalog.BREAD,
                    cursor.basis.body(), input.stock(), input.sources(), current -> PedestrianLocalDeparture.forOwnedResident(current, cursor.basis.authority().profile().orElseThrow(),
                            cursor.basis.body(), sourcePassages(cursor.basis, current)), food.portionFor(input.nutrition().nutritionWanted(life), 64), 1, rejectedSources, List.of(), Optional.empty(), input.pendingPortions(), true), tick);
            gate = found.gate();
            if (found.selected().isEmpty()) { preparing = !found.complete(); return Optional.empty(); }
            cursor.selected = found.selected().orElseThrow();
            cursor.key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, controller.subject()), new CommandId("executor:meal-dining/" + claim.value().replace(':', '/')));
        }
        gate = "PREPARING_DINING";
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latestGeometry)) {
            gate = "WAITING_DINING_ROUTE"; return Optional.empty();
        }
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty(); var step = cursor.future.join(); cursor.future = null;
            if (step.observation().result().isPresent()) {
                var result = step.observation().result().orElseThrow();
                if (result.offer().filter(offer -> !SettlementMealReview.portionUnpromised(input.stock().state().resources(), offer.supply(), input.pendingPortions())).isPresent()) {
                    clear(); gate = "FOOD_PORTION_PROMISED"; return Optional.empty();
                }
                if (result.offer().filter(offer -> input.occupied().contains(offer.dining())).isPresent()) {
                    // Another diner claimed only this contact. Retain the selected
                    // food source and cursor; unrelated diners cannot restart it.
                    gate = "DINING_CONTACT_TAKEN"; return Optional.empty();
                }
                clear(); gate = result.offer().isPresent() ? "OFFERED" : "NO_DINING_CONTACT";
                if (result.offer().isEmpty()) { negative = cursor.basis; retryAfter = tick + 40; }
                return result.offer();
            }
            cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            return PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> cursor.plan(claim, execution, sequence, tick)))));
        }).ifPresent(value -> { cursor.future = value; value.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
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
    private static boolean matches(Input left, Input right) {
        return left.controller().equals(right.controller()) && left.authority().equals(right.authority())
                && left.body().body().equals(right.body().body()) && left.body().execution().equals(right.body().execution())
                && left.body().location().navigationProfile().equals(right.body().location().navigationProfile())
                && left.geometry().bootstrap() == right.geometry().bootstrap();
    }
    void clear() {
        preparing = false; supply.clear(); var previous = task; task = null;
        if (previous != null) { if (previous.future != null) previous.future.cancel(false); if (previous.key != null) FrontierV3ResidentNavigation.releaseNative(previous.key); }
    }
    void rejectSource(SurfaceAnchor station) { lastReset = "NATIVE_SOURCE:" + station; rejectedSources.add(station); clear(); negative = null; }
    void rejectDining(SurfaceAnchor station) { lastReset = "NATIVE_DINING:" + station; rejectedDining.add(station); clear(); negative = null; }
}
