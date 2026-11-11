package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class InternalShipmentTest {
    @Test void receivedStockPublishesIndependentlyAndRebasesOnlyItsWakeWithoutDoubleAcceptance() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var id = shipment.id(); var actor = shipment.execution().actorId();
        state = state.withActorBody(actor, shipment.sender().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, id, id, 1, Shipment.Status.AWAITING_LOAD);
        shipment = state.shipments().shipments().get(id);
        state = state.withActorBody(actor, shipment.receiver().station().standingBody());
        // The actual delivery owner produces the addressed acknowledgement.
        var events = io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.plan(state,
                io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(id, 100), 100);
        var due = events.stream().map(ProposedEvent::payload)
                .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created::action)
                .filter(action -> action.kind().equals("frontier.internal_shipment_receive")).findFirst().orElseThrow();
        state = ShipmentStateSupport.transferCold(state, id, id, shipment.revision(), Shipment.Status.CARRYING);
        var runtime = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.processRegistry();
        var work = io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.adviceScheduled(runtime,
                state, due, due.dueAt()).orElseThrow();
        assertEquals(shipment.receiver().settlementId(), work.executionOwner().subject());
        var result = work.prepare();
        var foreign = state.bootstrap().settlements().get(1).id(); var store = FrontierWorldState.depotId(foreign);
        var item = new ExactItemStack(new SubjectId("item:foreign-receipt-interference"), foreign, "minecraft:wooden_sword", 1,
                new InventoryCustody.ContainerSlot(store, state.inventory().firstFreeSlot(store).orElseThrow()));
        var changed = state.withInventory(state.inventory().store(item));
        var at = new SimInstant(due.dueAt().ticks() + 50);
        var ready = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready.class,
                result.revalidate(changed, at).orElseThrow());
        var publication = ready.prepare().get();
        var receipt = publication.stream().map(ProposedEvent::payload).filter(InternalShipmentReceived.class::isInstance)
                .map(InternalShipmentReceived.class::cast).findFirst().orElseThrow();
        var accepted = InternalShipmentStateSupport.receive(changed, id, receipt);
        var delivered = accepted.shipments().shipments().get(id);
        assertEquals(3, accepted.inventory().fungibleResources().unclaimedQuantity(
                delivered.receivingAccountId(), delivered.receiver().settlementId(), delivered.itemKind()));
        assertEquals(item, accepted.inventory().items().get(item.id()));
        assertTrue(publication.stream().map(ProposedEvent::payload)
                .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled.class::cast)
                .anyMatch(effect -> effect.replacement().dueAt().ticks() == at.ticks() + 1),
                "fresh wake is constructed by the receipt owner, not by retimestamping old events");
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(accepted));
        assertTrue(result.revalidate(recovered, new SimInstant(at.ticks() + 1)).isEmpty(), "an acknowledged receipt cannot publish twice");
        var allocation = state.shipments().shipments().get(id).reception().orElseThrow().claimId();
        var predecessor = state;
        var withdrawn = FrontierWorldState.duringUnpublishedTransition(() -> predecessor.withInventory(
                predecessor.inventory().withFungibleResources(predecessor.inventory().fungibleResources().releaseClaims(Set.of(allocation)))));
        assertTrue(result.revalidate(withdrawn, at).isEmpty(), "an unchanged shipment cannot hide a withdrawn resource claim");
    }

    @Test void unchangedShipmentCannotReuseProofAfterItsClaimOrCargoCustodyChanges() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var ledger = state.inventory().fungibleResources();
        var account = ledger.accounts().get(shipment.sourceAccountId());
        var elsewhere = new ResourceCustody.Actor(shipment.execution().actorId());
        var relocated = new CustodyAccount(account.id(), elsewhere, account.lotQuantities(), account.claimQuantities());
        var moved = new FungibleResourceLedger(ledger.lots(), ledger.claims(),
                ImmutableLookupMap.withEntry(ledger.accounts(), account.id(), relocated), ledger.bindings());
        for (var resources : List.of(ledger.releaseClaims(Set.of(shipment.authorization().claimId())), moved)) {
            ShipmentStateSupport.validate(state); // Warm successful evidence before each independent changed dependency.
            var preview = FrontierWorldState.duringUnpublishedTransition(() -> state.withChanges(
                    FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(resources))));
            assertSame(state.shipments(), preview.shipments());
            assertThrows(IllegalArgumentException.class, () -> ShipmentStateSupport.validate(preview));
            var validation = assertThrows(IllegalArgumentException.class, () -> ShipmentRelationships.validate(preview));
            var projection = assertThrows(IllegalArgumentException.class, () -> ShipmentRelationships.collect(preview, new ArrayList<>()));
            assertEquals(projection.getMessage(), validation.getMessage(), "ordinary validation retains the diagnostic owner's custody rejection");
            assertThrows(IllegalArgumentException.class, () -> ImmutableInvariantCheck.full(() -> {
                ShipmentStateSupport.validate(preview); return null;
            }));
            assertDoesNotThrow(() -> ShipmentStateSupport.validate(state), "failed fork cannot poison predecessor evidence");
        }
        var codec = new FrontierWorldStateCodec();
        assertDoesNotThrow(() -> ShipmentStateSupport.validate(codec.decode(codec.encode(state))));
    }
    @Test void arrivedCourierWaitsForItsServiceBoundaryInsteadOfSleepingUntilPolicyReview() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var parcel = fixture.shipment();
        var actor = parcel.execution().actorId();
        state = state.withActorBody(actor, parcel.sender().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, parcel.id(), parcel.id(), 1, Shipment.Status.AWAITING_LOAD);
        parcel = state.shipments().shipments().get(parcel.id());
        state = state.withActorBody(actor, parcel.receiver().station().standingBody());
        var due = io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(parcel.id(), 500L);
        assertFalse(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.held(state, due));
        var other = state.humanPopulation().residents().values().stream()
                .filter(r -> !r.id().equals(actor)).findFirst().orElseThrow().id();
        var point = parcel.receiver().containerId();
        var occupied = ServiceAccessCoordinator.boundary(state, point).occupiedSurfaces().iterator().next();
        state = state.withActorBody(other, occupied.standingBody());
        var execution = state.actorExecutions().next(other, ActorActivityKind.SERVICE_EXIT, other);
        var movement = new ActorMovement(new MovementOrder(other, other, 0, 1,
                List.of(new SurfaceAnchor(occupied.support().offset(8, 0, 0))), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION), 500L,
                new ActorMovementContext.ServiceExit(ServiceBoundaryComposition.declaration(state, point).identity()), execution);
        var waiting = state.withChanges(FrontierWorldStateUpdate.begin().actorMovements(Map.of(other, movement))
                .actorExecutions(state.actorExecutions().begin(execution, execution.generation() - 1)));
        assertFalse(ShipmentStateSupport.coldTransferAvailable(waiting, parcel));
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.held(waiting, due),
                "an occupied endpoint is an event wait, not a transportReviewInterval retry");
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.wakeDependencies(waiting, due).contains(point));
        var cleared = waiting.withActorBody(other, occupied.standingBody().offset(8, 0, 0));
        assertTrue(ServiceAccessCoordinator.wakePoints(waiting, cleared).contains(point));
        assertFalse(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.held(cleared, due));
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.plan(cleared, due, 501L).stream()
                .anyMatch(e -> e.payload() instanceof ShipmentColdTransferred));
        var codec = new FrontierWorldStateCodec();
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.held(codec.decode(codec.encode(waiting)), due));
    }
    @Test void fullStationRetainsAnUnreadyApproachAndResumesAdmissionWhenCapacityReturns() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var actor = shipment.execution().actorId(); var id = shipment.id();
        state = state.withActorBody(actor, shipment.sender().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, id, id, 1, Shipment.Status.AWAITING_LOAD);
        shipment = state.shipments().shipments().get(id);
        var movement = new ActorMovement(shipment.movementOrder(), 2,
                new ActorMovementContext.ShipmentLeg(id, shipment.revision()), shipment.execution());
        state = io.farfrontier.palemirror.frontier.v3.process.ActorMovementProcess.reduceStarted(state, actor,
                new ActorMovementStarted(movement));
        var lot = new SubjectId("lot:full-station-fixture"); var account = new SubjectId("custody:full-station-fixture");
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(lot, shipment.receiver().settlementId(),
                shipment.itemKind(), 64, "test:station-full", List.of()),
                new CustodyAccount(account, shipment.receiver().custody(), Map.of(lot, 64), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(ledger));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        var access = io.farfrontier.palemirror.frontier.v3.process.ActorMovementProviders.require(movement)
                .serviceApproach(state, movement).orElseThrow();
        ServiceAccessCoordinator.requireDeclared(state, access);
        assertTrue(ShipmentStateSupport.coldTransferLots(state, shipment).isEmpty());
        assertFalse(ServiceAccessCoordinator.available(state, access), "capacity wait cannot enter or erase the current journey");
        var before = state.inventory();
        var route = List.of(state.actorLocations().get(actor).supportingSurface());
        assertEquals(route, ServiceApproachSegments.bounded(state, Optional.of(access), route));
        assertEquals(before, state.inventory(), "access checks are read-only");
        state = state.withInventory(state.inventory().withFungibleResources(
                state.inventory().fungibleResources().destroy(account, Map.of(lot, 64), Map.of())));
        ServiceAccessCoordinator.requireDeclared(state, access);
        assertTrue(ServiceAccessCoordinator.available(state, access), "the same journey can enter after external capacity release");
    }

    @Test void fuelForecastUsesTheDeclaredDeliveryCompartmentNotTheCargoKind() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var fuel = fixture.shipment();
        var receiver = (ShipmentEndpoint.ProductionPort) fuel.receiver();
        assertEquals(4800, ProductionStationEnergy.unlitFuelTicks(state, receiver.spec().id()));
        var before = state;
        var promised = InternalShipmentStorageDemand.pending(state, receiver.containerId()).getFirst();
        assertEquals(ContainerSectionId.FUEL, promised.section());
        assertTrue(InternalShipmentStorageDemand.pending(state, fuel.sender().container().orElseThrow()).isEmpty());
        var input = new ShipmentEndpoint.ProductionPort(receiver.settlementId(), receiver.spec(),
                ActorContainerItemOrder.StationPort.INPUT, receiver.exteriorApproach());
        var material = new Shipment(fuel.id(), fuel.authorization(), fuel.execution(), fuel.sender(), input,
                fuel.sourceAccountId(), fuel.carriedAccountId(), ContainerResourceAccounts.id(input.custody()),
                fuel.itemKind(), fuel.lotQuantities(), fuel.status(), fuel.revision());
        state = state.withChanges(FrontierWorldStateUpdate.begin().shipments(
                new ShipmentState(Map.of(material.id(), material), state.shipments().missions())));
        assertEquals(0, ProductionStationEnergy.unlitFuelTicks(state, receiver.spec().id()),
                "combustible cargo addressed to INPUT must never back FUEL");
        assertEquals(ContainerSectionId.INPUT, InternalShipmentStorageDemand.pending(state, receiver.containerId()).getFirst().section());
        assertEquals(List.of(promised), InternalShipmentStorageDemand.pending(before, receiver.containerId()), "receiver index follows each immutable branch");
    }

    private RetargetFixture machineSupplyFixture() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:machine-supply"),
                20260918065L, FrontierRulesets.fuelledQuarryGraybox()));
        var home = state.bootstrap().settlements().getFirst();
        var station = ProductionStationSpec.grayboxBakery(home.structures().stream()
                .filter(value -> value.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow());
        var source = GoodsParticipantDeclarations.endpoint(home);
        var account = FungibleResourceCustodySupport.accountAtContainer(state, source.containerId()).orElseThrow();
        var lots = FungibleResourceCustodySupport.selectAtAccount(state.inventory().fungibleResources(),
                account.id(), home.id(), "minecraft:coal", 3).orElseThrow().lotQuantities();
        var facility = home.structures().stream().filter(value -> value.id().equals(station.facilityId())).findFirst().orElseThrow();
        var receiver = new ShipmentEndpoint.ProductionPort(home.id(), station, ActorContainerItemOrder.StationPort.FUEL,
                SettlementWorkshopServicePort.forWorkshop(facility).exteriorApproach());
        var worker = SettlementWorkforce.candidates(state, home.id(), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS).getFirst();
        var id = new SubjectId("shipment:test-machine-supply"); var claim = new SubjectId("claim:test-machine-supply");
        var shipment = new Shipment(id, new ResourceClaimDelegation(ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT,
                claim, home.id(), id, 1), state.actorExecutions().next(worker.id(), ActorActivityKind.COURIER, id),
                source, receiver, account.id(), new SubjectId("custody:test-machine-supply-carrier"),
                ReferenceContainerCustody.scopeId(station.containerId()), "minecraft:coal", lots, Shipment.Status.AWAITING_LOAD, 1);
        state = InternalShipmentStateSupport.dispatch(state, home.id(), new InternalShipmentDispatched(shipment,
                new ClaimAllocation(claim, home.id(), home.id(), shipment.itemKind(), 3, lots, ClaimPurpose.INTERNAL_LOGISTICS)));
        return new RetargetFixture(state, shipment);
    }
    @Test void machineSupplyKeepsItsExactPortAndExecutesInsteadOfSeekingAnotherWarehouse() {
        var fixture = machineSupplyFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var id = shipment.id(); var actor = shipment.execution().actorId(); var source = shipment.sender();
        var receiver = (ShipmentEndpoint.ProductionPort) shipment.receiver(); var station = receiver.spec();
        var codec = new FrontierWorldStateCodec();
        state = codec.decode(codec.encode(state));
        assertTrue(ShipmentStorageRetargeted.retainedAvailable(state, shipment), "a surviving machine remains the exact supply destination");
        assertTrue(ShipmentStorageRetargeted.eligible(state, shipment).isEmpty());
        assertTrue(io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.plan(state,
                io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(id, 1), 1).stream()
                .anyMatch(event -> event.payload() instanceof ActorMovementStarted), "fuel courier must begin its ordinary pickup journey");
        state = state.withActorBody(actor, source.station().standingBody());
        state = ShipmentStateSupport.transferCold(state, id, id, 1, Shipment.Status.AWAITING_LOAD);
        state = codec.decode(codec.encode(state));
        assertTrue(ShipmentStorageRetargeted.retainedAvailable(state, state.shipments().shipments().get(id)));
        state = state.withActorBody(actor, receiver.station().standingBody());
        state = ShipmentStateSupport.transferCold(state, id, id, 2, Shipment.Status.CARRYING);
        var delivered = state.shipments().shipments().get(id);
        state = InternalShipmentStateSupport.receive(state, id,
                new InternalShipmentReceived(id, delivered.revision(), delivered.reception().orElseThrow().id()));
        assertEquals(3, state.inventory().fungibleResources().unclaimedQuantity(
                delivered.receivingAccountId(), receiver.settlementId(), shipment.itemKind()));
        assertEquals(state, codec.decode(codec.encode(state)));
    }

    @Test void machineReplacementRetargetsUnpickedOrCarriedSupplyOnlyToTheSameFacilityPortAndReplaysWithoutSearching() throws Exception {
        for (boolean carried : List.of(false, true)) {
            var fixture = machineSupplyFixture(); var state = fixture.state(); var shipment = fixture.shipment();
            var old = (ShipmentEndpoint.ProductionPort) shipment.receiver(); var actor = shipment.execution().actorId();
            state = state.withActorBody(actor, shipment.sender().station().standingBody());
            if (carried) {
                state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(), 1, Shipment.Status.AWAITING_LOAD);
                shipment = state.shipments().shipments().get(shipment.id());
            }
            var cargoBefore = state.inventory().fungibleResources();
            var replacementPolicy = ShipmentEndpointComposition.replacementPolicy(old);
            assertFalse(replacementPolicy.admits(state, shipment, GoodsParticipantDeclarations.endpoint(
                    FrontierWorldStateSupport.settlement(state.bootstrap(), old.settlementId()))));
            var position = state.inventory().surfaces().get(old.containerId()).position();
            state = state.withInventory(state.inventory().withSurfaceStatus(old.containerId(), ContainerSurfaceStatus.PREPARED)
                    .withSurfaceStatus(old.containerId(), ContainerSurfaceStatus.ACTIVE).withSurfaceStatus(old.containerId(), ContainerSurfaceStatus.RETIRED));
            state = new ProductionStationRetired(old.spec().id(), 1).apply(state, old.spec().id());
            assertFalse(ShipmentStorageRetargeted.retainedAvailable(state, shipment));
            assertTrue(ShipmentStorageRetargeted.eligible(state, shipment).isEmpty(), "absence waits without discarding in-flight fuel");
            var spec = new ProductionStationSpec(new SubjectId("station:resupplied-machine"), old.spec().facilityId(),
                    new SubjectId("container:resupplied-machine"), old.spec().equipmentType(), old.spec().capability(), old.spec().workplaceId(),
                    old.station(), old.spec().socketSurface(), old.spec().facing(), old.spec().inputSlots(), old.spec().outputSlot(), old.spec().fuelSlot(), old.spec().maintenanceSlot());
            var record = new ContainerRecord(spec.containerId(), old.settlementId(), spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION,
                    Optional.of(spec), Optional.empty());
            state = new ProductionStationInstalled(record, position, List.of()).apply(state, spec.id(), BakeryStationInstallation::installed);
            state = state.withInventory(state.inventory().withSurfaceStatus(spec.containerId(), ContainerSurfaceStatus.ACTIVE));
            var event = ShipmentStorageRetargeted.eligible(state, shipment).orElseThrow();
            var payloads = FrontierWorldPayloadCodecs.create();
            var decoded = (ShipmentStorageRetargeted) payloads.decode(event.type(), payloads.encode(event));
            var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
            try (var ignored = PedestrianRoutePlanning.bind((geometry, origin, target) -> {
                fail("receiver replacement replay must not search"); return null;
            })) { state = decoded.apply(state, shipment.id()); }
            shipment = state.shipments().shipments().get(shipment.id());
            var next = (ShipmentEndpoint.ProductionPort) shipment.receiver();
            assertEquals(spec, next.spec()); assertEquals(old.port(), next.port());
            assertEquals(cargoBefore, state.inventory().fungibleResources());
            if (!carried) {
                state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(), shipment.revision(), Shipment.Status.AWAITING_LOAD);
                shipment = state.shipments().shipments().get(shipment.id());
            }
            state = state.withActorBody(actor, next.station().standingBody());
            state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(), shipment.revision(), Shipment.Status.CARRYING);
            shipment = state.shipments().shipments().get(shipment.id());
            state = InternalShipmentStateSupport.receive(state, shipment.id(), new InternalShipmentReceived(shipment.id(),
                    shipment.revision(), shipment.reception().orElseThrow().id()));
            assertEquals(3, state.inventory().fungibleResources().unclaimedQuantity(
                    shipment.receivingAccountId(), old.settlementId(), shipment.itemKind()));
            assertEquals(state, codec.decode(codec.encode(state)));
        }
    }

    private record RetargetFixture(FrontierWorldState state, Shipment shipment) { }
    @Test void retargetDuringAnActiveJourneyOwnsExactlyOneShipmentContinuation() {
        var fixture = retargetFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var origin = KnownPedestrianGround.forFrontier(state).at(
                FrontierWorldStateSupport.settlement(state.bootstrap(), shipment.receiver().settlementId()).anchor().x() + 20,
                FrontierWorldStateSupport.settlement(state.bootstrap(), shipment.receiver().settlementId()).anchor().z() + 20);
        state = state.withActorBody(shipment.execution().actorId(), origin.standingBody());
        var movement = new ActorMovement(shipment.movementOrder(), 10,
                new ActorMovementContext.ShipmentLeg(shipment.id(), shipment.revision()), shipment.execution());
        state = io.farfrontier.palemirror.frontier.v3.process.ActorMovementProcess.reduceStarted(state,
                shipment.execution().actorId(), new ActorMovementStarted(movement));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        var action = io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(shipment.id(), 20);
        var events = io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.plan(state, action, 20);
        assertEquals(1, events.stream().filter(e -> e.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled r
                && r.scheduleId().equals(action.id())).count());
        assertTrue(events.stream().anyMatch(e -> e.payload() instanceof ActorMovementInterrupted));
        assertTrue(events.stream().anyMatch(e -> e.payload() instanceof ShipmentStorageRetargeted));
    }
    private RetargetFixture retargetFixture() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:haul-retarget"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r6")));
        var site = state.extractionSites().deposits().values().iterator().next().site();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), site.settlementId());
        var source = new SubjectId("custody:test-retarget-source"); var lot = new SubjectId("lot:test-retarget");
        var ledger = state.inventory().fungibleResources().issue(
                new ResourceLot(lot, home.id(), "minecraft:cobblestone", 10, "retarget-source", List.of()),
                new CustodyAccount(source, new ResourceCustody.Container(QuarryStorageFixture.container(state, site)), Map.of(lot, 10), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(ledger));
        var worker = SettlementWorkforce.candidates(state, home.id(), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS).getFirst();
        var receiver = GoodsParticipantDeclarations.endpoint(home);
        var receiving = FungibleResourceCustodySupport.accountAtContainer(state, receiver.containerId()).map(CustodyAccount::id)
                .orElseGet(() -> ReferenceContainerCustody.scopeId(receiver.containerId()));
        var id = new SubjectId("shipment:test-retarget"); var claim = new SubjectId("claim:test-retarget");
        var shipment = new Shipment(id, new ResourceClaimDelegation(ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT,
                claim, home.id(), id, 1), state.actorExecutions().next(worker.id(), ActorActivityKind.COURIER, id),
                new ShipmentEndpoint.ExtractiveSite(home.id(), site.id(), QuarryStorageFixture.container(state, site), site.layout().storagePort()), receiver,
                source, new SubjectId("custody:test-retarget-carrier"), receiving, "minecraft:cobblestone", Map.of(lot, 10),
                Shipment.Status.AWAITING_LOAD, 1);
        state = InternalShipmentStateSupport.dispatch(state, home.id(), new InternalShipmentDispatched(shipment,
                new ClaimAllocation(claim, home.id(), home.id(), shipment.itemKind(), 10, Map.of(lot, 10), ClaimPurpose.INTERNAL_LOGISTICS)));
        // Exact ordinary boundary: old receiver is unavailable, observed new warehouse is active.
        state = state.withActorBody(worker.id(), receiver.station().standingBody());
        state = state.withInventory(state.inventory().withSurfaceStatus(receiver.containerId(), ContainerSurfaceStatus.CONFLICT));
        var station = KnownPedestrianGround.forFrontier(state).at(home.anchor().x() + 22, home.anchor().z() + 22);
        var container = new SubjectId("container:test-retarget");
        var endpoint = new ShipmentEndpoint.Storage(home.id(), container, station, Optional.empty(), station);
        var record = ContainerRecord.storage(container, home.id(), 27, io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.CHEST, new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        state = new ResourceStorageAdopted(new ResourceStorageDeclared(record, station.support().offset(1, 1, 0)), List.of()).apply(state, home.id());
        state = state.withInventory(state.inventory().withSurfaceStatus(container, ContainerSurfaceStatus.ACTIVE));
        return new RetargetFixture(state, shipment);
    }
    @Test void lostReceivingStorageReplaysSelectedRouteWithoutSearchingAndKeepsCargoAndTitle() throws Exception {
        var fixture = retargetFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        var event = ShipmentStorageRetargeted.eligible(state, shipment).orElseThrow();
        var payloads = FrontierWorldPayloadCodecs.create();
        var decoded = (ShipmentStorageRetargeted) payloads.decode(event.type(), payloads.encode(event));
        assertEquals(event, decoded);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(state));
        try (var ignored = PedestrianRoutePlanning.bind((geometry, origin, target) -> {
            fail("retained warehouse selection may not invoke a planner during replay"); return null;
        })) {
            var after = decoded.apply(recovered, shipment.id());
            assertEquals(event.destination(), after.shipments().shipments().get(shipment.id()).receiver());
            assertEquals(state.inventory(), after.inventory()); assertEquals(state.actorLocations(), after.actorLocations());
            assertEquals(state.actorExecutions(), after.actorExecutions());
            assertEquals(after, codec.decode(codec.encode(after)));
            assertThrows(IllegalArgumentException.class, () -> decoded.apply(after, shipment.id()));
            assertThrows(IllegalArgumentException.class, () -> decoded.apply(recovered, new SubjectId("shipment:foreign")));
            var moved = recovered.withActorBody(shipment.execution().actorId(), event.destination().station().standingBody());
            assertThrows(IllegalArgumentException.class, () -> decoded.apply(moved, shipment.id()));
            var lost = recovered.withInventory(recovered.inventory().withSurfaceStatus(event.destination().containerId(), ContainerSurfaceStatus.CONFLICT));
            assertThrows(IllegalArgumentException.class, () -> decoded.apply(lost, shipment.id()));
            assertThrows(IllegalArgumentException.class, () -> new ShipmentStorageRetargeted(shipment.id(), shipment.revision(),
                    shipment.execution(), event.destination().station(), event.destination(), event.route()));
        }
    }
    @Test void unresolvedRetargetPlanningIsNotARejectedWarehouseOrACommittedReplacement() throws Exception {
        var fixture = retargetFixture(); var state = fixture.state(); var shipment = fixture.shipment();
        for (var status : List.of(PedestrianRouteResult.Status.PLANNING, PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                PedestrianRouteResult.Status.SAFETY_LIMIT)) {
            try (var ignored = PedestrianRoutePlanning.bind((geometry, origin, target) ->
                    new PedestrianRouteResult(status, List.of(), 0, 0, "retarget planning wait"))) {
                var unavailable = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                        () -> ShipmentStorageRetargeted.eligible(state, shipment));
                assertEquals(status, unavailable.status());
                var observation = PedestrianRoutePlanning.observe(() -> io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.plan(
                        state, io.farfrontier.palemirror.frontier.v3.process.ShipmentProcess.progress(shipment.id(), 1200), 1200));
                assertTrue(observation.result().stream().allMatch(e -> e.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Rescheduled));
                if (status == PedestrianRouteResult.Status.PLANNING) assertFalse(observation.requests().isEmpty());
                assertEquals(shipment, state.shipments().shipments().get(shipment.id()));
            }
        }
    }
    @Test void witnessedQuarryWithdrawalAtomicallyRetiresUnpickedHaulAndSurvivesRecovery() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:quarry-player-loss"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r4")));
        var site = state.extractionSites().deposits().values().iterator().next().site();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), site.settlementId());
        var source = new SubjectId("custody:test-quarry-player-loss");
        var lot = new SubjectId("lot:test-quarry-player-loss");
        var claimId = new SubjectId("claim:test-quarry-player-loss");
        var shipmentId = new SubjectId("shipment:test-quarry-player-loss");
        var ledger = state.inventory().fungibleResources().issue(
                new ResourceLot(lot, home.id(), "minecraft:cobblestone", 36, "isolated-loss-fixture", List.of()),
                new CustodyAccount(source, new ResourceCustody.Container(QuarryStorageFixture.container(state, site)), Map.of(lot, 36), Map.of()));
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(ledger)));
        var worker = SettlementWorkforce.candidates(state, home.id(), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS).getFirst();
        var receiver = GoodsParticipantDeclarations.endpoint(home);
        var receiving = FungibleResourceCustodySupport.accountAtContainer(state, receiver.containerId()).map(CustodyAccount::id)
                .orElseGet(() -> ReferenceContainerCustody.scopeId(receiver.containerId()));
        var shipment = new Shipment(shipmentId, new ResourceClaimDelegation(ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT,
                claimId, home.id(), shipmentId, 1), state.actorExecutions().next(worker.id(), ActorActivityKind.COURIER, shipmentId),
                new ShipmentEndpoint.ExtractiveSite(home.id(), site.id(), QuarryStorageFixture.container(state, site), site.layout().storagePort()), receiver,
                source, new SubjectId("custody:test-quarry-player-carrier"), receiving, "minecraft:cobblestone", Map.of(lot, 36),
                Shipment.Status.AWAITING_LOAD, 1);
        state = InternalShipmentStateSupport.dispatch(state, home.id(), new InternalShipmentDispatched(shipment,
                new ClaimAllocation(claimId, home.id(), home.id(), shipment.itemKind(), 36, Map.of(lot, 36), ClaimPurpose.INTERNAL_LOGISTICS)));
        ShipmentStateSupport.validate(state);
        var warmed = state; var inventory = state.inventory();
        var surfaces = new LinkedHashMap<>(inventory.surfaces());
        var sourceId = QuarryStorageFixture.container(state, site); var surface = surfaces.get(sourceId);
        surfaces.put(sourceId, new ContainerSurface(sourceId, surface.position().offset(0, 0, 12), surface.status()));
        var displaced = FrontierWorldState.duringUnpublishedTransition(() -> warmed.withInventory(new ExactInventory(
                inventory.containers(), inventory.items(), inventory.cargo(), inventory.playerItems(), inventory.worldCarrierItems(),
                inventory.conflicts(), surfaces, inventory.economics(), inventory.fungibleResources(), inventory.occupiedSlots())));
        assertThrows(IllegalArgumentException.class, () -> ShipmentStateSupport.validate(displaced),
                "unchanged shipment and stock cannot conceal a changed exact source surface");
        assertDoesNotThrow(() -> FrontierWorldStateTransitionValidator.INSTANCE.validateInitial(warmed));
        var inventoryBeforeBinding = state.inventory();
        var sourceContainer = QuarryStorageFixture.container(state, site);
        int freeSlot = java.util.stream.IntStream.range(0, 27)
                .filter(slot -> inventoryBeforeBinding.itemAt(sourceContainer, slot).isEmpty()).findFirst().orElseThrow();
        var stack = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                new InventoryCustody.ContainerSlot(QuarryStorageFixture.container(state, site), freeSlot)), "minecraft:cobblestone", 36);
        ledger = state.inventory().fungibleResources();
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(
                ledger.rebind(source, 1L, FungiblePhysicalObservation.bind(ledger, source, 1L, List.of(stack))))));
        assertEquals(Set.of(claimId), SourceStockClaimLoss.admissibleClaims(state, source));
        var loss = assertInstanceOf(FungibleStockDepartureObserved.class, FungibleContainerPlayerEdit.classify(
                state.inventory().fungibleResources(), source, QuarryStorageFixture.container(state, site), home.id(), 1L,
                UUID.randomUUID(), UUID.randomUUID(), List.of(), SourceStockClaimLoss.admissibleClaims(state, source)));
        var economics = state.inventory().economics();
        var after = SourceStockClaimLoss.settle(state, loss);
        var woken = ServiceAccessCoordinator.wakePoints(state, after);
        assertTrue(woken.contains(QuarryStorageFixture.container(state, site)), "retiring a courier wakes its exact source, not only the home depot");
        assertTrue(woken.contains(receiver.containerId()), "both sides of the retired transport demand are addressed");
        assertEquals(Shipment.Status.ALLOCATION_WITHDRAWN, after.shipments().shipments().get(shipmentId).status());
        assertFalse(after.inventory().fungibleResources().claims().containsKey(claimId));
        assertFalse(after.actorExecutions().current(ActorActivityKind.COURIER).containsKey(worker.id()));
        assertEquals(0, after.inventory().fungibleResources().totalQuantity(home.id(), "minecraft:cobblestone"));
        assertEquals(economics, after.inventory().economics());
        assertEquals(after, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(after)));
        assertThrows(IllegalArgumentException.class, () -> SourceStockClaimLoss.settle(after, loss));
    }

    @Test void sameOwnerHaulAcceptsExactStockWithoutSellingItAndRejectsForgedOrRepeatedReceipts() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:internal-receipt"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r1")));
        var site = state.extractionSites().deposits().values().iterator().next().site();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), site.settlementId());
        var source = new SubjectId("custody:test-quarry-stock"); var lot = new SubjectId("lot:test-quarry-stock");
        var claimId = new SubjectId("claim:test-local-haul"); var shipmentId = new SubjectId("shipment:test-local-haul");
        var resource = new ResourceLot(lot, home.id(), "minecraft:cobblestone", 10, "isolated-fixture", List.of());
        var ledger = state.inventory().fungibleResources().issue(resource,
                new CustodyAccount(source, new ResourceCustody.Container(QuarryStorageFixture.container(state, site)), Map.of(lot, 10), Map.of()));
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(ledger)));
        var worker = SettlementWorkforce.candidates(state, home.id(), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS).getFirst();
        var receiver = GoodsParticipantDeclarations.endpoint(home);
        var receiving = FungibleResourceCustodySupport.accountAtContainer(state, receiver.containerId()).map(CustodyAccount::id)
                .orElseGet(() -> ReferenceContainerCustody.scopeId(receiver.containerId()));
        var shipment = new Shipment(shipmentId, new ResourceClaimDelegation(ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT,
                claimId, home.id(), shipmentId, 1), state.actorExecutions().next(worker.id(), ActorActivityKind.COURIER, shipmentId),
                new ShipmentEndpoint.ExtractiveSite(home.id(), site.id(), QuarryStorageFixture.container(state, site), site.layout().storagePort()), receiver,
                source, new SubjectId("custody:test-local-hauler"), receiving, "minecraft:cobblestone", Map.of(lot, 10), Shipment.Status.AWAITING_LOAD, 1);
        var claim = new ClaimAllocation(claimId, home.id(), home.id(), shipment.itemKind(), 10, shipment.lotQuantities(), ClaimPurpose.INTERNAL_LOGISTICS);
        var before = state;
        assertThrows(IllegalArgumentException.class, () -> InternalShipmentStateSupport.dispatch(before,
                new SubjectId("settlement:wrong-issuer"), new InternalShipmentDispatched(shipment, claim)));
        var economics = state.inventory().economics();
        var sources = state.extractionSites();
        state = InternalShipmentStateSupport.dispatch(state, home.id(), new InternalShipmentDispatched(shipment, claim));
        assertEquals(10, InternalShipmentIncomingStock.quantity(state.shipments(), home.id(), receiver.containerId(), shipment.itemKind()));
        assertEquals(0, InternalShipmentIncomingStock.quantity(state.shipments(), home.id(), receiver.containerId(), "minecraft:bread"));
        var dispatched = state;
        state = state.withActorBody(worker.id(), site.layout().storagePort().standingBody());
        state = ShipmentStateSupport.transferCold(state, shipmentId, shipmentId, 1, Shipment.Status.AWAITING_LOAD);
        state = state.withActorBody(worker.id(), receiver.station().standingBody());
        state = ShipmentStateSupport.transferCold(state, shipmentId, shipmentId, 2, Shipment.Status.CARRYING);
        var unloaded = state.shipments().shipments().get(shipmentId);
        assertEquals(Shipment.Status.DELIVERED, unloaded.status());
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertEquals(10, InternalShipmentIncomingStock.quantity(state.shipments(), home.id(), receiver.containerId(), shipment.itemKind()),
                "unaccepted unloading remains incoming across recovery");
        assertTrue(state.inventory().fungibleResources().claims().containsKey(claimId));
        var expected = state;
        assertThrows(IllegalArgumentException.class, () -> InternalShipmentStateSupport.receive(expected, shipmentId,
                new InternalShipmentReceived(shipmentId, unloaded.revision(), new SubjectId("receipt:forged"))));
        var receipt = new InternalShipmentReceived(shipmentId, unloaded.revision(), unloaded.reception().orElseThrow().id());
        state = InternalShipmentStateSupport.receive(state, shipmentId, receipt);
        assertEquals(10, state.inventory().fungibleResources().unclaimedQuantity(receiving, home.id(), shipment.itemKind()));
        assertEquals(economics, state.inventory().economics());
        assertEquals(sources, state.extractionSites());
        assertFalse(state.inventory().fungibleResources().claims().containsKey(claimId));
        assertTrue(state.shipments().shipments().get(shipmentId).reception().isEmpty());
        assertEquals(0, InternalShipmentIncomingStock.quantity(state.shipments(), home.id(), receiver.containerId(), shipment.itemKind()));
        assertEquals(10, InternalShipmentIncomingStock.quantity(dispatched.shipments(), home.id(), receiver.containerId(), shipment.itemKind()),
                "a retained predecessor has its own complete incoming obligation");
        var accepted = state;
        assertThrows(IllegalArgumentException.class, () -> InternalShipmentStateSupport.receive(accepted, shipmentId, receipt));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
}
