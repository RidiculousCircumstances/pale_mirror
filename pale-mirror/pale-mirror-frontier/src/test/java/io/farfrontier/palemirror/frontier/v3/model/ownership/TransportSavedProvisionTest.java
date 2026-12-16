package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.TransportOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

class TransportSavedProvisionTest {
    @Test void detachingTheStoreDoesNotEraseCurrentFoodButACompetingClaimStillDoes() {
        var basis = new Fixture().offer;
        var box = new SubjectId("test:food-box"); var lot = new SubjectId("test:food-lot");
        var sourceAccount = new SubjectId("test:stored-food"); var carried = new SubjectId("test:carried-food");
        var endpoint = new ShipmentEndpoint.Storage(HOME, box, END, Optional.empty(), END);
        var stockOwner = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var from = (ResourceCustody.Container) endpoint.custody();
        var order = new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(sourceAccount, from, carried, new ResourceCustody.Actor(GUIDE), Optional.empty(), FoodCatalog.BREAD, Map.of(lot, 1)),
                endpoint.pickupPort(), END, new ActorItemSlot.Pocket(0), 0, 1);
        var plan = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(GUIDE, new ExpeditionProvisioning.PersonalSupply(GUIDE, 1, 1)),
                0, 1, ExpeditionProvisioning.Transport.PACK_ANIMAL, ExpeditionProvisioning.Refusal.NONE);
        var job = new TransportJob(basis.id(), basis.requester(), basis.requestId(), basis.itinerary(), basis.group(), basis.admissions(), basis.releases(),
                basis.asset(), basis.home(), basis.source(), basis.destination(), plan, List.of(order), basis.cargo(), basis.cargoSlots(), TransportJob.Phase.PROVISIONING, 0, 1);
        var source = new ResourceStockSource(stockOwner, box, 1, ResourceStockSource.Phase.DETACHED, List.of(), ContainerExactImage.empty(stockOwner, box), Optional.empty(), 0, Optional.empty());
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, 1, "provisions", List.of())), Map.of(),
                Map.of(sourceAccount, new CustodyAccount(sourceAccount, from, Map.of(lot, 1), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of(source)));
        assertTrue(TransportReview.currentProvision(job, stock, order), "saved food remains a valid manifest; transfer still needs its own COLD/HOT witness");
        var reserved = ledger.reserve(new ClaimAllocation(new SubjectId("test:other-claim"), new SubjectId("test:other-job"), HOME, FoodCatalog.BREAD, 1, Map.of(lot, 1), ClaimPurpose.EXPEDITION_SUPPLY), sourceAccount);
        var unavailable = ResourceStockState.fresh(stockOwner, reserved, stock.controllers(), stock.sources());
        assertFalse(TransportReview.currentProvision(job, unavailable, order), "a real competing allocation invalidates the same manifest");
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void staleSixItemManifestCanLoadThreeSettledTwoItemPrefixesWithoutLeavingEarly(boolean committed) {
        var fixture = new Fixture(); var basis = fixture.offer;
        var carried = new SubjectId("test:progress-food");
        var lots = new HashMap<SubjectId, ResourceLot>(); var accounts = new HashMap<SubjectId, CustodyAccount>();
        var sources = new ArrayList<ResourceStockSource>(); var orders = new ArrayList<ActorContainerItemOrder>();
        var stockOwner = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        for (int i = 0; i < 3; i++) {
            var box = new SubjectId("test:food-box-" + i); var lot = new SubjectId("test:food-lot-" + i);
            var account = new SubjectId("test:source-food-" + i);
            var endpoint = new ShipmentEndpoint.Storage(HOME, box, END, Optional.empty(), END);
            lots.put(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, 2, "bread batch", List.of()));
            accounts.put(account, new CustodyAccount(account, endpoint.custody(), Map.of(lot, 2), Map.of()));
            sources.add(new ResourceStockSource(stockOwner, box, 1, ResourceStockSource.Phase.DETACHED,
                    List.of(), ContainerExactImage.empty(stockOwner, box), Optional.empty(), 0, Optional.empty()));
            orders.add(new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(account, endpoint.custody(), carried, new ResourceCustody.Actor(GUIDE),
                            Optional.empty(), FoodCatalog.BREAD, Map.of(lot, 2)), endpoint.pickupPort(), END, new ActorItemSlot.Pocket(0), 0, 1));
        }
        var original = orders.getFirst(); var portion = (ActorContainerItemOrder.Portion.Fungible) original.portion();
        original = new ActorContainerItemOrder(MISSION, GUIDE, original.direction(),
                new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(), carried, portion.destinationCustody(),
                        Optional.empty(), FoodCatalog.BREAD, Map.of(new SubjectId("test:already-eaten-batch"), 6)),
                original.containerEndpoint(), END, original.actorSlot(), 0, 1);
        var plan = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(GUIDE, new ExpeditionProvisioning.PersonalSupply(GUIDE, 6, 6)),
                0, 1, ExpeditionProvisioning.Transport.PACK_ANIMAL, ExpeditionProvisioning.Refusal.NONE);
        var job = new TransportJob(basis.id(), basis.requester(), basis.requestId(), basis.itinerary(), basis.group(), basis.admissions(), basis.releases(),
                basis.asset(), basis.home(), basis.source(), basis.destination(), plan, List.of(original), basis.cargo(), basis.cargoSlots(), TransportJob.Phase.PROVISIONING, 0, 1);
        var ledger = new FungibleResourceLedger(lots, Map.of(), accounts, Map.of());
        var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER), owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(sources));
        if (committed) {
            var consumption = new ResourceConsumptionCommitment(MISSION, new SubjectId("test:funded-trade"), OWNER, FoodCatalog.BREAD, 6,
                    sources.stream().map(value -> new ResourceCustody.Container(value.container())).collect(java.util.stream.Collectors.toSet()), ClaimPurpose.EXPEDITION_SUPPLY);
            var economy = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
            var decision = new SettlementProductionPlan(economy, 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(consumption));
            stock = stock.apply(new ResourceAllocationChanged(stockOwner, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), decision));
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
            assertEquals(6, stock.resources().accounts().values().stream().mapToInt(account -> account.claimQuantities().values().stream().mapToInt(Integer::intValue).sum()).sum(), "ordinary consumers cannot take the selected trip's six units");
            job = job.consumption(consumption);
            fixture.state = fixture.state.working(job, Optional.empty());
            fixture.state = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(fixture.state));
        }
        assertFalse(TransportReview.currentProvision(job, stock, original));
        var input = fixture.input(Map.of(GUIDE, END, PACK, END), Optional.empty());
        var currentStocks = new HashMap<>(input.stocks()); currentStocks.put(stockOwner, stock);
        var permit = basis.cargo().getFirst(); var goodsLot = permit.claim().lotQuantities().keySet().iterator().next();
        var goods = new FungibleResourceLedger(Map.of(goodsLot, new ResourceLot(goodsLot, OTHER, "minecraft:wheat", 64, "harvest", List.of())), Map.of(),
                Map.of(permit.sourceAccount(), new CustodyAccount(permit.sourceAccount(), permit.pickup().custody(), Map.of(goodsLot, 64), Map.of())), Map.of());
        currentStocks.put(permit.source(), ResourceStockState.fresh(permit.source(), goods, input.stock(permit.source()).controllers(),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(permit.source(), permit.pickup().containerId())))));
        fixture.state = fixture.state.working(job, Optional.empty());
        for (int turn = 0; turn < 4; turn++) {
            fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10));
            var request = fixture.state.resource().orElse(null);
            if (request != null) {
                assertInstanceOf(ResourceCargoChange.Admit.class, request, "merchandise must be secured before any food loan");
                currentStocks.put(request.target(), currentStocks.get(request.target()).apply(request));
            }
        }
        stock = currentStocks.get(stockOwner);
        assertEquals(ResourceCargoState.Phase.RESERVED, currentStocks.get(permit.source()).cargo().entry(OWNER, permit.delivery()).phase());
        assertEquals(0, currentStocks.get(permit.source()).resources().unclaimedQuantity(permit.sourceAccount(), OTHER, "minecraft:wheat"));
        assertTrue(fixture.state.resource().isEmpty());
        for (int i = 0; i < orders.size(); i++) {
            var order = orders.get(i); job = job.provision(order);
            assertTrue(TransportReview.currentProvision(job, stock, order));
            assertEquals(6 - 2 * i, TransportReview.provisionRemaining(job, stock));
            fixture.state = fixture.state.working(job, Optional.empty());
            currentStocks.put(stockOwner, stock);
            fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10));
            assertEquals(0, fixture.state.job().orElseThrow().item(), "a ready order or a borrowed stock loan is not loaded food");
            var access = (ResourceStockChange.Borrow) fixture.state.resource().orElseThrow();
            stock = stock.apply(access);
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
            var executing = committed ? ResourceConsumptionPlanning.executing(order, access.consumption().orElseThrow()) : order;
            var cold = new ResourceStockColdChange.Transfer(stockOwner,
                    new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_TRANSFER, i + 1), access,
                    input.members().get(GUIDE).cold().orElseThrow(), executing, sources.get(i));
            currentStocks.put(stockOwner, stock);
            fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(),
                    new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(cold), false), Optional.empty(), 10));
            assertEquals(cold, fixture.state.resource().orElseThrow());
            stock = stock.apply(cold);
            assertTrue(stock.resources().accounts().get(carried).claimQuantities().isEmpty(), "loaded food is available to nutrition");
            assertSame(stock, stock.apply(cold), "a duplicate completion cannot load the prefix twice");
            currentStocks.put(stockOwner, stock);
            fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10));
            assertEquals(0, fixture.state.job().orElseThrow().item(), "publishing the physical effect must still settle its stock access");
            stock = stock.apply(fixture.state.resource().orElseThrow());
            currentStocks.put(stockOwner, stock);
            fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10));
            assertTrue(fixture.state.resource().isEmpty()); assertTrue(stock.access().isEmpty());
            ledger = stock.resources(); job = fixture.state.job().orElseThrow();
            assertFalse(TransportReview.currentProvision(job, stock, order), "the consumed prefix cannot be picked up twice");
            if (committed && i == 0) {
                var household = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
                var authority = owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, GUIDE);
                var admission = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(household, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                        new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("test:personal-meal"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                            ResidentAuthorityChange.Admission.VACANT, Optional.empty());
                var mealAccess = new ResourceStockChange.Borrow(stockOwner, new OwnerOperationId(household, OwnerOperationId.Kind.RESOURCE_BORROW, 1), household, new ResidentAuthorityState.Grant(admission, admission.successor()));
                stock = stock.apply(mealAccess);
                stock = stock.apply(new ResourceStockColdChange.Consume(stockOwner, new OwnerOperationId(household, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), mealAccess,
                        input.members().get(GUIDE).cold().orElseThrow(), stock.resources().accounts().get(carried), portionOf(order)));
                stock = stock.apply(new ResourceStockChange.Release(stockOwner, new OwnerOperationId(household, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), mealAccess));
                assertEquals(4, TransportReview.provisionRemaining(job, stock), "eating does not undo two settled loaded units");
            }
        }
        if (committed) assertEquals(6, stock.allocations().consumptions().get(OWNER).loaded(), "actual fragments are counted once and never replenished");
        assertEquals(0, TransportReview.provisionRemaining(job, stock));
        ledger = stock.resources();
        assertEquals(committed ? 4 : 6, ledger.accounts().get(carried).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(Optional.of(new ActorItemSlot.Pocket(0)), ledger.accounts().get(carried).actorPresentation());
        assertTrue(ActorCarriedResources.refillSlot(ledger, PACK, carried, FoodCatalog.BREAD).isEmpty());
        assertTrue(ActorCarriedResources.refillSlot(ledger, GUIDE, carried, "minecraft:wheat").isEmpty());
        currentStocks.put(stockOwner, stock);
        if (committed) {
            var departure = new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10);
            assertFalse(TransportReview.provisionedForDeparture(job, departure.withDeparture(new TransportReview.Departure(MISSION, Map.of(GUIDE, 6)))));
            assertTrue(TransportReview.provisionedForDeparture(job, departure.withDeparture(new TransportReview.Departure(MISSION, Map.of(GUIDE, 4)))));
        }
        fixture.step(new TransportReview.Input(input.members(), currentStocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10));
        assertEquals(1, fixture.state.job().orElseThrow().item(), "only the settled six food items complete the declared load");
    }

    private static Map<SubjectId, Integer> portionOf(ActorContainerItemOrder order) { return ((ActorContainerItemOrder.Portion.Fungible) order.portion()).lotQuantities(); }
}
