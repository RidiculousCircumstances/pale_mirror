package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnerObservatoryTest {
    private static final WorldId WORLD = new WorldId("test:owner-observatory");
    private static final SubjectId HOME = new SubjectId("settlement:owner"), ACTOR = new SubjectId("resident:owner"), CONTAINER = new SubjectId("container:owner");
    private static final SubjectId LOT = new SubjectId("lot:bread"), ACCOUNT = new SubjectId("custody:actor"), STORE = new SubjectId("custody:store");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static ResourceStockChange.Borrow loan() {
        var activity = new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:owner"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION);
        var request = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(), activity, ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSE, new ResidentAuthorityState.Grant(request, request.successor()));
    }
    private static ResourceStockState stock() {
        var lots = Map.of(LOT, new ResourceLot(LOT, HOME, "minecraft:bread", 12, "finite", List.of()));
        var actor = new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(ACTOR), Map.of(LOT, 2), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)));
        var store = new CustodyAccount(STORE, new ResourceCustody.Container(CONTAINER), Map.of(LOT, 10), Map.of());
        return ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), Map.of(ACCOUNT, actor, STORE, store), Map.of()),
                Map.of(HOUSE, Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, CONTAINER))));
    }
    @Test void snapshotPartitionsActualCustodyAndKeepsMissingOwnersUnknown() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41"); var stock = stock();
        var graph = new FrontierV3EconomyGraphSnapshot(UUID.randomUUID(), WORLD, HOME, 25, rules, List.of(),
                List.of(new FrontierV3EconomyGraphSnapshot.Publication(STOCK, 0, "PUBLISHED")), Optional.of(stock), List.of(), Optional.empty(), List.of(),
                Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of());
        var home = new FrontierV3OwnerEconomyProjection.Home(HOME, "Owner", 0, 64, 0, graph, Optional.empty(), Map.of(), 0, 0, Optional.empty());
        var result = FrontierV3OwnerEconomyProjection.snapshot(List.of(home), new WorldBounds(0, 0, 16, 16), 123, 25, "REGISTERED");
        var rows = (List<?>) result.get("stocks"); var bread = (Map<?, ?>) rows.getFirst();
        assertEquals(12L, bread.get("total")); assertEquals(10L, bread.get("stored")); assertEquals(2L, bread.get("carried"));
        assertEquals("OBSERVATION_SEQUENCE", result.get("revisionKind"));
        assertNull(((Map<?, ?>) ((List<?>) result.get("settlements")).getFirst()).get("balanceRaw"));
        assertEquals(List.of(), result.get("jobs"));
    }
    @Test void consumptionCountsOnlyTheConfirmedPortionAndCannotInferProductionFromAResourceLoan() {
        var before = stock().apply(loan()); var at = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), loan(), actor,
                before.resources().accounts().get(ACCOUNT), Map.of(LOT, 2));
        var next = before.apply(consume); assertEquals(10, next.resources().totalQuantity(HOME, "minecraft:bread"));
        var rows = FrontierV3ObservatoryEvents.stock(new FrontierV3ObservatoryEvents.Stock(consume, before, next.revision(), 25));
        assertEquals(1, rows.size()); assertEquals("MEAL", rows.getFirst().get("category")); assertEquals(2, rows.getFirst().get("quantity"));
        assertFalse(FrontierV3ObservatoryEvents.relevant(loan()));
        assertEquals(List.of(), FrontierV3ObservatoryEvents.stock(new FrontierV3ObservatoryEvents.Stock(loan(), stock(), before.revision(), 25)));
    }
    @Test void exhaustingTheLastNativePortionIsMeasuredWhenStockActuallyChanges() {
        var access = loan();
        var binding = new PhysicalStackBinding(new SubjectId("binding:last-portion"), ACCOUNT,
                new PhysicalStackAddress.ActorPocket(ACTOR, ActorBodyId.entityId(WORLD, ACTOR), 0), 1,
                FoodCatalog.BREAD, Map.of(LOT, 2), Map.of());
        var actor = stock().resources().accounts().get(ACCOUNT);
        var ledger = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 2, "earned", List.of())),
                Map.of(), Map.of(ACCOUNT, actor), Map.of(binding.id(), binding));
        var request = new ResourceStockChange.Consume(STOCK, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_CONSUME, 1),
                access, new ActorActuationId(new ActorBodyId(ACTOR, 1), access.activity().execution()), binding, Map.of(LOT, 2));
        var pending = OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.MEAL))).apply(access).apply(request);
        var observed = new ResourceStockChange.Observed(request, new OwnerOperationId(request.physicalPublisher(), OwnerOperationId.Kind.RESOURCE_OUTCOME, 1),
                ResourceStockChange.Outcome.APPLIED, List.of(), List.of(), UUID.randomUUID(), "a".repeat(64));
        var closed = new ResourceStockChange.Closed(observed, new OwnerOperationId(request.physicalPublisher(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        var after = pending.apply(observed);
        assertFalse(after.resources().lots().containsKey(LOT));
        assertTrue(FrontierV3ObservatoryEvents.relevant(observed));
        var rows = FrontierV3ObservatoryEvents.stock(new FrontierV3ObservatoryEvents.Stock(observed, pending, after.revision(), 25));
        assertEquals(2, rows.getFirst().get("quantity"));
        assertFalse(FrontierV3ObservatoryEvents.relevant(closed));
    }
    @Test void partialPaidDeliveryUsesAcquiredQuantityAndDoesNotTurnEstimatedTransportCostIntoPaidMoney() {
        var seller = new SubjectId("settlement:seller");
        var deal = new TradeAgreement(new SubjectId("deal:partial"), owner(CanonicalOwnerId.Kind.TRADE, HOME), new GoodsTradeParty(HOME, EconomicOwnerKind.SETTLEMENT_TREASURY),
                owner(CanonicalOwnerId.Kind.TRADE, seller), new GoodsTradeParty(seller, EconomicOwnerKind.SETTLEMENT_TREASURY), "minecraft:bread", 10,
                FixedScalar.whole(2), FixedScalar.whole(100), 1, 0, 100);
        var row = FrontierV3ObservatoryEvents.sale(new FrontierV3ObservatoryEvents.Sale(deal, 3, 17, 25));
        assertEquals(3, row.get("quantity")); assertEquals(FixedScalar.whole(2).raw(), row.get("goodsUnitRaw")); assertEquals(0L, row.get("deliveryUnitRaw"));
    }
    @Test void aRepeatedHarvestCountsTheNewOutputInsteadOfTheAccumulatedCarriedLot() {
        var producer = owner(CanonicalOwnerId.Kind.CULTIVATION, HOME);
        var admission = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(producer, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field:owner"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(admission, admission.successor());
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_BORROW, 1), producer, grant);
        var part = new ResourceLot(new SubjectId("lot:harvest"), HOME, "minecraft:wheat", 5, "field-harvest", List.of());
        var carry = new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(ACTOR), Map.of(part.id(), 5), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)));
        var before = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(Map.of(part.id(), part), Map.of(), Map.of(ACCOUNT, carry), Map.of()),
                Map.of(producer, Set.of(ActorActivityKind.FIELD_HARVEST)), ResourceStockSources.fresh(List.of())).apply(access);
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(SurfaceAnchor.at(0, 64, 0), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()), Optional.empty());
        var effect = new OwnedWorkEffect(UUID.randomUUID(), grant,
                new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)), new OwnedWorkEffect.CanonicalResult(producer));
        var change = new ResourceExtractionAccrued(STOCK, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED, 1), access, effect,
                new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:wheat", 2), part.withQuantity(7), ACCOUNT, new ActorItemSlot.Pocket(0), Optional.empty());
        var next = before.apply(change);
        assertEquals(7, next.resources().totalQuantity(HOME, "minecraft:wheat"));
        var rows = FrontierV3ObservatoryEvents.stock(new FrontierV3ObservatoryEvents.Stock(change, before, next.revision(), 25));
        assertEquals(1, rows.size()); assertEquals("EXTRACTION", rows.getFirst().get("category"));
        assertEquals(2, rows.getFirst().get("quantity"), "five carried wheat plus two harvested must report two new wheat");
    }
    @Test void transferTitleAndRecipientReceiptAreDistinctDatedFlowRecords() {
        var buyer = new SubjectId("settlement:buyer");
        var destination = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, buyer);
        var transport = owner(CanonicalOwnerId.Kind.TRANSPORT, buyer);
        var mission = new SubjectId("transport:mission");
        var request = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(transport, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, mission, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var claim = new ClaimAllocation(new SubjectId("claim:cargo"), mission, HOME, FoodCatalog.BREAD, 2, Map.of(LOT, 2), ClaimPurpose.GOODS_TRADE);
        var pickup = new ShipmentEndpoint.Storage(HOME, CONTAINER, SurfaceAnchor.at(0,64,0), Optional.empty(), SurfaceAnchor.at(0,64,0));
        var receiving = new ShipmentEndpoint.Storage(buyer, new SubjectId("container:buyer"), SurfaceAnchor.at(8,64,0), Optional.empty(), SurfaceAnchor.at(8,64,0));
        var split = new SubjectId("lot:exported-bread");
        var permit = new ResourceCargoPermit(new SubjectId("delivery:bread"), STOCK, destination,
                new ResidentAuthorityState.Grant(request, request.successor()), ContainerResourceAccounts.id(new ResourceCustody.Container(CONTAINER)), ACCOUNT, claim,
                pickup, receiving, Map.of(LOT,split));
        var export = new ResourceCargoChange.Export(STOCK, new OwnerOperationId(transport, OwnerOperationId.Kind.CARGO_EXPORT, 1), permit);
        var account = new CustodyAccount(ACCOUNT, permit.carriedCustody(), Map.of(split,2), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)));
        var parcel = new FungibleCargoParcel(permit.delivery(), HOME, buyer, account,
                Map.of(split,new ResourceLot(split,buyer,FoodCatalog.BREAD,2,"trade",List.of(LOT))), List.of());
        var imported = new ResourceCargoChange.Import(destination, new OwnerOperationId(transport, OwnerOperationId.Kind.CARGO_IMPORT, 1), permit, parcel);
        var receipt = new ResourceCargoChange.Complete(destination,new OwnerOperationId(transport,OwnerOperationId.Kind.CARGO_COMPLETE,1),permit);
        var changes = List.of(export, imported, receipt);
        var categories = List.of("CARGO_EXPORT","CARGO_IMPORT","CARGO_RECEIVED");
        var identifiers = new HashSet<>();
        for (int n=0;n<changes.size();n++) {
            var change = changes.get(n);
            assertTrue(FrontierV3ObservatoryEvents.relevant(change));
            var event = new FrontierV3ObservatoryEvents.Stock(change, stock(), n+1, 100+n);
            var row = FrontierV3ObservatoryEvents.stock(event).getFirst();
            assertEquals(categories.get(n),row.get("category")); assertEquals(2,row.get("quantity"));
            assertEquals(change.target().subject().value(),row.get("town"));
            assertTrue(row.get("id").toString().contains(permit.delivery().value()));
            assertTrue(identifiers.add(row.get("id")));
        }
        assertFalse(FrontierV3ObservatoryEvents.relevant(new ResourceCargoChange.Acknowledge(STOCK,
                new OwnerOperationId(transport,OwnerOperationId.Kind.CARGO_ACKNOWLEDGE,1),permit)));
    }

}
