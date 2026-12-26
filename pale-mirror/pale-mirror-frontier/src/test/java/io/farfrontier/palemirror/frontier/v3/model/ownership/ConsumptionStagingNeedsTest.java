package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumptionStagingNeedsTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:consumer-staging"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final ContainerRecord OVEN = FrontierWorldState.initial(BOOT).inventory().containers().values().stream()
            .filter(container -> container.ownerId().equals(HOME) && container.productionStation().isPresent()).findFirst().orElseThrow();
    private static final ResourceCustody.Container OUTPUT = OVEN.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.OUTPUT);
    private static final SubjectId LOT = new SubjectId("lot:finite-bread"), MISSION = new SubjectId("transport:test");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind) { return new CanonicalOwnerId(BOOT.worldId(), kind, HOME); }
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY), CONSUMER = owner(CanonicalOwnerId.Kind.TRANSPORT);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(BOOT.settlements().getFirst().anchor());
    private static final ContainerRecord DOCK = ContainerRecord.storage(new SubjectId("container:loading-stock"), HOME, 27, StorageBlockKind.BARREL,
            new ResourceStoragePolicy(new ShipmentEndpoint.Storage(HOME, new SubjectId("container:loading-stock"), FLOOR, Optional.empty(), FLOOR),
                    ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
    private static final ResourceCustody.Container DESTINATION = (ResourceCustody.Container) DOCK.storage().orElseThrow().endpoint().custody();
    private static ResourceConsumptionCommitment intent(CanonicalOwnerId consumer, ResourceCustody.Container source) {
        return new ResourceConsumptionCommitment(MISSION, new SubjectId("quote:current"), consumer, FoodCatalog.BREAD, 6,
                Set.of(source), ClaimPurpose.EXPEDITION_SUPPLY);
    }
    private static ResourceStockState stock(ResourceCustody.Container at) {
        var account = ContainerResourceAccounts.id(at);
        var ledger = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 6, "finite batch", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, at, Map.of(LOT, 6), Map.of())), Map.of());
        return ResourceStockState.fresh(STOCK, ledger, Map.of(CONSUMER, Set.of(ActorActivityKind.GROUP_MEMBER),
                owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(
                java.util.stream.Stream.of(OVEN.id(), DOCK.id(), at.containerId()).distinct().map(id -> ResourceStockSource.fresh(STOCK, id)).toList()));
    }
    private static ResourceStockState plan(ResourceStockState stock, long sequence, ResourceConsumptionCommitment... consumers) {
        var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY);
        var decision = new SettlementProductionPlan(economy, sequence, Set.of(DOCK.id()), Set.of(), List.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(consumers));
        return stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, sequence), decision));
    }
    @Test void movingTheLoadingRequirementReleasesUnstartedOutputAndRequestsItsRealDelivery() {
        var protectedOutput = plan(stock(OUTPUT), 1, intent(CONSUMER, OUTPUT));
        assertEquals(0, protectedOutput.resources().unclaimedQuantity(ContainerResourceAccounts.id(OUTPUT), HOME, FoodCatalog.BREAD));
        var staged = plan(protectedOutput, 2, intent(CONSUMER, DESTINATION));
        assertEquals(6, staged.resources().unclaimedQuantity(ContainerResourceAccounts.id(OUTPUT), HOME, FoodCatalog.BREAD));
        assertEquals(6, staged.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        var needs = ConsumptionStagingNeeds.read(BOOT, staged, List.of(OVEN, DOCK));
        var need = assertInstanceOf(CargoDeliveryNeed.Relocate.class, needs.getFirst().route());
        assertEquals(OUTPUT, need.pickup().custody()); assertEquals(DESTINATION, need.receiving().custody());
        assertEquals(6, ((CargoDeliveryNeed.Material) needs.getFirst().payload()).quantity());
        var collection = new CargoDeliveryNeed(owner(CanonicalOwnerId.Kind.PRODUCTION_STATION), new SubjectId("delivery:ordinary-output"),
                new CargoDeliveryNeed.Collect(need.pickup()), new CargoDeliveryNeed.Material(FoodCatalog.BREAD, 6));
        assertEquals(needs, ConsumptionStagingNeeds.coordinateCollections(List.of(needs.getFirst(), collection), needs, List.of(), staged.allocations()));
    }
    @Test void provisionsAlreadyCollectedIntoAPantryCanBeMovedToTheCaravanDock() {
        var pantry = FrontierWorldState.initial(BOOT).inventory().containers().get(CommunalDiningPlan.initialFoodStorage(BOOT, HOME));
        var source = (ResourceCustody.Container) pantry.storage().orElseThrow().endpoint().custody();
        var staged = plan(stock(source), 1, intent(CONSUMER, DESTINATION));
        var needs = ConsumptionStagingNeeds.read(BOOT, staged, List.of(pantry, DOCK));
        assertEquals(1, needs.size());
        var route = assertInstanceOf(CargoDeliveryNeed.Relocate.class, needs.getFirst().route());
        assertEquals(source, route.pickup().custody());
        assertEquals(DESTINATION, route.receiving().custody());
        assertEquals(6, ((CargoDeliveryNeed.Material) needs.getFirst().payload()).quantity());
    }
    @Test void onlyActualArrivalAtTheLoadingStockSatisfiesTheReservation() {
        var staged = plan(stock(DESTINATION), 1, intent(CONSUMER, DESTINATION));
        assertEquals(6, ResourceConsumptionPlanning.quantity(staged.resources(), intent(CONSUMER, DESTINATION).use(),
                ContainerResourceAccounts.id(DESTINATION), FoodCatalog.BREAD, Map.of()));
        assertTrue(ConsumptionStagingNeeds.read(BOOT, staged, List.of(OVEN, DOCK)).isEmpty());
        var withdrawn = plan(staged, 2);
        assertEquals(6, withdrawn.resources().unclaimedQuantity(ContainerResourceAccounts.id(DESTINATION), HOME, FoodCatalog.BREAD));
    }
    @Test void stagingCannotTakeOutputAlreadyClaimedByAnotherConsumer() {
        var other = new ResourceConsumptionCommitment(new SubjectId("meal:other-consumer"), new SubjectId("quote:other"),
                owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY), FoodCatalog.BREAD, 6, Set.of(OUTPUT), ClaimPurpose.EXPEDITION_SUPPLY);
        var stock = plan(stock(OUTPUT), 1, other, intent(CONSUMER, DESTINATION));
        assertTrue(ConsumptionStagingNeeds.read(BOOT, stock, List.of(OVEN, DOCK)).isEmpty());
        assertEquals(0, stock.resources().unclaimedQuantity(ContainerResourceAccounts.id(OUTPUT), HOME, FoodCatalog.BREAD));
    }

    @Test void everyBatchedGoodIsCountedInTheWarehouse() {
        var account = ContainerResourceAccounts.id(DESTINATION); var charcoal = new SubjectId("lot:charcoal");
        var ledger = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 6, "bread", List.of()),
                charcoal, new ResourceLot(charcoal, HOME, "minecraft:charcoal", 9, "charcoal", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, DESTINATION, Map.of(LOT, 6, charcoal, 9), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(STOCK, ledger, Map.of(CONSUMER, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, DOCK.id()))));
        assertEquals(Map.of(FoodCatalog.BREAD, 6, "minecraft:charcoal", 9),
                SettlementDeliveryDemands.warehoused(stock, List.of(DOCK), Set.of(FoodCatalog.BREAD, "minecraft:charcoal")));
    }
}
