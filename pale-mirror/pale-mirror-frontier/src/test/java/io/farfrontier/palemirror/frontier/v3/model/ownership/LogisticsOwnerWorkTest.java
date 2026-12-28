package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual shared COLD custody reducers plus counterexamples at admission and
 * receiving boundaries. These tests make no claim about native game effects. */
class LogisticsOwnerWorkTest {
    @Test void carriedEquipmentWaitsForARealReplacementReceiverWithoutRepeatingPlacement() {
        var job = job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, new SubjectId("delivery:carried-hoe"));
        var pickup = new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM);
        var full = new ShipmentEndpoint.Storage(HOME, RECEIVER, TO, Optional.empty(), TO);
        var id = new SubjectId("item:carried-hoe");
        var item = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, id),
                new ExactItemStack(id, HOME, "minecraft:wooden_hoe", 1, new InventoryCustody.ContainerSlot(SOURCE, 0), new ItemCondition(59, 0)),
                Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)));
        var claim = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item.item(), job.admission(), pickup);
        item = item.apply(claim);
        var atSource = input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var source = new ResourceStockSource(STOCK, SOURCE, 1, ResourceStockSource.Phase.DETACHED, List.of(), ContainerExactImage.empty(STOCK, SOURCE), Optional.empty(), 0, Optional.empty());
        var exact = new ContainerExactImage(STOCK, SOURCE, Map.of(0, new ContainerExactImage.Entry(item.owner(), item.item())));
        var capacity = new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME), source, ContainerCompartmentLayout.stock(27), Set.of(0));
        var use = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, 2), ACTOR, item.item(), ActorContainerItemOrder.Direction.TAKE, 0, capacity, exact, pickup);
        var take = new ColdEquipmentUse.Prepared(item.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER, 2), item.revision(), claim.operation(), job.grant(), atSource.body(),
            atSource.coldActor().orElseThrow().vacancy(), use);
        item = item.apply(take).apply(new ColdEquipmentUse.Applied(take, new ContainerColdLease(use, 1))).apply(new ColdEquipmentUse.Closed(take, true));
        var cargo = new LogisticsJob.Equipment(item.owner(), pickup, full, Optional.of(claim), Optional.empty());
        job = job.cargo(cargo, LogisticsJob.Phase.TO_DESTINATION);
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        var atFull = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var waiting = withEquipment(atFull, item, true);
        assertEquals(new LogisticsReview.Dependency.Preparation(LogisticsReview.WaitReason.EQUIPMENT_RECEIVER),
                LogisticsReview.review(state, waiting).dependency().orElseThrow());
        assertEquals(state, review(state, waiting), "arrival at the old receiver cannot reopen PLACE while its replacement is unresolved");
        state = LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(state));
        assertEquals(state, review(state, waiting), "recovered waiting retains the same cargo and continuation");
        var placing = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job.advance(LogisticsJob.Phase.PLACE)), Optional.empty(), 1);
        assertEquals(placing, review(placing, waiting));
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, review(placing, withEquipment(atSource, item, true)).jobs().get(ACTOR).phase(), "interruption displacement must still restore the approach");
        var replacement = new LogisticsJob.Equipment(item.owner(), pickup, pickup, Optional.of(claim), Optional.empty());
        var offered = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(replacement), false);
        state = review(state, withEquipment(offered, item, true));
        assertEquals(pickup, ((LogisticsJob.Equipment) state.jobs().get(ACTOR).cargo()).receiving());
        assertEquals(new InventoryCustody.Actor(ACTOR), item.item().custody(), "receiver selection cannot deposit or duplicate the carried tool");
        state = review(state, withEquipment(atSource, item, false));
        assertEquals(LogisticsJob.Phase.PLACE, state.jobs().get(ACTOR).phase(), "the adopted ready receiver resumes the ordinary placement protocol");
    }
    private static LogisticsReview.Input withEquipment(LogisticsReview.Input input, ExactEquipmentState item, boolean pending) {
        return new LogisticsReview.Input(input.authority(), input.body(), input.resources(), input.economy(), input.actuation(), input.arrival(), input.coldActor(),
                input.coldAction(), input.sourceAction(), input.transfer(), input.rejectedStock(), input.offer(), input.rerouting(), Optional.of(item), input.equipmentAction(),
                input.equipmentRejected(), input.publicClearance(), input.unavailable(), input.materialNeed(), input.tick(), pending ? LogisticsReview.Receiving.EQUIPMENT_RECEIVER : LogisticsReview.Receiving.READY);
    }
    @Test void aWarehouseStagingRequestAcceptsPartialManifestsAndCountsTheirActualDestination() {
        var request = new SubjectId("delivery:loading-stock");
        var first = job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, request);
        var from = new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM);
        var to = new ShipmentEndpoint.Storage(HOME, RECEIVER, TO, Optional.empty(), TO);
        var need = new CargoDeliveryNeed(first.requester(), request, new CargoDeliveryNeed.Relocate(from, to),
                new CargoDeliveryNeed.Material("minecraft:iron_ingot", 4));
        assertTrue(need.acceptsPart(first));
        assertEquals(2, ((CargoDeliveryNeed.Material) need.remainingAfter(List.of(first)).orElseThrow().payload()).quantity());
        var second = job(OTHER, LogisticsJob.Phase.TO_DESTINATION, new SubjectId("delivery:another-output"));
        assertTrue(need.remainingAfter(List.of(first, second)).isEmpty());
    }
    @Test void aColdPrefixMustBeCheckpointedByTheBodyOwnerBeforePublicClearanceReleasesTheCourier() {
        var courier = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:cold-clearance"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var at = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var route = List.of(TO, SurfaceAnchor.at(2, 72, 0), SurfaceAnchor.at(1, 71, 0), FROM);
        var order = new MovementOrder(courier.id(), ACTOR, courier.phase().tag(), 1,
                List.of(FROM), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var travel = new ActorBodyTravel(courier.grant(), new TimedKnownRoute(order, route, 1, 10,
                courier.grant().execution().generation()), at.coldActor().orElseThrow().vacancy());
        var started = at.body().apply(new ActorBodyOwnerEvent(at.body().body().owner(), new UUID(0, 1), at.body().sequence(), new ActorBodyOwnerEvent.TravelStarted(travel)), BOOT.bounds());
        var moving = new LogisticsReview.Input(at.authority(), started, at.resources(), at.economy(), Optional.empty(), Optional.empty(), Optional.empty(),
                at.coldAction(), Optional.empty(), at.transfer(), at.rejectedStock(), at.offer(), at.rerouting(), at.equipment(), at.equipmentAction(), at.equipmentRejected(), Optional.of(route.get(1)), false, Optional.empty(), 11,
                    LogisticsReview.Receiving.READY);
        assertEquals(state, review(state, moving), "a due route index alone is not an observed body position");
        var checkpointed = started.apply(new ActorBodyOwnerEvent(started.body().owner(), new UUID(0, 2), started.sequence(), new ActorBodyOwnerEvent.TravelCheckpointed(travel, 11, 1)), BOOT.bounds());
        var stopped = new LogisticsReview.Input(at.authority(), checkpointed, at.resources(), at.economy(), Optional.empty(), Optional.empty(),
                Optional.of(new ResourceStockColdChange.Actor(checkpointed, travel.vacancy())), at.coldAction(), Optional.empty(), at.transfer(), at.rejectedStock(), at.offer(), at.rerouting(),
                at.equipment(), at.equipmentAction(), at.equipmentRejected(), Optional.of(route.get(1)), false, Optional.empty(), 11, LogisticsReview.Receiving.READY);
        assertFalse(order.arrivedAt(checkpointed.body().location().supportingSurface()), "the old home leg has not been awarded arrival");
        assertTrue(review(state, stopped).jobs().get(ACTOR).release().isPresent());
    }
    @Test void confirmedPublicExitReleasesLocalCourierBeforeTheHistoricalReturnButAnUnobservedPointCannot() {
        var courier = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:clearance"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var exit = SurfaceAnchor.at(1, 70, 0);
        var at = input(ACTOR, authority(ACTOR, true), stock(), exit, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        assertEquals(state, review(state, at), "an ordinary intermediate position without clearance classification does not complete the job");
        assertEquals(state, review(state, withClearance(at, Optional.of(TO))), "a candidate public point is not an observed arrival");
        var released = review(state, withClearance(at, Optional.of(exit))).jobs().get(ACTOR);
        assertTrue(released.release().isPresent());
        assertEquals(courier.returnTo(), released.returnTo(), "keep the admitted path context; no relocation to the old origin is fabricated");
        assertEquals(courier.grant().execution(), released.release().orElseThrow().execution());
    }
    @Test void hotPublicExitNeedsTheCurrentBodyWitnessAndCannotSkipAnOutstandingStockLoan() {
        var courier = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:hot-clearance"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var at = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var id = new ActorBodyId(ACTOR, 1); var body = new ActorBodyOwnerState(at.body().body().prepare(id).running(id), Optional.empty());
        var actuation = new ActorActuationId(id, courier.grant().execution());
        var witness = new ActorStationArrival(new ActorHotObservation(actuation, body.sequence()), TO);
        var current = new LogisticsReview.Input(at.authority(), body, at.resources(), at.economy(), Optional.of(actuation), Optional.of(witness), Optional.empty(),
                at.coldAction(), Optional.empty(), at.transfer(), at.rejectedStock(), at.offer(), at.rerouting(), at.equipment(), at.equipmentAction(), at.equipmentRejected(), Optional.of(TO), at.unavailable(), Optional.empty(),
                    at.tick(), LogisticsReview.Receiving.READY);
        assertTrue(review(state, current).jobs().get(ACTOR).release().isPresent());
        var stale = new ActorStationArrival(new ActorHotObservation(actuation, body.sequence() + 1), TO);
        var wrong = new LogisticsReview.Input(at.authority(), body, at.resources(), at.economy(), Optional.of(actuation), Optional.of(stale), Optional.empty(),
                at.coldAction(), Optional.empty(), at.transfer(), at.rejectedStock(), at.offer(), at.rerouting(), at.equipment(), at.equipmentAction(), at.equipmentRejected(), Optional.of(TO), at.unavailable(), Optional.empty(),
                    at.tick(), LogisticsReview.Receiving.READY);
        assertEquals(state, review(state, wrong));
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, courier.grant());
        var outstanding = state.changed(courier, Optional.of(access));
        assertTrue(review(outstanding, current).jobs().get(ACTOR).release().isEmpty(), "cargo authority must settle before body handoff");
    }
    @Test void completedCargoReleasesTheGrantWhenTheNativeBodyIsAbsent() {
        var courier = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:absent-courier"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var at = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        assertEquals(state, review(state, at));
        var absent = new LogisticsReview.Input(at.authority(), at.body(), at.resources(), at.economy(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty(), at.tick(), LogisticsReview.Receiving.READY, Optional.empty(), true);
        assertEquals(courier.grant().execution(), review(state, absent).jobs().get(ACTOR).release().orElseThrow().execution());
    }
    @Test void aCourierCanRetargetItsExitWhileAnotherCourierBorrowsStock() {
        var courier = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:completed"));
        var other = job(OTHER, LogisticsJob.Phase.TAKE, new SubjectId("delivery:next"));
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, other.grant());
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier, OTHER, other), Optional.of(access), 1);
        var at = input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var exit = new SurfaceAnchor(TO.support().offset(1, 0, 0));
        var plan = new LogisticsReview.Clearance(TO, courier.returnTo(), exit);
        var retarget = new LogisticsReview.Input(at.authority(), at.body(), at.resources(), at.economy(), at.actuation(), at.arrival(), at.coldActor(),
                at.coldAction(), at.sourceAction(), at.transfer(), at.rejectedStock(), at.offer(), at.rerouting(), at.equipment(),
                at.equipmentAction(), at.equipmentRejected(), at.publicClearance(), false, at.materialNeed(), at.tick(), LogisticsReview.Receiving.READY, Optional.of(plan));
        var departing = review(state, retarget);
        assertEquals(exit, departing.jobs().get(ACTOR).target());
        assertTrue(departing.jobs().get(ACTOR).release().isEmpty());
        assertEquals(departing, review(departing, retarget));
        var stopped = input(ACTOR, authority(ACTOR, true), stock(), exit, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var released = review(departing, withClearance(stopped, Optional.of(exit)));
        assertTrue(released.jobs().get(ACTOR).release().isPresent());
        assertEquals(Optional.of(access), released.stock());
    }
    @Test void pickupWaitDoesNotBorrowStockAndAnUnreachableReceiverLeavesTheSourceIntact() {
        var courier = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:receiver-recheck"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var source = stock();
        var here = input(ACTOR, authority(ACTOR, true), source, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        assertTrue(review(state, here).stock().isPresent(), "the resident is at the real pickup and can otherwise borrow stock");
        var waiting = new LogisticsReview.Input(here.authority(), here.body(), source, here.economy(), here.actuation(), here.arrival(), here.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty(), here.tick(), LogisticsReview.Receiving.APPROACH);
        assertEquals(new LogisticsReview.Dependency.Preparation(LogisticsReview.WaitReason.RECEIVING_APPROACH),
                LogisticsReview.review(state, waiting).dependency().orElseThrow());
        assertEquals(state, review(state, waiting), "route wait must not hold the shared stock slot");
        var sourcePending = new LogisticsReview.Input(here.authority(), here.body(), source, here.economy(), here.actuation(), here.arrival(), here.coldActor(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty(), here.tick(), LogisticsReview.Receiving.SOURCE_PUBLICATION);
        assertEquals(new LogisticsReview.Dependency.Publication(source.owner(), LogisticsReview.WaitReason.RECEIVING_SOURCE_PUBLICATION),
                LogisticsReview.review(state, sourcePending).dependency().orElseThrow(), "missing source publication must not become a calculation wait");
        assertEquals(state, review(state, sourcePending));
        var unavailable = input(ACTOR, authority(ACTOR, true), source, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true);
        var retired = review(state, unavailable);
        assertEquals(LogisticsJob.Phase.CLEARING, retired.jobs().get(ACTOR).phase());
        assertTrue(retired.stock().isEmpty());
        assertTrue(source.resources().accounts().values().stream().allMatch(account -> account.custody() instanceof ResourceCustody.Container));

        var approaching = state.changed(courier.advance(LogisticsJob.Phase.TO_SOURCE), Optional.empty());
        var interrupted = review(approaching, input(ACTOR, authority(ACTOR, true), source, TO, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), true));
        assertEquals(LogisticsJob.Phase.CLEARING, interrupted.jobs().get(ACTOR).phase());
        assertEquals(TO, interrupted.jobs().get(ACTOR).target(), "return the approach to the body owner at its observed position");
        assertTrue(interrupted.stock().isEmpty());
    }
    private static LogisticsReview.Input waitingForReceiver(LogisticsReview.Input input) {
        return new LogisticsReview.Input(input.authority(), input.body(), input.resources(), input.economy(), input.actuation(), input.arrival(), input.coldActor(),
                input.coldAction(), input.sourceAction(), input.transfer(), input.rejectedStock(), input.offer(), input.rerouting(), input.equipment(), input.equipmentAction(),
                input.equipmentRejected(), input.publicClearance(), input.unavailable(), input.materialNeed(), input.tick(), LogisticsReview.Receiving.APPROACH, input.clearance(), input.nativeBodyAbsent());
    }
    @Test void consumedPickupCannotKeepAnUnstartedCourierWaitingForItsReceiver() {
        var courier = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:consumed-while-receiver-pending"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var original = stock();
        var consumed = ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), original.controllers(), original.sources());
        var input = waitingForReceiver(input(ACTOR, authority(ACTOR, true), consumed, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        var result = review(state, input);
        assertEquals(LogisticsJob.Phase.CLEARING, result.jobs().get(ACTOR).phase());
        assertTrue(result.stock().isEmpty(), "no source loan for vanished merchandise");
        assertTrue(consumed.resources().lots().isEmpty(), "retirement must not recreate the old manifest");
    }
    @Test void aDisplacedPickupCanReapproachWhileTheReceiverIsStillBeingPrepared() {
        var courier = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:displaced-pickup"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var trip = ((LogisticsJob.Materials) courier.cargo()).trip();
        var replacedPickup = new LogisticsJob.Materials(trip.withTake(trip.take().withStation(new SurfaceAnchor(FROM.support().offset(1, 0, 0)))));
        var input = waitingForReceiver(input(ACTOR, authority(ACTOR, true), stock(), TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(replacedPickup), false));
        var result = review(state, input);
        assertEquals(LogisticsJob.Phase.TO_SOURCE, result.jobs().get(ACTOR).phase());
        assertEquals(FROM, result.jobs().get(ACTOR).target());
        assertTrue(result.stock().isEmpty());
    }
    @Test void aDisplacedDeliveryKeepsItsActualCargoAndReapproachesBeforeWaitingForCapacity() {
        var courier = job(ACTOR, LogisticsJob.Phase.PLACE, new SubjectId("delivery:displaced-delivery"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var original = stock(); var trip = ((LogisticsJob.Materials) courier.cargo()).trip();
        var portion = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var warehouse = original.resources().accounts().values().iterator().next();
        var carried = new CustodyAccount(portion.sourceAccountId(), portion.sourceCustody(), portion.lotQuantities(), Map.of(), Optional.of(trip.place().actorSlot()));
        var ledger = new FungibleResourceLedger(original.resources().lots(), Map.of(), Map.of(
                warehouse.id(), new CustodyAccount(warehouse.id(), warehouse.custody(), Map.of(LOT, 2), Map.of()), carried.id(), carried), Map.of());
        var resources = ResourceStockState.fresh(STOCK, ledger, original.controllers(), original.sources());
        var input = waitingForReceiver(input(ACTOR, authority(ACTOR, true), resources, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        var result = review(state, input);
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, result.jobs().get(ACTOR).phase());
        assertEquals(courier.cargo(), result.jobs().get(ACTOR).cargo());
        assertSame(ledger, resources.resources()); assertTrue(result.stock().isEmpty());
    }
    @Test void aCourierAtPickupAdoptsAnotherApproachToTheSameReceiverBeforeBorrowing() {
        var courier = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:another-receiving-contact"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var resources = stock();
        var authority = authority(ACTOR, true);
        var trip = ((LogisticsJob.Materials) courier.cargo()).trip();
        var otherContact = new SurfaceAnchor(TO.support().offset(1, 0, 0));
        var replacement = new LogisticsJob.Materials(trip.withPlace(trip.place().withStation(otherContact)));
        var reviewInput = input(ACTOR, authority, resources, FROM, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(replacement), false);

        var accepted = review(state, reviewInput);
        assertEquals(courier.cargo(replacement, LogisticsJob.Phase.TAKE), accepted.jobs().get(ACTOR));
        assertTrue(accepted.stock().isEmpty());
        var confirmed = input(ACTOR, authority, resources, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        assertInstanceOf(ResourceStockChange.Borrow.class, review(accepted, confirmed).stock().orElseThrow());
    }

    @Test void aRetainedWarehousePickupWithNoSpendableStockReleasesItsCourierWithoutBorrowingAgain() {
        var courier = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:warehouse-overcommitted"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
        var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        String iron = "minecraft:iron_ingot";
        var plan = new SettlementProductionPlan(economy, 1, Set.of(RECEIVER), Set.of(iron), List.of(), Map.of(),
                List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var stock = stock().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var result = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.CLEARING, result.jobs().get(ACTOR).phase());
        assertTrue(result.stock().isEmpty());
        assertEquals(4, stock.resources().totalQuantity(HOME, iron));
    }
    @Test void aPickupOutlivesTheOrderThatCausedItOnlyWhileThePlanKeepsItsAllotment() {
        String iron = "minecraft:iron_ingot"; var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var before = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:order-replaced"));
        var place = (ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) before.cargo()).trip().place().portion();
        var input = (ResourceCustody.Container) place.destinationCustody();
        var source = (ResourceCustody.Container) ((ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) before.cargo()).trip().take().portion()).sourceCustody();
        var producer = before.requester(); var step = new SubjectId("lot:closed-order");
        var use = new EconomicResourceUse(step, producer, input, iron);
        var closed = new DeliveryObligation(new OwnerIntentReference(producer, step, 7), DeliveryObligation.Role.INPUT, iron, place.quantity());
        var recipe = FrontierRulesets.installed("frontier-v3-natural-resources-r41").production().recipes().getFirst().id();
        var kept = new SettlementProductionPlan.Step(step, producer, recipe, SettlementProductionPlan.Phase.RESTOCK, input, Optional.empty(),
                Map.of(iron, place.quantity()), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        for (boolean retained : List.of(true, false)) {
            var plan = new SettlementProductionPlan(economy, 1, Set.of(source.containerId()), Set.of(iron), retained ? List.of(kept) : List.of(), Map.of(),
                    List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                    retained ? List.of(new SettlementProductionPlan.Allocation(step, true, Map.of(iron, (long) place.quantity()), Map.of())) : List.of());
            var stock = stock().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
            assertEquals(Optional.of(false), stock.allocations().currentIntent(closed.consumer()), "the causing order itself is over");
            var courier = before.allocated(use).forObligation(Optional.of(closed));
            var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, courier), Optional.empty(), 1);
            var result = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
            assertEquals(retained ? LogisticsJob.Phase.TAKE : LogisticsJob.Phase.CLEARING, result.jobs().get(ACTOR).phase());
            assertEquals(retained, result.stock().isPresent(), "a kept allotment proceeds to its stock loan");
        }
    }
    private static LogisticsReview.Input withClearance(LogisticsReview.Input input, Optional<SurfaceAnchor> clearance) {
        return new LogisticsReview.Input(input.authority(), input.body(), input.resources(), input.economy(), input.actuation(), input.arrival(), input.coldActor(),
                input.coldAction(), Optional.empty(), input.transfer(), input.rejectedStock(), input.offer(), input.rerouting(), input.equipment(), input.equipmentAction(), input.equipmentRejected(), clearance, input.unavailable(),
                    input.materialNeed(), input.tick(), LogisticsReview.Receiving.READY);
    }
    @Test void machineOutputTripUsesCanonicalStockWhileNativeSlotsAreCheckedAtExecution() {
        var original = job(ACTOR, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:cold-machine-output"));
        var trip = ((LogisticsJob.Materials) original.cargo()).trip();
        var machine = ProductionFacilityLayout.stations(BOOT.settlements().getFirst().structures().stream()
                .filter(value -> ProductionFacilityLayout.supports(value.kind())).findFirst().orElseThrow()).getFirst();
        var source = machine.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var old = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
        var take = new ActorContainerItemOrder(original.id(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(source), source, old.destinationAccountId(), old.destinationCustody(),
                        Optional.empty(), old.itemKind(), old.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.OUTPUT),
                machine.workerStation(), trip.take().actorSlot(), 2, 1);
        var offer = original.cargo(new LogisticsJob.Materials(new CargoTrip(take, trip.place())), original.phase());
        var resources = FungibleResourceLedger.empty().issue(new ResourceLot(LOT, HOME, old.itemKind(), 2, "cold-production-output", List.of()),
                new CustodyAccount(ContainerResourceAccounts.id(source), source, Map.of(LOT, 2), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> take.requireSourceEvidence(FungibleResourceLedger.empty()),
                "a wholly consumed output account retires the pickup before slot evidence is read");
        var cold = ResourceStockSource.fresh(STOCK, machine.containerId());
        var loading = cold.begin(new OwnerOperationId(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), List.of(), ContainerExactImage.empty(STOCK, machine.containerId()));
        var empty = LogisticsOwnerState.fresh(LOGISTICS, Set.of(ACTOR, OTHER));
        var hot = loading.loaded(loading.loading().orElseThrow());
        var detached = hot.detached(List.of(), ContainerExactImage.empty(STOCK, machine.containerId()));
        for (var presentation : List.of(cold, detached, loading, hot)) {
            var materials = ResourceStockState.fresh(STOCK, resources, stock().controllers(), ResourceStockSources.fresh(List.of(presentation)));
            var result = review(empty, input(ACTOR, authority(ACTOR, false), materials, FROM, Optional.of(offer), Optional.empty(), Optional.empty(), Optional.empty(), false));
            assertTrue(result.jobs().containsKey(ACTOR), "starting a trip does not perform the later container interaction");
            assertThrows(IllegalArgumentException.class, () -> take.requireSourceEvidence(materials.resources()),
                    "the unchanged native interaction must still reject absent physical slot bindings");
            var absent = ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), stock().controllers(), ResourceStockSources.fresh(List.of(presentation)));
            assertEquals(empty, review(empty, input(ACTOR, authority(ACTOR, false), absent, FROM, Optional.of(offer), Optional.empty(), Optional.empty(), Optional.empty(), false)),
                    "a source presentation cannot invent the canonical output needed to admit a trip");
            assertEquals(resources, materials.resources(), "selection cannot bind slots or move output");
        }
        var conflicted = new ResourceStockSource(hot.owner(), hot.container(), hot.generation(), ResourceStockSource.Phase.CONFLICT,
                hot.savedImage(), hot.savedExactImage(), Optional.empty(), hot.leaseSequence(), Optional.empty());
        var unsafe = ResourceStockState.fresh(STOCK, resources, stock().controllers(), ResourceStockSources.fresh(List.of(conflicted)));
        assertEquals(empty, review(empty, input(ACTOR, authority(ACTOR, false), unsafe, FROM, Optional.of(offer), Optional.empty(), Optional.empty(), Optional.empty(), false)),
                "an unresolved source conflict cannot admit a delivery visit");
    }

    @Test void fixedMachineDeliveryMayChangeContactButCannotBecomeAWarehouseDeposit() {
        var original = job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, new SubjectId("delivery:machine-contact"));
        var trip = ((LogisticsJob.Materials) original.cargo()).trip(); var old = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var machine = ProductionFacilityLayout.stations(BOOT.settlements().getFirst().structures().stream()
                .filter(value -> ProductionFacilityLayout.supports(value.kind())).findFirst().orElseThrow()).getFirst();
        var destination = machine.custody(ActorContainerItemOrder.StationPort.INPUT);
        var place = new ActorContainerItemOrder(original.id(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(old.sourceAccountId(), old.sourceCustody(), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), old.itemKind(), old.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT),
                machine.workerStation(), trip.place().actorSlot(), 4, 1);
        var job = original.cargo(new LogisticsJob.Materials(new CargoTrip(trip.take(), place)), original.phase());
        var account = new CustodyAccount(old.sourceAccountId(), old.sourceCustody(), Map.of(LOT, 2), Map.of(), Optional.of(place.actorSlot()));
        var held = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, old.itemKind(), 2, "picked-up", List.of())),
                Map.of(), Map.of(account.id(), account), Map.of()), stock().controllers(), stock().sources());
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        assertEquals(state, review(state, input(ACTOR, authority(ACTOR, true), held, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(original.cargo()), false)));
        var point = ProductionInteractionStations.potential(machine, UnitNavigationProfile.VILLAGER).getFirst();
        var rerouted = new LogisticsJob.Materials(new CargoTrip(trip.take(), place.withStation(point)));
        var next = review(state, input(ACTOR, authority(ACTOR, true), held, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(rerouted), false));
        assertEquals(rerouted, next.jobs().get(ACTOR).cargo());
        assertEquals(next, LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(next)));
    }
    @Test void contactReplacementBeforePickupCannotChangeTheManifestAndIsNotAPickupReceipt() {
        var job = job(ACTOR, LogisticsJob.Phase.TO_SOURCE, new SubjectId("delivery:contact-change"));
        var trip = ((LogisticsJob.Materials) job.cargo()).trip();
        var next = new LogisticsJob.Materials(new CargoTrip(trip.take().withStation(FROM.offset(1, 0, 0)), trip.place()));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        var revised = review(state, input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(next), false));
        assertEquals(next, revised.jobs().get(ACTOR).cargo());
        assertEquals(LogisticsJob.Phase.TO_SOURCE, revised.jobs().get(ACTOR).phase());
        assertEquals(revised, LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(revised)));
        var old = (ActorContainerItemOrder.Portion.Fungible) next.trip().take().portion();
        var enlarged = next.trip().take().withPortion(new ActorContainerItemOrder.Portion.Fungible(old.sourceAccountId(), old.sourceCustody(), old.destinationAccountId(),
                old.destinationCustody(), old.claimId(), old.itemKind(), Map.of(LOT, 3)));
        var invalid = input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new LogisticsJob.Materials(new CargoTrip(enlarged, trip.place()))), false);
        var rejected = assertInstanceOf(OwnerReviewOutcome.Superseded.class, LogisticsReview.review(state, invalid));
        assertEquals("PICKUP_MANIFEST_CHANGED", rejected.reason(), "invalid input is not a live dependency wait");
        assertEquals(state, review(state, invalid));
        var empty = ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), stock().controllers(), stock().sources());
        var retired = review(state, input(ACTOR, authority(ACTOR, true), empty, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(next), false));
        assertEquals(LogisticsJob.Phase.CLEARING, retired.jobs().get(ACTOR).phase(), "missing pickup stock cannot wait forever for a replacement contact");
        assertTrue(empty.resources().accounts().isEmpty());
    }
    private static LogisticsJob along(LogisticsJob trip, String request, int quantity, int pocket, SurfaceAnchor to) {
        var from = new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM);
        var receiver = new ShipmentEndpoint.Storage(HOME, RECEIVER, to, Optional.empty(), to);
        var portion = FungibleResourceCustodySupport.selectAtAccount(stock().resources(), ContainerResourceAccounts.id(new ResourceCustody.Container(SOURCE)),
                HOME, "minecraft:iron_ingot", quantity, Map.of()).orElseThrow();
        var cargo = LogisticsJob.trip(trip.id(), ACTOR, new SubjectId("custody:" + request.replace(':', '-')), new ActorItemSlot.Pocket(pocket),
                "minecraft:iron_ingot", portion, from, receiver, FROM, to, 1L << 20);
        return new LogisticsJob(trip.admission(), trip.requester(), new SubjectId(request), new LogisticsJob.Materials(cargo), LogisticsJob.Phase.TO_SOURCE,
                trip.returnTo(), Optional.empty(), trip.transition());
    }
    @Test void aTripTakesAnotherLoadAlongAndEndsOnlyAfterItsLastDelivery() {
        var near = SurfaceAnchor.at(1, 70, 0);
        var first = job(ACTOR, LogisticsJob.Phase.TO_SOURCE, new SubjectId("delivery:first"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, first), Optional.empty(), 1);
        assertEquals(4, LogisticsOwnerCodec.snapshot(state)[0], "a world without shared trips keeps its format");
        var second = along(first, "delivery:second", 2, 1, near);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false));
        var trip = state.jobs().get(ACTOR);
        assertEquals(first.request(), trip.request());
        assertEquals(1, trip.others().size());
        assertEquals(state, LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(state)));
        assertEquals(List.of("delivery:first", "delivery:second"), state.deliveries().stream().map(job -> job.request().value()).toList());
        assertEquals(Map.of(LOT, 4), state.unavailablePickupLots(stock().resources().accounts().values().iterator().next()), "both loads are promised to this trip");
        var third = along(trip, "delivery:third", 1, 2, near);
        assertEquals(1, review(state, input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.of(third), Optional.empty(), Optional.empty(), Optional.empty(), false))
                .jobs().get(ACTOR).others().size(), "goods already promised cannot join again");
        trip = trip.advance(LogisticsJob.Phase.TAKE).advance(LogisticsJob.Phase.TO_DESTINATION);
        assertEquals("delivery:second", trip.request().value(), "the second pickup is at the same store");
        assertEquals(LogisticsJob.Phase.TO_SOURCE, trip.phase());
        assertEquals(List.of(false, true), trip.deliveries().stream().map(job -> !job.pendingPickup()).toList());
        trip = trip.advance(LogisticsJob.Phase.TAKE).advance(LogisticsJob.Phase.TO_DESTINATION);
        assertEquals("delivery:second", trip.request().value(), "the nearer receiver comes first");
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, trip.phase());
        assertEquals(TO, trip.end());
        trip = trip.advance(LogisticsJob.Phase.PLACE).advance(LogisticsJob.Phase.CLEARING);
        assertEquals("delivery:first", trip.request().value());
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, trip.phase());
        trip = trip.advance(LogisticsJob.Phase.PLACE).advance(LogisticsJob.Phase.CLEARING);
        assertEquals(LogisticsJob.Phase.CLEARING, trip.phase());
        assertTrue(trip.others().isEmpty());
    }
    @Test void aCancelledStopDoesNotCancelTheTrip() {
        var first = job(ACTOR, LogisticsJob.Phase.TO_SOURCE, new SubjectId("delivery:first"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, first), Optional.empty(), 1);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.of(along(first, "delivery:second", 2, 1, TO)),
                Optional.empty(), Optional.empty(), Optional.empty(), false));
        var left = review(state, input(ACTOR, authority(ACTOR, true), stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true))
                .jobs().get(ACTOR);
        assertEquals("delivery:second", left.request().value());
        assertEquals(LogisticsJob.Phase.TO_SOURCE, left.phase());
        assertTrue(left.others().isEmpty());
    }
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:logistics"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final List<ResidentProfile> PEOPLE = BOOT.settlements().getFirst().residents().stream().limit(2).map(value -> HumanPopulation.initialProfile(BOOT, value, 0)).toList();
    private static final SubjectId ACTOR = PEOPLE.getFirst().id(), OTHER = PEOPLE.getLast().id(), SOURCE = new SubjectId("container:depot"), RECEIVER = new SubjectId("container:forge"), LOT = new SubjectId("lot:iron");
    private static final SurfaceAnchor FROM = SurfaceAnchor.at(0, 70, 0), TO = SurfaceAnchor.at(3, 73, 0);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static final CanonicalOwnerId LOGISTICS = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME), STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static ResidentAuthorityChange.Acquire admission(SubjectId actor) {
        return new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:courier-" + actor.value().replace(':', '-')), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    }
    private static ResidentAuthorityState authority(SubjectId actor, boolean active) {
        var result = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER), HOUSE, Set.of(ActorActivityKind.MEAL)))
                .withInitialProfile(PEOPLE.stream().filter(person -> person.id().equals(actor)).findFirst().orElseThrow());
        return active ? result.opened(admission(actor)).completed() : result;
    }
    private static LogisticsJob job(SubjectId actor, LogisticsJob.Phase phase, SubjectId request) {
        var id = admission(actor).successor().activityOwnerId(); var carried = new SubjectId("custody:carry-" + actor.value().replace(':', '-'));
        var source = new ResourceCustody.Container(SOURCE); var receiver = new ResourceCustody.Container(RECEIVER); var personal = new ResourceCustody.Actor(actor);
        var take = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(source), source, carried, personal, Optional.empty(), "minecraft:iron_ingot", Map.of(LOT, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), FROM, new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried, personal, ContainerResourceAccounts.id(receiver), receiver, Optional.empty(), "minecraft:iron_ingot", Map.of(LOT, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(RECEIVER), TO, new ActorItemSlot.Pocket(0), 4, 1);
        return new LogisticsJob(admission(actor), owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:forge")), request, new LogisticsJob.Materials(new CargoTrip(take, place)), phase, FROM, Optional.empty(), 1);
    }
    private static ResourceStockState stock() {
        var source = new ResourceCustody.Container(SOURCE); var account = new CustodyAccount(ContainerResourceAccounts.id(source), source, Map.of(LOT, 4), Map.of());
        return ResourceStockState.fresh(STOCK, new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, "minecraft:iron_ingot", 4, "finite-test-input", List.of())), Map.of(), Map.of(account.id(), account), Map.of()),
                Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, SOURCE), ResourceStockSource.fresh(STOCK, RECEIVER))));
    }
    private static LogisticsReview.Input input(SubjectId actor, ResidentAuthorityState authority, ResourceStockState stock, SurfaceAnchor at,
            Optional<LogisticsJob> offer, Optional<ResourceStockColdChange.Transfer> cold, Optional<ResourceStockChange> refused, Optional<LogisticsJob.Cargo> receiving, boolean unavailable) {
        var bodyOwner = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var vacancy = new ActorBodyTravel.Vacancy(bodyOwner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        return new LogisticsReview.Input(authority, body, stock, SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(ACTOR, OTHER)))),
                Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body, vacancy)), cold, Optional.empty(), Optional.empty(), refused, offer, receiving,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), unavailable, Optional.empty(), 1, LogisticsReview.Receiving.READY);
    }
    private static LogisticsOwnerState review(LogisticsOwnerState state, LogisticsReview.Input input) {
        return LogisticsReview.review(state, input).change().map(change -> LogisticsOwnerCodec.event(LogisticsOwnerCodec.event(change)).apply(state)).orElse(state);
    }
    @Test void cropCoverageFollowsActualLoadedCustodyAcrossPlacementWithoutDoubleCounting() {
        var delivery = forProducer(job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, new SubjectId("delivery:coverage")));
        var trip = ((LogisticsJob.Materials) delivery.cargo()).trip();
        var portion = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var station = ((ActorContainerItemOrder.ContainerEndpoint.FungibleStation) trip.place().containerEndpoint()).spec();
        delivery = delivery.allocated(new EconomicResourceUse(new SubjectId("step:coverage"), delivery.requester(), (ResourceCustody.Container) portion.destinationCustody(), portion.itemKind()));
        var container = new ContainerRecord(RECEIVER, HOME, 3, ContainerPurpose.PRODUCTION_STATION, Optional.of(station), Optional.empty());
        var ledger = stock().resources();
        var loaded = ledger.transferActorOrderCold(trip.take());
        var current = ResourceStockState.fresh(STOCK, loaded, stock().controllers(), stock().sources());
        assertEquals(2, OwnedCropDemand.downstreamCoverage(current, List.of(container, container), List.of(delivery, delivery), portion.itemKind()),
                "only the actual loaded lot counts, even with repeated publications");
        assertEquals(0, OwnedCropDemand.downstreamCoverage(current, List.of(container), List.of(delivery.advance(LogisticsJob.Phase.TO_SOURCE)), portion.itemKind()),
                "a proposed or abandoned pickup cannot cover the consumer");
        var placed = loaded.transferActorOrderCold(trip.place());
        var after = ResourceStockState.fresh(STOCK, placed, stock().controllers(), stock().sources());
        assertEquals(2, OwnedCropDemand.downstreamCoverage(after, List.of(container), List.of(delivery), portion.itemKind()),
                "a stale in-transit publication cannot count again after the input received it");
        assertEquals(0, OwnedStockAvailability.stored(after, List.of(container)).getOrDefault(portion.itemKind(), 0),
                "consumer coverage must not expose its assigned input as free public stock");
    }
    @Test void aFieldBufferAccumulatesAUsefulLoadAndDoesNotDivertAnOpenStationSupply() {
        String wheat = "minecraft:wheat";
        var pickup = new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM);
        var warehouse = new ShipmentEndpoint.Storage(HOME, RECEIVER, TO, Optional.empty(), TO);
        var buffer = ContainerRecord.storage(SOURCE, HOME, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(pickup, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var store = ContainerRecord.storage(RECEIVER, HOME, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(warehouse, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var spec = new ProductionStationSpec(new SubjectId("station:oven"), new SubjectId("workshop:bakery"), new SubjectId("container:oven"),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"),
                TO, TO.offset(0, 0, 1), FacilityFacing.NORTH, 0, 1, 2);
        var oven = new CargoDeliveryNeed(owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, spec.id()), new SubjectId("delivery:oven-grain"),
                new CargoDeliveryNeed.Supply(new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT, TO)),
                new CargoDeliveryNeed.Material(wheat, 3), true);
        var custody = new ResourceCustody.Container(SOURCE);
        for (int quantity : List.of(3, 24, 64)) {
            var account = new CustodyAccount(ContainerResourceAccounts.id(custody), custody, Map.of(LOT, quantity), Map.of());
            var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, wheat, quantity, "harvest", List.of())),
                    Map.of(), Map.of(account.id(), account), Map.of());
            var stock = ResourceStockState.fresh(STOCK, resources, Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)), ResourceStockSources.fresh(
                    List.of(ResourceStockSource.fresh(STOCK, SOURCE), ResourceStockSource.fresh(STOCK, RECEIVER))));
            var stores = List.of(buffer, store);
            assertTrue(LocalBufferDeliveries.read(LOGISTICS, stock, stores, Set.of(buffer.id()), List.of(), List.of(), List.of(oven), Map.of(wheat, 24L)).isEmpty());
            var routine = LocalBufferDeliveries.read(LOGISTICS, stock, stores, Set.of(buffer.id()), List.of(), List.of(), List.of(), Map.of(wheat, 24L));
            if (quantity < 64) assertTrue(routine.isEmpty());
            else {
                var delivery = routine.getFirst();
                assertEquals(new CargoDeliveryNeed.Drain(pickup), delivery.route());
                assertEquals(new CargoDeliveryNeed.Material(wheat, 64), delivery.payload());
            }
        }
    }
    @Test void independentMaterialSourcesMayFillOneProducerDeficitButCurrentPromisesBoundEveryAdmission() {
        var first = forProducer(job(ACTOR, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:first")));
        var otherSource = new SubjectId("container:other-source"); var otherLot = new SubjectId("lot:other-material");
        var second = forProducer(job(OTHER, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:rollover")));
        var trip = ((LogisticsJob.Materials) second.cargo()).trip();
        var take = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion(); var place = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var custody = new ResourceCustody.Container(otherSource);
        var nextTake = new ActorContainerItemOrder(trip.take().ownerId(), OTHER, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(custody), custody, take.destinationAccountId(), take.destinationCustody(), Optional.empty(), take.itemKind(), Map.of(otherLot, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(otherSource), FROM, trip.take().actorSlot(), 2, 1);
        var nextPlace = trip.place().withPortion(new ActorContainerItemOrder.Portion.Fungible(place.sourceAccountId(), place.sourceCustody(), place.destinationAccountId(), place.destinationCustody(), Optional.empty(),
            place.itemKind(), Map.of(otherLot, 2)));
        second = second.cargo(new LogisticsJob.Materials(new CargoTrip(nextTake, nextPlace)), second.phase());
        var stock = stock();
        var ledger = stock.resources().issue(new ResourceLot(otherLot, HOME, "minecraft:iron_ingot", 2, "independent-current-source", List.of()),
                new CustodyAccount(ContainerResourceAccounts.id(custody), custody, Map.of(otherLot, 2), Map.of()));
        var sources = new ArrayList<>(stock.sources().containers().values()); sources.add(ResourceStockSource.fresh(STOCK, otherSource));
        stock = ResourceStockState.fresh(STOCK, ledger, stock.controllers(), ResourceStockSources.fresh(sources));
        var destination = ((ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) first.cargo()).trip().place().portion()).destinationCustody();
        var spec = ((ActorContainerItemOrder.ContainerEndpoint.FungibleStation) nextPlace.containerEndpoint()).spec();
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT, TO);
        var firstNeed = new CargoDeliveryNeed(first.requester(), first.request(), new CargoDeliveryNeed.Supply(endpoint), new CargoDeliveryNeed.Material("minecraft:iron_ingot", 4));
        var state = LogisticsOwnerState.fresh(LOGISTICS, Set.of(ACTOR, OTHER));
        state = review(state, withNeed(input(ACTOR, authority(ACTOR, false), stock, FROM, Optional.of(first), Optional.empty(), Optional.empty(), Optional.empty(), false), firstNeed));
        assertEquals(1, state.jobs().size());
        var full = new CargoDeliveryNeed(second.requester(), second.request(), firstNeed.route(), new CargoDeliveryNeed.Material("minecraft:iron_ingot", 2));
        assertEquals(state, review(state, withNeed(input(OTHER, authority(OTHER, false), stock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false), full)),
                "a fresh request ID cannot promise an already fully covered amount");
        var remaining = new CargoDeliveryNeed(second.requester(), second.request(), firstNeed.route(), firstNeed.payload());
        var admitted = review(state, withNeed(input(OTHER, authority(OTHER, false), stock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false), remaining));
        assertEquals(2, admitted.jobs().size(), "the independent second source fills only the outstanding two units");
        assertTrue(remaining.remainingAfter(admitted.jobs().values()).isEmpty());
        assertEquals(6, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"), "promises cannot transfer or duplicate inventory");
    }
    private static LogisticsReview.Input withNeed(LogisticsReview.Input input, CargoDeliveryNeed need) {
        return new LogisticsReview.Input(input.authority(), input.body(), input.resources(), input.economy(), input.actuation(), input.arrival(), input.coldActor(),
                input.coldAction(), input.sourceAction(), input.transfer(), input.rejectedStock(), input.offer(), input.rerouting(), input.equipment(), input.equipmentAction(), input.equipmentRejected(),
                input.publicClearance(), input.unavailable(), Optional.of(need), input.tick(), LogisticsReview.Receiving.READY);
    }
    private static LogisticsJob forProducer(LogisticsJob job) {
        var spec = new ProductionStationSpec(new SubjectId("station:forge"), new SubjectId("facility:forge"), RECEIVER, ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.FABRICATION, new ProductionStationSpec.WorkplaceId("forge"), TO, TO.offset(0, 0, 1), FacilityFacing.NORTH, 0, 1, 2);
        var trip = ((LogisticsJob.Materials) job.cargo()).trip(); var place = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var destination = spec.custody(ActorContainerItemOrder.StationPort.INPUT);
        var order = new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(place.sourceAccountId(), place.sourceCustody(), ContainerResourceAccounts.id(destination), destination, place.claimId(), place.itemKind(), place.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), TO, trip.place().actorSlot(), 4, 1);
        return job.cargo(new LogisticsJob.Materials(new CargoTrip(trip.take(), order)), job.phase());
    }
    @Test void disjointLotsInOneBoxRemainAvailableWhileAnotherCourierApproachesIt() {
        var first = forProducer(job(ACTOR, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:first")));
        var spare = new SubjectId("lot:unpromised-in-same-box");
        var source = new ResourceCustody.Container(SOURCE);
        var account = new CustodyAccount(ContainerResourceAccounts.id(source), source, Map.of(LOT, 2, spare, 2), Map.of());
        var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, "minecraft:iron_ingot", 2, "promised-source", List.of()),
                spare, new ResourceLot(spare, HOME, "minecraft:iron_ingot", 2, "disjoint-real-source", List.of())), Map.of(), Map.of(account.id(), account), Map.of());
        var stock = ResourceStockState.fresh(STOCK, resources, stock().controllers(), stock().sources());
        var state = LogisticsOwnerState.fresh(LOGISTICS, Set.of(ACTOR, OTHER)).changed(first, Optional.empty());
        var unavailable = state.unavailablePickupLots(account);
        assertEquals(Map.of(LOT, 2), unavailable, "the pending portion leaves the other lot available");
        int available = FungibleResourceCustodySupport.unclaimedQuantity(resources, account.id(), HOME, "minecraft:iron_ingot", unavailable);
        assertEquals(2, available);
        var selection = FungibleResourceCustodySupport.selectAtAccount(resources, account.id(), HOME, "minecraft:iron_ingot", available, unavailable).orElseThrow();
        var second = forProducer(job(OTHER, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:second")));
        var trip = ((LogisticsJob.Materials) second.cargo()).trip();
        var take = (ActorContainerItemOrder.Portion.Fungible) trip.take().portion();
        var place = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        second = second.cargo(new LogisticsJob.Materials(new CargoTrip(
                trip.take().withPortion(new ActorContainerItemOrder.Portion.Fungible(take.sourceAccountId(), take.sourceCustody(), take.destinationAccountId(), take.destinationCustody(), take.claimId(), take.itemKind(), selection.lotQuantities())),
                trip.place().withPortion(new ActorContainerItemOrder.Portion.Fungible(place.sourceAccountId(), place.sourceCustody(), place.destinationAccountId(), place.destinationCustody(), place.claimId(), place.itemKind(),
                    selection.lotQuantities())))), second.phase());
        var spec = ((ActorContainerItemOrder.ContainerEndpoint.FungibleStation) trip.place().containerEndpoint()).spec();
        var need = new CargoDeliveryNeed(second.requester(), second.request(), new CargoDeliveryNeed.Supply(
                new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT, TO)), new CargoDeliveryNeed.Material("minecraft:iron_ingot", 4));
        assertEquals(2, review(state, withNeed(input(OTHER, authority(OTHER, false), stock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false), need)).jobs().size());
        assertEquals(4, resources.totalQuantity(HOME, "minecraft:iron_ingot"));
    }
    @Test void aSecondCollectionCanStartAfterTheFirstCourierPicksUpButBeforeDelivery() {
        var request = new SubjectId("delivery:collect-iron");
        var first = job(ACTOR, LogisticsJob.Phase.TAKE, request);
        var second = job(OTHER, LogisticsJob.Phase.ADMITTING, request);
        var need = new CargoDeliveryNeed(first.requester(), request,
                new CargoDeliveryNeed.Collect(new ShipmentEndpoint.Depot(HOME, new SubjectId("structure:source"), SOURCE, FROM)),
                new CargoDeliveryNeed.Material("minecraft:iron_ingot", 2));
        var store = stock();
        var input = withNeed(input(OTHER, authority(OTHER, false), store, FROM, Optional.of(second),
                Optional.empty(), Optional.empty(), Optional.empty(), false), need);
        var state = LogisticsOwnerState.fresh(LOGISTICS, Set.of(ACTOR, OTHER)).changed(first, Optional.empty());
        assertEquals(state, review(state, input), "the existing pickup owns the current approach");
        state = state.changed(job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, request), Optional.empty());
        assertEquals(second, review(state, input).jobs().get(OTHER), "a previous dispatch holds its cargo but no longer owns the collection point");
    }
    @Test void competingCouriersCanShareALotOnlyWithinTheCurrentUnclaimedRemainder() {
        var first = job(ACTOR, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:first"));
        var state = LogisticsOwnerState.fresh(LOGISTICS, Set.of(ACTOR, OTHER));
        state = review(state, input(ACTOR, authority(ACTOR, false), stock(), FROM, Optional.of(first), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(1, state.jobs().size());
        var second = job(OTHER, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:second"));
        var account = stock().resources().accounts().values().iterator().next();
        var unavailable = state.unavailablePickupLots(account);
        assertEquals(Map.of(LOT, 2), unavailable);
        assertEquals(2, FungibleResourceCustodySupport.unclaimedQuantity(stock().resources(), account.id(), HOME, "minecraft:iron_ingot", unavailable));
        var result = review(state, input(OTHER, authority(OTHER, false), stock(), FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(2, result.jobs().size());
        assertEquals(Map.of(LOT, 4), result.unavailablePickupLots(account));
        var depleted = stock().resources().destroy(account.id(), Map.of(LOT, 1), Map.of());
        var changedStock = ResourceStockState.fresh(STOCK, depleted, stock().controllers(), stock().sources());
        assertEquals(state, review(state, input(OTHER, authority(OTHER, false), changedStock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false)),
                "an offer prepared before depletion must not overbook the remaining three units");
        var claimed = stock().resources().reserve(new ClaimAllocation(new SubjectId("claim:prior-source"), new SubjectId("work:prior-source"), HOME,
                "minecraft:iron_ingot", 1, Map.of(LOT, 1), ClaimPurpose.EXTERNAL_RESERVATION), account.id());
        var claimedStock = ResourceStockState.fresh(STOCK, claimed, stock().controllers(), stock().sources());
        assertEquals(state, review(state, input(OTHER, authority(OTHER, false), claimedStock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false)),
                "canonical claims and outstanding courier portions must both reduce the same remainder");
        assertEquals(4, stock().resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        assertEquals(state, LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(state)));
        var stock = stock();
        for (var actor : List.of(ACTOR, OTHER)) {
            var active = authority(actor, true);
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
            assertEquals(LogisticsJob.Phase.TAKE, result.jobs().get(actor).phase());
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
            var access = assertInstanceOf(ResourceStockChange.Borrow.class, result.stock().orElseThrow());
            stock = stock.apply(access);
            var at = input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
            long sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1;
            var transfer = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, sequence),
                    access, at.coldActor().orElseThrow(), result.jobs().get(actor).interaction(), stock.sources().containers().get(SOURCE));
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.of(transfer), Optional.empty(), Optional.empty(), false));
            assertEquals(transfer, result.stock().orElseThrow());
            stock = stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(transfer)));
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
            assertEquals(LogisticsJob.Phase.TO_DESTINATION, result.jobs().get(actor).phase());
            stock = stock.apply(assertInstanceOf(ResourceStockChange.Release.class, result.stock().orElseThrow()));
            result = review(result, input(actor, active, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        }
        assertFalse(stock.resources().accounts().containsKey(account.id()), "the two accepted portions actually empty the source");
        for (var actor : List.of(ACTOR, OTHER)) {
            var held = (ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) result.jobs().get(actor).cargo()).trip().place().portion();
            assertEquals(Map.of(LOT, 2), stock.resources().accounts().get(held.sourceAccountId()).lotQuantities());
        }
        assertEquals(4, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"), "two physical portions must not duplicate the lot");
    }
    @Test void coldPickupSettlesOnceAndSuspensionRetainsTheActualCargo() {
        var job = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:iron"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1); var stock = stock();
        var in = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        state = review(state, in); var access = assertInstanceOf(ResourceStockChange.Borrow.class, state.stock().orElseThrow());
        assertEquals(new LogisticsReview.Dependency.Operation(new OwnerOperationDependency(STOCK, access.operation())),
                LogisticsReview.review(state, in).dependency().orElseThrow());
        stock = stock.apply(access);
        var cold = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access, in.coldActor().orElseThrow(), job.interaction(), stock.sources().containers().get(SOURCE));
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), false));
        assertEquals(cold, state.stock().orElseThrow());
        stock = stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(cold))); assertSame(stock, stock.apply(cold));
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, state.jobs().get(ACTOR).phase());
        var release = assertInstanceOf(ResourceStockChange.Release.class, state.stock().orElseThrow()); stock = stock.apply(release);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        var grant = authority(ACTOR, true);
        var interrupt = new ResidentAuthorityChange.Acquire(grant.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), grant.generation(), Optional.of(job.admission().successor()),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:interrupt"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var paused = grant.opened(interrupt); var unchanged = review(state, input(ACTOR, paused, stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(state, unchanged); assertEquals(4, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        var material = (LogisticsJob.Materials) job.cargo(); var cargo = ((ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion()).sourceAccountId();
        assertEquals(2, stock.resources().accounts().get(cargo).lotQuantities().get(LOT));
        assertTrue(state.unavailablePickupLots(stock.resources().accounts().get(ContainerResourceAccounts.id(new ResourceCustody.Container(SOURCE)))).isEmpty(),
                "the settled TAKE no longer promises another source withdrawal, even while this courier is suspended");
        var second = job(OTHER, LogisticsJob.Phase.ADMITTING, new SubjectId("delivery:actual-remainder"));
        var admitted = review(state, input(OTHER, authority(OTHER, false), stock, FROM, Optional.of(second), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(2, admitted.jobs().size(), "the other two actual source units remain usable before the first delivery finishes");
        assertEquals(4, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
    }
    @Test void secondPickupCanSettleIntoTheSameCargoOrYieldWhenItsStockDisappears() {
        var base = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:two-pickups"));
        var original = ((LogisticsJob.Materials) base.cargo()).trip();
        var second = new SubjectId("container:second-buffer");
        var secondLot = new SubjectId("lot:second-buffer-grain");
        var secondCustody = new ResourceCustody.Container(second);
        var firstTake = CargoTrip.material(original.take());
        var next = new ActorContainerItemOrder(base.id(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(secondCustody), secondCustody,
                        firstTake.destinationAccountId(), firstTake.destinationCustody(), Optional.empty(), firstTake.itemKind(), Map.of(secondLot, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(second), FROM, original.take().actorSlot(), 3, 1);
        var trip = original.addPickup(next);
        var twoStops = base.cargo(new LogisticsJob.Materials(trip), base.phase());
        var originalResources = stock().resources().issue(new ResourceLot(secondLot, HOME, firstTake.itemKind(), 2, "second-store", List.of()),
                new CustodyAccount(ContainerResourceAccounts.id(secondCustody), secondCustody, Map.of(secondLot, 2), Map.of()));
        var stock = ResourceStockState.fresh(STOCK, originalResources, Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)),
                ResourceStockSources.fresh(List.of(SOURCE, RECEIVER, second).stream().map(id -> ResourceStockSource.fresh(STOCK, id)).toList()));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, twoStops), Optional.empty(), 1);
        var here = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        state = review(state, here);
        var access = assertInstanceOf(ResourceStockChange.Borrow.class, state.stock().orElseThrow());
        stock = stock.apply(access);
        var cold = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                access, here.coldActor().orElseThrow(), original.take(), stock.sources().containers().get(SOURCE));
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), false));
        stock = stock.apply(cold);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.TO_SOURCE, state.jobs().get(ACTOR).phase());
        var release = assertInstanceOf(ResourceStockChange.Release.class, state.stock().orElseThrow());
        stock = stock.apply(release);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));

        var atSecond = state.jobs().get(ACTOR);
        assertEquals(Map.of(secondLot, 2), state.unavailablePickupLots(stock.resources().accounts().get(ContainerResourceAccounts.id(secondCustody))));
        assertEquals(Map.of(LOT, 2), stock.resources().accounts().get(firstTake.destinationAccountId()).lotQuantities());
        assertEquals(atSecond, LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(state)).jobs().get(ACTOR));

        var closed = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true);
        var direct = review(state, closed).jobs().get(ACTOR);
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, direct.phase());
        assertEquals(Map.of(LOT, 2), CargoTrip.material(((LogisticsJob.Materials) direct.cargo()).trip().place()).lotQuantities());

        var atSource = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        state = review(state, atSource);
        assertEquals(LogisticsJob.Phase.TAKE, state.jobs().get(ACTOR).phase());
        state = review(state, atSource);
        access = assertInstanceOf(ResourceStockChange.Borrow.class, state.stock().orElseThrow());
        stock = stock.apply(access);
        var more = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 2),
                access, here.coldActor().orElseThrow(), next, stock.sources().containers().get(second));
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.of(more), Optional.empty(), Optional.empty(), false));
        stock = stock.apply(more);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, state.jobs().get(ACTOR).phase());
        assertEquals(Map.of(LOT, 2, secondLot, 2), stock.resources().accounts().get(firstTake.destinationAccountId()).lotQuantities());
        assertEquals(6, stock.resources().totalQuantity(HOME, firstTake.itemKind()));
    }
    @Test void resumedCourierMustRetainItsNewGrantBeforeAcknowledgingOrBeingInterruptedAgain() {
        var job = job(ACTOR, LogisticsJob.Phase.TO_SOURCE, new SubjectId("delivery:resume-race"));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        var released = mealInterruptAndRelease(authority(ACTOR, true), 1);
        var resume = released.resumption(LOGISTICS, job.grant().execution()).orElseThrow();
        var waiting = released.opened(resume);
        var successor = new ResidentAuthorityState.Grant(resume, resume.successor());
        assertTrue(waiting.resumptionSuccessor(HOUSE, job.grant().execution()).isEmpty(), "a different controller cannot adopt this successor");
        var unrelated = new ActorExecutionId(ACTOR, ActorActivityKind.COURIER, new SubjectId("work:unrelated"), job.grant().execution().generation());
        assertTrue(waiting.resumptionSuccessor(LOGISTICS, unrelated).isEmpty(), "the continuation must name the same exact job, not merely its family");
        var wrongGeneration = new ActorExecutionId(ACTOR, ActorActivityKind.COURIER, job.id(), job.grant().execution().generation() + 1);
        assertTrue(waiting.resumptionSuccessor(LOGISTICS, wrongGeneration).isEmpty(), "a nearby generation is not a continuation proof");
        var adopted = review(state, input(ACTOR, waiting, stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(successor, adopted.jobs().get(ACTOR).grant(), "the family must retain the new execution before its resumption acknowledgement");
        assertFalse(waiting.permitsActuation(successor.execution()), "retaining a pending grant must not activate movement or stock effects");
        assertTrue(adopted.stock().isEmpty());
        var resumed = waiting.checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, LOGISTICS)).completed();
        var interruptedAgain = mealInterruptAndRelease(resumed, 3);
        // A pre-fix owner can have missed the entire current-grant interval.
        var recovered = review(state, input(ACTOR, interruptedAgain, stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(successor, recovered.jobs().get(ACTOR).grant(), "the retained RESUME request proves this exact successor even after another meal");
        assertTrue(interruptedAgain.resumption(LOGISTICS, recovered.jobs().get(ACTOR).grant().execution()).isPresent());
    }
    private static ResidentAuthorityState mealInterruptAndRelease(ResidentAuthorityState current, long sequence) {
        var interrupt = new ResidentAuthorityChange.Acquire(current.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                current.generation(), Optional.of(current.current().orElseThrow().execution()),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:resume-race-" + sequence), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var paused = current.opened(interrupt).checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.ACTIVITY, LOGISTICS))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.PHYSICAL, physical)).completed();
        var release = new ResidentAuthorityChange.Release(current.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_RELEASE, sequence + 1),
                paused.generation(), paused.current().orElseThrow().execution());
        return paused.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, physical)).completed();
    }
    @Test void suspensionDuringReleaseCannotLoseAResumedCourierGrant() {
        var job = job(ACTOR, LogisticsJob.Phase.CLEARING, new SubjectId("delivery:completed")); var authority = authority(ACTOR, true);
        var oldRelease = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                authority.generation(), job.admission().successor());
        job = job.releasing(oldRelease);
        var interrupt = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), authority.generation(),
                Optional.of(job.admission().successor()), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:interrupt-release"),
                    ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var bodyOwner = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        authority = authority.opened(interrupt).checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.ACTIVITY, LOGISTICS))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(interrupt, ResidentAuthorityChange.Party.PHYSICAL, bodyOwner)).completed();
        var mealRelease = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), authority.generation(), authority.current().orElseThrow().execution());
        authority = authority.opened(mealRelease);
        assertFalse(authority.released(mealRelease), "accepting a handoff is not its completion");
        authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(mealRelease, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(mealRelease, ResidentAuthorityChange.Party.PHYSICAL, bodyOwner)).completed();
        var resume = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.ACTIVITY_RESUME, 2), authority.generation(), Optional.empty(),
                job.admission().activity(), ResidentAuthorityChange.Admission.RESUME, Optional.of(job.admission().successor()));
        authority = authority.opened(resume).checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, LOGISTICS)).completed();
        assertTrue(authority.released(mealRelease), "resumption of another family cannot hide the completed meal release");
        assertFalse(authority.released(oldRelease), "a skipped sequence does not prove release of a still active job");
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        state = review(state, input(ACTOR, authority, stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.CLEARING, state.jobs().get(ACTOR).phase());
        assertEquals(authority.current().orElseThrow(), state.jobs().get(ACTOR).grant());
        state = review(state, input(ACTOR, authority, stock(), FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(authority.generation(), state.jobs().get(ACTOR).release().orElseThrow().expectedGeneration());
        assertNotEquals(oldRelease, state.jobs().get(ACTOR).release().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new CargoDeliveryNeed.Material("minecraft:iron_ingot", 65));
    }
    @Test void legitimateConsumptionLeavesADeliverableRemainderAndNeverRecreatesThePickup() {
        var job = job(ACTOR, LogisticsJob.Phase.TO_DESTINATION, new SubjectId("delivery:interrupted"));
        var trip = ((LogisticsJob.Materials) job.cargo()).trip(); var old = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var account = new CustodyAccount(old.sourceAccountId(), old.sourceCustody(), Map.of(LOT, 1), Map.of(), Optional.of(trip.place().actorSlot()));
        var remaining = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(Map.of(LOT,
                new ResourceLot(LOT, HOME, old.itemKind(), 1, "remaining-after-consumption", List.of())), Map.of(), Map.of(account.id(), account), Map.of()),
                Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)), stock().sources());
        var manifest = CargoManifestRefresh.read(remaining, trip.place());
        assertTrue(manifest.refreshable());
        var redirected = manifest.apply(trip.place());
        assertEquals(trip.place().station(), redirected.station());
        assertEquals(trip.place().containerEndpoint(), redirected.containerEndpoint());
        var cargo = new LogisticsJob.Materials(new CargoTrip(trip.take(), redirected));
        var foreignAccount = new CustodyAccount(account.id(), new ResourceCustody.Actor(OTHER), account.lotQuantities(), Map.of(), account.actorPresentation());
        var foreign = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(remaining.resources().lots(), Map.of(), Map.of(account.id(), foreignAccount), Map.of()),
                remaining.controllers(), remaining.sources());
        assertFalse(CargoManifestRefresh.read(foreign, trip.place()).refreshable(), "remaining quantity cannot substitute another actor's custody");
        assertThrows(IllegalStateException.class, () -> CargoManifestRefresh.read(foreign, trip.place()).apply(trip.place()));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        assertEquals(state, review(state, input(ACTOR, authority(ACTOR, true), remaining, TO,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false)),
                "arrival before remainder selection must not admit the obsolete deposit");
        var atPlace = state.changed(job.advance(LogisticsJob.Phase.PLACE), Optional.empty());
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, review(atPlace, input(ACTOR, authority(ACTOR, true), remaining, TO,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false)).jobs().get(ACTOR).phase(),
                "resumption at PLACE must return to receiving selection without borrowing stock");
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, job.grant());
        var borrowed = remaining.apply(access);
        var withAccess = atPlace.changed(atPlace.jobs().get(ACTOR), Optional.of(access));
        var closing = review(withAccess, input(ACTOR, authority(ACTOR, true), borrowed, TO,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, closing.jobs().get(ACTOR).phase());
        assertInstanceOf(ResourceStockChange.Release.class, closing.stock().orElseThrow(),
                "a preexisting loan must close before receiving selection can proceed");
        var revised = review(state, input(ACTOR, authority(ACTOR, true), remaining, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(cargo), false));
        var accepted = ((LogisticsJob.Materials) revised.jobs().get(ACTOR).cargo()).trip();
        assertEquals(trip.take(), accepted.take(), "the original pickup remains historical; it is never replayed");
        assertEquals(Map.of(LOT, 1), ((ActorContainerItemOrder.Portion.Fungible) accepted.place().portion()).lotQuantities());
        var arrived = review(revised, input(ACTOR, authority(ACTOR, true), remaining, TO,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.PLACE, arrived.jobs().get(ACTOR).phase());
        var ready = review(arrived, input(ACTOR, authority(ACTOR, true), remaining, TO,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertInstanceOf(ResourceStockChange.Borrow.class, ready.stock().orElseThrow(), "the adopted remainder can progress normally");
        assertEquals(revised, review(revised, input(ACTOR, authority(ACTOR, true), remaining, FROM,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(new LogisticsJob.Materials(trip)), false)), "an obsolete larger portion cannot be restored");
        var empty = ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), remaining.controllers(), remaining.sources());
        var cleared = review(revised, input(ACTOR, authority(ACTOR, true), empty, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.CLEARING, cleared.jobs().get(ACTOR).phase(), "fully consumed cargo closes without inventing a delivery");
        assertEquals(1, remaining.resources().totalQuantity(HOME, old.itemKind()));
    }

    @Test void rejectedDepositReleasesAccessAndKeepsTheActualPortionForAnotherReceiver() {
        var job = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:iron")); var stock = stock();
        var pickupAccess = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, job.grant());
        stock = stock.apply(pickupAccess);
        var atSource = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        stock = stock.apply(new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), pickupAccess,
                atSource.coldActor().orElseThrow(), job.interaction(), stock.sources().containers().get(SOURCE)));
        stock = stock.apply(new ResourceStockChange.Release(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), pickupAccess));
        job = job.advance(LogisticsJob.Phase.PLACE);
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 3), LOGISTICS, job.grant()); stock = stock.apply(access);
        var atReceiver = input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var receiver = stock.sources().containers().get(RECEIVER);
        var capacity = new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME), receiver, ContainerCompartmentLayout.stock(1), Set.of());
        var refused = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 2), access,
                atReceiver.coldActor().orElseThrow(), job.interaction(), receiver, Optional.of(capacity));
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.of(refused), 1);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.of(refused), Optional.empty(), false));
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, state.jobs().get(ACTOR).phase());
        var released = assertInstanceOf(ResourceStockChange.Release.class, state.stock().orElseThrow()); stock = stock.apply(released);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false));
        var trip = ((LogisticsJob.Materials) job.cargo()).trip(); var carried = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var destination = new ResourceCustody.Container(SOURCE);
        var redirect = new ActorContainerItemOrder(job.id(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried.sourceAccountId(), carried.sourceCustody(), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), carried.itemKind(), carried.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), FROM, trip.place().actorSlot(), 6, 1);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new LogisticsJob.Materials(new CargoTrip(trip.take(), redirect))), false));
        assertEquals(FROM, state.jobs().get(ACTOR).target()); assertEquals(2, stock.resources().accounts().get(carried.sourceAccountId()).lotQuantities().get(LOT));
        assertEquals(4, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        var wrong = LogisticsOwnerCodec.snapshot(state); wrong[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> LogisticsOwnerCodec.snapshot(wrong));
    }
    @Test void retainedCapacityWaitAtArrivalDoesNotAcquireALoanAndReleasesOneOpenedBeforeCapacityChanged() {
        var job = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:capacity-wait")); var stock = stock();
        var atSource = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        var pickup = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, job.grant());
        stock = stock.apply(pickup).apply(new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                pickup, atSource.coldActor().orElseThrow(), job.interaction(), stock.sources().containers().get(SOURCE)));
        stock = stock.apply(new ResourceStockChange.Release(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), pickup));
        job = job.advance(LogisticsJob.Phase.TO_DESTINATION);
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        var at = input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true);
        var dependency = assertInstanceOf(LogisticsReview.Dependency.Publication.class,
                LogisticsReview.review(state, withCapacityPending(at)).dependency().orElseThrow());
        assertEquals(LogisticsReview.WaitReason.RECEIVING_CAPACITY, dependency.reason());
        assertEquals(Set.of(STOCK), dependency.publications().producers(), "warehouse capacity belongs to stock; station deliveries also name their station");
        var stationDelivery = forProducer(job);
        var toStation = new LogisticsOwnerState(LOGISTICS, state.revision(), state.residents(), Map.of(ACTOR, stationDelivery), state.stock(), state.sequence());
        var stationWait = assertInstanceOf(LogisticsReview.Dependency.Publication.class,
                LogisticsReview.review(toStation, withCapacityPending(at)).dependency().orElseThrow());
        assertEquals(Set.of(STOCK, owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:forge"))), stationWait.publications().producers());
        assertEquals(state, review(state, withCapacityPending(at)), "physical arrival keeps its route and cargo without acquiring stock access");
        at = input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        state = review(state, at); assertEquals(LogisticsJob.Phase.PLACE, state.jobs().get(ACTOR).phase());
        state = review(state, at); var access = assertInstanceOf(ResourceStockChange.Borrow.class, state.stock().orElseThrow()); stock = stock.apply(access);
        var pending = withCapacityPending(input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true));
        state = review(state, pending);
        var release = assertInstanceOf(ResourceStockChange.Release.class, state.stock().orElseThrow()); stock = stock.apply(release);
        state = review(state, withCapacityPending(input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true)));
        assertTrue(state.stock().isEmpty()); assertTrue(stock.access().isEmpty());
        assertEquals(Map.of(LOT, 2), stock.resources().accounts().get(((ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) job.cargo()).trip().place().portion()).sourceAccountId()).lotQuantities());
        at = input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        state = review(state, at); state = review(state, at);
        assertInstanceOf(ResourceStockChange.Borrow.class, state.stock().orElseThrow(), "new actual room resumes the same ordinary receiving protocol");
    }
    private static LogisticsReview.Input withCapacityPending(LogisticsReview.Input input) {
        return new LogisticsReview.Input(input.authority(), input.body(), input.resources(), input.economy(), input.actuation(), input.arrival(), input.coldActor(),
                input.coldAction(), input.sourceAction(), input.transfer(), input.rejectedStock(), input.offer(), input.rerouting(), input.equipment(), input.equipmentAction(), input.equipmentRejected(),
                input.publicClearance(), input.unavailable(), input.materialNeed(), input.tick(), LogisticsReview.Receiving.CAPACITY);
    }
    @Test void carriedSupplyCanReturnFromAnUnavailableMachinePortWithoutInventingDelivery() {
        var job = job(ACTOR, LogisticsJob.Phase.TAKE, new SubjectId("delivery:return-supply")); var stock = stock();
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_BORROW, 1), LOGISTICS, job.grant());
        stock = stock.apply(access);
        var input = input(ACTOR, authority(ACTOR, true), stock, FROM, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);
        stock = stock.apply(new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access,
                input.coldActor().orElseThrow(), job.interaction(), stock.sources().containers().get(SOURCE)));
        stock = stock.apply(new ResourceStockChange.Release(STOCK, new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), access));
        var trip = ((LogisticsJob.Materials) job.cargo()).trip(); var carried = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var machine = ProductionFacilityLayout.stations(BOOT.settlements().getFirst().structures().stream().filter(value -> ProductionFacilityLayout.supports(value.kind())).findFirst().orElseThrow()).getFirst();
        var port = machine.custody(ActorContainerItemOrder.StationPort.INPUT);
        var refused = new ActorContainerItemOrder(job.id(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried.sourceAccountId(), carried.sourceCustody(), ContainerResourceAccounts.id(port), port,
                        Optional.empty(), carried.itemKind(), carried.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT), machine.workerStation(),
                            trip.place().actorSlot(), 4, 1);
        job = job.cargo(new LogisticsJob.Materials(new CargoTrip(trip.take(), refused)), LogisticsJob.Phase.TO_DESTINATION);
        var state = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER), Map.of(ACTOR, job), Optional.empty(), 1);
        var atRefusedPort = input(ACTOR, authority(ACTOR, true), stock, machine.workerStation(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true);
        assertEquals(state, review(state, atRefusedPort), "arrival cannot advance to PLACE at a refused receiver");
        var attemptingPlace = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR, OTHER),
                Map.of(ACTOR, job.advance(LogisticsJob.Phase.PLACE)), Optional.empty(), 1);
        var seekingReceiver = review(attemptingPlace, atRefusedPort);
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, seekingReceiver.jobs().get(ACTOR).phase());
        assertTrue(seekingReceiver.stock().isEmpty(), "a refused receiver cannot open a stock loan");
        var destination = new ResourceCustody.Container(SOURCE);
        var returned = new ActorContainerItemOrder(job.id(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried.sourceAccountId(), carried.sourceCustody(), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), carried.itemKind(), carried.lotQuantities()), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), FROM, trip.place().actorSlot(), 6, 1);
        state = review(state, input(ACTOR, authority(ACTOR, true), stock, TO, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new LogisticsJob.Materials(new CargoTrip(trip.take(), returned))), true));
        assertEquals(FROM, state.jobs().get(ACTOR).target());
        assertEquals(LogisticsJob.Phase.TO_DESTINATION, state.jobs().get(ACTOR).phase());
        assertEquals(Map.of(LOT, 2), stock.resources().accounts().get(carried.sourceAccountId()).lotQuantities(), "rerouting must retain actual cargo, not acknowledge a machine deposit");
    }

}
