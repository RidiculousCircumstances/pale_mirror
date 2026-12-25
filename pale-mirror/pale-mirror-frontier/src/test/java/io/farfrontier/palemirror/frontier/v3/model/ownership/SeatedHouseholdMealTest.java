package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Owner composition after acquisition: physical observations are inputs, not native acceptance. */
class SeatedHouseholdMealTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:seated-household"), 139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
    private static final Settlement HOME = BOOT.settlements().getFirst();
    private static final FrontierRuleset.ResidentLife LIFE = BOOT.ruleset().residentLife();
    private static final long NOW = 1000;
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static final CanonicalOwnerId HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id());
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME.id());
    private static final Set<SeatPlace> DINING = Set.copyOf(SeatPlace.authored(BOOT, HOME.id(), BuildingDefinition.ZoneUse.DINING));
    private static ActorBodyOwnerState change(ActorBodyOwnerState before, ActorBodyOwnerEvent.Change change) {
        var event = new ActorBodyOwnerEvent(before.body().owner(), UUID.randomUUID(), before.sequence(), change);
        return ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(before.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(event)), BOOT.bounds())));
    }
    private static ResidentAuthorityState complete(ResidentAuthorityState before, ResidentAuthorityChange request) {
        var next = before.opened(request);
        next = next.checkpointed(new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, HOUSE));
        next = next.checkpointed(new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL,
                owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, before.owner().subject())));
        return ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(next.completed()));
    }
    private static final class Room {
        final List<SubjectId> actors = HOME.residents().subList(0, 2).stream().map(Resident::id).toList();
        final Map<SubjectId, ResidentAuthorityState> authorities = new HashMap<>();
        final Map<SubjectId, ActorBodyOwnerState> bodies = new HashMap<>();
        final Map<SubjectId, SurfaceAnchor> exits = new HashMap<>();
        SettlementActivityState home;
        ResourceStockState stock;
        Room() { this(true); }
        Room(boolean secondSelected) {
            var first = DINING.stream().filter(place -> place.id().localId().equals("furnished_14")).findFirst().orElseThrow();
            var second = DINING.stream().filter(place -> place.id().localId().equals("furnished_15")).findFirst().orElseThrow();
            assertEquals(first.approach(), second.approach()); assertNotEquals(first.id(), second.id());
            var kitchen = HOME.structures().stream().filter(building -> building.id().equals(first.id().buildingId())).findFirst().orElseThrow();
            var outside = BuildingSpatialPlan.of(kitchen).publicEntrances().stream().flatMap(entrance -> entrance.exteriorApproach().stream()).distinct().toList();
            assertTrue(outside.size() >= 2);
            var people = new HashMap<SubjectId, SettlementActivityState.Person>();
            var lots = new HashMap<SubjectId, ResourceLot>(); var accounts = new HashMap<SubjectId, CustodyAccount>();
            var bindings = new HashMap<SubjectId, PhysicalStackBinding>();
            var pantry = CommunalDiningPlan.initialFoodStorage(BOOT, HOME.id());
            for (int index = 0; index < actors.size(); index++) {
                var actor = actors.get(index); var seat = index == 0 ? first : second;
                var profile = HumanPopulation.initialProfile(BOOT, HOME.residents().get(index), 0);
                var request = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                        new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                        new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("claim:seated-meal-" + index),
                                ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
                var authority = ResidentAuthorityState.vacant(request.target(), Map.of(HOUSE, Set.of(ActorActivityKind.MEAL)))
                        .withInitialProfile(profile).opened(request).completed(); authorities.put(actor, authority);
                var start = index == 0 ? seat.approach() : outside.get(1); exits.put(actor, outside.get(index));
                var body = new ActorBodyOwnerState(new ActorBodyState(owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                        ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
                body = change(body, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(actor, 1))); var at = body.body().location();
                body = change(body, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(actor, 1), at.body(), at.condition().health(),
                        at.body(), at.condition().health(), Optional.empty(), Optional.empty()))); bodies.put(actor, body);
                var account = new SubjectId("custody:seated-meal-" + index); var lot = new SubjectId("lot:seated-meal-" + index); var quantity = Map.of(lot, 1);
                lots.put(lot, new ResourceLot(lot, HOME.id(), FoodCatalog.BREAD, 1, "finite acquired portion", List.of()));
                accounts.put(account, new CustodyAccount(account, new ResourceCustody.Actor(actor), quantity, Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
                var binding = new PhysicalStackBinding(new SubjectId("binding:seated-meal-" + index), account,
                        new PhysicalStackAddress.ActorPocket(actor, ActorBodyId.entityId(BOOT.worldId(), actor), 0), 1, FoodCatalog.BREAD, quantity, Map.of());
                bindings.put(binding.id(), binding);
                var portion = new FoodPortion(FoodCatalog.BREAD, LIFE.foods().require(FoodCatalog.BREAD).nutritionPerItem(), quantity);
                var meal = new ResidentMeal(actor, HOME.id(), new ResidentFoodSource.Storage(HOME.id(), pantry, ReferenceContainerCustody.scopeId(pantry)), start,
                        new MealDestination.Pending(), account, portion, request.activity().owner(), Optional.empty(), ResidentMeal.Phase.CLEAR_ACCESS,
                        NOW, Optional.empty(), Optional.empty(), Optional.empty(), request.successor());
                var supply = new ActorContainerItemOrder(request.activity().owner(), actor, ActorContainerItemOrder.Direction.TAKE,
                        new ActorContainerItemOrder.Portion.Fungible(ReferenceContainerCustody.scopeId(pantry), new ResourceCustody.Container(pantry), account,
                                new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, quantity),
                        new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(pantry), start, new ActorItemSlot.Pocket(0), FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1);
                var job = new SettlementActivityState.Meal(request, meal, supply, SettlementActivityState.Stage.ACTIVE, NOW, start, outside.get(index), Optional.empty());
                if (index == 0 || secondSelected) job = job.chooseDining(seat, NOW);
                people.put(actor, new SettlementActivityState.Person(new ResidentNutrition(ResidentNutritionStatus.HUNGRY, LIFE.eatBelowUnits() / 2, NOW, 0),
                        ResidentStarvation.NONE, Optional.of(job), 0, Optional.empty()));
            }
            home = new SettlementActivityState(HOUSE, 0, people, Optional.empty()).requireDiningSeats(DINING);
            stock = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, bindings),
                    Map.of(HOUSE, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, pantry))));
        }
        SettlementActivityState.Meal meal(SubjectId actor) { return home.people().get(actor).meal().orElseThrow(); }
        void observe(SubjectId actor, SurfaceAnchor point) {
            var before = bodies.get(actor); var at = before.body().location();
            bodies.put(actor, change(before, new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(new ActorBodyId(actor, 1), ActorBodyInspected.Source.INDEXED_LIVING,
                    at.body(), at.condition().health(), point.standingBody(), at.condition().health(), authorities.get(actor).current().map(ResidentAuthorityState.Grant::execution), Optional.empty(), Optional.empty()))));
        }
        ActorHotObservation proof(SubjectId actor) { return new ActorHotObservation(new ActorActuationId(new ActorBodyId(actor, 1), meal(actor).activity().executionId()), bodies.get(actor).sequence()); }
        ResidentSeatProgress stable(SubjectId actor) { var use = meal(actor).seat().orElseThrow(); return new ResidentSeatProgress(use, use, Optional.of(proof(actor)), ResidentSeatProgress.Pose.SEATED); }
        SettlementMealReview.Input input(SubjectId actor, long tick, Optional<ResidentSeatProgress> seat) {
            var authority = authorities.get(actor); var body = bodies.get(actor); var hot = authority.permitsActuation(meal(actor).activity().executionId()) ? Optional.of(proof(actor).actuation()) : Optional.<ActorActuationId>empty();
            var arrival = hot.map(actuation -> new ActorStationArrival(new ActorHotObservation(actuation, body.sequence()), body.body().location().supportingSurface()));
            return new SettlementMealReview.Input(home.revision(), home.people().get(actor), authority, body, stock, hot, arrival, Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), false, tick, Optional.empty(), Optional.empty(), seat);
        }
        void step(SubjectId actor, long tick, Optional<ResidentSeatProgress> seat) {
            var event = SettlementMealReview.review(home, input(actor, tick, seat), LIFE, DINING).orElseThrow();
            home = SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(home);
            assertEquals(home, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home)).requireDiningSeats(DINING));
        }
        void enter(SubjectId actor, long tick) {
            var use = meal(actor).seat().orElseThrow(); observe(actor, use.place().approach());
            var pending = use.prepared(proof(actor).actuation(), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
            step(actor, tick, Optional.of(new ResidentSeatProgress(use, pending, Optional.of(proof(actor)), ResidentSeatProgress.Pose.STANDING)));
            observe(actor, use.place().contact());
            step(actor, tick + 1, Optional.of(new ResidentSeatProgress(pending, pending.changed(SeatUse.Action.ENTER, true, tick + 1), Optional.of(proof(actor)), ResidentSeatProgress.Pose.SEATED)));
            assertEquals(ResidentMeal.Phase.CONSUME, meal(actor).activity().phase()); assertEquals(tick + 1, meal(actor).phaseAt());
        }
        ResourceStockChange.Consume prepareFood(SubjectId actor, long tick) {
            step(actor, tick, Optional.of(stable(actor))); stock = stock.apply(home.stock().orElseThrow().request());
            step(actor, tick, Optional.of(stable(actor))); var request = assertInstanceOf(ResourceStockChange.Consume.class, home.stock().orElseThrow().request());
            stock = stock.apply(request); return request;
        }
        ResourceStockChange.Observed close(ResourceStockChange.Consume request, ResourceStockChange.Outcome result) {
            var publisher = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.actuation().body().actorId());
            var outcome = new ResourceStockChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, 1), result,
                    result == ResourceStockChange.Outcome.APPLIED ? request.remaining() : List.of(), List.of(), UUID.randomUUID(), "a".repeat(64));
            stock = stock.apply(outcome).apply(new ResourceStockChange.Closed(outcome, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_CLOSED, 1)));
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock)); return outcome;
        }
        void releaseStock(SubjectId actor, long tick) { stock = stock.apply(home.stock().orElseThrow().request()); step(actor, tick, Optional.of(stable(actor))); }
        void exit(SubjectId actor, long tick) {
            var use = meal(actor).seat().orElseThrow(); var pending = use.prepared(proof(actor).actuation(), SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL);
            step(actor, tick, Optional.of(new ResidentSeatProgress(use, pending, Optional.of(proof(actor)), ResidentSeatProgress.Pose.SEATED)));
            observe(actor, use.place().egress());
            step(actor, tick + 1, Optional.of(new ResidentSeatProgress(pending, pending.changed(SeatUse.Action.EXIT, true, tick + 1), Optional.of(proof(actor)), ResidentSeatProgress.Pose.STANDING)));
            assertTrue(SettlementMealReview.seatAction(meal(actor), authorities.get(actor), false).isEmpty(), "settled EXIT cannot prepare another physical exit");
            observe(actor, exits.get(actor)); step(actor, tick + 2, Optional.empty());
            var release = meal(actor).release().orElseThrow(); authorities.put(actor, complete(authorities.get(actor), release));
            step(actor, tick + 3, Optional.empty()); assertTrue(home.people().get(actor).meal().isEmpty());
        }
    }
    @Test void twoAcquiredPortionsUseDistinctChairsAtOneApproachAndEachCompletesOnceAcrossRecovery() {
        var room = new Room(); var first = room.actors.getFirst(); var second = room.actors.get(1);
        var secondBefore = room.home.people().get(second); room.enter(first, NOW + 1);
        assertEquals(secondBefore, room.home.people().get(second), "first seating must not steal the other exact chair or acquired portion");
        assertTrue(SettlementMealReview.review(room.home, room.input(first, NOW + 2, Optional.of(room.stable(first))), LIFE, DINING).isEmpty());
        long ate = NOW + 2 + LIFE.routines().eatingTicks(); var request = room.prepareFood(first, ate); var applied = room.close(request, ResourceStockChange.Outcome.APPLIED);
        room.step(first, ate, Optional.of(room.stable(first))); assertEquals(1, room.home.people().get(first).mealsConsumed());
        assertSame(room.stock, room.stock.apply(applied), "replayed native outcome cannot debit the acquired portion again");
        assertEquals(1, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        var use = room.meal(first).seat().orElseThrow(); var exit = use.prepared(room.proof(first).actuation(), SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL);
        assertTrue(SettlementMealReview.review(room.home, room.input(first, ate, Optional.of(new ResidentSeatProgress(use, exit,
                Optional.of(room.proof(first)), ResidentSeatProgress.Pose.SEATED))), LIFE, DINING).isEmpty(), "loan release precedes a new native EXIT");
        room.releaseStock(first, ate); room.exit(first, ate + 1);
        assertEquals(secondBefore, room.home.people().get(second)); room.enter(second, ate + 5);
        long secondAte = ate + 6 + LIFE.routines().eatingTicks(); room.close(room.prepareFood(second, secondAte), ResourceStockChange.Outcome.APPLIED);
        room.step(second, secondAte, Optional.of(room.stable(second))); room.releaseStock(second, secondAte); room.exit(second, secondAte + 1);
        assertEquals(0, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        room.home.people().values().forEach(person -> { assertEquals(1, person.mealsConsumed()); assertTrue(person.meal().isEmpty()); });
    }
    @Test void displacementCannotDiscardAConsumptionReceiptOrGrantSeatingTimeAndAnotherDebit() {
        for (var result : List.of(ResourceStockChange.Outcome.APPLIED, ResourceStockChange.Outcome.UNUSED)) {
            var room = new Room(); var actor = room.actors.getFirst(); room.enter(actor, NOW + 1); long ate = NOW + 2 + LIFE.routines().eatingTicks();
            var request = room.prepareFood(actor, ate); var use = room.meal(actor).seat().orElseThrow(); var claim = room.meal(actor).activity().claimId();
            room.observe(actor, room.exits.get(actor));
            var dismounted = new ResidentSeatProgress(use, use.changed(SeatUse.Action.EXIT, true, ate), Optional.of(room.proof(actor)), ResidentSeatProgress.Pose.STANDING);
            room.step(actor, ate, Optional.of(dismounted));
            assertEquals(request, room.home.stock().orElseThrow().request()); assertEquals(ResidentMeal.Phase.CONSUME, room.meal(actor).activity().phase());
            assertEquals(0, room.home.people().get(actor).mealsConsumed());
            room.close(request, result); room.step(actor, ate, Optional.empty());
            assertEquals(result == ResourceStockChange.Outcome.APPLIED ? 1 : 0, room.home.people().get(actor).mealsConsumed());
            assertEquals(result == ResourceStockChange.Outcome.APPLIED ? 1 : 2, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
            var oldRevision = room.meal(actor).routeRevision();
            room.stock = room.stock.apply(room.home.stock().orElseThrow().request()); room.step(actor, ate, Optional.empty());
            if (result == ResourceStockChange.Outcome.UNUSED) {
                room.step(actor, ate + 1, Optional.empty());
                assertTrue(room.meal(actor).seat().isEmpty()); assertEquals(claim, room.meal(actor).activity().claimId());
                assertTrue(room.meal(actor).routeRevision() > oldRevision); assertEquals(ResidentMeal.Phase.CLEAR_ACCESS, room.meal(actor).activity().phase());
            }
        }
    }
    @Test void exactSeatCollisionPreservesBothPortionsAndForeignPurposeIsRejectedBeforePublication() {
        var room = new Room(false); var first = room.actors.getFirst(); var second = room.actors.get(1);
        var reserved = room.home.people().get(first); var place = room.meal(first).seat().orElseThrow().place();
        var building = HOME.structures().stream().filter(value -> value.id().equals(place.id().buildingId())).findFirst().orElseThrow();
        var area = new MealDestination.DiningArea(building.id(), building.definition().seats().get(place.id().localId()).zoneId());
        var point = room.bodies.get(second).body().location().supportingSurface();
        var base = room.input(second, NOW, Optional.empty());
        var collision = new SettlementMealReview.Input(base.expectedRevision(), base.expectedPerson(), base.authority(), base.body(), base.resources(), base.actuation(), base.arrival(),
                base.coldActor(), base.coldAction(), base.sourceAction(), base.offer(), base.transfer(), false, NOW, Optional.of(point),
                Optional.of(new SettlementMealReview.DiningUpdate.Choice(area, place.approach(), point, Optional.of(place))));
        var fallback = SettlementMealReview.review(room.home, collision, LIFE, DINING).orElseThrow().apply(room.home);
        assertEquals(reserved, fallback.people().get(first)); assertTrue(fallback.people().get(second).meal().orElseThrow().seat().isEmpty());
        assertEquals(new MealDestination.Here(point), fallback.people().get(second).meal().orElseThrow().activity().destination());
        assertEquals(room.meal(second).activity().portion(), fallback.people().get(second).meal().orElseThrow().activity().portion());
        assertEquals(2, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        var rest = SeatPlace.authored(BOOT, HOME.id(), BuildingDefinition.ZoneUse.REST).stream()
                .filter(value -> value.id().buildingId().equals(building.id())).findFirst().orElseThrow();
        var foreign = new SettlementMealReview.Input(base.expectedRevision(), base.expectedPerson(), base.authority(), base.body(), base.resources(), base.actuation(), base.arrival(),
                base.coldActor(), base.coldAction(), base.sourceAction(), base.offer(), base.transfer(), false, NOW, Optional.of(point),
                Optional.of(new SettlementMealReview.DiningUpdate.Choice(area, rest.approach(), point, Optional.of(rest))));
        assertTrue(SettlementMealReview.review(room.home, foreign, LIFE, DINING).isEmpty());
        var old = SettlementActivityCodec.snapshot(room.home); old[0] = 12;
        assertThrows(java.io.UncheckedIOException.class, () -> SettlementActivityCodec.snapshot(old));
    }
    @Test void savedBodyExitRetainsTheExactMealSeatUntilHouseholdAcknowledgementAndNeverDebitsFood() {
        var room = new Room(); var actor = room.actors.getFirst(); room.enter(actor, NOW + 1);
        var meal = room.meal(actor); var use = meal.seat().orElseThrow(); var body = room.bodies.get(actor); var at = body.body().location();
        body = change(body, new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(new ActorBodyId(actor, 1), at.body(), at.condition().health(),
                at.body(), at.condition().health(), Optional.of(meal.activity().executionId()), Optional.empty(), Optional.empty())));
        var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        var grant = room.authorities.get(actor).current().orElseThrow();
        body = change(body, new ActorBodyOwnerEvent.SeatExited(new ActorSeatExit(grant, use, vacancy, use.place().contact(), use.place().egress())));
        room.home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(room.home));
        assertEquals(use, room.meal(actor).seat().orElseThrow(), "body completion cannot silently free another owner's reservation");
        var progress = new ResidentSeatProgress(use, use.changed(SeatUse.Action.EXIT, true, NOW + 3), Optional.empty(), ResidentSeatProgress.Pose.UNKNOWN);
        var input = new SettlementMealReview.Input(room.home.revision(), room.home.people().get(actor), room.authorities.get(actor), body, room.stock,
                Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body, vacancy)), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, NOW + 3, Optional.empty(), Optional.empty(), Optional.of(progress));
        var changed = SettlementMealReview.review(room.home, input, LIFE, DINING).orElseThrow(); var after = changed.apply(room.home);
        assertEquals(SeatUse.Phase.RESERVED, after.people().get(actor).meal().orElseThrow().seat().orElseThrow().phase());
        assertEquals(meal.activity().portion(), after.people().get(actor).meal().orElseThrow().activity().portion());
        assertEquals(0, after.people().get(actor).mealsConsumed()); assertEquals(2, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
        assertTrue(SettlementMealReview.review(after, input, LIFE, DINING).isEmpty());
        assertEquals(after, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(after)));
    }

    @Test void abandonedEntryReturnsItsPortionToDiningSelectionInsteadOfAutomaticallyReenteringTheOldChair() {
        var room = new Room(); var actor = room.actors.getFirst(); var other = room.actors.get(1);
        var peer = room.home.people().get(other); var original = room.meal(actor); var use = original.seat().orElseThrow();
        var pending = use.prepared(room.proof(actor).actuation(), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        room.step(actor, NOW, Optional.of(new ResidentSeatProgress(use, pending, Optional.of(room.proof(actor)), ResidentSeatProgress.Pose.STANDING)));
        room.home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(room.home));
        room.step(actor, NOW + 1, Optional.of(new ResidentSeatProgress(pending, pending.changed(SeatUse.Action.ENTER, false, NOW + 1),
                Optional.of(room.proof(actor)), ResidentSeatProgress.Pose.STANDING)));
        var changed = room.meal(actor);
        assertTrue(changed.seat().isEmpty()); assertEquals(ResidentMeal.Phase.CLEAR_ACCESS, changed.activity().phase());
        assertEquals(new MealDestination.Pending(), changed.activity().destination());
        assertEquals(original.activity().portion(), changed.activity().portion()); assertEquals(original.activity().claimId(), changed.activity().claimId());
        assertTrue(changed.routeRevision() > original.routeRevision());
        assertTrue(SettlementMealReview.seatAction(changed, room.authorities.get(actor), false).isEmpty());
        assertEquals(peer, room.home.people().get(other)); assertEquals(0, room.home.people().get(actor).mealsConsumed());
        assertEquals(2, room.stock.resources().totalQuantity(HOME.id(), FoodCatalog.BREAD));
    }

}
