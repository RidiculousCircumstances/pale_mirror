package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Quantity closure, nutrition and interruption meet at this changed ownership boundary. */
class SettlementMealConsequenceTest {
    @Test void rejectedPickupRetainsOnePromiseAcrossAnotherContactAndReleasesItWhenExhausted() {
        var f = fixture(ResidentMeal.Phase.TAKE);
        var actor = f.authority().owner().subject();
        var original = f.home().people().get(actor);
        var job = original.meal().orElseThrow();
        var origin = f.body().body().location().supportingSurface();
        var blocked = SurfaceAnchor.at(origin.x() + 2, origin.y(), origin.z());
        var alternative = SurfaceAnchor.at(origin.x() + 3, origin.y(), origin.z());
        var walking = job.active(job.activity().reapproach(), NOW).reapproachPickup(blocked, NOW);
        var person = original.withMeal(Optional.of(walking));
        var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.empty());
        var stock = ResourceStockState.fresh(STOCK, f.stock().resources(), f.stock().controllers(), f.stock().sources());
        // The original owner had no path from a pre-take MOVE to recovery, even
        // after repeated review, while its unissued portion remained promised.
        assertTrue(SettlementMealReview.review(home, withoutArrival(f.input(home, stock, f.authority(), false)), LIFE, Set.of()).isEmpty());
        var refusal = new SettlementMealReview.PickupRecovery(f.access().activity(), walking.pickupMovement(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH, Optional.of(alternative));
        var recovery = pickupInput(f, home, stock, refusal);
        var rerouted = SettlementMealReview.review(home, recovery, LIFE, Set.of()).orElseThrow().apply(home);
        rerouted = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(rerouted));
        var next = rerouted.people().get(actor).meal().orElseThrow();
        assertEquals(alternative, next.supply().station());
        assertEquals(walking.supply().portion(), next.supply().portion());
        assertEquals(walking.activity().executionId(), next.activity().executionId());
        assertEquals(walking.routeRevision() + 1, next.routeRevision());
        assertEquals(SettlementMealReview.pendingStoragePortions(home, stock.resources()), SettlementMealReview.pendingStoragePortions(rerouted, stock.resources()));
        assertTrue(SettlementMealReview.review(rerouted, pickupInput(f, rerouted, stock, refusal), LIFE, Set.of()).isEmpty());
        var exhausted = new SettlementMealReview.PickupRecovery(f.access().activity(), next.pickupMovement(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH, Optional.empty());
        var releasing = SettlementMealReview.review(rerouted, pickupInput(f, rerouted, stock, exhausted), LIFE, Set.of()).orElseThrow().apply(rerouted);
        releasing = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(releasing));
        assertEquals(SettlementActivityState.Stage.RELEASING, releasing.people().get(actor).meal().orElseThrow().stage());
        assertTrue(SettlementMealReview.pendingStoragePortions(releasing, stock.resources()).isEmpty());
        assertEquals(PORTION, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertEquals(0, releasing.people().get(actor).mealsConsumed());
        assertTrue(SettlementMealReview.review(releasing, pickupInput(f, releasing, stock, exhausted), LIFE, Set.of()).isEmpty());
        var release = releasing.people().get(actor).meal().orElseThrow().release().orElseThrow();
        var released = f.authority().opened(release)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSEHOLD))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, f.body().body().owner())).completed();
        var finished = SettlementMealReview.review(releasing, f.input(releasing, stock, released, false), LIFE, Set.of()).orElseThrow().apply(releasing);
        assertTrue(finished.people().get(actor).meal().isEmpty());
        assertTrue(released.current().isEmpty());
    }

    @Test void nineRejectedTwoPortionPromisesReleaseIndependentlyAndAllowACompetingDiner() {
        var lot = new SubjectId("lot:nine-diners");
        var f = fixture(ResidentMeal.Phase.TAKE, FoodCatalog.BREAD, Map.of(lot, 18), Map.of(lot, 2), LIFE.foods().require(FoodCatalog.BREAD).nutritionPerItem());
        var original = f.home().people().values().iterator().next(); var previous = original.meal().orElseThrow();
        var source = (ActorContainerItemOrder.Portion.Fungible) previous.supply().portion();
        var stock = ResourceStockState.fresh(STOCK, f.stock().resources(), f.stock().controllers(), f.stock().sources());
        var people = new LinkedHashMap<SubjectId, SettlementActivityState.Person>();
        var authorities = new LinkedHashMap<SubjectId, ResidentAuthorityState>(); var bodies = new HashMap<SubjectId, ActorBodyOwnerState>();
        var origin = previous.supply().station(); var blocked = SurfaceAnchor.at(origin.x() + 2, origin.y(), origin.z());
        for (var resident : HOME.residents().subList(0, 9)) {
            var actor = resident.id(); var authorityId = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
            var claim = new SubjectId("claim:stalled-" + actor.value().replace(':','-'));
            var acquire = new ResidentAuthorityChange.Acquire(authorityId, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                    0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var authority = ResidentAuthorityState.vacant(authorityId, Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL)))
                    .withInitialProfile(HumanPopulation.initialProfile(BOOTSTRAP, resident, 0)).opened(acquire).completed();
            authorities.put(actor, authority);
            var body = new ActorBodyState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                    ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
            bodies.put(actor, new ActorBodyOwnerState(body, Optional.empty()));
            var account = new SubjectId("custody:food-" + actor.value().replace(':','-')); var slot = new ActorItemSlot.Pocket(0);
            var supply = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(source.sourceAccountId(), source.sourceCustody(), account, new ResourceCustody.Actor(actor),
                            Optional.empty(), FoodCatalog.BREAD, Map.of(lot, 2)), previous.supply().containerEndpoint(), blocked, slot, 1, 1);
            var meal = new ResidentMeal(actor, HOME.id(), new ResidentFoodSource.Storage(HOME.id(), supply.containerEndpoint().containerId(), source.sourceAccountId(), slot),
                    origin, new MealDestination.Pending(), account, new FoodPortion(FoodCatalog.BREAD, LIFE.foods().require(FoodCatalog.BREAD).nutritionPerItem(), Map.of(lot, 2)),
                    claim, Optional.empty(), ResidentMeal.Phase.MOVE, 0, Optional.empty(), Optional.empty(), Optional.empty(), acquire.successor());
            people.put(actor, new SettlementActivityState.Person(original.nutrition(), ResidentStarvation.NONE,
                    Optional.of(new SettlementActivityState.Meal(acquire, meal, supply, SettlementActivityState.Stage.ACTIVE, 0, origin, origin, Optional.empty())), 0, Optional.empty()));
        }
        var home = new SettlementActivityState(HOUSEHOLD, 0, people, Optional.empty());
        var proposed = people.values().iterator().next().meal().orElseThrow().supply();
        assertFalse(SettlementMealReview.portionUnpromised(stock.resources(), proposed, SettlementMealReview.pendingStoragePortions(home, stock.resources())));
        int remaining = 18;
        for (var actor : people.keySet()) {
            var person = home.people().get(actor); var meal = person.meal().orElseThrow(); var authority = authorities.get(actor); var body = bodies.get(actor);
            var recovery = new SettlementMealReview.PickupRecovery(authority.current().orElseThrow(), meal.pickupMovement(), origin,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH, Optional.empty());
            var input = new SettlementMealReview.Input(home.revision(), person, authority, body, stock, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(recovery));
            home = SettlementMealReview.review(home, input, LIFE, Set.of()).orElseThrow().apply(home);
            home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home)); remaining -= 2;
            var pending = SettlementMealReview.pendingStoragePortions(home, stock.resources());
            assertEquals(remaining, pending.getOrDefault(source.sourceAccountId(), Map.of()).getOrDefault(lot, 0));
            assertTrue(SettlementMealReview.portionUnpromised(stock.resources(), proposed, pending));
            assertTrue(SettlementMealReview.review(home, input, LIFE, Set.of()).isEmpty());
            assertEquals(SettlementActivityState.Stage.RELEASING, home.people().get(actor).meal().orElseThrow().stage());
            assertEquals(0, home.people().get(actor).mealsConsumed());
        }
        assertEquals(18, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertTrue(SettlementMealReview.pendingStoragePortions(home, stock.resources()).isEmpty());
    }

    @Test void exhaustedPickupResumesTheExactSuspendedToolBorrowerAfterRestart() {
        for (var kind : List.of(ActorActivityKind.FIELD_HARVEST, ActorActivityKind.FORESTRY, ActorActivityKind.EXTRACTION)) {
            var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject(); var original = f.home().people().get(actor);
            var previous = original.meal().orElseThrow(); var at = f.body().body().location().supportingSurface();
            var controller = new CanonicalOwnerId(BOOTSTRAP.worldId(), switch (kind) {
                case FIELD_HARVEST -> CanonicalOwnerId.Kind.CULTIVATION;
                case FORESTRY -> CanonicalOwnerId.Kind.FORESTRY;
                case EXTRACTION -> CanonicalOwnerId.Kind.EXTRACTION;
                default -> throw new AssertionError(kind);
            }, HOME.id());
            var work = new ResidentAuthorityChange.Acquire(f.authority().owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                    0, Optional.empty(), new ResidentAuthorityChange.Activity(kind, new SubjectId("work:retained-tool"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var authority = ResidentAuthorityState.vacant(work.target(), Map.of(controller, Set.of(kind), HOUSEHOLD, Set.of(ActorActivityKind.MEAL)))
                    .withInitialProfile(f.authority().profile().orElseThrow()).opened(work).completed();
            var toolSource = new ShipmentEndpoint.Storage(HOME.id(), new SubjectId("container:tools"), at, Optional.empty(), at);
            var item = new ExactItemStack(new SubjectId("item:retained-tool"), HOME.id(), kind == ActorActivityKind.EXTRACTION ? "minecraft:stone_pickaxe"
                    : kind == ActorActivityKind.FORESTRY ? "minecraft:iron_axe" : "minecraft:stone_hoe", 1,
                    new InventoryCustody.ContainerSlot(toolSource.containerId(), 0), new ItemCondition(131, 1));
            var unissued = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(controller, Set.of(kind)));
            var claim = new ExactEquipmentChange.Reserve(unissued.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, work, toolSource);
            var reserved = unissued.apply(claim);
            // Fixture already holds the exact item under its original reservation.
            var held = new ExactEquipmentState(reserved.owner(), item.withCustody(new InventoryCustody.Actor(actor)), 2, reserved.permittedUses(),
                    reserved.acceptedSequences(), reserved.reservation(), reserved.lastAccepted(), reserved.transfer(), reserved.lastSettled(), reserved.meleeUse(), reserved.death(),
                    reserved.rangedUse(), reserved.groundPickup(), reserved.playerToss(), reserved.groundLoss(), reserved.containerMove(), reserved.actorDrop(), reserved.coldUse(), reserved.lastWork());
            var mealAcquire = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                    authority.generation(), Optional.of(work.successor()), previous.admission().activity(), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
            authority = authority.opened(mealAcquire).checkpointed(new ResidentAuthorityChange.Checkpoint(mealAcquire, ResidentAuthorityChange.Party.ACTIVITY, controller))
                    .checkpointed(new ResidentAuthorityChange.Checkpoint(mealAcquire, ResidentAuthorityChange.Party.PHYSICAL, f.body().body().owner())).completed();
            var prior = previous.activity(); var meal = new ResidentMeal(actor, HOME.id(), prior.source(), at, new MealDestination.Pending(), prior.actorAccountId(),
                    prior.portion(), prior.claimId(), Optional.of(work.successor().activityOwnerId()), ResidentMeal.Phase.MOVE, NOW,
                    Optional.empty(), Optional.empty(), Optional.empty(), mealAcquire.successor());
            var blocked = SurfaceAnchor.at(at.x() + 2, at.y(), at.z());
            var job = new SettlementActivityState.Meal(mealAcquire, meal, previous.supply().withStation(blocked), SettlementActivityState.Stage.ACTIVE, NOW, at, at, Optional.empty());
            var person = original.withMeal(Optional.of(job)); var state = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.empty());
            var stock = ResourceStockState.fresh(STOCK, f.stock().resources(), f.stock().controllers(), f.stock().sources());
            authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority));
            held = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(held));
            assertFalse(authority.permitsActuation(work.successor()));
            assertTrue(authority.permitsActuation(mealAcquire.successor()));
            assertTrue(held.reservation().isPresent());
            var recovery = new SettlementMealReview.PickupRecovery(authority.current().orElseThrow(), job.pickupMovement(), at,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH, Optional.empty());
            var input = new SettlementMealReview.Input(state.revision(), person, authority, f.body(), stock, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(recovery));
            var releasing = SettlementMealReview.review(state, input, LIFE, Set.of()).orElseThrow().apply(state);
            releasing = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(releasing));
            var release = releasing.people().get(actor).meal().orElseThrow().release().orElseThrow();
            authority = authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSEHOLD))
                    .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, f.body().body().owner())).completed();
            assertFalse(authority.permitsActuation(mealAcquire.successor()));
            assertTrue(authority.current().isEmpty());
            var resume = authority.resumption(controller, work.successor()).orElseThrow();
            var resumed = authority.opened(resume).checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, controller)).completed();
            resumed = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(resumed));
            assertTrue(resumed.permitsActuation(resume.successor()));
            assertFalse(resumed.permitsActuation(mealAcquire.successor()));
            assertTrue(ExactEquipmentState.borrowerMatches(held.reservation().orElseThrow(), resume.successor()));
            assertEquals(new InventoryCustody.Actor(actor), held.item().custody());
            assertEquals(item.condition(), held.item().condition());
            assertTrue(resumed.continuations().isEmpty());
        }
    }

    private static SettlementMealReview.Input pickupInput(Fixture f, SettlementActivityState home, ResourceStockState resources,
            SettlementMealReview.PickupRecovery refusal) {
        var input = f.input(home, resources, f.authority(), false);
        return new SettlementMealReview.Input(input.expectedRevision(), input.expectedPerson(), input.authority(), input.body(), input.resources(),
                input.actuation(), Optional.empty(), input.coldActor(), input.coldAction(), input.sourceAction(), input.offer(), input.transfer(),
                input.transferUnavailable(), input.tick(), input.publicClearance(), input.dining(), input.seatProgress(), Optional.of(refusal));
    }

    @Test void ordinaryNutritionThresholdClosesItsExactStarvationIntervalAcrossRecovery() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var person = new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0),
                new ResidentStarvation(1, 1, 0), Optional.empty(), 0, Optional.empty());
        var state = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.empty());
        var input = new SettlementMealReview.Input(0, person, f.authority(), f.body(), f.stock(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, LIFE.dayTicks());
        var event = SettlementMealReview.review(state, input, LIFE, java.util.Set.of()).orElseThrow();
        var after = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(state);
        assertEquals(new ResidentStarvation(101, 1, 0), after.people().get(actor).starvation());
        assertEquals(LIFE.dayTicks(), after.people().get(actor).nutrition().lastEvaluatedTick());
        assertEquals(0, after.people().get(actor).nutrition().satietyUnits());
        assertEquals(0, after.people().get(actor).mealsConsumed());
        assertEquals(state.stock(), after.stock());
        assertEquals(after, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(after)));
        assertThrows(IllegalArgumentException.class, () -> event.apply(after));
        assertTrue(SettlementMealReview.review(after, input, LIFE, java.util.Set.of()).isEmpty(), "old person/interval is not a fresh integration");
        var forged = new SettlementActivityState.Person(person.nutrition(), ResidentStarvation.NONE, person.meal(), 0, Optional.empty());
        var stale = new SettlementMealReview.Input(0, forged, f.authority(), f.body(), f.stock(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, LIFE.dayTicks());
        assertTrue(SettlementMealReview.review(state, stale, LIFE, java.util.Set.of()).isEmpty(), "condition is part of the exact input predecessor");
        var snapshot = SettlementActivityCodec.snapshot(after); snapshot[0] = 11;
        assertThrows(java.io.UncheckedIOException.class, () -> SettlementActivityCodec.snapshot(snapshot));
        var oldEvent = SettlementActivityCodec.event(event); oldEvent[0] = 11;
        assertThrows(java.io.UncheckedIOException.class, () -> SettlementActivityCodec.event(oldEvent));
    }

    @Test void laterFedTimeRecoversSeverityWithoutChangingFoodWorkOrVitality() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, LIFE),
                new ResidentStarvation(5, 0, 1), Optional.empty(), 0, Optional.empty());
        var state = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.empty());
        int rate = f.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(NOW);
        long tick = person.nutrition().nextThresholdTick(LIFE, rate);
        var input = new SettlementMealReview.Input(0, person, f.authority(), f.body(), f.stock(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, tick);
        var event = SettlementMealReview.review(state, input, LIFE, java.util.Set.of()).orElseThrow();
        var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(event.apply(state)));
        assertEquals(ResidentStarvation.NONE, recovered.people().get(actor).starvation());
        assertEquals(tick, recovered.people().get(actor).nutrition().lastEvaluatedTick());
        assertEquals(person.mealsConsumed(), recovered.people().get(actor).mealsConsumed());
        assertEquals(person.meal(), recovered.people().get(actor).meal());
        assertEquals(person.production(), recovered.people().get(actor).production());
        assertEquals(state.stock(), recovered.stock());
        assertEquals(ActorCondition.HEALTHY, f.body().body().location().condition());
        assertEquals(person.starvation(), person.withMeal(Optional.empty()).withProduction(Optional.empty()).starvation());
    }

    @Test void retainedMealRejectsForeignResidentAndHouseholdBeforeSnapshotPublication() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var home = f.home(); var person = home.people().get(actor);
        assertThrows(IllegalArgumentException.class, () -> new SettlementActivityState(home.owner(), home.revision(),
                Map.of(new SubjectId("resident:foreign-meal-key"), person), home.stock()));
        var foreign = new CanonicalOwnerId(home.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, new SubjectId("settlement:foreign-meal"));
        assertThrows(IllegalArgumentException.class, () -> new SettlementActivityState(foreign, home.revision(), home.people(), home.stock()));
        var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
        assertEquals(home, recovered);
        assertEquals(person.meal().orElseThrow().activity().portion(), recovered.people().get(actor).meal().orElseThrow().activity().portion());
    }

    @Test void pendingDiningPermitsStorageArrivalAndRetainedPortionCanChangeDiningAcrossRecovery() {
        var f = fixture(ResidentMeal.Phase.TAKE);
        var actor = f.authority().owner().subject();
        var original = f.home().people().get(actor);
        var job = original.meal().orElseThrow();
        var prior = job.activity();
        var walking = new ResidentMeal(prior.residentId(), prior.settlementId(), prior.source(), prior.clearingSurface(),
                new MealDestination.Pending(), prior.actorAccountId(), prior.portion(), prior.claimId(), prior.retainedWorkOwner(),
                ResidentMeal.Phase.MOVE, prior.startedAtTick(), Optional.empty(), Optional.empty(), Optional.empty(), prior.executionId());
        var person = original.withMeal(Optional.of(job.active(walking, NOW)));
        var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.empty());
        var stock = ResourceStockState.fresh(STOCK, f.stock().resources(), f.stock().controllers(), f.stock().sources());
        var atSource = SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(home);
        var taking = atSource.people().get(actor).meal().orElseThrow();
        assertEquals(ResidentMeal.Phase.TAKE, taking.activity().phase());
        assertTrue(taking.chosenDining().isEmpty());
        assertEquals(taking, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(atSource)).people().get(actor).meal().orElseThrow());
        assertInstanceOf(ResourceStockChange.Borrow.class, SettlementMealReview.review(atSource, f.input(atSource, stock, f.authority(), false), LIFE, java.util.Set.of())
                .orElseThrow().apply(atSource).stock().orElseThrow().request());

        var carried = fixture(ResidentMeal.Phase.MOVE_TO_DINING);
        var atTable = carried.home().people().get(actor).meal().orElseThrow();
        var pending = atTable.reconsiderDining(atTable.returnTo(), NOW);
        var area = (MealDestination.DiningArea) atTable.activity().destination();
        var other = SurfaceAnchor.at(atTable.dining().x() + 1, atTable.dining().y(), atTable.dining().z());
        var rerouted = pending.chooseDining(area, other, NOW + 1);
        assertEquals(Optional.of(other), rerouted.chosenDining());
        assertEquals(ResidentMeal.Phase.MOVE_TO_DINING, rerouted.activity().phase());
        assertEquals(atTable.activity().portion(), rerouted.activity().portion());
        assertEquals(atTable.activity().actorAccountId(), rerouted.activity().actorAccountId());
        assertEquals(atTable.activity().executionId(), rerouted.activity().executionId());
    }
    @Test void clearedDinerEatsTheIssuedPortionWhileDiningSearchIsStillPending() {
        var f = fixture(ResidentMeal.Phase.CLEAR_ACCESS);
        var actor = f.authority().owner().subject();
        var original = f.home().people().get(actor);
        var job = original.meal().orElseThrow();
        var point = job.station();
        var waiting = original.withMeal(Optional.of(job.reconsiderDining(point, NOW)));
        var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, waiting), Optional.empty());
        var stock = f.stock().apply(new ResourceStockChange.Release(STOCK,
                new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.access()));
        var base = f.input(home, stock, f.authority(), false);
        assertTrue(SettlementMealReview.review(home, base, LIFE, java.util.Set.of()).isEmpty(), "still inside the service area");
        var clear = new SettlementMealReview.Input(home.revision(), waiting, f.authority(), f.body(), stock, base.actuation(), base.arrival(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.of(point));
        var eating = SettlementMealReview.review(home, clear, LIFE, java.util.Set.of()).orElseThrow().apply(home);
        eating = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(eating));
        var meal = eating.people().get(actor).meal().orElseThrow();
        assertEquals(new MealDestination.Here(point), meal.activity().destination());
        assertEquals(ResidentMeal.Phase.CONSUME, meal.activity().phase());
        assertEquals(job.activity().portion(), meal.activity().portion());
        assertEquals(job.activity().executionId(), meal.activity().executionId());
        assertEquals(PORTION, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertEquals(0, eating.people().get(actor).mealsConsumed());

        var late = new SettlementMealReview.DiningUpdate.Choice((MealDestination.DiningArea) job.activity().destination(), job.dining(), point);
        var input = new SettlementMealReview.Input(eating.revision(), eating.people().get(actor), f.authority(), f.body(), stock, base.actuation(), base.arrival(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.of(point), Optional.of(late));
        assertTrue(SettlementMealReview.review(eating, input, LIFE, java.util.Set.of()).isEmpty(), "late dining cannot move a resident who is already eating");

        long done = NOW + LIFE.routines().eatingTicks();
        var ready = new SettlementMealReview.Input(eating.revision(), eating.people().get(actor), f.authority(), f.body(), stock, base.actuation(), base.arrival(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, done);
        var loaned = SettlementMealReview.review(eating, ready, LIFE, java.util.Set.of()).orElseThrow().apply(eating);
        stock = stock.apply(loaned.stock().orElseThrow().request());
        var prepared = SettlementMealReview.review(loaned, f.input(loaned, stock, f.authority(), false, done), LIFE, java.util.Set.of()).orElseThrow().apply(loaned);
        var debit = assertInstanceOf(ResourceStockChange.Consume.class, prepared.stock().orElseThrow().request());
        var applied = outcome(debit, ResourceStockChange.Outcome.APPLIED);
        var closed = new ResourceStockChange.Closed(applied, new OwnerOperationId(applied.operation().producer(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        stock = stock.apply(debit).apply(applied).apply(closed);
        var fed = SettlementMealReview.review(prepared, f.input(prepared, stock, f.authority(), false, done), LIFE, java.util.Set.of()).orElseThrow().apply(prepared);
        assertEquals(1, fed.people().get(actor).mealsConsumed());
        assertTrue(fed.people().get(actor).nutrition().satietyUnits() > 0);
        assertEquals(0, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }
    @Test void unsafeExitCanBeReplacedWithoutTakingAnotherPortion() {
        var f = fixture(ResidentMeal.Phase.CLEAR_ACCESS);
        var actor = f.authority().owner().subject();
        var original = f.home().people().get(actor);
        var job = original.meal().orElseThrow();
        var oldExit = job.station();
        var replacement = SurfaceAnchor.at(oldExit.x() + 1, oldExit.y(), oldExit.z());
        var waiting = original.withMeal(Optional.of(job.reconsiderDining(oldExit, NOW)));
        var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, waiting), Optional.empty());
        var stock = f.stock().apply(new ResourceStockChange.Release(STOCK,
                new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.access()));
        var base = f.input(home, stock, f.authority(), false);
        var repark = new SettlementMealReview.DiningUpdate.Clearance(f.body().body().location().supportingSurface(), oldExit, replacement);
        var input = new SettlementMealReview.Input(home.revision(), waiting, f.authority(), f.body(), stock, base.actuation(), base.arrival(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.empty(), Optional.of(repark));
        var next = SettlementMealReview.review(home, input, LIFE, java.util.Set.of()).orElseThrow().apply(home);
        var moving = next.people().get(actor).meal().orElseThrow();
        assertEquals(replacement, moving.activity().clearingSurface());
        assertEquals(job.activity().executionId(), moving.activity().executionId());
        assertEquals(job.activity().portion(), moving.activity().portion());
        assertTrue(next.stock().isEmpty());
    }
    @Test void staleConcurrentOfferCannotSendASecondDinerForTheSameLastPortion() {
        var f = fixture(ResidentMeal.Phase.TAKE); var firstActor = f.authority().owner().subject();
        var resident = HOME.residents().get(1); var actor = resident.id();
        var authorityOwner = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var authority = ResidentAuthorityState.vacant(authorityOwner, Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL)))
                .withInitialProfile(HumanPopulation.initialProfile(BOOTSTRAP, resident, 0));
        var claim = new SubjectId("claim:second-diner");
        var admission = new ResidentAuthorityChange.Acquire(authorityOwner, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var first = f.home().people().get(firstActor); var previous = first.meal().orElseThrow();
        var point = SurfaceAnchor.at(previous.dining().x() + 2, previous.dining().y(), previous.dining().z());
        var body = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(point, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var portion = (ActorContainerItemOrder.Portion.Fungible) previous.supply().portion();
        var account = new SubjectId("custody:second-diner"); var slot = new ActorItemSlot.Pocket(0);
        var supply = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(), account, new ResourceCustody.Actor(actor),
                    Optional.empty(), portion.itemKind(), portion.lotQuantities()), previous.supply().containerEndpoint(), previous.supply().station(), slot, 1, 1);
        var meal = new ResidentMeal(actor, HOME.id(), new ResidentFoodSource.Storage(HOME.id(), supply.containerEndpoint().containerId(), portion.sourceAccountId(), slot),
                point, previous.activity().destination(), account, previous.activity().portion(), claim, Optional.empty(), ResidentMeal.Phase.MOVE, NOW,
                Optional.empty(), Optional.empty(), Optional.empty(), admission.successor());
        var person = new SettlementActivityState.Person(first.nutrition(), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty());
        var state = new SettlementActivityState(HOUSEHOLD, f.home().revision(), Map.of(firstActor, first, actor, person), Optional.empty());
        var offer = Optional.of(new SettlementMealReview.Offer(admission, meal, supply, point, point));
        var input = new SettlementMealReview.Input(state.revision(), person, authority, body, f.stock(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), offer, Optional.empty(), false, NOW);
        assertTrue(SettlementMealReview.review(state, input, LIFE, java.util.Set.of()).isEmpty(), "unchanged stock cannot back two accepted walking meals");
        assertTrue(state.people().get(actor).meal().isEmpty());
        // A player may shrink stock after both intentions were validly admitted.
        // The later diner must yield without taking food promised to the earlier one.
        var activeSecond = new SettlementActivityState.Meal(admission, meal, supply, SettlementActivityState.Stage.ACTIVE, NOW, point, point, Optional.empty());
        var secondPerson = person.withMeal(Optional.of(activeSecond));
        var overbooked = new SettlementActivityState(HOUSEHOLD, state.revision(), Map.of(firstActor, first, actor, secondPerson), Optional.empty());
        var secondInput = new SettlementMealReview.Input(overbooked.revision(), secondPerson, authority.opened(admission).completed(), body, f.stock(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
        var yielding = SettlementMealReview.review(overbooked, secondInput, LIFE, java.util.Set.of()).orElseThrow().apply(overbooked);
        assertEquals(SettlementActivityState.Stage.CLEARING, yielding.people().get(actor).meal().orElseThrow().stage());
        assertEquals(first, yielding.people().get(firstActor));
        var cancelled = new SettlementActivityState(HOUSEHOLD, state.revision() + 1,
                Map.of(firstActor, first.withMeal(Optional.of(previous.clearing(NOW))), actor, person), Optional.empty());
        var admitted = SettlementMealReview.review(cancelled, input, LIFE, java.util.Set.of()).orElseThrow().apply(cancelled);
        assertEquals(SettlementActivityState.Stage.ADMITTING, admitted.people().get(actor).meal().orElseThrow().stage(),
                "cancellation releases only the intent allowance, without waiting for a stock revision");
        assertEquals(PORTION, f.stock().resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertEquals(0, admitted.people().get(actor).mealsConsumed());

        // Stock has committed A's take, but its acknowledgement is still in
        // flight to the household. B's already admitted portion must survive.
        var lot = portion.lotQuantities().keySet().iterator().next();
        var twoPortions = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME.id(), FoodCatalog.BREAD, 2 * PORTION, "two-real-portions", List.of())), Map.of(),
                Map.of(portion.sourceAccountId(), new CustodyAccount(portion.sourceAccountId(), portion.sourceCustody(), Map.of(lot, 2 * PORTION), Map.of())), Map.of());
        var awaitingAcknowledgement = new SettlementActivityState(HOUSEHOLD, state.revision(),
                Map.of(firstActor, first, actor, secondPerson), f.home().stock());
        assertTrue(SettlementMealReview.supplyFailure(awaitingAcknowledgement, activeSecond, twoPortions).isEmpty());
        var taken = twoPortions.transferActorOrderCold(previous.supply());
        var afterStock = ResourceStockState.fresh(STOCK, taken, f.stock().controllers(), f.stock().sources()).apply(f.access());
        var afterInput = new SettlementMealReview.Input(awaitingAcknowledgement.revision(), secondPerson, authority.opened(admission).completed(), body, afterStock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
        var afterTake = SettlementMealReview.review(awaitingAcknowledgement, afterInput, LIFE, java.util.Set.of()).map(change -> change.apply(awaitingAcknowledgement)).orElse(awaitingAcknowledgement);
        assertEquals(SettlementActivityState.Stage.ACTIVE, afterTake.people().get(actor).meal().orElseThrow().stage(), "issued food cannot be subtracted again as an earlier pending take");
        assertEquals(PORTION, taken.accounts().get(portion.sourceAccountId()).lotQuantities().get(lot));
        assertEquals(PORTION, taken.accounts().get(previous.activity().actorAccountId()).lotQuantities().get(lot));
        assertEquals(2 * PORTION, taken.totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }
    @Test void absentDinerNativePickupAdvancesToEatingWithoutCreditingNutritionAtPickup() {
        var f=fixture(ResidentMeal.Phase.TAKE);var actor=f.authority().owner().subject();var before=f.home().people().get(actor);var meal=before.meal().orElseThrow();
        var body=new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(),f.body().body().location(),FencedRecoveryState.empty()),Optional.empty());
        var vacancy=new ActorBodyTravel.Vacancy(body.body().owner(),ActorBodyTravel.Vacancy.Kind.NEVER_CREATED,0,0,0);
        var absent=new ResourceStockColdChange.Actor(body,vacancy);var container=meal.supply().containerEndpoint().containerId();
        var custody=new ResourceCustody.Container(container);var ledger=f.stock().resources();
        var lease=new PhysicalCustodyLease(new SubjectId("scope:meal-native"),container,new SubjectId("provider:pantry"),1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null);
        var request=new ResourceStockSourceTransfer(STOCK,new OwnerOperationId(HOUSEHOLD,OwnerOperationId.Kind.RESOURCE_TRANSFER,1),f.access(),absent,meal.supply(),
                f.stock().sources().containers().get(container),new ResourceStockLayout.Container(STOCK,custody,lease),ContainerCompartmentLayout.stock(27),Set.of(),
                Optional.of(ledger.accounts().get(ResourceStockSourceTransfer.containerAccount(meal.supply()))),Optional.empty(),List.of(f.binding()));
        var input=new SettlementMealReview.Input(f.home().revision(),before,f.authority(),body,f.stock(),Optional.empty(),Optional.empty(),Optional.of(absent),Optional.empty(),Optional.of(request),Optional.empty(),Optional.empty(),false,NOW);
        var admitted=SettlementMealReview.review(f.home(),input,LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        assertEquals(request,admitted.stock().orElseThrow().request());
        var stock=f.stock().apply(ResourceStockCodec.event(ResourceStockCodec.event(request)));
        var observed=new ResourceStockChange.Observed(request,new OwnerOperationId(request.physicalPublisher(),OwnerOperationId.Kind.RESOURCE_OUTCOME,1),ResourceStockChange.Outcome.APPLIED,
                request.after(stock.resources()),List.of(),UUID.randomUUID(),"b".repeat(64));
        stock=stock.apply(observed).apply(new ResourceStockChange.Closed(observed,new OwnerOperationId(request.physicalPublisher(),OwnerOperationId.Kind.RESOURCE_CLOSED,1)));
        stock=ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));admitted=SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(admitted));
        var resumed=new SettlementMealReview.Input(admitted.revision(),admitted.people().get(actor),f.authority(),body,stock,Optional.empty(),Optional.empty(),Optional.of(absent),Optional.empty(),Optional.empty(),Optional.empty(),
            Optional.empty(),false,NOW);
        var next=SettlementMealReview.review(admitted,resumed,LIFE, java.util.Set.of()).orElseThrow().apply(admitted);
        assertEquals(ResidentMeal.Phase.CLEAR_ACCESS,next.people().get(actor).meal().orElseThrow().activity().phase());
        assertEquals(before.nutrition(),next.people().get(actor).nutrition());assertEquals(0,next.people().get(actor).mealsConsumed());
        assertTrue(stock.resources().bindingsAtAccount(meal.activity().actorAccountId()).isEmpty());
        assertEquals(PORTION,stock.resources().accounts().get(meal.activity().actorAccountId()).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        assertSame(stock,stock.apply(observed));

        var releasedStock = stock.apply((ResourceStockChange.Release) next.stock().orElseThrow().request());
        var release = new SettlementMealReview.Input(next.revision(), next.people().get(actor), f.authority(), body,
                releasedStock, Optional.empty(), Optional.empty(), Optional.of(absent), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, NOW + 1);
        var cleared = SettlementMealReview.review(next, release, LIFE, java.util.Set.of()).orElseThrow().apply(next);
        var waiting = cleared.people().get(actor);
        for (var witness : List.of(Optional.<ResourceStockColdChange.Actor>empty(), Optional.of(absent))) {
            var approach = new SettlementMealReview.Input(cleared.revision(), waiting, f.authority(), body,
                    releasedStock, Optional.empty(), Optional.empty(), witness, Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), false, NOW + 2);
            var result = SettlementMealReview.review(cleared, approach, LIFE, java.util.Set.of());
            assertEquals(witness.isPresent(), result.isPresent());
            result.ifPresent(change -> {
                var diner = change.apply(cleared).people().get(actor);
                var eating = diner.meal().orElseThrow().activity();
                assertEquals(ResidentMeal.Phase.CONSUME, eating.phase());
                assertEquals(new MealDestination.Here(body.body().location().supportingSurface()), eating.destination());
                assertEquals(meal.activity().portion(), eating.portion());
                assertEquals(meal.activity().executionId(), eating.executionId());
                assertEquals(waiting.nutrition(), diner.nutrition());
                assertEquals(0, diner.mealsConsumed());
            });
        }
    }
    @Test void refusedColdWithdrawalEndsTheVisitAndReleasesItsLoanWithoutFeeding() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var body = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(), f.body().body().location(), FencedRecoveryState.empty()), Optional.empty());
        var absent = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var supply = f.home().people().get(actor).meal().orElseThrow().supply();
        var request = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), f.access(), absent, supply,
                ResourceStockSource.fresh(STOCK, supply.containerEndpoint().containerId()));
        var asked = new SettlementActivityState(HOUSEHOLD, f.home().revision(), f.home().people(), Optional.of(new SettlementActivityState.StockUse(actor, request)));
        var refused = HouseholdStockRefusal.reconsider(asked, request, f.stock(), f.authority()).orElseThrow().apply(asked);
        var release = (ResourceStockChange.Release) refused.stock().orElseThrow().request();
        assertTrue(f.stock().apply(release).access().isEmpty(), "another resident can use the store");
        var person = refused.people().get(actor);
        assertEquals(0, person.mealsConsumed()); assertEquals(asked.people().get(actor).nutrition(), person.nutrition());
        assertTrue(SettlementMealReview.pendingStoragePortions(refused, f.stock().resources()).isEmpty(), "a cancelled visit promises no portion");
        assertTrue(HouseholdStockRefusal.reconsider(refused, request, f.stock(), f.authority()).isEmpty(), "a repeated refusal cannot cancel twice");
    }
    @Test void absentDinerStartsAndRetainsOneLoanWhileItsNativeFoodSourceLoads() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var body = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(), f.body().body().location(), FencedRecoveryState.empty()), Optional.empty());
        var absent = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var home = new SettlementActivityState(HOUSEHOLD, f.home().revision(), f.home().people(), Optional.empty());
        for (boolean loading : List.of(false, true)) {
            var sources = f.stock().sources();
            if (loading) {
                var container = home.people().get(actor).meal().orElseThrow().activity().depotId(); var prior = sources.containers().get(container);
                var physical = new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, STOCK.subject());
                var pending = prior.begin(new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, prior.generation() + 1), List.of(f.binding()), prior.savedExactImage());
                var next = new HashMap<>(sources.containers()); next.put(container, pending); sources = new ResourceStockSources(next, sources.receipts());
            }
            var stock = ResourceStockState.fresh(STOCK, f.stock().resources(), f.stock().controllers(), sources);
            var input = new SettlementMealReview.Input(home.revision(), home.people().get(actor), f.authority(), body, stock, Optional.empty(), Optional.empty(), Optional.of(absent), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, NOW);
            var waiting = SettlementMealReview.review(home, input, LIFE, java.util.Set.of()).orElseThrow().apply(home);
            var access = assertInstanceOf(ResourceStockChange.Borrow.class, waiting.stock().orElseThrow().request()); stock = stock.apply(access);
            var pending = new SettlementMealReview.Input(waiting.revision(), waiting.people().get(actor), f.authority(), body, stock, Optional.empty(), Optional.empty(), Optional.of(absent), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, NOW + 1);
            assertTrue(SettlementMealReview.review(waiting, pending, LIFE, java.util.Set.of()).isEmpty(), "source readiness must retain its exact loan instead of repeatedly releasing/reborrowing");
            var refused = new SettlementMealReview.Input(waiting.revision(), waiting.people().get(actor), f.authority(), body, stock,
                    Optional.empty(), Optional.empty(), Optional.of(absent), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true, NOW + 2);
            var released = SettlementMealReview.review(waiting, refused, LIFE, java.util.Set.of()).orElseThrow().apply(waiting);
            assertInstanceOf(ResourceStockChange.Release.class, released.stock().orElseThrow().request(), "a rejected native plan must not inherit the loading continuation");
            assertEquals(SettlementActivityState.Stage.CLEARING, released.people().get(actor).meal().orElseThrow().stage());
            assertEquals(0, released.people().get(actor).mealsConsumed());
            assertEquals(PORTION, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
            assertEquals(0, waiting.people().get(actor).mealsConsumed());
        }
    }
    @Test void aMealWhoseUnreservedPortionWasConsumedElsewhereReleasesTheResidentWithoutInventingFood() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var resources = f.stock().resources().consumeUnclaimedObserved(f.binding().accountId(), 1, f.binding().lotQuantities(), List.of());
        var stock = ResourceStockState.fresh(STOCK, resources, f.stock().controllers(), f.stock().sources());
        var home = new SettlementActivityState(HOUSEHOLD, f.home().revision(), f.home().people(), Optional.empty());
        var next = SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(home);
        assertEquals(SettlementActivityState.Stage.CLEARING, next.people().get(actor).meal().orElseThrow().stage());
        assertTrue(next.stock().isEmpty()); assertEquals(0, next.people().get(actor).mealsConsumed());
        assertEquals(f.home().people().get(actor).nutrition(), next.people().get(actor).nutrition());
        assertEquals(0, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:household-meals"), 140);
    private static final Settlement HOME = BOOTSTRAP.settlements().getFirst();
    private static final FrontierRuleset.ResidentLife LIFE = BOOTSTRAP.ruleset().residentLife();
    private static final int PORTION = LIFE.foods().require(FoodCatalog.BREAD).portionFor(LIFE.mealTargetUnits(), 64);
    private static final long NOW = LIFE.dayTicks() * 4L;
    private static final CanonicalOwnerId HOUSEHOLD = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id());
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME.id());
    private record Fixture(SettlementActivityState home, ResidentAuthorityState authority, ActorBodyOwnerState body,
            ResourceStockState stock, ResourceStockChange.Borrow access, PhysicalStackBinding binding) {
        SettlementMealReview.Input input(SettlementActivityState state, ResourceStockState resources, ResidentAuthorityState current, boolean unavailable) {
            return input(state, resources, current, unavailable, NOW);
        }
        SettlementMealReview.Input input(SettlementActivityState state, ResourceStockState resources, ResidentAuthorityState current, boolean unavailable, long tick) {
            var actuation = current.current().filter(grant -> current.permitsActuation(grant.execution()))
                    .map(grant -> new ActorActuationId(new ActorBodyId(current.owner().subject(), 1), grant.execution()));
            var station = state.people().get(current.owner().subject()).meal().orElseThrow().station();
            var arrival = actuation.map(value -> new ActorStationArrival(new ActorHotObservation(value, body.sequence()), station));
            return new SettlementMealReview.Input(state.revision(), state.people().get(current.owner().subject()), current, body, resources, actuation, arrival,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), unavailable, tick);
        }
    }
    private static Fixture fixture(ResidentMeal.Phase phase) {
        var lots = Map.of(new SubjectId("lot:meal-test"), PORTION);
        return fixture(phase, FoodCatalog.BREAD, lots, lots, LIFE.foods().require(FoodCatalog.BREAD).nutritionPerItem());
    }
    private static Fixture fixture(ResidentMeal.Phase phase, String food, Map<SubjectId, Integer> available, Map<SubjectId, Integer> lots, int nutritionPerItem) {
        var resident = HOME.residents().getFirst(); var actor = resident.id(); var profile = HumanPopulation.initialProfile(BOOTSTRAP, resident, 0);
        var owner = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var request = new ResidentAuthorityChange.Acquire(owner, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("claim:test-meal"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(owner, Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL))).withInitialProfile(profile).opened(request).completed();
        var grant = authority.current().orElseThrow(); var station = new SurfaceAnchor(resident.home());
        var bodyId = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyState(bodyId, ActorLocation.standingOn(station, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()).prepare(new ActorBodyId(actor, 1)).running(new ActorBodyId(actor, 1));
        var account = new SubjectId("custody:meal-test");
        var slot = new ActorItemSlot.Pocket(0);
        var pantry = new SubjectId("container:meal-pantry");
        var sourceAccount = ReferenceContainerCustody.scopeId(pantry);
        var heldAccount = phase == ResidentMeal.Phase.TAKE ? sourceAccount : account;
        ResourceCustody custody = phase == ResidentMeal.Phase.TAKE ? new ResourceCustody.Container(pantry) : new ResourceCustody.Actor(actor);
        PhysicalStackAddress address = phase == ResidentMeal.Phase.TAKE ? new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(pantry, 0))
                : new PhysicalStackAddress.ActorPocket(actor, ActorBodyId.entityId(BOOTSTRAP.worldId(), actor), 0);
        var binding = new PhysicalStackBinding(new SubjectId("binding:meal-test"), heldAccount, address, 1, food, available, Map.of());
        var resources = new FungibleResourceLedger(available.entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,
                entry -> new ResourceLot(entry.getKey(), HOME.id(), food, entry.getValue(), "finite-test-input", List.of()))), Map.of(),
                Map.of(heldAccount, new CustodyAccount(heldAccount, custody, available, Map.of(), phase == ResidentMeal.Phase.TAKE ? Optional.empty() : Optional.of(slot))), Map.of(binding.id(), binding));
        var stock = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(STOCK, resources, Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL)));
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSEHOLD, grant);
        stock = stock.apply(access);
        var meal = new ResidentMeal(actor, HOME.id(), new ResidentFoodSource.Storage(HOME.id(), pantry, ReferenceContainerCustody.scopeId(pantry)), station,
                new MealDestination.DiningArea(HOME.structures().getFirst().id(), "test_dining"), account,
                new FoodPortion(food, nutritionPerItem, lots), request.activity().owner(), Optional.empty(), phase, 0, Optional.empty(), Optional.empty(), Optional.empty(), grant.execution());
        var hungry = ResidentNutrition.nourishedAtTick(0, LIFE).accrueThrough(NOW, LIFE, profile.characteristics().effectiveMetabolismPermille(NOW));
        var supply = new ActorContainerItemOrder(request.activity().owner(), actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ReferenceContainerCustody.scopeId(pantry), new ResourceCustody.Container(pantry), account, new ResourceCustody.Actor(actor), Optional.empty(), food, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(pantry), station, slot, FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1);
        var person = new SettlementActivityState.Person(hungry, ResidentStarvation.NONE, Optional.of(new SettlementActivityState.Meal(request, meal, supply, SettlementActivityState.Stage.ACTIVE, 0, station, station,
            Optional.empty())), 0, Optional.empty());
        var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person), Optional.of(new SettlementActivityState.StockUse(actor, access)));
        return new Fixture(home, authority, new ActorBodyOwnerState(body, Optional.empty()), stock, access, binding);
    }
    private static ResourceStockChange.Observed outcome(ResourceStockChange.Consume request, ResourceStockChange.Outcome outcome) {
        var publisher = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.actuation().body().actorId());
        return new ResourceStockChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, 1), outcome,
                outcome == ResourceStockChange.Outcome.APPLIED ? request.remaining() : List.of(), List.of(), UUID.randomUUID(), "a".repeat(64));
    }
    @Test void onlyClosedConsumptionFeedsAndRecoveredOldReceiptCannotFeedAgain() {
        var seed = fixture(ResidentMeal.Phase.CONSUME); var actor = seed.authority().owner().subject();
        var originalPerson = seed.home().people().get(actor);
        var starving = new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, NOW - 482, 0),
                new ResidentStarvation(4, 0, 0), originalPerson.meal(), 0, Optional.empty());
        var f = new Fixture(new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, starving), seed.home().stock()), seed.authority(), seed.body(), seed.stock(), seed.access(), seed.binding());
        var opened = SettlementMealReview.review(f.home(), f.input(f.home(), f.stock(), f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        assertEquals(starving.starvation(), opened.people().get(actor).starvation(), "preparation closes no nutrition interval");
        var request = (ResourceStockChange.Consume) opened.stock().orElseThrow().request(); var stock = f.stock().apply(request);
        assertTrue(SettlementMealReview.review(opened, f.input(opened, stock, f.authority(), false), LIFE, java.util.Set.of()).isEmpty());
        var applied = outcome(request, ResourceStockChange.Outcome.APPLIED); stock = stock.apply(applied);
        assertEquals(0, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertTrue(SettlementMealReview.review(opened, f.input(opened, stock, f.authority(), false), LIFE, java.util.Set.of()).isEmpty(), "native debit alone must not complete the household continuation");
        var closed = new ResourceStockChange.Closed(applied, new OwnerOperationId(applied.operation().producer(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1)); stock = stock.apply(closed);
        var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(opened));
        var event = SettlementMealReview.review(recovered, f.input(recovered, stock, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow();
        var fed = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(recovered);
        assertEquals(1, fed.people().get(actor).mealsConsumed());
        assertEquals(new ResidentStarvation(6, 2, 0), fed.people().get(actor).starvation(), "confirmed food closes prior exposure; eating does not instantly cure severity");
        assertEquals(f.home().people().get(actor).nutrition().consumeNutritionAt(NOW, PORTION * LIFE.foods().require(FoodCatalog.BREAD).nutritionPerItem(), LIFE,
                f.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(NOW)), fed.people().get(actor).nutrition());
        assertInstanceOf(ResourceStockChange.Release.class, fed.stock().orElseThrow().request());
        assertTrue(SettlementMealReview.review(fed, f.input(fed, stock.apply(closed), f.authority(), false), LIFE, java.util.Set.of()).isEmpty());
        assertEquals(0, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        stock = stock.apply((ResourceStockChange.Release) fed.stock().orElseThrow().request());
        var clearing = SettlementMealReview.review(fed, f.input(fed, stock, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(fed);
        var original = clearing.people().get(actor).meal().orElseThrow().returnTo();
        var publicPoint = SurfaceAnchor.at(original.x() + 12, original.y(), original.z());
        var moved = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(),
                f.body().body().location().withBody(BodyPosition.above(publicPoint)), f.body().body().recovery()), Optional.empty());
        var hot = new ActorActuationId(new ActorBodyId(actor, 1), f.authority().current().orElseThrow().execution());
        for (var arrival : List.of(Optional.<ActorStationArrival>empty(), Optional.of(new ActorStationArrival(
                new ActorHotObservation(hot, moved.sequence() + 1), publicPoint)))) {
            var waiting = new SettlementMealReview.Input(clearing.revision(), clearing.people().get(actor), f.authority(), moved, stock,
                    Optional.of(hot), arrival, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.of(publicPoint));
            assertTrue(SettlementMealReview.review(clearing, waiting, LIFE, java.util.Set.of()).isEmpty(), "public geometry alone or an old body observation cannot release a meal");
        }
        var arrived = new ActorStationArrival(new ActorHotObservation(hot, moved.sequence()), publicPoint);
        var input = new SettlementMealReview.Input(clearing.revision(), clearing.people().get(actor), f.authority(), moved, stock,
                Optional.of(hot), Optional.of(arrived), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.of(publicPoint));
        var releasing = SettlementMealReview.review(clearing, input, LIFE, java.util.Set.of()).orElseThrow().apply(clearing);
        assertEquals(SettlementActivityState.Stage.RELEASING, releasing.people().get(actor).meal().orElseThrow().stage(),
                "a real public exit relinquishes the meal without walking back to its historical origin");
        assertEquals(clearing.people().get(actor).nutrition(), releasing.people().get(actor).nutrition());
        assertEquals(1, releasing.people().get(actor).mealsConsumed());
        assertEquals(0, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        var coldBody = new ActorBodyOwnerState(new ActorBodyState(moved.body().owner(), moved.body().location(), FencedRecoveryState.empty()), Optional.empty());
        var vacant = new ResourceStockColdChange.Actor(coldBody, new ActorBodyTravel.Vacancy(coldBody.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        for (var evidence : List.of(Optional.<ResourceStockColdChange.Actor>empty(), Optional.of(vacant))) {
            var coldInput = new SettlementMealReview.Input(clearing.revision(), clearing.people().get(actor), f.authority(), coldBody, stock,
                    Optional.empty(), Optional.empty(), evidence, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW, Optional.of(publicPoint));
            var result = SettlementMealReview.review(clearing, coldInput, LIFE, java.util.Set.of());
            assertEquals(evidence.isPresent(), result.isPresent(), "COLD public exit requires the actual native-vacancy witness");
            result.ifPresent(change -> assertEquals(SettlementActivityState.Stage.RELEASING, change.apply(clearing).people().get(actor).meal().orElseThrow().stage()));
        }
    }
    @Test void deathBeforePickupClosesOnlyItsFoodLoanWithoutTakingOrCreditingTheMeal() {
        var seed = fixture(ResidentMeal.Phase.TAKE); var actor = seed.authority().owner().subject();
        var prior = seed.home().people().get(actor);
        var starving = new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0),
                new ResidentStarvation(7, 1, 0), prior.meal(), 0, Optional.empty());
        var f = new Fixture(new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, starving), seed.home().stock()),
                seed.authority(), seed.body(), seed.stock(), seed.access(), seed.binding());
        var dead = dead(f);
        var releasing = SettlementMealReview.review(f.home(), dead.input(f.home(), f.stock(), dead.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        var release = assertInstanceOf(ResourceStockChange.Release.class, releasing.stock().orElseThrow().request());
        assertEquals(f.access(), release.access());
        assertEquals(f.home().people().get(actor).meal(), releasing.people().get(actor).meal(), "retain the meal until its exact stock use is closed");
        assertTrue(SettlementMealReview.review(releasing, dead.input(releasing, f.stock(), dead.authority(), false), LIFE, java.util.Set.of()).isEmpty(), "an unconfirmed release cannot erase the outstanding loan");
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(f.stock().apply(release)));
        var confirmed = SettlementMealReview.review(releasing, dead.input(releasing, stock, dead.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(releasing);
        confirmed = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(confirmed));
        assertTrue(confirmed.stock().isEmpty());
        var finished = SettlementMealReview.review(confirmed, dead.input(confirmed, stock, dead.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(confirmed);
        finished = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(finished));
        assertTrue(finished.people().get(actor).meal().isEmpty());
        assertEquals(f.home().people().get(actor).nutrition(), finished.people().get(actor).nutrition());
        assertEquals(starving.starvation(), finished.people().get(actor).starvation(), "late death/release cannot integrate exposure to notification time");
        assertEquals(f.home().people().get(actor).mealsConsumed(), finished.people().get(actor).mealsConsumed());
        assertEquals(f.stock().resources(), stock.resources(), "death before pickup cannot spend food or create carried cargo");
        assertTrue(stock.access().isEmpty()); assertSame(stock, stock.apply(release));
    }
    @Test void hotMultiLotPortionClosesItsExactPhysicalRemainderAndFeedsOnceAcrossRecovery() {
        var first = new SubjectId("lot:meal-a"); var second = new SubjectId("lot:meal-b");
        var f = fixture(ResidentMeal.Phase.CONSUME, "minecraft:carrot", Map.of(first, 3, second, 8), Map.of(first, 3, second, 6), 100);
        var rules = new FrontierRuleset.ResidentLife(LIFE.dayTicks(), LIFE.workTicks(), LIFE.satietyUnitTicks(), LIFE.eatBelowUnits(), LIFE.mealTargetUnits(),
                new FoodCatalog(Map.of("minecraft:carrot", new FoodCatalog.Food("minecraft:carrot", 100, 64))), LIFE.satietyCapacityUnits(),
                LIFE.metabolismDefaultPermille(), LIFE.metabolismMinPermille(), LIFE.metabolismMaxPermille(), LIFE.metabolismBaselineSpreadPermille(), LIFE.starvation(), LIFE.routines());
        var actor = f.authority().owner().subject();
        var home = SettlementMealReview.review(f.home(), f.input(f.home(), f.stock(), f.authority(), false), rules, Set.of()).orElseThrow().apply(f.home());
        var request = assertInstanceOf(ResourceStockChange.Consume.class, home.stock().orElseThrow().request());
        assertEquals(Map.of(first, 3, second, 6), request.lots());
        assertEquals(List.of(new FungiblePhysicalObservation.Stack(f.binding().address(), "minecraft:carrot", 2)), request.remaining());
        var stock = f.stock().apply(request);
        var good = outcome(request, ResourceStockChange.Outcome.APPLIED);
        var wrong = new ResourceStockChange.Observed(request, good.operation(), good.outcome(),
                List.of(new FungiblePhysicalObservation.Stack(f.binding().address(), "minecraft:carrot", 1)), List.of(), good.nativeTicket(), good.nativeFingerprint());
        var retained = stock; assertThrows(IllegalArgumentException.class, () -> retained.apply(wrong), "a different physical remainder cannot close the debit");
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(good)));
        assertTrue(SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), rules, Set.of()).isEmpty());
        var closed = new ResourceStockChange.Closed(good, new OwnerOperationId(good.operation().producer(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        stock = stock.apply(closed); assertSame(stock, stock.apply(closed));
        home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
        var event = SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), rules, Set.of()).orElseThrow();
        home = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(home);
        assertEquals(900, home.people().get(actor).nutrition().satietyUnits()); assertEquals(1, home.people().get(actor).mealsConsumed());
        assertFalse(stock.resources().lots().containsKey(first)); assertEquals(2, stock.resources().lots().get(second).quantity());
        assertEquals(Map.of(second, 2), stock.resources().accounts().get(f.binding().accountId()).lotQuantities());
        assertTrue(SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), rules, Set.of()).isEmpty());
    }
    private static Fixture dead(Fixture f) {
        var actor = f.authority().owner().subject();
        var at = f.body().body().location(); var bodyId = new ActorBodyId(actor, 1);
        var death = new ActorBodyDied(bodyId, at.body(), at.condition().health(), Optional.empty(),
                f.authority().current().map(ResidentAuthorityState.Grant::execution), "test:meal-death");
        var body = f.body().apply(new ActorBodyOwnerEvent(f.body().body().owner(), UUID.randomUUID(), f.body().sequence(),
                new ActorBodyOwnerEvent.Observed(death)), BOOTSTRAP.bounds());
        var authority = f.authority().died(new ResidentDeathNotice(f.authority().owner(), body.body().owner(), body.sequence(), bodyId));
        return new Fixture(f.home(), ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority)),
                ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(body)), f.stock(), f.access(), f.binding());
    }
    @Test void deathAfterPickupRetainsTheCarriedPortionAndSettlesAPendingDebitBeforeRetiringTheMeal() {
        for (var outcome : List.of(Optional.<ResourceStockChange.Outcome>empty(), Optional.of(ResourceStockChange.Outcome.APPLIED), Optional.of(ResourceStockChange.Outcome.UNUSED))) {
            var f = fixture(ResidentMeal.Phase.CONSUME); var home = f.home(); var stock = f.stock(); var actor = f.authority().owner().subject();
            ResourceStockChange.Consume consume = null;
            if (outcome.isPresent()) {
                home = SettlementMealReview.review(home, f.input(home, stock, f.authority(), false), LIFE, Set.of()).orElseThrow().apply(home);
                consume = assertInstanceOf(ResourceStockChange.Consume.class, home.stock().orElseThrow().request()); stock = stock.apply(consume);
            }
            var dead = dead(new Fixture(home, f.authority(), f.body(), stock, f.access(), f.binding()));
            if (consume != null) {
                assertTrue(SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).isEmpty(),
                        "death does not turn an outstanding native debit into UNUSED or erase its meal");
                var observed = outcome(consume, outcome.orElseThrow()); stock = stock.apply(observed);
                assertTrue(SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).isEmpty(), "outcome still needs exact closure");
                stock = stock.apply(new ResourceStockChange.Closed(observed, new OwnerOperationId(observed.operation().producer(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1)));
            }
            home = SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).orElseThrow().apply(home);
            var release = assertInstanceOf(ResourceStockChange.Release.class, home.stock().orElseThrow().request());
            assertTrue(home.people().get(actor).meal().isPresent());
            assertTrue(SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).isEmpty());
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(release))); var conserved = stock.resources();
            home = SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).orElseThrow().apply(home);
            home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
            home = SettlementMealReview.review(home, dead.input(home, stock, dead.authority(), false), LIFE, Set.of()).orElseThrow().apply(home);
            assertTrue(home.people().get(actor).meal().isEmpty()); assertTrue(home.stock().isEmpty()); assertTrue(stock.access().isEmpty());
            boolean applied = outcome.equals(Optional.of(ResourceStockChange.Outcome.APPLIED));
            assertEquals(applied ? 0 : PORTION, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
            assertEquals(applied ? 1 : 0, home.people().get(actor).mealsConsumed());
            var repeat = new SettlementMealReview.Input(home.revision(), home.people().get(actor), dead.authority(), dead.body(), stock,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
            assertTrue(SettlementMealReview.review(home, repeat, LIFE, Set.of()).isEmpty());
            assertEquals(conserved, stock.resources()); assertSame(stock, stock.apply(release));
            assertEquals(ActorLifeStatus.DEAD, dead.body().body().location().condition().status());
        }
    }
    @Test void disappearingSourceReleasesItsShortLoanWithoutFeedingOrDebitingStock() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
        var cancelled = SettlementMealReview.review(f.home(), f.input(f.home(), f.stock(), f.authority(), true), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        assertEquals(f.home().people().get(actor).nutrition(), cancelled.people().get(actor).nutrition());
        assertEquals(PORTION, f.stock().resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        var release = assertInstanceOf(ResourceStockChange.Release.class, cancelled.stock().orElseThrow().request());
        var released = f.stock().apply(release);
        var ready = SettlementMealReview.review(cancelled, f.input(cancelled, released, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(cancelled);
        assertTrue(ready.stock().isEmpty(), "another meal must be able to borrow while this resident finishes its authority handoff");
        assertEquals(0, ready.people().get(actor).mealsConsumed());
    }
    @Test void failedPickupFreesTheStockLoanButRetainsMovementUntilAnObservedExit() {
        for (boolean unusedPrepared : List.of(false, true)) {
            var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject();
            var original = f.home().people().get(actor); var meal = original.meal().orElseThrow();
            var exit = meal.returnTo().offset(2, 0, 0);
            var retained = new SettlementActivityState.Meal(meal.admission(), meal.activity(), meal.supply(), meal.stage(), meal.phaseAt(), meal.dining(), exit, Optional.empty());
            var home = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, original.withMeal(Optional.of(retained))), f.home().stock());
            var stock = f.stock();
            if (unusedPrepared) {
                var base = f.input(home, stock, f.authority(), false);
                var step = new ActorItemTransferStep(new ActorHotObservation(base.actuation().orElseThrow(), f.body().sequence()),
                        MaterialSourceSelection.select(stock.resources(), retained.supply()), 1);
                var input = new SettlementMealReview.Input(base.expectedRevision(), base.expectedPerson(), base.authority(), base.body(), base.resources(), base.actuation(),
                        base.arrival(), base.coldActor(), base.coldAction(), Optional.empty(), base.offer(), Optional.of(step), false, NOW);
                home = SettlementMealReview.review(home, input, LIFE, java.util.Set.of()).orElseThrow().apply(home);
                var request = (ResourceStockChange.Transfer) home.stock().orElseThrow().request();
                var publisher = new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
                stock = stock.apply(request).apply(new ResourceStockChange.Unattempted(request, publisher));
            }
            var cancelled = SettlementMealReview.review(home, f.input(home, stock, f.authority(), !unusedPrepared), LIFE, java.util.Set.of()).orElseThrow().apply(home);
            var clearing = cancelled.people().get(actor).meal().orElseThrow();
            assertEquals(SettlementActivityState.Stage.CLEARING, clearing.stage());
            assertEquals(exit, clearing.station()); assertTrue(clearing.release().isEmpty());
            var loanRelease = assertInstanceOf(ResourceStockChange.Release.class, cancelled.stock().orElseThrow().request());
            stock = stock.apply(loanRelease);
            var waiting = SettlementMealReview.review(cancelled, f.input(cancelled, stock, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(cancelled);
            waiting = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(waiting));
            assertTrue(waiting.stock().isEmpty());
            assertTrue(SettlementMealReview.review(waiting, f.input(waiting, stock, f.authority(), false), LIFE, java.util.Set.of()).isEmpty(), "remaining at the pantry cannot release movement authority");
            // The historical return can become unreachable. Adopt a prepared
            // nearby exit without claiming arrival or acquiring another meal.
            var alternate = exit.offset(1, 0, 0);
            var at = f.body().body().location().supportingSurface();
            for (var stale : List.of(new SettlementMealReview.DiningUpdate.Clearance(at.offset(1, 0, 0), exit, alternate),
                    new SettlementMealReview.DiningUpdate.Clearance(at, exit.offset(1, 0, 0), alternate))) {
                var old = f.input(waiting, stock, f.authority(), false);
                var invalid = new SettlementMealReview.Input(waiting.revision(), old.expectedPerson(), old.authority(), old.body(), stock,
                        old.actuation(), old.arrival(), old.coldActor(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false,
                        NOW, Optional.empty(), Optional.of(stale));
                assertTrue(SettlementMealReview.review(waiting, invalid, LIFE, java.util.Set.of()).isEmpty(), "stale exit advice cannot replace the current clearing target");
            }
            var old = f.input(waiting, stock, f.authority(), false);
            var repark = new SettlementMealReview.Input(waiting.revision(), old.expectedPerson(), old.authority(), old.body(), stock,
                    old.actuation(), old.arrival(), old.coldActor(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false,
                    NOW, Optional.empty(), Optional.of(new SettlementMealReview.DiningUpdate.Clearance(at, exit, alternate)));
            waiting = SettlementMealReview.review(waiting, repark, LIFE, java.util.Set.of()).orElseThrow().apply(waiting);
            waiting = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(waiting));
            assertEquals(alternate, waiting.people().get(actor).meal().orElseThrow().returnTo());
            assertTrue(waiting.people().get(actor).meal().orElseThrow().release().isEmpty(), "planning an exit is not observed arrival");
            assertEquals(0, waiting.people().get(actor).mealsConsumed());
            exit = alternate;
            var moved = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(),
                    f.body().body().location().withBody(BodyPosition.above(exit)), f.body().body().recovery()), Optional.empty());
            var base = f.input(waiting, stock, f.authority(), false);
            var atExit = new SettlementMealReview.Input(base.expectedRevision(), base.expectedPerson(), base.authority(), moved, base.resources(), base.actuation(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
            assertTrue(SettlementMealReview.review(waiting, atExit, LIFE, java.util.Set.of()).isEmpty(), "canonical support without current native arrival is insufficient");
            var observedExit = new SettlementMealReview.Input(atExit.expectedRevision(), atExit.expectedPerson(), atExit.authority(), moved, stock, atExit.actuation(),
                    Optional.of(new ActorStationArrival(new ActorHotObservation(atExit.actuation().orElseThrow(), moved.sequence()), exit)),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
            var releasing = SettlementMealReview.review(waiting, observedExit, LIFE, java.util.Set.of()).orElseThrow().apply(waiting);
            assertEquals(SettlementActivityState.Stage.RELEASING, releasing.people().get(actor).meal().orElseThrow().stage());
            assertEquals(original.nutrition(), releasing.people().get(actor).nutrition());
            assertEquals(0, releasing.people().get(actor).mealsConsumed());
            assertEquals(PORTION, stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        }
    }
    @Test void anotherResidentsUpdateDoesNotInvalidateAnIndependentMealPreparation() {
        var f = fixture(ResidentMeal.Phase.CONSUME); var actor = f.authority().owner().subject(); var other = HOME.residents().get(1).id();
        var otherPerson = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, LIFE), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty());
        var initial = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, f.home().people().get(actor), other, otherPerson), f.home().stock());
        var prepared = f.input(initial, f.stock(), f.authority(), false);
        var changed = new SettlementActivityState.Changed(0, other, new SettlementActivityState.Person(otherPerson.nutrition().accrueThrough(NOW, LIFE), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty()), initial.stock()).apply(initial);
        var result = SettlementMealReview.review(changed, prepared, LIFE, java.util.Set.of()).orElseThrow().apply(changed);
        assertInstanceOf(ResourceStockChange.Consume.class, result.stock().orElseThrow().request());
        var stalePerson = new SettlementActivityState.Changed(initial.revision(), actor,
                new SettlementActivityState.Person(initial.people().get(actor).nutrition(), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty()), initial.stock()).apply(initial);
        assertTrue(SettlementMealReview.review(stalePerson, prepared, LIFE, java.util.Set.of()).isEmpty(), "the same person's changed activity still invalidates the old proposal");
    }
    @Test void temporarilyUnboundFoodDoesNotKeepTheHomeLoanOrBorrowAgainBeforeRebinding() {
        var f = fixture(ResidentMeal.Phase.CONSUME);
        var unbound = new ResourceStockState(f.stock().owner(), f.stock().revision(), f.stock().resources().releaseBindings(f.binding().accountId(), 1), f.stock().sources(),
                f.stock().controllers(), f.stock().access(), f.stock().accessSequences(), f.stock().operationSequences(), f.stock().pending(), f.stock().closed(), f.stock().unattempted(),
                f.stock().cold(), f.stock().stationUses(), f.stock().nativeEffects(), f.stock().extractions(), f.stock().cargo());
        var freeing = SettlementMealReview.review(f.home(), f.input(f.home(), unbound, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        var release = assertInstanceOf(ResourceStockChange.Release.class, freeing.stock().orElseThrow().request());
        var released = unbound.apply(release);
        var waiting = SettlementMealReview.review(freeing, f.input(freeing, released, f.authority(), false), LIFE, java.util.Set.of()).orElseThrow().apply(freeing);
        assertTrue(waiting.stock().isEmpty());
        assertTrue(SettlementMealReview.review(waiting, f.input(waiting, released, f.authority(), false), LIFE, java.util.Set.of()).isEmpty());
        assertEquals(PORTION, released.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertEquals(0, waiting.people().get(f.authority().owner().subject()).mealsConsumed());
    }
    @Test void revokedExecutionCannotPrepareConsumptionAndReturnsTheBorrow() {
        var f = fixture(ResidentMeal.Phase.CONSUME); var actor = f.authority().owner().subject(); var grant = f.access().activity();
        var release = new ResidentAuthorityChange.Release(f.authority().owner(), new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), grant.execution().generation(), grant.execution());
        var pending = f.authority().opened(release);
        var next = SettlementMealReview.review(f.home(), f.input(f.home(), f.stock(), pending, false), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        assertInstanceOf(ResourceStockChange.Release.class, next.stock().orElseThrow().request());
        assertEquals(f.home().people().get(actor).nutrition(), next.people().get(actor).nutrition());
        assertEquals(PORTION, f.stock().resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }
    private static SettlementMealReview.Input withoutArrival(SettlementMealReview.Input input) {
        return new SettlementMealReview.Input(input.expectedRevision(), input.expectedPerson(), input.authority(), input.body(), input.resources(),
                input.actuation(), Optional.empty(), input.coldActor(), input.coldAction(), Optional.empty(), input.offer(), input.transfer(), input.transferUnavailable(), input.tick());
    }
    @Test void enteringTheSupportCellDoesNotCompleteAHotApproach() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject(); var person = f.home().people().get(actor);
        var meal = person.meal().orElseThrow();
        var approaching = new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, person.withMeal(Optional.of(meal.active(meal.activity().reapproach(), NOW)))), Optional.empty());
        var input = f.input(approaching, f.stock(), f.authority(), false);
        assertTrue(SettlementMealReview.review(approaching, withoutArrival(input), LIFE, java.util.Set.of()).isEmpty());
        var arrived = SettlementMealReview.review(approaching, input, LIFE, java.util.Set.of()).orElseThrow().apply(approaching);
        assertEquals(ResidentMeal.Phase.TAKE, arrived.people().get(actor).meal().orElseThrow().activity().phase());
        assertEquals(meal.activity().executionId(), arrived.people().get(actor).meal().orElseThrow().activity().executionId());
    }
    @Test void displacementBeforeAnInteractionReleasesTheLoanAndRetainsTheSameMeal() {
        for (var phase : List.of(ResidentMeal.Phase.TAKE, ResidentMeal.Phase.CONSUME)) {
            var f = fixture(phase); var actor = f.authority().owner().subject();
            var changed = SettlementMealReview.review(f.home(), withoutArrival(f.input(f.home(), f.stock(), f.authority(), false)), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
            var release = assertInstanceOf(ResourceStockChange.Release.class, changed.stock().orElseThrow().request());
            assertFalse(f.stock().apply(release).access().containsKey(HOUSEHOLD));
            var restored = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(changed));
            var meal = restored.people().get(actor).meal().orElseThrow();
            assertEquals(phase == ResidentMeal.Phase.TAKE ? ResidentMeal.Phase.MOVE : ResidentMeal.Phase.MOVE_TO_DINING, meal.activity().phase());
            assertEquals(f.access().activity().execution(), meal.activity().executionId());
            assertEquals(0, restored.people().get(actor).mealsConsumed());
            assertEquals(PORTION, f.stock().resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        }
    }
    @Test void anUnattemptedPreparedTakeCanReapproachWithoutCancellingOrRepeatingItsMeal() {
        var f = fixture(ResidentMeal.Phase.TAKE); var actor = f.authority().owner().subject(); var base = f.input(f.home(), f.stock(), f.authority(), false);
        var order = f.home().people().get(actor).meal().orElseThrow().supply();
        var step = new ActorItemTransferStep(new ActorHotObservation(base.actuation().orElseThrow(), f.body().sequence()), MaterialSourceSelection.select(f.stock().resources(), order), 1);
        var input = new SettlementMealReview.Input(base.expectedRevision(), base.expectedPerson(), base.authority(), base.body(), base.resources(), base.actuation(),
                base.arrival(), base.coldActor(), base.coldAction(), Optional.empty(), base.offer(), Optional.of(step), false, NOW);
        var prepared = SettlementMealReview.review(f.home(), input, LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        var request = assertInstanceOf(ResourceStockChange.Transfer.class, prepared.stock().orElseThrow().request());
        var publisher = new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var unused = f.stock().apply(request).apply(new ResourceStockChange.Unattempted(request, publisher));
        var retried = SettlementMealReview.review(prepared, withoutArrival(f.input(prepared, unused, f.authority(), false)), LIFE, java.util.Set.of()).orElseThrow().apply(prepared);
        assertEquals(ResidentMeal.Phase.MOVE, retried.people().get(actor).meal().orElseThrow().activity().phase());
        assertEquals(f.access().activity().execution(), retried.people().get(actor).meal().orElseThrow().activity().executionId());
        assertInstanceOf(ResourceStockChange.Release.class, retried.stock().orElseThrow().request());
        assertEquals(PORTION, unused.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }
    @Test void coldConsumptionCreditsNutritionOnlyAfterItsExactDebitAndOnceAfterRecovery() {
        var seed = fixture(ResidentMeal.Phase.CONSUME); var actor = seed.authority().owner().subject();
        var original = seed.home().people().get(actor);
        var starving = new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, NOW - 482, 0),
                new ResidentStarvation(4, 0, 0), original.meal(), 0, Optional.empty());
        var f = new Fixture(new SettlementActivityState(HOUSEHOLD, 0, Map.of(actor, starving), seed.home().stock()),
                seed.authority(), seed.body(), seed.stock(), seed.access(), seed.binding());
        var body = new ActorBodyOwnerState(new ActorBodyState(f.body().body().owner(), f.body().body().location(), FencedRecoveryState.empty()), Optional.empty());
        var witness = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var stock = new ResourceStockState(f.stock().owner(), f.stock().revision(), f.stock().resources().releaseBindings(f.binding().accountId(), 1), f.stock().sources(),
                f.stock().controllers(), f.stock().access(), f.stock().accessSequences(), f.stock().operationSequences(), f.stock().pending(), f.stock().closed(), f.stock().unattempted(),
                f.stock().cold(), f.stock().stationUses(), f.stock().nativeEffects(), f.stock().extractions(), f.stock().cargo());
        var debit = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), f.access(), witness,
                stock.resources().accounts().get(f.binding().accountId()), f.binding().lotQuantities());
        java.util.function.BiFunction<SettlementActivityState, ResourceStockState, SettlementMealReview.Input> input = (state, resources) ->
                new SettlementMealReview.Input(state.revision(), state.people().get(actor), f.authority(), body, resources, Optional.empty(), Optional.empty(),
                        Optional.of(witness), Optional.of(debit), Optional.empty(), Optional.empty(), Optional.empty(), false, NOW);
        var opened = SettlementMealReview.review(f.home(), input.apply(f.home(), stock), LIFE, java.util.Set.of()).orElseThrow().apply(f.home());
        assertEquals(debit, opened.stock().orElseThrow().request()); assertEquals(0, opened.people().get(actor).mealsConsumed());
        assertEquals(starving.starvation(), opened.people().get(actor).starvation(), "COLD debit preparation is not yet a nutrition/health consequence");
        assertTrue(SettlementMealReview.review(opened, input.apply(opened, stock), LIFE, java.util.Set.of()).isEmpty());
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(debit)))));
        var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(opened));
        var fed = SettlementMealReview.review(recovered, input.apply(recovered, stock), LIFE, java.util.Set.of()).orElseThrow().apply(recovered);
        assertEquals(1, fed.people().get(actor).mealsConsumed());
        assertEquals(new ResidentStarvation(6, 2, 0), fed.people().get(actor).starvation(), "confirmed food closes prior exposure; eating does not instantly cure severity"); assertEquals(0, stock.resources().totalQuantity(HOME.id(),
            FoodCatalog.BREAD));
        assertEquals(SettlementActivityState.Stage.CLEARING, fed.people().get(actor).meal().orElseThrow().stage());
        assertTrue(SettlementMealReview.review(fed, input.apply(fed, stock.apply(debit)), LIFE, java.util.Set.of()).isEmpty());
    }

}
