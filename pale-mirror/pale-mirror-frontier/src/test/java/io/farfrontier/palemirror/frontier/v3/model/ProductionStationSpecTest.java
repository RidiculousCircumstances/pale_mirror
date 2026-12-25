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

}
