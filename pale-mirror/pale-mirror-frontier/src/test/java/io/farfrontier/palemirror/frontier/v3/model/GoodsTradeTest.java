package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*; // Canonical ledger boundary, not native/visual acceptance.
class GoodsTradeTest {

    private static void hotPickup(boolean mobile) {
        hotPickup(mobile, false);
    }
    private static void hotPickup(boolean mobile, boolean busyService) {
        var state = reserved(); var initialShipment = shipment(state);
        var asset = state.transportFleet().assets().values().stream().filter(value -> value.homeSettlementId().equals(SELLER)).findFirst().orElseThrow();
        var actor = mobile ? asset.actorId() : initialShipment.execution().actorId();
        var mobileId = asset.containerId(); var mobileAccount = ReferenceContainerCustody.scopeId(mobileId);
        var spareLot = id("lot:pickup-spare");
        if (mobile) {
            var inventory = state.inventory();
            var stocked = inventory.fungibleResources().issue(new ResourceLot(spareLot, SELLER, initialShipment.itemKind(), 4,
                    "fixture:pickup-spare", List.of()), new CustodyAccount(mobileAccount, new ResourceCustody.Container(mobileId),
                    Map.of(spareLot, 4), Map.of()));
            state = state.withInventory(inventory.withFungibleResources(stocked));
        }
        var missionId = id("mission:pickup-boundary"); var groupId = id("group:pickup-boundary");
        var shipment = mobile ? new Shipment(initialShipment.id(), initialShipment.authorization(), state.actorExecutions().next(actor,
                initialShipment.execution().activityKind(), initialShipment.id()), initialShipment.sender(), initialShipment.receiver(),
                initialShipment.sourceAccountId(), initialShipment.carriedAccountId(), initialShipment.receivingAccountId(), initialShipment.itemKind(),
                initialShipment.lotQuantities(), initialShipment.status(), initialShipment.revision()).withMobileStorage(mobileId, mobileAccount)
                .withMission(missionId) : initialShipment;
        state = atStation(state, actor, shipment.sender().station());
        // Prepared physical-boundary fixture. Current asset admission and loading are
        // covered by ownership.TransportJourneyTest and TransportSavedProvisionTest.
        if (mobile) {
            var home = ResourceSourceComposition.requireContainer(shipment.sender());
            var sponsor = new EconomicIdentity(SELLER, EconomicOwnerKind.SETTLEMENT_TREASURY);
            var mission = new TransportMission(missionId, groupId, List.of(shipment.id()), home, shipment.receiver(),
                    new TransportOrganization(sponsor, home, TransportOrganization.Itinerary.SOURCE_DELIVERY),
                    shipment.sender().station(), shipment.receiver().station(), TransportMission.Stage.LOADING, 1).withTransportAsset(actor);
            var group = new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup(groupId,
                    new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Mission(
                            io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.MissionKind.TRANSPORT, missionId),
                    List.of(new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Member(actor,
                            io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Role.CARRIER,
                            shipment.execution().activityKind(), shipment.id())),
                    io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Formation.COLUMN,
                    io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Phase.READY, 1, 0, java.util.Optional.empty());
            state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, shipment.execution()).commit(state,
                    FrontierWorldStateUpdate.begin().shipments(state.shipments().admit(shipment).admitMission(mission))
                            .transportFleet(state.transportFleet().reserve(actor, missionId)).unitGroups(state.unitGroups().admit(group)));
        } else state = shipmentFact(state, SELLER, new ShipmentDispatched(shipment));
        state = ModeledActorBodyFacts.present(state, actor);
        var lease = new AmbientActorLease(actor, state.actorLocations().get(actor).body(), new SimInstant(0), 1,
                AmbientLeaseStatus.HOT, AmbientGoalKind.WORK, state.actorLocations().get(actor).body());
        state = state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(Map.of(actor, lease)));
        var record = PhysicalReplicaRecord.expected(SOURCE, ReferenceContainerCustody.semanticKind(state, SOURCE), 7,
                ReferenceContainerCustody.canonicalFingerprint(state, SOURCE), ReferenceContainerCustody.provenance(SOURCE));
        var custody = state.replicaCustody().declare(record).observe(SOURCE, 7, 1, record.fingerprint(), record.provenance(), 7)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(SOURCE), SOURCE, ReferenceContainerCustody.PROVIDER_ID,
                        7, 7, 2, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var resources = state.inventory().fungibleResources();
        var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(SOURCE, state.inventory().availableSlots(SOURCE).getFirst()));
        resources = resources.rebind(SOURCE_ACCOUNT, 7, FungiblePhysicalObservation.bind(resources, SOURCE_ACCOUNT, 7,
                List.of(new FungiblePhysicalObservation.Stack(address, shipment.itemKind(), 64))));
        var mobileAddress = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(mobileId, 0));
        if (mobile) {
            var mobileRecord = PhysicalReplicaRecord.expected(mobileId, ReferenceContainerCustody.semanticKind(state, mobileId), 8,
                    ReferenceContainerCustody.canonicalFingerprint(state, mobileId), ReferenceContainerCustody.provenance(mobileId));
            custody = custody.declare(mobileRecord).observe(mobileId, 8, 1, mobileRecord.fingerprint(), mobileRecord.provenance(), 8)
                    .acquire(new PhysicalCustodyLease(mobileAccount, mobileId, ReferenceContainerCustody.PROVIDER_ID,
                            8, 8, 2, PhysicalCustodyLeaseStatus.ACQUIRED, null));
            resources = resources.rebind(mobileAccount, 8, FungiblePhysicalObservation.bind(resources, mobileAccount, 8,
                    List.of(new FungiblePhysicalObservation.Stack(mobileAddress, shipment.itemKind(), 4))));
        }
        state = state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody).inventory(state.inventory().withFungibleResources(resources)));
        var identity = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(ActorBodyAuthority.current(state, actor), shipment.execution());
        var step = new ShipmentPhysicalStep(shipment.status(), shipment.revision(),
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorHotObservation(identity, lease.revision()),
                MaterialSourceSelection.select(resources, shipment.itemOrder()), mobile ? 0 : -1,
                mobile ? 8 : identity.body().physicalEpoch(), shipment.lotQuantities(), mobile ? 4 : 0);
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(actor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(state.bootstrap().worldId(), actor),
                ActorContainerItemOrder.Hand.MAIN), shipment.itemKind(), 60);
        var receipt = new ShipmentHotTransferred(shipment.id(), step,
                List.of(new FungiblePhysicalObservation.Stack(address, shipment.itemKind(), 4)), mobile
                ? List.of(new FungiblePhysicalObservation.Stack(mobileAddress, shipment.itemKind(), 64)) : List.of(hand));
        var unprepared = state;
        assertThrows(IllegalArgumentException.class, () -> shipmentFact(unprepared, shipment.id(), receipt));
        assertEquals(ShipmentPhysicalStateSupport.PreparationAdmission.READY,
                ShipmentPhysicalStateSupport.preparationAdmission(state, shipment));
        // Acquisition and slot observation are separate turns in the real physical registry.
        // Restart may also restore this exact interval. It must wait without changing custody.
        var awaitingLayout = state.withInventory(state.inventory().withFungibleResources(
                resources.releaseBindings(SOURCE_ACCOUNT, 7L)));
        var layoutCodec = new FrontierWorldStateCodec();
        awaitingLayout = layoutCodec.decode(layoutCodec.encode(awaitingLayout));
        assertEquals(ShipmentPhysicalStateSupport.PreparationAdmission.WAITING_FOR_RESOURCE_LAYOUT,
                ShipmentPhysicalStateSupport.preparationAdmission(awaitingLayout, shipment));
        assertTrue(ReferenceContainerCustody.hasOperationalCustody(awaitingLayout, SOURCE));
        assertFalse(ReferenceContainerCustody.blocksCanonicalUse(awaitingLayout, SOURCE));
        var notReady = awaitingLayout;
        assertThrows(IllegalArgumentException.class, () -> ShipmentPhysicalStateSupport.prepare(notReady,
                shipment.id(), new ShipmentHotPrepared(shipment.id(), step)));
        if (busyService) {
            // Arbitration fixture: a different resident has eaten but still occupies the
            // service throat. This is not a synthetic receipt or full meal acceptance.
            var visitor = state.humanPopulation().residents().values().stream()
                    .filter(r -> r.settlementId().equals(SELLER) && !r.id().equals(actor))
                    .map(ResidentProfile::id).sorted().findFirst().orElseThrow();
            var claim = id("claim:shipment-service-incumbent");
            var meal = new ResidentMeal(visitor,
                     SELLER,
                     SOURCE,
                     shipment.sender().station(),
                     new io.farfrontier.palemirror.frontier.v3.model.MealDestination.DiningArea(new SubjectId("structure:" + SELLER.value().substring("settlement:".length()) + "-kitchen"),
                     "dining"), SOURCE_ACCOUNT, id("custody:shipment-service-incumbent"), new FoodPortion(FoodCatalog.BREAD,
                     1_000,
                        Map.of(id("lot:shipment-service-incumbent"), 1)), claim, java.util.Optional.empty(), ResidentMeal.Phase.CLEAR_ACCESS,
                                 0, java.util.Optional.empty(), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(visitor,
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, claim, 1));
            var blocked = atStation(state, visitor, shipment.sender().station());
            blocked = blocked.withChanges(FrontierWorldStateUpdate.begin().humanPopulation(blocked.humanPopulation().withMeal(meal))
                    .actorExecutions(blocked.actorExecutions().begin(meal.executionId(), meal.executionId().generation() - 1)));
            assertEquals(ShipmentPhysicalStateSupport.PreparationAdmission.WAITING_FOR_SERVICE,
                    ShipmentPhysicalStateSupport.preparationAdmission(blocked, shipment));
            var rejected = blocked;
            assertThrows(IllegalArgumentException.class, () -> ShipmentPhysicalStateSupport.prepare(rejected,
                    shipment.id(), new ShipmentHotPrepared(shipment.id(), step)));
            assertTrue(blocked.shipments().shipments().get(shipment.id()).pendingPhysicalStep().isEmpty());
            assertEquals(state.inventory(), blocked.inventory(), "waiting cannot move or lose cargo");
            var boundary = ResourceStorageAccess.at(blocked, SOURCE).accessBoundary();
            var entryRoute = serviceEntry(blocked, shipment);
            var remote = entryRoute.get(0); var outside = entryRoute.get(1);
            var waitingCourier = atStation(blocked, actor, outside);
            var movement = new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement(
                    shipment.movementOrder(), 1L,
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementContext.ShipmentLeg(
                            shipment.id(), shipment.revision()), shipment.execution());
            var provider = new io.farfrontier.palemirror.frontier.v3.process.ShipmentMovementProvider();
            var approach = provider.serviceApproach(waitingCourier, movement).orElseThrow();
            assertEquals(actor, approach.actorId());
            assertEquals(shipment.id(), approach.ownerId());
            assertFalse(ServiceAccessCoordinator.available(waitingCourier, approach),
                    "the same declared service permit gates physical approach, not only item transfer");
            var heldRoute = provider.coldSegment(waitingCourier, movement,
                    entryRoute.subList(1, entryRoute.size()));
            assertEquals(List.of(outside), heldRoute,
                    "COLD approach cannot enter another visitor's occupied service station");
            state = atStation(blocked, visitor, unprepared.actorLocations().get(visitor).supportingSurface());
            assertTrue(boundary.cleared(state.actorLocations().get(visitor).body()));
            assertEquals(ResidentMeal.Phase.CLEAR_ACCESS, state.humanPopulation().meals().get(visitor).phase());
            assertTrue(ServiceAccessCoordinator.currentDemands(state, SOURCE).stream()
                    .noneMatch(demand -> demand.identity().actorId().equals(visitor)),
                    "an unacknowledged meal exit cannot reserve a second entrance");
            var incoming = atStation(state, actor, remote);
            assertEquals(List.of(remote, outside), provider.coldSegment(incoming, movement, entryRoute),
                    "even a free door is reserved only after the visitor reaches its exterior boundary");
            var atEntrance = atStation(state, actor, outside);
            assertEquals(entryRoute.subList(1, entryRoute.size()), provider.coldSegment(atEntrance, movement,
                    entryRoute.subList(1, entryRoute.size())), () -> "the selected local visitor can enter: "
                            + ServiceAccessCoordinator.decision(atEntrance, approach));
            assertEquals(ShipmentPhysicalStateSupport.PreparationAdmission.READY,
                    ShipmentPhysicalStateSupport.preparationAdmission(state, shipment));
            // Continue the existing fully valid receipt/recovery fixture; the isolated
            // occupancy setup above did not pretend to create a real food claim.
            state = unprepared;
        }
        state = shipmentFact(state, shipment.id(), new ShipmentHotPrepared(shipment.id(), step));
        assertFalse(SourceStockClaimLoss.admissibleClaims(state, SOURCE_ACCOUNT).contains(CLAIM));
        assertFalse(SourceStockClaimLoss.canDepart(state, SOURCE_ACCOUNT, shipment.itemKind(), 64));
        assertFalse(ActorSpatialCourtesy.assess(state, shipment.execution()).ready(),
                "courtesy cannot displace a carrier during an unresolved physical pickup");
        assertTrue(ContainerPhysicalAuthorityComposition.pending(state, SOURCE));
        if (mobile) {
            assertTrue(ContainerPhysicalAuthorityComposition.pending(state, mobileId),
                    "the prepared transfer fences actual mutation, independently of a free-slot planning hint");
        }
        var prepared = state;
        if (mobile) ShipmentDeathEffectsTest.checkPreparedMobileDeath(prepared, receipt);
        assertThrows(IllegalArgumentException.class, () -> ModeledActorBodyFacts.unloaded(prepared, actor));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        if (mobile) {
            var restored = state;
            var falseLayout = new ShipmentHotTransferred(shipment.id(), step, receipt.remainingSource(),
                    List.of(new FungiblePhysicalObservation.Stack(mobileAddress, shipment.itemKind(), 63)));
            assertThrows(IllegalArgumentException.class, () -> shipmentFact(restored, shipment.id(), falseLayout));
        }
        state = shipmentFact(state, shipment.id(), receipt);
        assertEquals(Shipment.Status.CARRYING, state.shipments().shipments().get(shipment.id()).status());
        assertTrue(ActorSpatialCourtesy.assess(state, shipment.execution()).ready());
        assertEquals(SELLER, state.inventory().fungibleResources().lots().get(LOT).economicOwnerId());
        assertEquals(mobile ? Map.of(LOT, 60, spareLot, 4) : Map.of(LOT, 60),
                state.inventory().fungibleResources().accounts().get(shipment.carriedAccountId()).lotQuantities());
        var committed = state;
        assertThrows(IllegalArgumentException.class, () -> shipmentFact(committed, shipment.id(), receipt));
        if (mobile) {
            assertEquals(Map.of(CLAIM, 60), state.inventory().fungibleResources().accounts().get(mobileAccount).claimQuantities());
            assertTrue(state.reservedContainerSlots(mobileId).isEmpty());
            assertEquals(state, codec.decode(codec.encode(state)));
            return;
        }
        assertThrows(IllegalArgumentException.class, () -> ModeledActorBodyFacts.unloaded(committed, actor));
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.release(
                io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.transition(committed, actor, AmbientLeaseStatus.DRAINING),
                new AmbientLeaseReleased(actor, committed.actorLocations().get(actor).body(), committed.actorLocations().get(actor).condition().health())),
                "projection must retain custody until the owner acknowledges its saved cargo hand, even if ACTOR runs before EFFECT");
        state = shipmentFact(state, shipment.id(), new ShipmentHandCustodyObserved(shipment.id(), identity,
                ShipmentHandCustodyObserved.Boundary.SAVED_DEPARTURE, hand));
        assertEquals(Map.of(LOT, 60), state.inventory().fungibleResources().accounts().get(shipment.carriedAccountId()).lotQuantities());
        assertTrue(state.inventory().fungibleResources().bindings().values().stream()
                .noneMatch(binding -> binding.accountId().equals(shipment.carriedAccountId())));
        state = io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.transition(state, actor, AmbientLeaseStatus.DRAINING);
        state = io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.release(state,
                new AmbientLeaseReleased(actor, state.actorLocations().get(actor).body(), state.actorLocations().get(actor).condition().health()));
        state = ModeledActorBodyFacts.unloaded(state, actor);
        assertEquals(shipment.execution(), state.actorExecutions().actors().get(actor).current().orElseThrow());
        assertEquals(state, codec.decode(codec.encode(state)));
    }
    static final SubjectId SELLER = id("settlement:1"), BUYER = id("settlement:2");
    private static final SubjectId SOURCE = FrontierWorldState.depotId(SELLER), RECEIVER = FrontierWorldState.depotId(BUYER);
    private static final SubjectId SOURCE_ACCOUNT = ReferenceContainerCustody.scopeId(SOURCE), RECEIVER_ACCOUNT = ReferenceContainerCustody.scopeId(RECEIVER);
    static final SubjectId LOT = id("lot:bootstrap-1-wheat"), CLAIM = id("claim:goods-wheat"), CONTRACT = id("contract:goods-wheat");
    static final SubjectId HOLD = id("reservation:goods-wheat"), SELL_ORDER = id("order:goods-sell"), BUY_ORDER = id("order:goods-buy");
    private static final GoodsTradeParty SELLER_PARTY = new GoodsTradeParty(SELLER, EconomicOwnerKind.SETTLEMENT_TREASURY);
    private static final GoodsTradeParty BUYER_PARTY = new GoodsTradeParty(BUYER, EconomicOwnerKind.SETTLEMENT_TREASURY);
    static final FixedScalar PRICE = FixedScalar.whole(1);

    static FrontierWorldState applyEvents(FrontierWorldState state, List<ProposedEvent> events, long tick, String family) {
        FrontierWorldRuntimeDefinition.processRegistry().validateEmissions(family, events);
        // Kernel schedule effects belong to the engine's due index, not the world reducer.
        // This focused journey checks actual route/pose/custody transitions; not an engine/WAL run.
        for (var event : events) if (!(event.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect))
            state = factForFamily(state, event.subject(), event.payload(), tick, family);
        return state;
    }









    static FrontierWorldState breadReserved() {
        FrontierWorldState state = initial(); var resources = state.inventory().fungibleResources();
        resources = resources.destroy(SOURCE_ACCOUNT, Map.of(LOT, 64), Map.of());
        SubjectId bread = id("lot:trade-bread");
        int quantity = SettlementFoodPolicy.reserveRequirement(state, SELLER, 0L) + 60;
        resources = resources.issue(new ResourceLot(bread, SELLER, "minecraft:bread", quantity, "fixture:trade-bread", List.of()),
                new CustodyAccount(SOURCE_ACCOUNT, new ResourceCustody.Container(SOURCE), Map.of(bread, quantity), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        state = fact(state, SELLER, new GoodsTradeOrderPlaced(new GoodsTradeOrder(SELL_ORDER, SELLER_PARTY,
                GoodsTradeOrder.Side.SELL, SOURCE, "minecraft:bread", 60, 0, PRICE, 10_000)));
        state = fact(state, BUYER, new GoodsTradeOrderPlaced(new GoodsTradeOrder(BUY_ORDER, BUYER_PARTY,
                GoodsTradeOrder.Side.BUY, RECEIVER, "minecraft:bread", 60, 0, PRICE, 10_000)));
        var contract = new GoodsTradeContract(CONTRACT, SELL_ORDER, BUY_ORDER, SELLER_PARTY, BUYER_PARTY, new GoodsTradeFulfillment(GoodsTradeFulfillment.Mode.SELLER_DELIVERY, SELLER_PARTY),
                SOURCE, RECEIVER, "minecraft:bread", 60, PRICE, HOLD, 0, Map.of(CLAIM, 60), Map.of());
        state = fact(state, SELLER, new GoodsTradeReserved(contract, List.of(new GoodsTradeStockAllocation(SOURCE_ACCOUNT,
                new ClaimAllocation(CLAIM, CONTRACT, SELLER, "minecraft:bread", 60, Map.of(bread, 60), ClaimPurpose.GOODS_TRADE),
                GoodsTradeStockAllocation.Authority.COLD, 0))));
        return state;
    }






    static FrontierWorldState initial() {
        return GoodsTradeFixtureStores.prepare(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:goods-trade-core"), 17)), List.of(SOURCE, RECEIVER));
    }



    static Shipment shipment(FrontierWorldState state) {
        SubjectId shipment = id("shipment:goods-first");
        SubjectId actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(actor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.COURIER, shipment,
                state.actorExecutions().generation(actor) + 1);
        return new Shipment(shipment, new ResourceClaimDelegation(ResourceClaimDelegation.Kind.GOODS_CONTRACT_SHIPMENT,
                CLAIM, CONTRACT, shipment, 0), execution,
                ResourceStorageAccess.at(state, SOURCE).endpoint(), ResourceStorageAccess.at(state, RECEIVER).endpoint(),
                SOURCE_ACCOUNT, id("custody:shipment-carried"), RECEIVER_ACCOUNT, "minecraft:wheat", Map.of(LOT, 60),
                Shipment.Status.AWAITING_LOAD, 1);
    }
    static FrontierWorldState shipmentFact(FrontierWorldState state, SubjectId subject, FrontierPayload payload) {
        if (payload instanceof ShipmentHotTransferred transferred) return ShipmentConfirmationFixture.apply(state, transferred);
        return factForFamily(state, subject, payload, 0, "shipments");
    }
    static GoodsTradeOrder sellOrder() {
        return new GoodsTradeOrder(SELL_ORDER, SELLER_PARTY, GoodsTradeOrder.Side.SELL, SOURCE,
                "minecraft:wheat", 60, 0, PRICE, 10_000);
    }
    static GoodsTradeOrder buyOrder() {
        return new GoodsTradeOrder(BUY_ORDER, BUYER_PARTY, GoodsTradeOrder.Side.BUY, RECEIVER,
                "minecraft:wheat", 60, 0, FixedScalar.whole(3), 10_000);
    }
    static GoodsTradeReserved reservation() {
        var contract = new GoodsTradeContract(CONTRACT, SELL_ORDER, BUY_ORDER, SELLER_PARTY, BUYER_PARTY, new GoodsTradeFulfillment(GoodsTradeFulfillment.Mode.SELLER_DELIVERY, SELLER_PARTY), SOURCE, RECEIVER,
                "minecraft:wheat", 60, PRICE, HOLD, 0, Map.of(CLAIM, 60), Map.of());
        var claim = new ClaimAllocation(CLAIM, CONTRACT, SELLER, "minecraft:wheat", 60, Map.of(LOT, 60), ClaimPurpose.GOODS_TRADE);
        return new GoodsTradeReserved(contract, List.of(new GoodsTradeStockAllocation(SOURCE_ACCOUNT, claim,
                GoodsTradeStockAllocation.Authority.COLD, 0)));
    }
    static FrontierWorldState reserved() {
        return fact(fact(fact(initial(), SELLER, new GoodsTradeOrderPlaced(sellOrder())), BUYER,
                new GoodsTradeOrderPlaced(buyOrder())), SELLER, reservation());
    }
    static FrontierWorldState arrive(FrontierWorldState state) { return arrive(state, CLAIM, 60); }
    static FrontierWorldState arrive(FrontierWorldState state, SubjectId claim, int quantity) {
        // Shared COLD handoff fixture at declared stations. Body placement is test setup,
        // not navigation, elapsed travel or native unloading acceptance.
        SubjectId actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        SubjectId carried = id("custody:goods-courier");
        SurfaceAnchor sourceStation = station(state, SELLER), receiverStation = station(state, BUYER);
        state = atStation(state, actor, sourceStation);
        var taking = new ActorContainerItemOrder(CONTRACT, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(SOURCE_ACCOUNT, new ResourceCustody.Container(SOURCE),
                        carried, new ResourceCustody.Actor(actor), java.util.Optional.of(claim), "minecraft:wheat", Map.of(LOT, quantity)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), sourceStation,
                ActorContainerItemOrder.Hand.MAIN, 0, 1);
        FrontierWorldState loaded = state.withInventory(ActorItemCustody.transferCold(state, taking));
        FrontierReferenceClosure.validateTransition(state, loaded, List.of());
        loaded = atStation(loaded, actor, receiverStation);
        var placing = new ActorContainerItemOrder(CONTRACT, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried, new ResourceCustody.Actor(actor),
                        RECEIVER_ACCOUNT, new ResourceCustody.Container(RECEIVER), java.util.Optional.of(claim), "minecraft:wheat", Map.of(LOT, quantity)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(RECEIVER), receiverStation,
                ActorContainerItemOrder.Hand.MAIN, 1, 1);
        FrontierWorldState arrived = loaded.withInventory(ActorItemCustody.transferCold(loaded, placing));
        FrontierReferenceClosure.validateTransition(loaded, arrived, List.of()); return arrived;
    }
    private static SurfaceAnchor station(FrontierWorldState state, SubjectId settlementId) {
        return ResourceStorageAccess.at(state, FrontierWorldState.depotId(settlementId)).endpoint().station();
    }
    private static List<SurfaceAnchor> serviceEntry(FrontierWorldState state, Shipment shipment) {
        var endpoint = ResourceSourceComposition.requireContainer(shipment.sender());
        var knowledge = ShipmentEndpointComposition.knowledge(state, List.of(endpoint)).forActor(state, shipment.execution().actorId());
        var boundary = ServiceAccessCoordinator.boundary(state, endpoint.containerId());
        var exterior = ShipmentEndpointComposition.exteriorApproach(state, endpoint);
        var starts = knowledge.localMovementRoutes(exterior).keySet().stream()
                .sorted(java.util.Comparator.comparingLong((SurfaceAnchor point) -> point.manhattanDistance(endpoint.station())).reversed()
                        .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
        for (var start : starts) {
            try {
                var route = knowledge.plannedBetween(start, endpoint.station());
                int entry = boundary.firstEntry(route);
                if (entry >= 2) return List.copyOf(route.subList(entry - 2, route.size()));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { /* another known exterior contact may connect */ }
        }
        throw new IllegalArgumentException("storage fixture has no known two-edge service entrance");
    }
    private static FrontierWorldState atStation(FrontierWorldState state, SubjectId actor, SurfaceAnchor station) {
        var actors = new java.util.HashMap<>(state.actorLocations());
        actors.put(actor, actors.get(actor).withBody(BodyPosition.above(station)));
        return state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors));
    }
    static GoodsTradeAcceptance receipt(String id, long revision, int quantity, String child) {
        return new GoodsTradeAcceptance(id(id), CONTRACT, revision,
                new ResourceTitleTransfer(RECEIVER_ACCOUNT, CLAIM, SELLER, BUYER, Map.of(LOT, quantity), Map.of(LOT, id(child))));
    }
    static FrontierWorldState fact(FrontierWorldState state, SubjectId actor, FrontierPayload payload) {
        return fact(state, actor, payload, 0);
    }
    private static FrontierWorldState fact(FrontierWorldState state, SubjectId actor, FrontierPayload payload, long atTick) {
        return factForFamily(state, actor, payload, atTick, "goods-trade");
    }
    static FrontierWorldState factForFamily(FrontierWorldState state, SubjectId actor, FrontierPayload payload, long atTick, String family) {
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        var emitted = new ProposedEvent(actor, payload);
        FrontierWorldRuntimeDefinition.processRegistry().validateEmissions(family, List.of(emitted));
        var decoded = codecs.decode(emitted.payload().type(), codecs.encode(emitted.payload()));
        assertEquals(emitted.payload(), decoded);
        var command = new CommandId("command:goods-reduce");
        var event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:goods-reduce"),
                new TransactionId("transaction:goods-reduce"), state.bootstrap().worldId(), new Revision(1), new SimInstant(atTick),
                emitted.subject(), CauseChain.root(command), decoded);
        var next = FrontierWorldRuntimeDefinition.reduce(state, event);
        FrontierReferenceClosure.validateTransition(state, next, List.of()); return next;
    }
    private static SubjectId id(String value) { return new SubjectId(value); }
}
