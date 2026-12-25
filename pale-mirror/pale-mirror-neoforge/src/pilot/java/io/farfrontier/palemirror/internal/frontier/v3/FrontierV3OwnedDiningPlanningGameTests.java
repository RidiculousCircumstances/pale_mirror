package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

/** Actual assigned preparation and household admission; physical contact has its own native boundary checks. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3OwnedDiningPlanningGameTests {
    @GameTest(batch = "pm-frontier-v3-scene-meal-dining", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20000)
    public static void diningCursorRevalidatesThePublishedChairWhileKeepingTheSharedApproach(GameTestHelper helper) {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:owned-dining-cursor"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
        var geometry = FrontierWorldState.initial(bootstrap); var home = bootstrap.settlements().getFirst();
        var dining = Set.copyOf(SeatPlace.authored(bootstrap, home.id(), BuildingDefinition.ZoneUse.DINING));
        var available = dining.stream().filter(place -> Set.of("furnished_14", "furnished_15").contains(place.id().localId())).toList();
        helper.assertTrue(available.size() == 2 && available.getFirst().approach().equals(available.get(1).approach()), "both real authored chairs share an approach");
        // Finite unavailable-seat input may come from reservations or native furniture. No fake occupants are created.
        var unavailable = dining.stream().map(SeatPlace::id).filter(id -> available.stream().noneMatch(place -> place.id().equals(id)))
                .collect(java.util.stream.Collectors.toSet());
        var parking = home.layout().paving().stream().map(SurfaceAnchor::new)
                .sorted(Comparator.comparingLong(point -> point.support().manhattanDistance(available.getFirst().approach().support())))
                .filter(point -> ServiceClearanceRoutes.publicParkingPosition(geometry, UnitNavigationProfile.VILLAGER, point)).limit(2).toList();
        helper.assertTrue(parking.size() == 2, "two independent real public departure points must exist");
        var initial = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().stream().filter(stock -> stock.settlement().equals(home.id())).findFirst().orElseThrow();
        var sources = initial.sources().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(source -> source.container().id(), java.util.function.Function.identity()));
        var pantry = CommunalDiningPlan.initialFoodStorage(bootstrap, home.id()); helper.assertTrue(sources.containsKey(pantry), "the retained supply has its real declared source");
        var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
        var stockOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home.id());
        var authorities = new ArrayList<ResidentAuthorityState>(); var bodies = new ArrayList<ActorBodyOwnerState>();
        var people = new LinkedHashMap<SubjectId, SettlementActivityState.Person>();
        var lots = new LinkedHashMap<SubjectId, ResourceLot>(); var accounts = new LinkedHashMap<SubjectId, CustodyAccount>();
        for (int index = 0; index < 2; index++) {
            var resident = home.residents().get(index); var actor = resident.id(); var origin = parking.get(index);
            var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("claim:owned-dining-" + index),
                            ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var authority = ResidentAuthorityState.vacant(request.target(), Map.of(owner, Set.of(ActorActivityKind.MEAL)))
                    .withInitialProfile(HumanPopulation.initialProfile(bootstrap, resident, 0)).opened(request).completed(); authorities.add(authority);
            var body = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                    ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Prepared(new ActorBodyId(actor, 1))), bootstrap.bounds());
            var at = body.body().location();
            body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(
                    new ActorBodyId(actor, 1), at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bootstrap.bounds()); bodies.add(body);
            var lot = new SubjectId("lot:owned-dining-" + index); var account = new SubjectId("custody:owned-dining-" + index); var quantity = Map.of(lot, 1);
            lots.put(lot, new ResourceLot(lot, home.id(), FoodCatalog.BREAD, 1, "acquired portion input", List.of()));
            accounts.put(account, new CustodyAccount(account, new ResourceCustody.Actor(actor), quantity, Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
            var activity = new ResidentMeal(actor, home.id(), new ResidentFoodSource.Storage(home.id(), pantry, ReferenceContainerCustody.scopeId(pantry)), origin,
                    new MealDestination.Pending(), account, new FoodPortion(FoodCatalog.BREAD, bootstrap.ruleset().residentLife().foods().require(FoodCatalog.BREAD).nutritionPerItem(), quantity),
                    request.activity().owner(), Optional.empty(), ResidentMeal.Phase.CLEAR_ACCESS, 1000, Optional.empty(), Optional.empty(), Optional.empty(), request.successor());
            var supply = new ActorContainerItemOrder(request.activity().owner(), actor, ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(ReferenceContainerCustody.scopeId(pantry), new ResourceCustody.Container(pantry), account,
                            new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, quantity),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(pantry), origin, new ActorItemSlot.Pocket(0), FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1);
            var meal = new SettlementActivityState.Meal(request, activity, supply, SettlementActivityState.Stage.ACTIVE, 1000, origin, origin, Optional.empty());
            people.put(actor, new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.HUNGRY, bootstrap.ruleset().residentLife().eatBelowUnits() / 2,
                    1000, 0), ResidentStarvation.NONE, Optional.of(meal), 0, Optional.empty()));
        }
        var seed = new SettlementActivityState(owner, 0, people, Optional.empty());
        var stock = ResourceStockState.fresh(stockOwner, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()),
                Map.of(owner, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(initial.sources().stream().map(source -> ResourceStockSource.fresh(stockOwner, source.container().id())).toList()));
        var signals = new java.util.concurrent.atomic.AtomicInteger();
        var planners = List.of(new FrontierV3OwnedMealPlanning(signals::incrementAndGet), new FrontierV3OwnedMealPlanning(signals::incrementAndGet));
        var environment = new FrontierV3ResidentEnvironment(() -> geometry, ignored -> true, new FrontierV3ResidentCalculations(bootstrap.worldId().value(), 1), null);
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable close = () -> { if (closed.compareAndSet(false, true)) { planners.forEach(FrontierV3OwnedMealPlanning::clearDining); environment.close(); } };
        try { FrontierV3ResidentNavigation.start(environment, signals::incrementAndGet); }
        catch (RuntimeException | Error failure) { close.run(); throw failure; }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        class Observation implements Runnable {
            SettlementActivityState state = seed; final SettlementMealReview.DiningUpdate.Choice[] choices = new SettlementMealReview.DiningUpdate.Choice[2];
            boolean firstPublished;
            public void run() {
                if (closed.get()) return;
                try {
                    helper.assertTrue(System.nanoTime() < deadline && helper.getTick() < 19999, "bounded assigned dining must complete: " + planners.get(0).diagnostic() + planners.get(1).diagnostic());
                    FrontierV3ResidentNavigation.beginTurn(environment, helper.getTick() + 1001); FrontierV3ResidentNavigation.resume(environment);
                    for (int index = 0; index < 2; index++) {
                        if (choices[index] != null) continue;
                        var authority = authorities.get(index); var body = bodies.get(index); var actor = authority.owner().subject();
                        var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(),
                                Optional.ofNullable(body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority);
                        var excluded = new HashSet<>(unavailable);
                        if (firstPublished) state.people().values().stream().flatMap(person -> person.meal().stream()).flatMap(meal -> meal.seat().stream()).forEach(use -> excluded.add(use.place().id()));
                        var result = planners.get(index).dining(environment, new FrontierV3OwnedMealPlanning.DiningInput(geometry, owner, facts, sources, Set.of(), excluded),
                                state.people().get(actor).meal().orElseThrow());
                        if (result.orElse(null) instanceof SettlementMealReview.DiningUpdate.Choice choice) choices[index] = choice;
                        else helper.assertFalse(result.orElse(null) instanceof SettlementMealReview.DiningUpdate.Unreachable, "real furnished dining must be reachable");
                    }
                    if (choices[0] == null || choices[1] == null) return;
                    if (!firstPublished) {
                        helper.assertTrue(choices[0].seat().isPresent() && choices[1].seat().isPresent(), "actual planner must choose chairs rather than arbitrary dining floors");
                        helper.assertValueEqual(choices[0].seat().orElseThrow().id(), choices[1].seat().orElseThrow().id(), "both provisional cursors must exercise the reservation race");
                        state = admit(state, choices[0], 0); choices[1] = null; firstPublished = true; return;
                    }
                    helper.assertFalse(choices[0].seat().orElseThrow().id().equals(choices[1].seat().orElseThrow().id()), "published exact seat must invalidate the second provisional cursor");
                    helper.assertValueEqual(choices[0].station(), choices[1].station(), "different exact chairs retain their legitimate shared approach");
                    state = admit(state, choices[1], 1);
                    helper.assertTrue(state.people().values().stream().allMatch(person -> person.meal().orElseThrow().seat().isPresent()), "both actual choices must pass the current household owner");
                    helper.assertTrue(signals.get() > 0, "actual asynchronous preparation must deliver readiness");
                    helper.assertTrue(bootstrap.settlements().stream().flatMap(settlement -> settlement.residents().stream())
                            .noneMatch(resident -> geometry.actorLocations().containsKey(resident.id())), "no historical aggregate resident may be fabricated");
                    helper.assertValueEqual(stock.resources().totalQuantity(home.id(), FoodCatalog.BREAD), 2, "route selection cannot debit either acquired portion");
                    close.run(); helper.succeed();
                } catch (RuntimeException | Error failure) { close.run(); throw failure; }
            }
            SettlementActivityState admit(SettlementActivityState before, SettlementMealReview.DiningUpdate.Choice choice, int index) {
                var authority = authorities.get(index); var body = bodies.get(index); var actor = authority.owner().subject();
                var hot = new ActorActuationId(new ActorBodyId(actor, 1), authority.current().orElseThrow().execution());
                var input = new SettlementMealReview.Input(before.revision(), before.people().get(actor), authority, body, stock, Optional.of(hot),
                        Optional.of(new ActorStationArrival(new ActorHotObservation(hot, body.sequence()), parking.get(index))), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        false, 1001, Optional.of(parking.get(index)), Optional.of(choice));
                var event = SettlementMealReview.review(before, input, bootstrap.ruleset().residentLife(), dining).orElseThrow();
                var after = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(before);
                return SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(after)).requireDiningSeats(dining);
            }
        }
        helper.onEachTick(new Observation());
    }
}
