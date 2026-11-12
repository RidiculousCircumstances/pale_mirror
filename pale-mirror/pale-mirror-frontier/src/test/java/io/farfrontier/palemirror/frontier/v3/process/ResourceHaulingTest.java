package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Product path: an owned drop admits the existing courier/claim and reserves receiving space once. */
class ResourceHaulingTest {
    @Test void partiallyReservedSupplyDoesNotRecruitAnotherCourierUntilTheOutstandingFlowCloses() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:bounded-haul-flow"),
                20260918065L, FrontierRulesets.fuelledQuarryGraybox()));
        var home = state.bootstrap().settlements().getFirst();
        var source = ResourceStorageAccess.at(state,FrontierWorldState.depotId(home.id())).endpoint();
        var facility = home.structures().stream().filter(value -> value.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow();
        var station = ProductionStationDirectory.inFacility(state.inventory(),facility.id()).stream()
                .map(record->record.productionStation().orElseThrow())
                .filter(value->value.capability()==ProductionStationSpec.Capability.BAKING && value.fuelSlot().isPresent()).findFirst().orElseThrow();
        var receiver = new ShipmentEndpoint.ProductionPort(home.id(), station, ActorContainerItemOrder.StationPort.FUEL,
                SettlementWorkshopServicePort.forWorkplace(facility,station.workplaceId()).exteriorApproach());
        var workers = SettlementWorkforce.candidates(state, home.id(), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS);
        var offer = InternalShipmentPlanning.prepare(state, workers.get(0), source, receiver, "minecraft:coal", 3, 1200).orElseThrow();
        var earlierAccepted = InternalShipmentPlanning.prepare(state, workers.get(1), source, receiver, "minecraft:coal", 1, 1199).orElseThrow();
        var dispatched = InternalShipmentStateSupport.dispatch(state, home.id(), offer);
        assertEquals(1, dispatched.inventory().fungibleResources().unclaimedQuantity(offer.shipment().sourceAccountId(), home.id(), "minecraft:coal"));
        assertTrue(InternalShipmentPlanning.prepare(dispatched, workers.get(1), source, receiver, "minecraft:coal", 1, 1201).isEmpty(),
                "stock availability alone must not multiply couriers for the same outstanding flow");
        var previousPolicyFacts = InternalShipmentStateSupport.dispatch(dispatched, home.id(), earlierAccepted);
        assertEquals(previousPolicyFacts, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(previousPolicyFacts)),
                "already accepted concurrent batches remain valid recovery facts, not a new replay invariant");
        var shipment = offer.shipment();
        var moved = dispatched.withActorBody(shipment.execution().actorId(), source.station().standingBody());
        moved = ShipmentStateSupport.transferCold(moved, shipment.id(), shipment.id(), 1, Shipment.Status.AWAITING_LOAD);
        moved = moved.withActorBody(shipment.execution().actorId(), receiver.station().standingBody());
        moved = ShipmentStateSupport.transferCold(moved, shipment.id(), shipment.id(), 2, Shipment.Status.CARRYING);
        var delivered = moved.shipments().shipments().get(shipment.id());
        var pendingReceipt = moved;
        assertThrows(IllegalArgumentException.class, () -> ShipmentStateSupport.retire(pendingReceipt,
                shipment.id(), shipment.id(), delivered.revision()), "unaccepted physical receipt remains a live obligation");
        moved = InternalShipmentStateSupport.receive(moved, shipment.id(), new InternalShipmentReceived(shipment.id(),
                delivered.revision(), delivered.reception().orElseThrow().id()));
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(moved));
        assertTrue(ShipmentStateSupport.closedForRetirement(recovered, recovered.shipments().shipments().get(shipment.id())));
        var retired = ShipmentRetention.collect(recovered, ShipmentRetention.MAX_RETIREMENTS, 1202);
        assertFalse(retired.state().shipments().shipments().containsKey(shipment.id()));
        assertEquals(recovered.inventory(), retired.state().inventory(), "cleanup does not repay or move delivered cargo");
        assertEquals(retired.state(), new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(retired.state())));
        var proposal = retired.events().getFirst();
        var event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:retention"),
                new TransactionId("transaction:retention"), recovered.bootstrap().worldId(), new Revision(1),
                new SimInstant(1202), proposal.subject(), CauseChain.root(new CommandId("command:retention")), proposal.payload());
        var owner = new ShipmentProcessModule(); var continuation = ShipmentProcess.progress(shipment.id(), 1202);
        assertEquals(List.of(), owner.retiredSchedules(recovered, retired.state(), event, List::of),
                "old safely completed records may already have no continuation");
        assertEquals(List.of(continuation), owner.retiredSchedules(recovered, retired.state(), event, () -> List.of(continuation)),
                "the kernel cancels an exact still-present continuation in the same retirement transaction");
        var next = InternalShipmentPlanning.prepare(recovered, workers.get(1), source, receiver, "minecraft:coal", 1, 1202).orElseThrow();
        assertEquals(1, next.shipment().quantity(), "a partial next batch becomes eligible after actual delivery, including recovery");
    }

    @Test void groundStockUsesOrdinaryInternalShipmentAndRetainsItsReservationAcrossRecovery() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:ground-haul"), 20260918065L,
                FrontierRulesets.installed("frontier-v3-quarry-graybox-r6")));
        var home = initial.bootstrap().settlements().getFirst(); var depot = initial.inventory().containers().get(FrontierWorldState.depotId(home.id()));
        var waitingWorker = SettlementWorkforce.candidates(initial,home.id(),ResidentWorkKind.LOGISTICS,HumanCapability.LOGISTICS).getFirst();
        var empty = rawRead(initial, waitingWorker, 0); assertFalse(empty.available());
        assertFalse(ResourceHaulingPolicy.available(initial,waitingWorker,1200),"fixture has no misplaced supply before the observed drop");
        var station = depot.storage().orElseThrow().endpoint().station(); var entity = UUID.randomUUID();
        var lot = new ResourceLot(new SubjectId("lot:ground-haul"), home.id(), "minecraft:cobblestone", 8, "test-causal-drop", List.of());
        var account = new CustodyAccount(new SubjectId("custody:ground-haul"), new ResourceCustody.Ground(entity, station.support().offset(0, 1, 0)),
                Map.of(lot.id(), 8), Map.of());
        var resources = initial.inventory().fungibleResources().issue(lot, account);
        resources = resources.rebind(account.id(), 1, FungiblePhysicalObservation.bind(resources, account.id(), 1,
                List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.WorldEntity(entity), lot.itemKind(), 8))));
        var stocked = initial.withInventory(initial.inventory().withFungibleResources(resources));
        var untracked = rawRead(stocked, waitingWorker, 0);
        assertFalse(untracked.available()); assertTrue(untracked.recheckAt().isEmpty(), "without a recorded first observation, time alone cannot age this batch");
        var state = new HaulAccumulationReviewed(home.id(),Set.of(new HaulAccumulation.Key(home.id(),account.id(),lot.itemKind())))
                .apply(stocked,home.id(),0);
        assertFalse(empty.current(state, 0)); assertFalse(untracked.current(state, 0));
        var accumulating = rawRead(state, waitingWorker, 0); assertFalse(accumulating.available());
        long boundary = accumulating.recheckAt().orElseThrow(); assertTrue(boundary > 0 && boundary <= 1200);
        assertTrue(accumulating.current(state, boundary - 1)); assertFalse(accumulating.current(state, boundary));
        assertTrue(rawRead(state, waitingWorker, boundary).available(), "time wakes the same stock without a new inventory event");
        var due = rawRead(state, waitingWorker, 1200); assertTrue(due.available()); assertTrue(due.current(state, 1201));
        var foreign = initial.bootstrap().settlements().getLast().residents().getLast().id();
        var foreignMotion = state.withActorBody(foreign, state.actorLocations().get(foreign).body().offset(1, 0, 0));
        assertTrue(due.current(foreignMotion, 1201), "another owner's movement cannot cancel these local stock/geometry facts");
        var farBlock = state.actorLocations().get(foreign).supportingSurface().support().offset(0, 1, 0);
        var remoteGeometry = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(state.navigationGeometry().revision(),
                Map.of(farBlock, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(
                        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID)))
                .apply(state, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        assertTrue(due.current(remoteGeometry, 1201), "a foreign region edit must not invalidate a local ground approach read");
        var localGeometry = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(state.navigationGeometry().revision(),
                Map.of(station.support().offset(0, 1, 0), io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(
                        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID)))
                .apply(state, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        assertFalse(due.current(localGeometry, 1201), "the ground approach's actual collision region must invalidate its read");
        assertFalse(ResourceHaulingPolicy.available(state,waitingWorker,0),"a small batch still accumulates before its real wait deadline");
        assertTrue(ResourceHaulingPolicy.available(state,waitingWorker,1200),
                "elapsed accumulation must reopen a request without an inventory change");
        assertTrue(ResourceSourceDiscovery.localHaulSources(initial, home.id()).stream()
                .noneMatch(source -> source.sourceKind() == ResourceSourceEndpoint.Kind.GROUND));
        assertTrue(ResourceSourceDiscovery.localHaulSources(state, initial.bootstrap().settlements().get(1).id()).stream()
                .noneMatch(source -> source.sourceKind() == ResourceSourceEndpoint.Kind.GROUND),
                "location discovery must not turn another settlement's title into owned ground stock");
        var pickup = GroundResourcePlayerWithdrawal.prepare(state, account.id(), UUID.randomUUID(), UUID.randomUUID(), 3);
        var pickupCodecs = io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs.create();
        assertEquals(pickup, pickupCodecs.decode(pickup.type(), pickupCodecs.encode(pickup)));
        var partiallyPicked = pickup.apply(state, home.id());
        assertFalse(due.current(partiallyPicked, 1200), "a real source withdrawal invalidates the retained ready facts");
        assertEquals(Map.of(lot.id(), 5), partiallyPicked.inventory().fungibleResources().accounts().get(account.id()).lotQuantities());
        assertEquals(5, partiallyPicked.inventory().fungibleResources().bindings().values().stream()
                .filter(binding -> binding.accountId().equals(account.id())).findFirst().orElseThrow().quantity());
        assertThrows(IllegalArgumentException.class, () -> pickup.apply(partiallyPicked, home.id()), "exact withdrawal cannot be charged twice");
        assertThrows(IllegalArgumentException.class, () -> pickup.apply(state, new SubjectId("settlement:foreign")));
        assertEquals(state.inventory().economics(), partiallyPicked.inventory().economics());
        var offer = state.humanPopulation().residents().values().stream().filter(worker -> worker.settlementId().equals(home.id()))
                .map(worker -> ResourceHaulingPolicy.offer(state, worker, 1200)).flatMap(Optional::stream).findFirst().orElseThrow();
        assertEquals(ResourceSourceEndpoint.Kind.GROUND, offer.shipment().sender().sourceKind());
        var dispatched = InternalShipmentStateSupport.dispatch(state, home.id(), offer);
        assertFalse(due.current(dispatched, 1200)); assertFalse(rawRead(dispatched, waitingWorker, 1200).available());
        assertFalse(InternalShipmentStateSupport.flowAvailable(dispatched, account.id(), depot.id(), lot.itemKind()),
                "continuous small replenishments must not enlist every free resident into the same transport flow");
        assertTrue(InternalShipmentStateSupport.flowAvailable(dispatched, account.id(), depot.id(), "minecraft:coal"),
                "flow admission does not lock unrelated commodities or the whole service point");
        assertTrue(InternalShipmentStateSupport.flowAvailable(dispatched, new SubjectId("custody:other-source"), depot.id(), lot.itemKind()));
        assertTrue(InternalShipmentPlanning.prepare(dispatched,
                state.humanPopulation().residents().get(offer.shipment().execution().actorId()),
                offer.shipment().sender(), offer.shipment().receiver(), lot.itemKind(), 8, 1201).isEmpty());
        assertEquals(dispatched, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(dispatched)));
        assertEquals(8, dispatched.inventory().fungibleResources().claims().get(offer.claim().id()).quantity());
        assertEquals(home.id(), dispatched.inventory().fungibleResources().lots().get(lot.id()).economicOwnerId());
        assertEquals(new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN), offer.shipment().itemOrder().actorSlot());
        assertFalse(ResourceSourceComposition.coldAvailable(dispatched, offer.shipment().sender()));
        var source = (ResourceSourceEndpoint.Ground) offer.shipment().sender();
        var worker = state.humanPopulation().residents().get(offer.shipment().execution().actorId());
        for (var status : List.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.SAFETY_LIMIT)) {
            try (var ignored = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, origin, target) ->
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult(status, List.of(), 0, 0, "pickup wait"))) {
                var wait = assertThrows(io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable.class,
                        () -> InternalShipmentPlanning.prepare(state, worker, source, depot.storage().orElseThrow().endpoint(), lot.itemKind(), 8, 1201));
                assertEquals(status, wait.status());
                assertTrue(ResourceHaulingPolicy.available(state, worker, 1201), "real due stock is eligible without running a route search");
            }
        }
        assertThrows(IllegalArgumentException.class, () -> InternalShipmentPlanning.prepare(state,
                state.humanPopulation().residents().get(offer.shipment().execution().actorId()),
                new ResourceSourceEndpoint.Ground(source.settlementId(), source.custody(), source.station(), source.epoch() + 1),
                depot.storage().orElseThrow().endpoint(), lot.itemKind(), 8, 1201), "stale source epochs must fail before a new claim/mission");
        assertEquals(8L, ContainerInboundCapacity.incoming(List.of(new ContainerInboundCapacity.Demand(offer.shipment().id(),
                depot.id(), lot.itemKind(), 8)), depot.id(), Optional.empty()).quantities().get(lot.itemKind()));
        assertTrue(ContainerInboundCapacity.incoming(List.of(new ContainerInboundCapacity.Demand(offer.shipment().id(),
                depot.id(), lot.itemKind(), 8)), depot.id(), Optional.of(offer.shipment().id())).isEmpty());
        var loss = new GroundResourceDestroyed(account.id(), (ResourceCustody.Ground) account.custody(), 1, home.id(),
                UUID.randomUUID(), "DISCARDED", Map.of(lot.id(), 8), Set.of(offer.claim().id()));
        var codecs = io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs.create();
        var reservedPickup = GroundResourcePlayerWithdrawal.prepare(dispatched, account.id(), UUID.randomUUID(), UUID.randomUUID(), 4);
        assertEquals(Set.of(offer.claim().id()), reservedPickup.forfeitedClaims());
        var picked = reservedPickup.apply(dispatched, home.id());
        assertEquals(Shipment.Status.ALLOCATION_WITHDRAWN, picked.shipments().shipments().get(offer.shipment().id()).status());
        assertEquals(Map.of(lot.id(), 4), picked.inventory().fungibleResources().accounts().get(account.id()).lotQuantities());
        assertFalse(picked.inventory().fungibleResources().claims().containsKey(offer.claim().id()));
        assertEquals(picked, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(picked)));
        assertEquals(loss, codecs.decode(loss.type(), codecs.encode(loss)));
        var lost = loss.apply(dispatched, home.id());
        assertFalse(due.current(lost, 1200)); assertFalse(rawRead(lost, waitingWorker, 1200).available());
        assertFalse(ResourceHaulingPolicy.available(lost,waitingWorker,1200),
                "a cached due request cannot outlive the actual observed source at the same tick");
        assertTrue(InternalShipmentStateSupport.flowAvailable(lost, account.id(), depot.id(), lot.itemKind()),
                "terminal loss releases admission without stealing or teleporting the outstanding cargo");
        assertEquals(Shipment.Status.ALLOCATION_WITHDRAWN, lost.shipments().shipments().get(offer.shipment().id()).status());
        assertFalse(lost.inventory().fungibleResources().lots().containsKey(lot.id()));
        assertFalse(lost.inventory().fungibleResources().claims().containsKey(offer.claim().id()));
        assertTrue(ResourceSourceDiscovery.localHaulSources(lost, home.id()).stream()
                .noneMatch(endpoint -> endpoint.sourceKind() == ResourceSourceEndpoint.Kind.GROUND),
                "a removed drop must disappear from the current custody view");
        assertTrue(ResourceSourceDiscovery.localHaulSources(state, home.id()).stream()
                .anyMatch(endpoint -> endpoint.sourceKind() == ResourceSourceEndpoint.Kind.GROUND),
                "independent immutable predecessor retains its observed ground source");
        assertEquals(dispatched.inventory().economics(), lost.inventory().economics());
        assertEquals(lost, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(lost)));
        assertThrows(IllegalArgumentException.class, () -> loss.apply(lost, home.id()), "a disappearance cannot be charged twice");
        assertThrows(IllegalArgumentException.class, () -> new GroundResourceDestroyed(account.id(), (ResourceCustody.Ground) account.custody(),
                1, home.id(), UUID.randomUUID(), "UNLOADED_TO_CHUNK", Map.of(lot.id(), 8), Set.of(offer.claim().id())));
    }
    private static ResidentWorkAvailabilityPort.Read rawRead(FrontierWorldState state, ResidentProfile worker, long at) throws Exception {
        try (var forbidden = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, start, target) -> {
            throw new AssertionError("raw availability acquired a route");
        })) {
            var calculation = RawHaulAvailability.prepare(state, worker, at);
            for (int turn = 0; turn < 16384; turn++) if (calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1)))
                return calculation.result().orElseThrow();
            throw new AssertionError("bounded raw stock inquiry made no progress");
        }
    }
}
