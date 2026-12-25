package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActivityTraceReplanEventsTest {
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
    @Test void consumptionCountsOnlyTheConfirmedPortionAndCannotInferProductionFromAResourceLoan() {
        var before = stock().apply(loan()); var at = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), loan(), actor,
                before.resources().accounts().get(ACCOUNT), Map.of(LOT, 2));
        var next = before.apply(consume); assertEquals(10, next.resources().totalQuantity(HOME, "minecraft:bread"));
        var facts = ActivityTraceReplanEvents.describe(consume, before, next);
        assertEquals("CONSUMPTION_COVERAGE_UNKNOWN", facts.get("classification"));
        assertEquals(2, facts.get("quantity"));
        assertEquals(Map.of(), ActivityTraceReplanEvents.describe(consume, next, next));
        assertEquals("OWNER_SEQUENCE_GAP", ActivityTraceReplanEvents.describe(consume, stock(), next).get("classification"));
        assertEquals(Map.of(), ActivityTraceReplanEvents.describe(loan(), stock(), before));
    }

    @Test void oneAcceptedExtractionDistributesOnlyNewUnitsAcrossTheCurrentWitness() {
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
        var use = new SourceProductionRequest.Use(new SubjectId("source:field"), producer, "field", 0);
        var first = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event("first", "field",
                Optional.empty(), Optional.empty(), "minecraft:wheat", 1, 1, 0, 0, 1);
        var second = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event("second", "field",
                Optional.empty(), Optional.empty(), "minecraft:wheat", 1, 1, 1, 2, 3);
        var witness = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness("partial", List.of(first, second),
                List.of(), List.of(), List.of(), List.of());
        var programme = new ProductionMaterialProgramme(STOCK, 0, Optional.empty(), witness,
                Map.of(first.id(), new ProductionMaterialProgramme.Source(use, Set.of()), second.id(), new ProductionMaterialProgramme.Source(use, Set.of())));
        var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var plan = new SettlementProductionPlan(economy, 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of(),
                List.of(), List.of(), List.of(), Optional.of(programme));
        before = before.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(SurfaceAnchor.at(0, 64, 0), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()), Optional.empty());
        var effect = new OwnedWorkEffect(UUID.randomUUID(), grant,
                new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)), new OwnedWorkEffect.CanonicalResult(producer));
        var change = new ResourceExtractionAccrued(STOCK, new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED, 1), access, effect,
                new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:wheat", 2), part.withQuantity(7), ACCOUNT, new ActorItemSlot.Pocket(0), Optional.empty(), Optional.of(use));
        var next = before.apply(change);
        assertEquals(7, next.resources().totalQuantity(HOME, "minecraft:wheat"));
        var facts = ActivityTraceReplanEvents.describe(change, before, next);
        assertEquals("MATCHED_MATERIAL_EFFECT", facts.get("classification"));
        assertEquals(2L, facts.get("matchedQuantity"));
        assertEquals(0L, facts.get("unmatchedQuantity"));
        assertEquals(2, ((List<?>) facts.get("attributions")).size());
        assertEquals(Map.of(), ActivityTraceReplanEvents.describe(change, next, next));
    }
    @Test void cargoCancellationWithdrawsTheExactReservationWithoutCountingDelivery() {
        var buyer = new SubjectId("settlement:buyer");
        var trade = owner(CanonicalOwnerId.Kind.TRADE, buyer);
        var destination = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, buyer);
        var activity = new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, new SubjectId("trade:shipment"),
                ActorActivityCapability.Interruption.RETAIN_CONTINUATION);
        var acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(trade, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(), activity,
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var pickup = new ShipmentEndpoint.Storage(HOME, CONTAINER, SurfaceAnchor.at(0, 64, 0), Optional.empty(), SurfaceAnchor.at(0, 64, 0));
        var receiving = new ShipmentEndpoint.Storage(buyer, new SubjectId("container:buyer"), SurfaceAnchor.at(4, 64, 0), Optional.empty(), SurfaceAnchor.at(4, 64, 0));
        var custody = (ResourceCustody.Container) pickup.custody();
        var source = ContainerResourceAccounts.id(custody);
        var claim = new ClaimAllocation(new SubjectId("claim:shipment"), new SubjectId("trade:shipment"), HOME, "minecraft:bread", 2, Map.of(LOT,2), ClaimPurpose.GOODS_TRADE);
        var permit = new ResourceCargoPermit(new SubjectId("delivery:shipment"), STOCK, destination,
                new ResidentAuthorityState.Grant(acquire, acquire.successor()), source, ACCOUNT, claim, pickup, receiving,
                Map.of(LOT,new SubjectId("lot:buyer")));
        var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT,HOME,"minecraft:bread",12,"finite",List.of())),
                Map.of(), Map.of(source,new CustodyAccount(source,custody,Map.of(LOT,12),Map.of())), Map.of());
        var before = ResourceStockState.fresh(STOCK,resources,Map.of(HOUSE,Set.of(ActorActivityKind.MEAL)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK,CONTAINER))));
        var admit = new ResourceCargoChange.Admit(STOCK,new OwnerOperationId(trade,OwnerOperationId.Kind.CARGO_ADMIT,1),permit,ResourceCargoChange.Role.SOURCE);
        var reserved = before.apply(admit);
        var start = ActivityTraceReplanEvents.describe(admit,before,reserved);
        assertEquals("NEW_CARGO_ADMISSION",start.get("classification"));
        assertEquals("RESERVED",start.get("nextStage"));
        assertEquals(2,start.get("quantity"));
        var cancel = new ResourceCargoChange.Cancel(STOCK,new OwnerOperationId(trade,OwnerOperationId.Kind.CARGO_CANCEL,1),permit,ResourceCargoChange.Role.SOURCE);
        var cancelled = reserved.apply(cancel);
        var end = ActivityTraceReplanEvents.describe(cancel,reserved,cancelled);
        assertEquals("CARGO_PERMISSION_LOST",end.get("classification"));
        assertEquals("CANCELLED",end.get("nextStage"));
        assertEquals(12,cancelled.resources().totalQuantity(HOME,"minecraft:bread"));
        assertEquals(Map.of(),ActivityTraceReplanEvents.describe(cancel,cancelled,cancelled));
    }
}
