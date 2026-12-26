package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StationMaintenanceReturnTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final WorldId WORLD = new WorldId("test:maintenance-return");
    private static final SubjectId HOME = new SubjectId("settlement:home"), ACTOR = new SubjectId("resident:courier");
    private static final SurfaceAnchor FLOOR = SurfaceAnchor.at(0, 70, 0);
    private static final CanonicalOwnerId LOGISTICS = owner(CanonicalOwnerId.Kind.LOGISTICS, HOME);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static ProductionStationOwnerState station() {
        var spec = new ProductionStationSpec(new SubjectId("station:forge"), new SubjectId("facility:forge"), new SubjectId("container:forge"),
                ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION, new ProductionStationSpec.WorkplaceId("forge"),
                FLOOR, SurfaceAnchor.at(0, 70, 1), FacilityFacing.NORTH, List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.of(4));
        return ProductionStationOwnerState.fresh(new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:root")), new UUID(0, 1), 140, "a".repeat(64)), HOME, spec);
    }
    private static ExactEquipmentState tool(ProductionStationOwnerState station, InventoryCustody custody, String kind) {
        int durability = RULES.tools().require(kind).durability();
        var id = new SubjectId("item:tool");
        return ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, id),
                new ExactItemStack(id, HOME, kind, 1, custody, new ItemCondition(durability, durability - 48)),
                Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)));
    }
    private static ResourceStockState stock() {
        return ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME),
                FungibleResourceLedger.empty(), Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)), ResourceStockSources.fresh(List.of()));
    }
    private static List<CargoDeliveryNeed> returns(ProductionStationOwnerState station, ExactEquipmentState tool) {
        return StationDeliveryNeeds.read(RULES, station, stock(), List.of(), List.of(tool), FLOOR, 1000, 0).stream()
                .filter(need -> need.payload() instanceof CargoDeliveryNeed.Equipment).toList();
    }
    private static InventoryCustody.ContainerSlot maintenance(ProductionStationOwnerState station) {
        return new InventoryCustody.ContainerSlot(station.station().containerId(), 4);
    }
    private static ResidentAuthorityChange.Acquire courier() {
        return new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:return-tool"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    }
    @Test void anIdleMaintenanceTargetReturnsThroughOrdinaryLogisticsAndSurvivesRecovery() {
        var station = station(); var tool = tool(station, maintenance(station), "minecraft:stone_hoe");
        var need = returns(station, tool).getFirst();
        var pickup = ((CargoDeliveryNeed.Collect)need.route()).pickup();
        assertEquals(ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, ((ShipmentEndpoint.ProductionPort)pickup).port());
        assertTrue(need.unblocksWork());
        assertEquals(new CargoDeliveryNeed.Equipment(tool.owner()), need.payload());
        assertEquals(tool.item(), ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool)).item(), "requesting a return cannot change custody or wear");
        station = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(station));
        tool = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(tool));
        assertEquals(need, returns(station, tool).getFirst(), "restart retains the exact return request");
        var receiving = new ShipmentEndpoint.Storage(HOME, new SubjectId("container:warehouse"), FLOOR, Optional.empty(), FLOOR);
        var job = new LogisticsJob(courier(), need.requester(), need.id(),
                new LogisticsJob.Equipment(tool.owner(), pickup, receiving, Optional.empty(), Optional.empty()),
                LogisticsJob.Phase.TO_SOURCE, FLOOR, Optional.empty(), 1);
        var owner = new LogisticsOwnerState(LOGISTICS, 1, Set.of(ACTOR), Map.of(ACTOR, job), Optional.empty(), 1);
        owner = LogisticsOwnerCodec.snapshot(LogisticsOwnerCodec.snapshot(owner));
        assertTrue(need.remainingAfter(owner.jobs().values()).isEmpty(), "the same item cannot recruit a competing courier after restart");
        var returned = tool(station, new InventoryCustody.ContainerSlot(receiving.containerId(), 0), "minecraft:stone_hoe");
        assertTrue(returns(station, returned).isEmpty(), "confirmed warehouse custody closes the request");
        assertTrue(EquipmentSourceAccess.workPortAvailable(returned.item(), List.of(station)));
    }
    @Test void anActiveRepairOrderOrExactLoanProtectsTheTargetUntilReleased() {
        var station = station(); var tool = tool(station, maintenance(station), "minecraft:stone_hoe");
        var recipe = RULES.production().recipes().stream().filter(r -> r.outcome() instanceof ProductionRecipeOutcome.Repair
                && r.product().itemKind().equals(tool.item().itemKind())).findFirst().orElseThrow();
        var order = new StationSupplyOrder(station.owner(), 1, recipe.id(), 1, ProductionRecipeInputs.select(recipe, k -> 0L),
                Optional.of(tool.item()), tool.item().id());
        var preparing = station.prepared(order).apply(station);
        assertTrue(returns(preparing, tool).isEmpty(), "waiting for repair materials is not cancellation");
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, FLOOR);
        var claim = new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1),
                tool.revision(), tool.item(), courier(), endpoint);
        var borrowed = tool.apply(claim);
        assertTrue(returns(station, borrowed).isEmpty(), "an in-flight physical owner must finish its loan");
        assertThrows(IllegalArgumentException.class, () -> borrowed.apply(new ExactEquipmentChange.Reserve(tool.owner(),
                new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2), borrowed.revision(), borrowed.item(), courier(), endpoint)));
        var released = borrowed.apply(new ExactEquipmentChange.Release(tool.owner(), new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 2), claim.operation()));
        assertEquals(1, returns(station, released).size());
    }
    @Test void theNextRepairToolWaitsUntilTheFinishedOneHasLeftTheBench() {
        var station = station();
        var warehouse = ContainerRecord.storage(new SubjectId("container:warehouse"), HOME, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(new ShipmentEndpoint.Storage(HOME, new SubjectId("container:warehouse"), FLOOR, Optional.empty(), FLOOR),
                        ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var next = tool(station, new InventoryCustody.ContainerSlot(warehouse.id(), 0), "minecraft:stone_hoe");
        var recipe = RULES.production().recipes().stream().filter(r -> r.outcome() instanceof ProductionRecipeOutcome.Repair
                && r.product().itemKind().equals("minecraft:stone_hoe")).findFirst().orElseThrow();
        var order = new StationSupplyOrder(station.owner(), 1, recipe.id(), 1, ProductionRecipeInputs.select(recipe, k -> 0L),
                Optional.of(next.item()), next.item().id());
        var preparing = station.prepared(order).apply(station);
        var input = station.station().custody(ActorContainerItemOrder.StationPort.INPUT); var account = ContainerResourceAccounts.id(input);
        var lots = new HashMap<SubjectId, ResourceLot>(); var held = new HashMap<SubjectId, Integer>();
        order.materials().forEach((kind, quantity) -> {
            var lot = new SubjectId("lot:" + kind.replace(':', '-'));
            lots.put(lot, new ResourceLot(lot, HOME, kind, quantity, "bench", List.of())); held.put(lot, quantity);
        });
        var stockOwner = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var stock = ResourceStockState.fresh(stockOwner, new FungibleResourceLedger(lots, Map.of(),
                Map.of(account, new CustodyAccount(account, input, held, Map.of())), Map.of()), Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, station.station().containerId()))));
        var id = new SubjectId("item:finished"); int durability = RULES.tools().require("minecraft:stone_hoe").durability();
        var finished = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, id), new ExactItemStack(id, HOME, "minecraft:stone_hoe", 1,
                maintenance(station), new ItemCondition(durability, durability)), Map.of(LOGISTICS, Set.of(ActorActivityKind.COURIER)));
        java.util.function.Function<List<ExactEquipmentState>, List<CargoDeliveryNeed.Payload>> asked = tools -> StationDeliveryNeeds.read(RULES, preparing,
                stock, List.of(warehouse), tools, FLOOR, 1000, 0).stream().map(CargoDeliveryNeed::payload)
                .filter(CargoDeliveryNeed.Equipment.class::isInstance).toList();
        assertEquals(List.of(new CargoDeliveryNeed.Equipment(next.owner())), asked.apply(List.of(next)));
        assertEquals(List.of(new CargoDeliveryNeed.Equipment(finished.owner())), asked.apply(List.of(next, finished)), "only the return is asked for");
    }
    @Test void staleWearAfterBookingReleasesTheUnstartedTargetAcrossRestart() {
        var station = station();
        var tool = tool(station, maintenance(station), "minecraft:stone_hoe");
        var recipe = RULES.production().recipes().stream().filter(r -> r.outcome() instanceof ProductionRecipeOutcome.Repair
                && r.product().itemKind().equals(tool.item().itemKind())).findFirst().orElseThrow();
        var before = tool.item().withCondition(tool.item().condition().restore(1));
        var order = new StationSupplyOrder(station.owner(), 1, recipe.id(), 1, ProductionRecipeInputs.select(recipe, k -> 0L),
                Optional.of(before), tool.item().id());
        assertTrue(order.matchesMaintenance(before.withCustody(new InventoryCustody.Actor(ACTOR))));
        assertFalse(order.matchesMaintenance(tool.item()));
        var prepared = station.prepared(order).apply(station);
        assertEquals(1, returns(ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(prepared)), tool).size());
    }

    @Test void equipmentHeldByAnUnavailableResidentOrPlayerIsNotProductiveCoverage() {
        var station = station();
        var carried = tool(station, new InventoryCustody.Actor(ACTOR), "minecraft:stone_hoe");
        var living = ProductionEquipmentCoverage.read(RULES, HOME, List.of(carried), List.of(station), stock(), List.of(), Set.of(ACTOR));
        assertEquals(1, living.physical().size());
        assertTrue(ProductionEquipmentCoverage.read(RULES, HOME, List.of(carried), List.of(station), stock(), List.of(), Set.of()).physical().isEmpty());
        var player = tool(station, new InventoryCustody.Player(new UUID(0, 2)), "minecraft:stone_hoe");
        assertTrue(ProductionEquipmentCoverage.read(RULES, HOME, List.of(player), List.of(station), stock(), List.of(), Set.of(ACTOR)).physical().isEmpty());
        var returned = tool(station, new InventoryCustody.ContainerSlot(station.station().containerId(), 2), "minecraft:stone_hoe");
        var recovered = ProductionEquipmentCoverage.read(RULES, HOME, List.of(returned), List.of(station), stock(), List.of(), Set.of());
        assertEquals(1, recovered.physical().size(), "the exact returned usable item restores service");
        assertEquals(returned.item().condition(), recovered.physical().getFirst().condition());
    }

    @Test void maintenanceWearCannotBackOrdinaryWorkButAConfirmedOutputCan() {
        var station = station();
        for (String kind : List.of("minecraft:stone_hoe", "minecraft:stone_pickaxe", "minecraft:iron_axe")) {
            var tool = tool(station, maintenance(station), kind);
            assertFalse(EquipmentSourceAccess.workPortAvailable(tool.item(), List.of(station)));
            assertTrue(ProductionEquipmentCoverage.read(RULES, HOME, List.of(tool), List.of(station), stock(), List.of()).physical().isEmpty());
            var output = tool(station, new InventoryCustody.ContainerSlot(station.station().containerId(), 2), kind);
            assertTrue(EquipmentSourceAccess.workPortAvailable(output.item(), List.of(station)));
            assertEquals(1, ProductionEquipmentCoverage.read(RULES, HOME, List.of(output), List.of(station), stock(), List.of()).physical().size());
            assertTrue(returns(station, output).isEmpty());
        }
    }
}
