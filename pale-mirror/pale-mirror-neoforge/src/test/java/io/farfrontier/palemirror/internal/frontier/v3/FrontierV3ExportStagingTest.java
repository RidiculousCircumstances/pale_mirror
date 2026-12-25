package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ExportStagingTest {
    private static final String ITEM = "minecraft:wheat";
    private record Fixture(FrontierV3OwnedExportStaging.Input input, ShipmentEndpoint from, ShipmentEndpoint to,
            FrontierV3OwnedExportStaging.Plan plan, SubjectId person) { }
    private static Fixture fixture() {
        var boot = FrontierBootstrapper.create(new WorldId("test:export-staging"), 140, FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
        var geometry = FrontierWorldState.initial(boot);
        var seed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream()
                .filter(value -> value.sources().stream().filter(source -> source.container().storage()
                    .filter(policy -> policy.role() == ResourceStorageRole.WAREHOUSE).isPresent()).count() >= 2).findFirst().orElseThrow();
        var stores = seed.sources().stream().filter(source -> source.container().storage()
                .filter(policy -> policy.role() == ResourceStorageRole.WAREHOUSE).isPresent()).toList();
        var from = stores.getFirst().container().storage().orElseThrow().endpoint();
        var to = stores.get(1).container().storage().orElseThrow().endpoint();
        var lot = new SubjectId("lot:exportable-wheat"); var account = ContainerResourceAccounts.id((ResourceCustody.Container) from.custody());
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, seed.settlement(), ITEM, 23, "fixture", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, from.custody(), Map.of(lot, 23), Map.of())), Map.of());
        var initial = seed.initial(boot.worldId());
        var stock = ResourceStockState.fresh(initial.owner(), ledger, initial.controllers(), initial.sources());
        var participants = GoodsParticipantDeclarations.initial(boot).participants();
        var home = boot.settlements().stream().filter(value -> value.id().equals(seed.settlement())).findFirst().orElseThrow();
        var peer = boot.settlements().stream().filter(value -> !value.id().equals(seed.settlement())).findFirst().orElseThrow();
        var seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home.id()),
                Set.of(home.residents().getFirst().id()), participants.get(home.id())).quoted(participants.get(home.id()),
                List.of(new GoodsParticipantPolicy.Intent(ITEM, GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1))), 100_000);
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, peer.id()),
                Set.of(peer.residents().getFirst().id()), participants.get(peer.id())).quoted(participants.get(peer.id()),
                List.of(new GoodsParticipantPolicy.Intent(ITEM, GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(100))), 100_000);
        var finance = new FinanceOwnerState(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.FINANCE, new SubjectId("world:finance")),
                0, EconomicLedger.bootstrap(boot), Map.of());
        var byId = stores.stream().collect(java.util.stream.Collectors.toMap(value -> value.container().id(), value -> value));
        var input = new FrontierV3OwnedExportStaging.Input(geometry, seller, stock, finance, List.of(buyer), byId,
                List.of(), List.of(), from.station(), 0, Optional.empty());
        return new Fixture(input, from, to, new FrontierV3OwnedExportStaging.Plan(ITEM, from, to, 20, 1, 100_000), home.residents().getFirst().id());
    }
    private static FrontierV3OwnedExportStaging.Input replace(FrontierV3OwnedExportStaging.Input input, ResourceStockState stock,
            List<TradeOwnerState> peers, List<LogisticsJob> jobs) {
        return new FrontierV3OwnedExportStaging.Input(input.geometry(), input.seller(), stock, input.finance(), peers, input.stores(),
                input.equipment(), jobs, input.packHome(), input.tick(), input.valuation());
    }
    @Test void physicalStockWithoutEconomicPermissionOrBuyerDoesNotAuthorizePreparation() {
        var f = fixture();
        var request = f.plan().current(f.input()).orElseThrow();
        assertEquals(20, ((CargoDeliveryNeed.Material) request.payload()).quantity());
        assertEquals(new CargoDeliveryNeed.Relocate(f.from(), f.to()), request.route());
        assertFalse(request.unblocksWork(), "an unconfirmed export must not claim to unblock local production");
        var economy = new CanonicalOwnerId(f.input().seller().owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, f.input().seller().owner().subject());
        // All physical wheat is excluded from the admitted pool: an old SELL
        // quote cannot override the stock owner's current spending permission.
        var plan = new SettlementProductionPlan(economy, 1, Set.of(), Set.of(ITEM), List.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var allocated = f.input().stock().apply(new ResourceAllocationChanged(f.input().stock().owner(),
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        assertEquals(23, allocated.resources().totalQuantity(economy.subject(), ITEM));
        assertTrue(f.plan().current(replace(f.input(), allocated, f.input().peers(), List.of())).isEmpty());
        assertTrue(f.plan().current(replace(f.input(), f.input().stock(), List.of(), List.of())).isEmpty());
    }
    @Test void anAdmittedCarrierPreventsAnotherPreparationOfTheSameLoad() {
        var f = fixture(); var input = f.input(); var request = f.plan().current(input).orElseThrow();
        var courier = new CanonicalOwnerId(input.seller().owner().world(), CanonicalOwnerId.Kind.LOGISTICS, input.seller().owner().subject());
        var grant = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(courier.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, f.person()),
                new OwnerOperationId(courier, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, request.id(), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var source = input.stock().resources().accounts().values().iterator().next();
        var personal = new ResourceCustody.Actor(f.person()); var carried = new SubjectId("custody:export-carrier");
        var take = new ActorContainerItemOrder(request.id(), f.person(), ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source.id(), source.custody(), carried, personal, Optional.empty(), ITEM, source.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(f.from().containerId()), f.from().station(), new ActorItemSlot.Pocket(0), 1, 1);
        var place = new ActorContainerItemOrder(request.id(), f.person(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carried, personal, ContainerResourceAccounts.id((ResourceCustody.Container) f.to().custody()), f.to().custody(), Optional.empty(), ITEM, source.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(f.to().containerId()), f.to().station(), new ActorItemSlot.Pocket(0), 2, 1);
        var trip = new LogisticsJob(grant, request.requester(), request.id(), new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_DESTINATION, f.from().station(), Optional.empty(), 1);
        assertTrue(f.plan().current(replace(input, input.stock(), input.peers(), List.of(trip))).isEmpty());
        assertTrue(f.plan().current(replace(input, input.stock(), List.of(), List.of(trip))).isEmpty());
    }
    @Test void exhaustionAtOneDockContinuesWithTheOtherDockInsteadOfCompletingEmpty() {
        var f = fixture(); var input = f.input();
        var task = new FrontierV3OwnedExportStaging.Task(input, FrontierV3OwnedExportStaging.opportunities(input).getFirst(), Map.of());
        // Observe the boundary after all origins at the first dock have failed.
        // A revoked CPU lease permits one checkpoint, before any terrain work.
        task.stage = 4; task.receiving = f.from(); task.targets.put(f.from().station(), f.from()); task.targets.put(f.to().station(), f.to());
        try (var grant = PreparationSliceBudget.bind(() -> false)) {
            assertTrue(task.advance().isEmpty(), "another receiver remains to investigate");
        }
        assertEquals(Set.of(f.to().station()), task.targets.keySet());
        assertEquals(2, task.stage, "resume dock selection rather than restart the same first dock next review");
    }
}
