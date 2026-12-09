package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionSupplyPlanning;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ResourceConsumptionStockTest {
    static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    static final CanonicalOwnerId ECONOMY = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    static final SubjectId BOX = new SubjectId("test:provision-box"), ACCOUNT = new SubjectId("test:provision-account"), LOT = new SubjectId("test:bread");
    static final ResourceCustody.Container SOURCE = new ResourceCustody.Container(BOX, ContainerSectionId.OUTPUT);
    static ResourceConsumptionCommitment commitment() {
        return new ResourceConsumptionCommitment(MISSION, new SubjectId("test:chosen-quote"), OWNER, FoodCatalog.BREAD, 6, Set.of(SOURCE), ClaimPurpose.EXPEDITION_SUPPLY);
    }
    static ResourceStockState stock(int count) {
        var resources = count == 0 ? FungibleResourceLedger.empty() : new FungibleResourceLedger(
                Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, count, "actual batch", List.of())), Map.of(),
                Map.of(ACCOUNT, new CustodyAccount(ACCOUNT, SOURCE, Map.of(LOT, count), Map.of())), Map.of());
        return ResourceStockState.fresh(STOCK, resources, Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, BOX))));
    }
    static ResourceStockState plan(ResourceStockState stock, long sequence, List<ResourceConsumptionCommitment> consumers) {
        return plan(stock, sequence, consumers, List.of());
    }
    static ResourceStockState plan(ResourceStockState stock, long sequence, List<ResourceConsumptionCommitment> consumers, List<EconomicCoverageFloor> minimum) {
        var plan = new SettlementProductionPlan(ECONOMY, sequence, Set.of(), Set.of(), List.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), consumers, minimum);
        var event = new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, sequence), plan);
        assertEquals(event, ResourceStockCodec.event(ResourceStockCodec.event(event)));
        return recover(stock.apply(event));
    }
    static ResourceStockState recover(ResourceStockState stock) { return ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock)); }
    private static ProductionStationSpec oven() {
        return new ProductionStationSpec(new SubjectId("test:oven"), new SubjectId("test:bakery"), BOX, ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                new ProductionStationSpec.WorkplaceId("baking"), END, FacilityFacing.SOUTH.step(END, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.empty());
    }
    @Test void urgentMealsRemainFreeUntilConsumedAndRecoveredTripClaimsUseOnlyTheRemainder() {
        var floor = new EconomicCoverageFloor(FoodCatalog.BREAD, 2, 100, 0);
        var state = plan(stock(6), 1, List.of(commitment()), List.of(floor));
        assertEquals(2, state.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(4, ResourceConsumptionPlanning.quantity(state.resources(), commitment().use(), ACCOUNT, FoodCatalog.BREAD, Map.of()));
        state = plan(state, 2, List.of(commitment()), List.of(floor));
        assertEquals(2, state.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(List.of(floor), state.allocations().plan().orElseThrow().minimumUrgent());
        // Two earlier household consumptions have been confirmed by stock.
        // The separate COLD recovery case exercises that actual consequence.
        var old = state.allocations();
        var progress = new ResourceAllocationState(old.plan(), old.remaining(), old.unassigned(), old.shortfalls(), old.consumptions(), Map.of(FoodCatalog.BREAD, 2L));
        var changed = ResourceConsumptionClaims.reconcile(STOCK, state.resources(), progress, old.plan().orElseThrow(), state.sources(), ignored -> false, false);
        assertEquals(0, changed.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(6, ResourceConsumptionPlanning.quantity(changed.resources(), commitment().use(), ACCOUNT, FoodCatalog.BREAD, Map.of()));
        assertEquals(2L, changed.allocations().householdConsumed().get(FoodCatalog.BREAD));
    }
    @Test void commercialConsentCanWithdrawFoodReservationWithoutDiscardingPriceAdvice() {
        var intent = commitment();
        var advice = new TradeMarketPricing.Offer(intent.justification(), OTHER, HOME, HOME, "minecraft:coal", 4,
                new FixedScalar(10), new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(20), 100),
                false, 100, 0, 1000, io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED)
                .preparing(intent, 100);
        assertSame(advice, advice.requalifyPreparation(new FixedScalar(15), 60));
        assertSame(advice, advice.fundedPreparation(50), "a smaller affordable lot remains an inquiry even above the indicative unit bid");
        assertTrue(advice.fundedPreparation(29).preparation().isEmpty(), "discovery still needs a fundable first unit and its entire freight");
        assertEquals(6, stock(6).resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD),
                "retaining a preparation inquiry cannot reserve its provisions");
        var freeStock = stock(6);
        assertEquals(6, ResourceConsumptionPlanning.adviceQuantity(freeStock.resources(), Optional.of(intent.use()), ACCOUNT, HOME, FoodCatalog.BREAD),
                "a qualified quote must remain visible before its own assignment exists");
        var stock = plan(freeStock, 1, advice.preparation().stream().map(TradeMarketPricing.Preparation::consumption).toList());
        assertEquals(6, ResourceConsumptionPlanning.adviceQuantity(stock.resources(), Optional.of(intent.use()), ACCOUNT, HOME, FoodCatalog.BREAD),
                "assignment replaces free stock and must not invalidate the same quoted load");
        assertEquals(0, ResourceConsumptionPlanning.adviceQuantity(stock.resources(), Optional.empty(), ACCOUNT, HOME, FoodCatalog.BREAD),
                "another quote cannot use those assigned units");
        assertEquals(0, stock.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        var withdrawn = advice.requalifyPreparation(new FixedScalar(1), 60);
        assertTrue(withdrawn.preparation().isEmpty());
        assertEquals(advice.reference(), withdrawn.reference());
        assertEquals(advice.goods(), withdrawn.goods());
        assertEquals(advice.departure(), withdrawn.departure(), "deferred price advice never becomes executable stock");
        stock = plan(stock, 2, withdrawn.preparation().stream().map(TradeMarketPricing.Preparation::consumption).toList());
        assertEquals(6, stock.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertTrue(advice.requalifyPreparation(new FixedScalar(15), 50).preparation().isEmpty(),
                "a smaller funded parcel still bears the whole fixed freight cost");
        assertTrue(advice.requalifyPreparation(new FixedScalar(100), 29).preparation().isEmpty(), "no cash-funded unit remains");
        var collection = new TradeMarketPricing.Offer(intent.justification(), HOME, OTHER, HOME, "minecraft:coal", 4,
                advice.goods(), advice.delivery(), true, 100, 0, 1000, advice.departure()).preparing(intent, 100);
        assertSame(collection, collection.requalifyPreparation(new FixedScalar(10), 10), "owned trip expense is not a fictitious cash freight debit");
        assertTrue(collection.requalifyPreparation(new FixedScalar(10), 9).preparation().isEmpty());
    }
    @Test void producedProvisionsLoadAtAReachableContactWithoutMovingTheInstalledMachine() {
        var stock = plan(stock(6), 1, List.of(commitment()));
        var station = oven();
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, station, ActorContainerItemOrder.StationPort.OUTPUT, END);
        var contact = ProductionInteractionStations.potential(station, UnitNavigationProfile.VILLAGER).stream()
                .filter(point -> !point.equals(endpoint.station())).findFirst().orElseThrow();
        var selected = new ResourceStorageSelection.Source(endpoint, ACCOUNT, 6, contact);
        var loads = ExpeditionSupplyPlanning.allocateLoads(MISSION, HOME, FoodCatalog.BREAD, stock.resources(),
                List.of(new ExpeditionSupplyPlanning.LoadNeed(GUIDE, 6, List.of(new ActorItemSlot.Pocket(0)))), Map.of(),
                Optional.of(commitment().use()), (need, resources) -> Optional.of(selected)).orElseThrow();
        var order = loads.orders().getFirst();
        assertEquals(contact, order.station());
        assertEquals(station, ((ActorContainerItemOrder.ContainerEndpoint.FungibleStation) order.containerEndpoint()).spec());
        var fixture = new Fixture();
        var slice = ResourceConsumptionPlanning.slice(stock.resources(), commitment().use(), order).orElseThrow();
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_BORROW, 1),
                OWNER, fixture.offer.grant(GUIDE), Optional.empty(), Optional.of(slice));
        stock = recover(stock.apply(access));
        var body = fixture.input(Map.of(GUIDE, contact, PACK, END), Optional.empty()).members().get(GUIDE).cold().orElseThrow();
        stock = recover(stock.apply(new ResourceStockColdChange.Transfer(STOCK,
                new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access, body,
                ResourceConsumptionPlanning.executing(order, slice), stock.sources().containers().get(BOX))));
        assertEquals(6, stock.allocations().consumptions().get(OWNER).loaded());
        var destination = ((ActorContainerItemOrder.Portion.Fungible) order.portion()).destinationAccountId();
        assertEquals(6, stock.resources().unclaimedQuantity(destination, HOME, FoodCatalog.BREAD));
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceStorageSelection.Source(endpoint, ACCOUNT, 6, SurfaceAnchor.at(1000, 64, 1000)));
    }
    @Test void anAcceptedNeedCreatesNeitherFoodNorAWorkerAndProtectsOnlyActualPartialOutput() {
        var empty = plan(stock(0), 1, List.of(commitment()));
        assertTrue(empty.resources().lots().isEmpty()); assertTrue(empty.resources().claims().isEmpty()); assertTrue(empty.access().isEmpty());
        var partial = plan(stock(2), 1, List.of(commitment()));
        assertEquals(2, partial.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(0, partial.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(2, ResourceConsumptionPlanning.quantity(partial.resources(), commitment().use(), ACCOUNT, FoodCatalog.BREAD, Map.of()));
        partial = plan(partial, 2, List.of(commitment()));
        assertEquals(2, partial.resources().claims().values().stream().mapToInt(ClaimAllocation::quantity).sum(), "reconsideration does not duplicate partial food");
        partial = plan(partial, 3, List.of());
        assertEquals(2, partial.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD), "withdrawn preparation releases its actual residue");
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void unusedFragmentReturnsToTheSameObligationAndCancellationPreservesPendingExecution(boolean hot) {
        var stock = stock(6);
        if (hot) {
            var physical = new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
            stock = stock.apply(new ResourceStockSourceChange.BeginLoad(stock.sources().containers().get(BOX),
                    new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), ContainerExactImage.empty(STOCK, BOX)));
            var lease = new PhysicalCustodyLease(new SubjectId("test:scope"), BOX, new SubjectId("test:provider"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
            var authority = new ResourceStockLayout.Container(STOCK, SOURCE, lease);
            var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(BOX, 1));
            var layout = new ResourceStockLayout(stock.resources().accounts().get(ACCOUNT), List.of(), authority,
                    List.of(new FungiblePhysicalObservation.Stack(address, FoodCatalog.BREAD, 6)));
            var source = stock.sources().containers().get(BOX);
            stock = stock.apply(new ResourceStockSourceChange.Loaded(source,
                    new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, source.generation()), List.of(layout)));
        }
        stock = plan(stock, 1, List.of(commitment()));
        var station = oven();
        var endpoint = new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.OUTPUT);
        var order = new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ACCOUNT, SOURCE, new SubjectId("test:personal"), new ResourceCustody.Actor(GUIDE), Optional.empty(), FoodCatalog.BREAD, Map.of(LOT, 2)),
                endpoint, END, new ActorItemSlot.Pocket(0), 1, 1);
        var slice = ResourceConsumptionPlanning.slice(stock.resources(), commitment().use(), order).orElseThrow();
        var grant = new Fixture().offer.grant(GUIDE);
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_BORROW, 1), OWNER, grant, Optional.empty(), Optional.of(slice));
        stock = recover(stock.apply(access));
        ResourceStockTransferScope.require(access, ResourceConsumptionPlanning.executing(order, slice));
        assertEquals(0, stock.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(2, stock.resources().claims().get(slice.executionClaim()).quantity());
        var withdrawn = plan(stock, 2, List.of());
        assertEquals(4, withdrawn.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertTrue(withdrawn.resources().claims().containsKey(slice.executionClaim()), "cancellation cannot confiscate an admitted execution fragment");
        var release = new ResourceStockChange.Release(STOCK, new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), access);
        withdrawn = recover(withdrawn.apply(release));
        assertEquals(6, withdrawn.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        stock = recover(stock.apply(release));
        assertEquals(0, stock.resources().unclaimedQuantity(ACCOUNT, HOME, FoodCatalog.BREAD));
        assertEquals(6, ResourceConsumptionPlanning.quantity(stock.resources(), commitment().use(), ACCOUNT, FoodCatalog.BREAD, Map.of()));
        assertEquals(0, stock.allocations().consumptions().get(OWNER).loaded());
        assertEquals(hot, !stock.resources().bindingsAtAccount(ACCOUNT).isEmpty());
    }
}
