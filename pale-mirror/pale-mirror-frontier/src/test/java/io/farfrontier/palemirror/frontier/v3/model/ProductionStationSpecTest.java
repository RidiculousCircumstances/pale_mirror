package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionStationSpecTest {
    @Test void materialContactCanClearTheOperatorWithoutChangingTheMachineOrItsPort() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:machine-service-contact"), 91L));
        var machine = state.inventory().containers().values().stream().flatMap(value -> value.productionStation().stream()).findFirst().orElseThrow();
        var visitor = new UnitNavigationProfile(2_400_000, 1_950_000, 1, 1, java.util.Set.of(TraversalCapability.PEDESTRIAN));
        var contacts = ProductionInteractionStations.potential(machine, visitor);
        assertFalse(contacts.isEmpty());
        var worker = machine.workerStation();
        for (var point : contacts) {
            assertTrue(ProductionInteractionStations.permits(machine, point));
            assertTrue(Math.abs((long) point.x() - worker.x()) >= 2 || Math.abs((long) point.z() - worker.z()) >= 2,
                    "a wide visitor at an adjacent cell still overlaps the resident operator");
        }
        var actor = new SubjectId("resident:visitor");
        var order = new ActorContainerItemOrder(new SubjectId("work:machine-service"), actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(new SubjectId("custody:visitor"), new ResourceCustody.Actor(actor), new SubjectId("custody:machine-input"),
                        machine.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), "minecraft:wheat", Map.of(new SubjectId("lot:visitor-wheat"), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT), contacts.getFirst(), new ActorItemSlot.Pocket(0), 1, 1);
        order.requireCurrentStation(state.inventory());
        assertThrows(IllegalArgumentException.class, () -> order.withStation(worker.offset(20, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new ActorContainerItemOrder(order.ownerId(), actor, order.direction(), order.portion(),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.OUTPUT), order.station(), order.actorSlot(), 1, 1));
    }
    @Test
    void everyGrayboxBakeryDeclaresOnePersistedOwnedMachineSocketSeparateFromWorker() {
        FrontierWorldState state = FrontierWorldState.initial(
                FrontierBootstrapper.create(new WorldId("frontier:bakery-stations"), 91L));
        var stations = state.inventory().containers().values().stream()
                .flatMap(container -> container.productionStation().stream()).toList();
        assertEquals(state.bootstrap().settlements().size(), stations.size());
        for (ProductionStationSpec station : stations) {
            ContainerRecord container = state.inventory().containers().get(station.containerId());
            ContainerSurface surface = state.inventory().surfaces().get(station.containerId());
            assertEquals(ProductionStationSpec.Capability.BAKING, station.capability());
            assertEquals(new BlockPosition(station.socketSurface().x(), station.socketSurface().y() + 1,
                    station.socketSurface().z()), surface.position());
            assertFalse(station.workerStation().equals(station.socketSurface()));
            assertTrue(FrontierContainerSocketPlan.support(state, surface).isPresent());
            assertEquals("container.production-station", ReferenceContainerCustody.semanticKind(state, container.id()));
            assertEquals(container.ownerId(), state.bootstrap().settlements().stream()
                    .filter(settlement -> settlement.structures().stream()
                            .anyMatch(structure -> structure.id().equals(station.facilityId())))
                    .findFirst().orElseThrow().id());
        }
        FrontierWorldState restored = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertEquals(state.inventory().containers(), restored.inventory().containers());
        assertEquals(state.inventory().surfaces(), restored.inventory().surfaces());
        var station = stations.getFirst();
        var container = state.inventory().containers().get(station.containerId());
        var productId = new SubjectId("lot:uncollected-station-product");
        var accountId = new SubjectId("custody:uncollected-station-product");
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(productId, container.ownerId(),
                "minecraft:bread", 1, "fixture:uncollected-product", java.util.List.of()),
                new CustodyAccount(accountId, station.custody(ActorContainerItemOrder.StationPort.OUTPUT), Map.of(productId, 1), Map.of()));
        var occupied = state.withInventory(state.inventory().withFungibleResources(ledger));
        assertTrue(occupied.inventory().slotVacant(new InventoryCustody.ContainerSlot(container.id(), station.outputSlot())),
                "generic unbound packing has space but cannot assign a semantic machine output port");
        assertFalse(ProductionStationRecipe.portVacant(occupied, station, ActorContainerItemOrder.StationPort.OUTPUT));
        assertTrue(ProductionStationRecipe.portVacant(occupied, station, ActorContainerItemOrder.StationPort.INPUT));
        assertFalse(ProductionStationProcessing.canStart(occupied, station.id(), BakeryRecipes.BREAD, 64));
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(occupied));
        assertFalse(ProductionStationRecipe.portVacant(recovered, station, ActorContainerItemOrder.StationPort.OUTPUT));
        var cleared = occupied.withInventory(occupied.inventory().withFungibleResources(ledger.destroy(accountId, Map.of(productId, 1), Map.of())));
        assertTrue(ProductionStationProcessing.canStart(cleared, station.id(), BakeryRecipes.BREAD, 64));
    }

    @Test
    void stationCannotClaimAnotherContainerOrOverlapItsActor() {
        SubjectId facility = new SubjectId("structure:bakery");
        SubjectId container = new SubjectId("container:bakery-station");
        SubjectId owner = new SubjectId("settlement:one");
        ProductionStationSpec station = new ProductionStationSpec(new SubjectId("station:bakery"), facility,
                container, ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                new ProductionStationSpec.WorkplaceId("work"), SurfaceAnchor.at(1, 64, 1), SurfaceAnchor.at(2, 64, 1), FacilityFacing.WEST, 0, 1, 2);
        assertThrows(IllegalArgumentException.class, () -> new ContainerRecord(
                new SubjectId("container:other"), owner, 27, ContainerPurpose.PRODUCTION_STATION, Optional.of(station)));
        assertThrows(IllegalArgumentException.class, () -> new ContainerRecord(container, owner, 1, ContainerPurpose.PRODUCTION_STATION, Optional.of(station)));
        assertThrows(IllegalArgumentException.class, () -> new ProductionStationSpec(station.id(), facility, container,
                station.equipmentType(), station.capability(), station.workplaceId(), station.workerStation(), station.workerStation(), station.facing(), 0, 1, 2));
    }

    @Test
    void loadingOrderNamesTheCurrentInputPortAndRejectsWrongMachine() {
        FrontierWorldState state = FrontierWorldState.initial(
                FrontierBootstrapper.create(new WorldId("frontier:bakery-order"), 91L));
        ProductionStationSpec machine = state.inventory().containers().values().stream()
                .flatMap(container -> container.productionStation().stream()).findFirst().orElseThrow();
        SubjectId actor = new SubjectId("resident:test-baker");
        ActorContainerItemOrder.Portion.Fungible wheat = new ActorContainerItemOrder.Portion.Fungible(
                new SubjectId("custody:test-baker"), new ResourceCustody.Actor(actor),
                new SubjectId("custody:test-station"), machine.custody(ActorContainerItemOrder.StationPort.INPUT),
                Optional.empty(), "minecraft:wheat", Map.of(new SubjectId("lot:test-wheat"), 64));
        ActorContainerItemOrder load = new ActorContainerItemOrder(new SubjectId("job:test-bread"), actor,
                ActorContainerItemOrder.Direction.PLACE, wheat,
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT),
                machine.workerStation(), ActorContainerItemOrder.Hand.MAIN, 1, 1);
        load.requireCurrentStation(state.inventory());
        assertThrows(IllegalArgumentException.class, () -> new ActorContainerItemOrder(load.ownerId(), actor,
                load.direction(), wheat,
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.OUTPUT),
                machine.workerStation(), load.actorSlot(), load.goalOrdinal(), load.goalRevision()));
        ProductionStationSpec foreign = new ProductionStationSpec(machine.id(), new SubjectId("structure:foreign"),
                machine.containerId(), machine.equipmentType(), machine.capability(), machine.workplaceId(), machine.workerStation(), machine.socketSurface(), machine.facing(),
                machine.inputSlots(), machine.outputSlot(), machine.fuelSlot(), machine.maintenanceSlot());
        ActorContainerItemOrder forged = new ActorContainerItemOrder(load.ownerId(), actor, load.direction(), wheat,
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(foreign, ActorContainerItemOrder.StationPort.INPUT),
                machine.workerStation(), load.actorSlot(), load.goalOrdinal(), load.goalRevision());
        assertThrows(IllegalArgumentException.class, () -> forged.requireCurrentStation(state.inventory()));
    }

    @Test
    void coldStationLoadingRequiresArrivalAndNoCurrentPhysicalContainerOwner() {
        FrontierWorldState initial = FrontierWorldState.initial(
                FrontierBootstrapper.create(new WorldId("frontier:bakery-cold-loading"), 91L));
        ContainerRecord stationContainer = initial.inventory().containers().values().stream()
                .filter(container -> container.productionStation().isPresent()).findFirst().orElseThrow();
        ProductionStationSpec machine = stationContainer.productionStation().orElseThrow();
        SubjectId actorId = initial.bootstrap().settlements().stream()
                .filter(settlement -> settlement.id().equals(stationContainer.ownerId()))
                .findFirst().orElseThrow().residents().getFirst().id();
        SubjectId actorAccount = new SubjectId("custody:bakery-loading-actor");
        SubjectId stationAccount = new SubjectId("custody:bakery-loading-station");
        SubjectId wheatId = new SubjectId("lot:bakery-loading-wheat");
        ResourceLot wheat = new ResourceLot(wheatId, stationContainer.ownerId(), "minecraft:wheat", 64,
                "fixture:bakery-loading", java.util.List.of());
        FungibleResourceLedger resources = initial.inventory().fungibleResources().issue(wheat,
                new CustodyAccount(actorAccount, new ResourceCustody.Actor(actorId), Map.of(wheatId, 64), Map.of()));
        java.util.Map<SubjectId, ActorLocation> actors = new java.util.LinkedHashMap<>(initial.actorLocations());
        actors.put(actorId, ActorLocation.standingOn(machine.workerStation(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER));
        FrontierWorldState atStation = initial.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(initial.inventory().withFungibleResources(resources)).actorLocations(actors));
        ActorContainerItemOrder order = new ActorContainerItemOrder(new SubjectId("job:bakery-loading"), actorId,
                ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(actorAccount, new ResourceCustody.Actor(actorId),
                        stationAccount, machine.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(),
                        "minecraft:wheat", Map.of(wheatId, 64)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT),
                machine.workerStation(), ActorContainerItemOrder.Hand.MAIN, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> ActorItemCustody.transferCold(initial.withInventory(
                initial.inventory().withFungibleResources(resources)), order), "a remote actor cannot load a station");
        FrontierWorldState loaded = atStation.withInventory(ActorItemCustody.transferCold(atStation, order));
        assertEquals(Map.of(wheatId, 64), loaded.inventory().fungibleResources().accounts()
                .get(stationAccount).lotQuantities());
        FrontierWorldState physicallyHeld = ReferenceContainerCustodyFixtures.observedAndHeld(atStation, machine.containerId());
        assertThrows(IllegalArgumentException.class, () -> ActorItemCustody.transferCold(physicallyHeld, order),
                "the loaded machine cannot have a concurrent abstract inventory writer");
    }
}
