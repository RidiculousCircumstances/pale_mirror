package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3LogisticsGraphTest {
    @Test void actualGraphWriterExportsNonemptySupplyAndBothCargoVariantsWithoutReflectingOptional(@TempDir Path directory) throws Exception {
        var world = new WorldId("test:delivery-graph"); var home = new SubjectId("settlement:graph"); var actor = new SubjectId("resident:courier");
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41"); var at = SurfaceAnchor.at(0, 70, 0); var namespace = UUID.randomUUID();
        var station = new ProductionStationSpec(new SubjectId("station:bakery"), new SubjectId("facility:bakery"), new SubjectId("container:bakery"), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"), at, SurfaceAnchor.at(0, 70, 1), FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:graph")), namespace, 140, "a".repeat(64));
        var machine = ProductionStationOwnerState.fresh(registration, home, station);
        machine = machine.prepared(new StationSupplyOrder(machine.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:bread"))).apply(machine);
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, home); var work = new SubjectId("work:delivery");
        var admission = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, work, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var warehouse = new SubjectId("container:warehouse"); var source = new ResourceCustody.Container(warehouse); var target = station.custody(ActorContainerItemOrder.StationPort.INPUT);
        var personal = new ResourceCustody.Actor(actor); var account = new SubjectId("custody:carried"); var lot = new SubjectId("lot:wheat");
        var take = new ActorContainerItemOrder(work, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(source), source, account, personal, Optional.empty(), "minecraft:wheat", Map.of(lot, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(warehouse), at, new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(work, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(account, personal, ContainerResourceAccounts.id(target), target, Optional.empty(), "minecraft:wheat", Map.of(lot, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.INPUT), at, take.actorSlot(), 4, 1);
        var port = new ShipmentEndpoint.ProductionPort(home, station, ActorContainerItemOrder.StationPort.OUTPUT, at);
        var store = new ShipmentEndpoint.Storage(home, warehouse, at, Optional.empty(), at);
        for (var cargo : List.<LogisticsJob.Cargo>of(new LogisticsJob.Materials(new CargoTrip(take, place)), new LogisticsJob.Equipment(
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, new SubjectId("item:made")), port, store, Optional.empty(), Optional.empty()))) {
            var need = new CargoDeliveryNeed(machine.owner(), new SubjectId("delivery:station"), new CargoDeliveryNeed.Collect(port), new CargoDeliveryNeed.Material("minecraft:wheat", 3));
            var job = new LogisticsJob(admission, machine.owner(), need.id(), cargo, LogisticsJob.Phase.ADMITTING, at, Optional.empty(), 1);
            var logistics = new LogisticsOwnerState(owner, 1, Set.of(actor), Map.of(actor, job), Optional.empty(), 1);
            var snapshot = new FrontierV3EconomyGraphSnapshot(namespace, world, home, 1, rules, List.of(new FrontierV3ResidentEconomy.Binding(owner, Set.of())), List.of(),
                    Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty(), List.of(machine), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(),
                    new FrontierV3EconomyGraphSnapshot.Deliveries(Optional.of(logistics), List.of(need), Optional.empty(), Optional.empty()));
            var file = FrontierV3EconomyGraphCommands.write(directory, FrontierV3EconomyGraph.build(snapshot)); var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            assertTrue(json.getAsJsonArray("nodes").asList().stream().anyMatch(value -> value.getAsJsonObject().get("id").getAsString().equals("need:internal-delivery")));
            assertTrue(Files.readString(file).contains("lot:bread")); assertTrue(Files.readString(file).contains("delivery:station"));
        }
    }
}
