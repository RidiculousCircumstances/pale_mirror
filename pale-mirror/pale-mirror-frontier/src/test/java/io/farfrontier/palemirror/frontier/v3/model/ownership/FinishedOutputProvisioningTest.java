package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionSupplyPlanning;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FinishedOutputProvisioningTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:finished-provisions"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final ContainerRecord OVEN = FrontierWorldState.initial(BOOT).inventory().containers().values().stream()
            .filter(value -> value.ownerId().equals(HOME) && value.productionStation()
                    .filter(station -> station.capability() == ProductionStationSpec.Capability.BAKING).isPresent()).findFirst().orElseThrow();

    @Test void aCrewCanPlanRealFinishedFoodWithoutInventingAWarehouseTransferOrSpendingAnotherClaim() {
        var output = OVEN.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var account = ContainerResourceAccounts.id(output); var lot = new SubjectId("lot:baked");
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, 4, "baked", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, output, Map.of(lot, 4), Map.of())), Map.of());
        ledger = ledger.reserve(new ClaimAllocation(new SubjectId("claim:another-trip"), new SubjectId("work:another-trip"), HOME,
                FoodCatalog.BREAD, 1, Map.of(lot, 1), ClaimPurpose.EXPEDITION_SUPPLY), account);
        var sources = OwnedStockAvailability.withdrawable(BOOT, HOME, ledger, List.of(OVEN, OVEN), FoodCatalog.BREAD, true);
        assertEquals(3, sources.stream().mapToInt(ResourceStorageSelection.Source::quantity).sum(), "duplicate declarations and existing promises are not extra food");
        assertTrue(OwnedStockAvailability.withdrawable(BOOT, HOME, ledger, List.of(OVEN), FoodCatalog.BREAD, false).isEmpty(),
                "finished-output access remains an explicit consumer capability");
        var actor = new SubjectId("resident:carrier"); var before = ledger;
        var loads = ExpeditionSupplyPlanning.allocateLoads(new SubjectId("mission:food"), HOME, FoodCatalog.BREAD, ledger,
                List.of(new ExpeditionSupplyPlanning.LoadNeed(actor, 2, List.of(new ActorItemSlot.Pocket(0)))),
                (need, current) -> OwnedStockAvailability.withdrawable(BOOT, HOME, current, List.of(OVEN), FoodCatalog.BREAD, true).stream().findFirst()).orElseThrow();
        var order = loads.orders().getFirst();
        assertEquals(output, ((ActorContainerItemOrder.Portion.Fungible) order.portion()).sourceCustody());
        assertInstanceOf(ActorContainerItemOrder.ContainerEndpoint.FungibleStation.class, order.containerEndpoint());
        assertEquals(1, loads.remaining().unclaimedQuantity(account, HOME, FoodCatalog.BREAD));
        assertEquals(4, before.totalQuantity(HOME, FoodCatalog.BREAD), "preparing provisions cannot move or create food");
    }

    @Test void unpublishedLotsCannotEnterTheManifestEvenWhenTheySortBeforeAvailableBread() {
        var custody = OVEN.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var account = ContainerResourceAccounts.id(custody); var blocked = new SubjectId("lot:a-unpublished"); var ready = new SubjectId("lot:z-ready");
        var ledger = new FungibleResourceLedger(Map.of(blocked, new ResourceLot(blocked, HOME, FoodCatalog.BREAD, 4, "baked", List.of()),
                ready, new ResourceLot(ready, HOME, FoodCatalog.BREAD, 2, "baked", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, custody, Map.of(blocked, 4, ready, 2), Map.of())), Map.of());
        var withheld = Map.of(account, Map.of(blocked, 4)); var actor = new SubjectId("resident:carrier"); var mission = new SubjectId("mission:published-food");
        var loads = ExpeditionSupplyPlanning.allocateLoads(mission, HOME, FoodCatalog.BREAD, ledger,
                List.of(new ExpeditionSupplyPlanning.LoadNeed(actor, 2, List.of(new ActorItemSlot.Pocket(0)))), withheld,
                (need, current) -> OwnedStockAvailability.withdrawable(BOOT, HOME, current, List.of(OVEN), FoodCatalog.BREAD, true, withheld).stream().findFirst()).orElseThrow();
        var order = loads.orders().getFirst();
        assertEquals(Map.of(ready, 2), ((ActorContainerItemOrder.Portion.Fungible) order.portion()).lotQuantities());
        var transport = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.TRANSPORT, HOME);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(transport, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, mission,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var access = new ResourceStockChange.Borrow(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME),
                new OwnerOperationId(transport, OwnerOperationId.Kind.RESOURCE_BORROW, 1), transport, new ResidentAuthorityState.Grant(acquire, acquire.successor()));
        assertDoesNotThrow(() -> ResourceStockTransferScope.require(access, order), "a real GROUP_MEMBER can execute the planned OUTPUT pickup");
        var input = OVEN.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.INPUT);
        var forbidden = new ActorContainerItemOrder(order.ownerId(), actor, order.direction(),
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(input), input,
                    ((ActorContainerItemOrder.Portion.Fungible) order.portion()).destinationAccountId(), new ResourceCustody.Actor(actor),
                    Optional.empty(), FoodCatalog.BREAD, Map.of(ready, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(OVEN.productionStation().orElseThrow(), ActorContainerItemOrder.StationPort.INPUT),
                order.station(), order.actorSlot(), order.goalOrdinal(), order.goalRevision());
        assertThrows(IllegalArgumentException.class, () -> ResourceStockTransferScope.require(access, forbidden));
    }

    @Test void rawInputsFuelForeignStockAndPersonalFoodAreNotPublicFinishedOutput() {
        var spec = OVEN.productionStation().orElseThrow(); var lots = new HashMap<SubjectId, ResourceLot>();
        var accounts = new HashMap<SubjectId, CustodyAccount>(); int index = 0;
        for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.FUEL, ActorContainerItemOrder.StationPort.OUTPUT)) {
            var custody = spec.custody(port); var account = ContainerResourceAccounts.id(custody); var lot = new SubjectId("lot:port-" + index++);
            var owner = port == ActorContainerItemOrder.StationPort.OUTPUT ? new SubjectId("settlement:foreign") : HOME;
            lots.put(lot, new ResourceLot(lot, owner, FoodCatalog.BREAD, 4, "finite", List.of()));
            accounts.put(account, new CustodyAccount(account, custody, Map.of(lot, 4), Map.of()));
        }
        var actor = new SubjectId("resident:private"); var carried = new SubjectId("lot:carried"); var pocket = new SubjectId("custody:carried");
        lots.put(carried, new ResourceLot(carried, HOME, FoodCatalog.BREAD, 2, "carried", List.of()));
        accounts.put(pocket, new CustodyAccount(pocket, new ResourceCustody.Actor(actor), Map.of(carried, 2), Map.of()));
        var ledger = new FungibleResourceLedger(lots, Map.of(), accounts, Map.of());
        assertTrue(OwnedStockAvailability.withdrawable(BOOT, HOME, ledger, List.of(OVEN), FoodCatalog.BREAD, true).isEmpty());
    }
}
