package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EconomicResourceAllocationTest {
    private static final WorldId WORLD = new WorldId("test:allocation");
    private static final SubjectId HOME = new SubjectId("settlement:test"), ACTOR = new SubjectId("resident:test"), STORE = new SubjectId("container:depot");
    private static final SubjectId ACCOUNT = new SubjectId("custody:depot"), CARRIED = new SubjectId("custody:carried"), LOGS = new SubjectId("lot:logs");
    private static final String LOG = "minecraft:oak_log", PLANK = "minecraft:oak_planks";
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId ECONOMY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    private static final CanonicalOwnerId COURIER = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME);
    private static final CanonicalOwnerId MILL = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:mill"));
    private static final CanonicalOwnerId OVEN = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:oven"));
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static final ResourceCustody.Container INPUT = new ResourceCustody.Container(new SubjectId("container:mill"), new ContainerSectionId("input"));
    private static final ResourceCustody.Container FUEL = new ResourceCustody.Container(new SubjectId("container:oven"), new ContainerSectionId("fuel"));
    private static final SubjectId STEP = new SubjectId("lot:planks-order");
    private static SettlementProductionPlan.Step mill() {
        var recipe = new ProductionRecipe.Id("pale_mirror:oak_planks");
        var order = new StationSupplyOrder(MILL, 1, recipe, 8, Map.of(LOG, 8), Optional.empty(), STEP);
        return new SettlementProductionPlan.Step(STEP, MILL, recipe, SettlementProductionPlan.Phase.SUPPLY, INPUT, Optional.empty(),
                Map.of(LOG, 8), Optional.of(order), Map.of(), Optional.empty(), 0, 0, Map.of(LOG, 8L));
    }
    private static SettlementProductionPlan decision(long sequence, List<SettlementProductionPlan.Step> steps) {
        var groups = steps.stream().filter(step -> !step.materials().isEmpty())
                .map(step -> new SettlementProductionPlan.Allocation(step.id(), true,
                        step.materials().entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().longValue())), Map.of())).toList();
        return decision(sequence, steps, groups);
    }
    private static SettlementProductionPlan decision(long sequence, List<SettlementProductionPlan.Step> steps, List<SettlementProductionPlan.Allocation> groups) {
        return new SettlementProductionPlan(ECONOMY, sequence, Set.of(STORE), Set.of(LOG, PLANK), steps, Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), groups);
    }
    private static ResourceStockState admit(ResourceStockState stock, SettlementProductionPlan plan) {
        var event = new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan);
        assertEquals(event, ResourceStockCodec.event(ResourceStockCodec.event(event)));
        return recovered(stock.apply(event));
    }
    private static ResourceStockState initial(boolean prefetch) {
        return initial(prefetch ? 4 : 0, prefetch);
    }
    private static ResourceStockState initial(int boards, boolean firewoodInOven) {
        var lots = new HashMap<SubjectId, ResourceLot>(); var accounts = new HashMap<SubjectId, CustodyAccount>();
        lots.put(LOGS, new ResourceLot(LOGS, HOME, LOG, 8, "finite-timber", List.of()));
        var stored = new HashMap<SubjectId, Integer>(); stored.put(LOGS, 8);
        if (boards > 0) {
            var planks = new SubjectId("lot:planks"); lots.put(planks, new ResourceLot(planks, HOME, PLANK, boards, "actual-planks", List.of())); stored.put(planks, boards);
        }
        if (firewoodInOven) {
            var fuel = new SubjectId("lot:last-fuel"); lots.put(fuel, new ResourceLot(fuel, HOME, LOG, 1, "actual-fuel", List.of()));
            accounts.put(ContainerResourceAccounts.id(FUEL), new CustodyAccount(ContainerResourceAccounts.id(FUEL), FUEL, Map.of(fuel, 1), Map.of()));
        }
        accounts.put(ACCOUNT, new CustodyAccount(ACCOUNT, new ResourceCustody.Container(STORE), stored, Map.of()));
        var sourceIds = Set.of(STORE, INPUT.containerId(), FUEL.containerId());
        return ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(COURIER, Set.of(ActorActivityKind.COURIER)),
                ResourceStockSources.fresh(sourceIds.stream().map(id -> ResourceStockSource.fresh(STOCK, id)).toList()));
    }
    private static ResourceStockChange.Borrow borrow(Optional<EconomicResourceUse> purpose) {
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(COURIER, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:courier"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_BORROW, 1), COURIER,
                new ResidentAuthorityState.Grant(acquire, acquire.successor()), purpose);
    }
    private static EconomicResourceUse purpose() { return new EconomicResourceUse(STEP, MILL, INPUT, LOG); }
    private static ResourceStockColdChange.Actor actor() {
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyState(owner, ActorLocation.standingOn(FLOOR, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        return new ResourceStockColdChange.Actor(new ActorBodyOwnerState(body, Optional.empty()), new ActorBodyTravel.Vacancy(owner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
    }
    private static ActorContainerItemOrder take(ResourceStockState stock, int count) {
        var loan = stock.access().get(COURIER);
        return new ActorContainerItemOrder(loan.activity().execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ACCOUNT, new ResourceCustody.Container(STORE), CARRIED, new ResourceCustody.Actor(ACTOR), Optional.empty(), LOG, Map.of(LOGS, count)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
    }
    private static ResourceStockState recovered(ResourceStockState stock) { return ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock)); }
    @Test void conversionAssignmentExcludesCompetingUnassignedWithdrawalAndRetryDoesNotSpendAgain() {
        var allocated = admit(initial(false), decision(1, List.of(mill())));
        var unrelated = allocated.apply(borrow(Optional.empty()));
        var rejected = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                unrelated.access().get(COURIER), actor(), take(unrelated, 4), unrelated.sources().containers().get(STORE));
        assertThrows(IllegalArgumentException.class, () -> unrelated.apply(rejected));
        var selected = allocated.apply(borrow(Optional.of(purpose())));
        var event = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                selected.access().get(COURIER), actor(), take(selected, 4), selected.sources().containers().get(STORE));
        var moved = recovered(selected.apply(event));
        assertEquals(4, moved.resources().accounts().get(CARRIED).lotQuantities().get(LOGS));
        assertEquals(8, moved.resources().totalQuantity(HOME, LOG));
        assertEquals(4, moved.allocations().available(LOG, Optional.of(purpose())));
        assertEquals(moved, moved.apply(event));
    }
    @Test void finishedOutputCanSupplyAnotherStationWithoutAStockDetourAndSpendsItsAllocationOnce() {
        var seed = initial(false);
        var output = new ResourceCustody.Container(STORE, ContainerSectionId.OUTPUT);
        var upstream = new ProductionStationSpec(new SubjectId("station:upstream"), new SubjectId("facility:upstream"), STORE,
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.WOODWORKING, new ProductionStationSpec.WorkplaceId("work"),
                FLOOR, FLOOR.offset(0, 0, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.of(2));
        var ledger = new FungibleResourceLedger(seed.resources().lots(), Map.of(),
                Map.of(ACCOUNT, new CustodyAccount(ACCOUNT, output, Map.of(LOGS, 8), Map.of())), Map.of());
        var record = new ContainerRecord(STORE, HOME, 3, ContainerPurpose.PRODUCTION_STATION, Optional.of(upstream));
        var raw = ResourceStockState.fresh(STOCK, ledger, seed.controllers(), seed.sources());
        var declarations = List.of(record);
        var eligible = OwnedStockAvailability.supplyCustodies(HOME, declarations);
        assertSame(eligible, OwnedStockAvailability.supplyCustodies(HOME, declarations));
        assertEquals(eligible, ProductionCaptureParity.readReference(() -> OwnedStockAvailability.supplyCustodies(HOME, declarations)));
        var transientDeclarations = new ArrayList<>(declarations);
        assertEquals(eligible, OwnedStockAvailability.supplyCustodies(HOME, transientDeclarations));
        transientDeclarations.clear();
        assertTrue(OwnedStockAvailability.supplyCustodies(HOME, transientDeclarations).isEmpty());
        assertEquals(Map.of(LOG, 8), OwnedStockAvailability.stored(raw, declarations), "finished units are current finite supply");
        var allocated = admit(raw, decision(1, List.of(mill())));
        assertTrue(allocated.allocations().shortfalls().isEmpty());
        var selected = allocated.apply(borrow(Optional.of(purpose())));
        var instruction = new ActorContainerItemOrder(new SubjectId("work:courier"), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ACCOUNT, output, CARRIED, new ResourceCustody.Actor(ACTOR),
                        Optional.empty(), LOG, Map.of(LOGS, 4)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(upstream, ActorContainerItemOrder.StationPort.OUTPUT),
                FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var transfer = new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                selected.access().get(COURIER), actor(), instruction, selected.sources().containers().get(STORE));
        var moved = recovered(selected.apply(transfer));
        assertEquals(4, moved.resources().accounts().get(CARRIED).lotQuantities().get(LOGS));
        assertEquals(4, moved.allocations().available(LOG, Optional.of(purpose())));
        assertEquals(moved, moved.apply(transfer));
        assertEquals(Map.of(LOG, 4), OwnedStockAvailability.stored(moved, declarations), "cargo is not a second copy of available output");
        var privateInput = new FungibleResourceLedger(ledger.lots(), Map.of(), Map.of(ACCOUNT,
                new CustodyAccount(ACCOUNT, upstream.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(LOGS, 8), Map.of())), Map.of());
        var privateStock = ResourceStockState.fresh(STOCK, privateInput, seed.controllers(), seed.sources());
        assertTrue(OwnedStockAvailability.stored(privateStock, declarations).isEmpty(), "station inputs are not free supply");
    }

    @Test void cancellingUnstartedDecisionReleasesOnlyPermissionsNotInventories() {
        var allocated = admit(initial(false), decision(1, List.of(mill())));
        var cancelled = admit(allocated, decision(2, List.of()));
        assertEquals(allocated.resources(), cancelled.resources());
        assertEquals(8, cancelled.allocations().available(LOG, Optional.empty()));
        assertEquals(0, cancelled.allocations().available(LOG, Optional.of(purpose())));
    }
    @Test void acceptedNativeTakeClosesAfterCancellationAndItsVisiblePreimageCannotBeReassigned() {
        var state = admit(initial(false), decision(1, List.of(mill())));
        var physical = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        state = state.apply(new ResourceStockSourceChange.BeginLoad(state.sources().containers().get(STORE),
                new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, state.revision() + 1), ContainerExactImage.empty(STOCK, STORE)));
        var lease = new PhysicalCustodyLease(new SubjectId("scope:depot"), STORE, new SubjectId("provider:depot"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var authority = new ResourceStockLayout.Container(STOCK, new ResourceCustody.Container(STORE), lease);
        var slot = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(STORE, 0));
        var layout = new ResourceStockLayout(state.resources().accounts().get(ACCOUNT), List.of(), authority,
                List.of(new FungiblePhysicalObservation.Stack(slot, LOG, 8)));
        var source = state.sources().containers().get(STORE);
        state = state.apply(new ResourceStockSourceChange.Loaded(source, new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, source.generation()), List.of(layout)));
        state = state.apply(borrow(Optional.of(purpose())));
        var request = new ResourceStockSourceTransfer(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), state.access().get(COURIER), actor(), take(state, 4),
                state.sources().containers().get(STORE), authority, ContainerCompartmentLayout.stock(27), Set.of(), Optional.of(state.resources().accounts().get(ACCOUNT)), Optional.empty(), state.resources().bindingsAtAccount(ACCOUNT));
        state = recovered(state.apply(request));
        state = admit(state, decision(2, List.of()));
        assertEquals(0, state.allocations().available(LOG, Optional.empty()));
        var applied = new ResourceStockChange.Observed(request, new OwnerOperationId(request.physicalPublisher(), OwnerOperationId.Kind.RESOURCE_OUTCOME, 1), ResourceStockChange.Outcome.APPLIED,
                List.of(new FungiblePhysicalObservation.Stack(slot, LOG, 4)), List.of(), UUID.randomUUID(), "a".repeat(64));
        state = recovered(state.apply(applied));
        state = state.apply(new ResourceStockChange.Closed(applied, new OwnerOperationId(request.physicalPublisher(), OwnerOperationId.Kind.RESOURCE_CLOSED, 1)));
        assertEquals(4, state.resources().accounts().get(CARRIED).lotQuantities().get(LOGS));
        assertEquals(8, state.resources().totalQuantity(HOME, LOG));
        state = state.apply(new ResourceStockChange.Release(STOCK, new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), request.access()));
        state = admit(state, decision(3, List.of()));
        assertEquals(4, state.allocations().available(LOG, Optional.empty()));
        assertEquals(state, state.apply(applied));
    }
    @Test void scarceHeatFinishesTheReachableBatchBeforePartiallyFuelingTheOther() {
        var other = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:other-oven"));
        var otherFuel = new ResourceCustody.Container(new SubjectId("container:other-oven"), ContainerSectionId.FUEL);
        var distant = new SettlementProductionPlan.Step(new SubjectId("lot:unfinishable"), other, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(otherFuel.containerId(), ContainerSectionId.INPUT), Optional.of(otherFuel), Map.of(), Optional.empty(),
                Map.of(LOG, 300L), Optional.of(LOG), 2700, 2700, Map.of());
        var finishable = new SettlementProductionPlan.Step(new SubjectId("lot:finishable"), OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(FUEL.containerId(), ContainerSectionId.INPUT), Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L), Optional.of(LOG), 1136, 1136, Map.of());
        var stock = initial(false);
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        assertFalse(allocation.resume(distant));
        assertTrue(allocation.resume(finishable));
        assertTrue(allocation.reservePartialHeat(distant));
        var confirmed = admit(stock, decision(1, List.of(distant, finishable), allocation.groups()));
        assertEquals(new FuelRequirement(LOG, 4), confirmed.allocations().fuel(OVEN).orElseThrow());
        assertEquals(new FuelRequirement(LOG, 4), confirmed.allocations().fuel(other).orElseThrow());
    }
    @Test void selectedSequentialFuelTranchesAreBackedTogetherWithoutInjectingHeat() {
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:sequential-fuel"), OVEN, BakeryRecipes.BREAD,
                SettlementProductionPlan.Phase.WORK, INPUT, Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L), Optional.of(LOG), 1200, 1200, Map.of());
        var selected = Map.of(oven.id(), Map.of(LOG, 2L, PLANK, 2L));
        var stock = initial(2, false);
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK), List.of(), selected);
        assertTrue(allocation.resume(oven));
        var assigned = admit(stock, decision(1, List.of(oven), allocation.groups()));
        assertEquals(Map.of(LOG, 2L, PLANK, 2L), assigned.allocations().fuelQuantities(OVEN));
        assertEquals(stock.resources(), assigned.resources());
        assertEquals(6, assigned.allocations().available(LOG, Optional.empty()));
        assertEquals(0, assigned.allocations().available(PLANK, Optional.empty()));
        var cancelled = admit(assigned, decision(2, List.of()));
        assertEquals(8, cancelled.allocations().available(LOG, Optional.empty()));
        assertEquals(2, cancelled.allocations().available(PLANK, Optional.empty()));
        assertEquals(stock.resources(), cancelled.resources());

        var shortfall = new SettlementWorkAllocation(initial(1, false), Set.of(STORE), Set.of(LOG, PLANK), List.of(), selected);
        assertFalse(shortfall.resume(oven));
        assertTrue(shortfall.groups().isEmpty());
    }
    /** A bakery stood for days beside a hundred pieces of coal because its plan named logs nobody had felled. */
    @Test void ovenBurnsTheStoredFuelWhileThePlannedOneIsStillMissing() {
        var rare = "minecraft:acacia_log";
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:hungry-oven"), OVEN, BakeryRecipes.BREAD,
                SettlementProductionPlan.Phase.WORK, INPUT, Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L, rare, 300L), Optional.of(rare), 600, 600, Map.of());
        var planned = Map.of(oven.id(), Map.of(rare, 2L));
        var stock = initial(4, false);
        assertFalse(new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK, rare), List.of(), planned).resume(oven));
        var burning = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK, rare), List.of(), planned);
        burning.burnStored(Set.of(LOG));
        assertTrue(burning.resume(oven));
        var admitted = admit(stock, decision(1, List.of(oven), burning.groups()));
        assertEquals(new FuelRequirement(PLANK, 2), admitted.allocations().fuel(OVEN).orElseThrow(), "logs stay for the mill that needs them");
        var spoken = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK, rare), List.of(), planned);
        spoken.burnStored(Set.of(LOG, PLANK));
        assertFalse(spoken.resume(oven), "the chain's own materials are not firewood");
    }
    @Test void alternativeFuelIsAssignedBeforePreviousKindDrainsWithoutMixingThePhysicalPort() {
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:bread-order"), OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(FUEL.containerId(), new ContainerSectionId("input")), Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L), Optional.of(PLANK), 1500, 1500, Map.of(PLANK, 4L));
        var stock = initial(true);
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        assertTrue(allocation.resume(oven));
        allocation.replenish(oven, Set.of(PLANK));
        var assigned = admit(stock, decision(1, List.of(oven), allocation.groups()));
        assertEquals(new FuelRequirement(PLANK, 4), assigned.allocations().fuel(OVEN).orElseThrow());
        assertEquals(1, assigned.resources().unclaimedQuantity(ContainerResourceAccounts.id(FUEL), HOME, LOG));
        assertEquals(0, assigned.resources().unclaimedQuantity(ContainerResourceAccounts.id(FUEL), HOME, PLANK));
    }
    @Test void nextBatchCanUseAvailableSecondPlannedFuelAndLeavesUnselectedTimberForTheMill() {
        var rare = "minecraft:acacia_planks";
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:bread-order"), OVEN, BakeryRecipes.BREAD,
                SettlementProductionPlan.Phase.WORK, INPUT, Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L, rare, 300L), Optional.of(rare), 1800, 0, Map.of());
        var stock = initial(4, false);
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK, rare));
        allocation.replenish(oven, Set.of(rare, PLANK));
        var admitted = admit(stock, decision(1, List.of(oven), allocation.groups()));
        assertEquals(new FuelRequirement(PLANK, 4), admitted.allocations().fuel(OVEN).orElseThrow());
        assertEquals(8, admitted.allocations().available(LOG, Optional.empty()));
    }
    @Test void acceptedFuelPickupSurvivesAlternativeSelectionAndQuantityShrinkWithoutInventingIncomingStock() {
        var output = new SubjectId("lot:bread-order");
        var oven = new SettlementProductionPlan.Step(output, OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(FUEL.containerId(), new ContainerSectionId("input")), Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L), Optional.of(PLANK), 300, 300, Map.of(PLANK, 1L));
        var pickup = new SettlementProductionPlanning.PickupCommitment(new SubjectId("work:accepted-fuel"),
                new EconomicResourceUse(output, OVEN, FUEL, LOG), new FungibleResourceCustodySupport.LotSelection(ACCOUNT, Map.of(LOGS, 5)));
        var stock = initial(true);
        var executable = SettlementProductionPlanning.retainPickups(oven, stock, List.of(pickup));
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        allocation.retainPickups(List.of(executable), List.of(pickup));
        var assigned = admit(stock, decision(1, List.of(executable), allocation.groups()));
        assertEquals(new FuelRequirement(LOG, 5), assigned.allocations().fuel(OVEN).orElseThrow(),
                "the exact accepted manifest remains withdrawable even if the next optimization prefers another kind or a smaller load");
        assertEquals(stock.resources(), assigned.resources(), "accepted travel is still warehouse stock, not a delivered or consumed quantity");
        assertEquals(1, assigned.resources().unclaimedQuantity(ContainerResourceAccounts.id(FUEL), HOME, LOG));
        var again = admit(assigned, decision(2, List.of(executable), allocation.groups()));
        assertEquals(new FuelRequirement(LOG, 5), again.allocations().fuel(OVEN).orElseThrow());
        var millGroup = new SettlementProductionPlan.Allocation(STEP, true, Map.of(LOG, 8L), Map.of());
        var competing = new ArrayList<>(allocation.groups());
        competing.add(millGroup);
        var confirmed = admit(stock, decision(1, List.of(mill(), executable), competing));
        assertEquals(5, confirmed.allocations().available(LOG, Optional.of(pickup.use())));
        assertEquals(0, confirmed.allocations().available(LOG, Optional.of(purpose())));
        assertEquals(3, confirmed.allocations().available(LOG, Optional.empty()));
        assertEquals(Set.of(STEP), confirmed.allocations().shortfalls(), "the warehouse cannot split an indivisible allocation");
    }
    @Test void admittedDeliveryOutlivesBatchCompletionWithoutRestartingItOrSpendingTwice() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
        var old = mill(); var use = purpose();
        var stock = admit(initial(false), decision(1, List.of(old)));
        var take = new ActorContainerItemOrder(new SubjectId("work:courier"), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ACCOUNT, new ResourceCustody.Container(STORE), CARRIED,
                        new ResourceCustody.Actor(ACTOR), Optional.empty(), LOG, Map.of(LOGS, 5)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var station = new ProductionStationSpec(MILL.subject(), new SubjectId("facility:mill"), INPUT.containerId(), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.WOODWORKING, new ProductionStationSpec.WorkplaceId("work"), FLOOR,
                new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, List.of(0, 1), 2, OptionalInt.empty(), OptionalInt.empty());
        var place = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(CARRIED, new ResourceCustody.Actor(ACTOR), ContainerResourceAccounts.id(INPUT),
                        INPUT, Optional.empty(), LOG, Map.of(LOGS, 5)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.INPUT), FLOOR, new ActorItemSlot.Pocket(0), 2, 1);
        var job = new LogisticsJob(borrow(Optional.of(use)).activity().request(), MILL, new SubjectId("delivery:mill"),
                new LogisticsJob.Materials(new CargoTrip(take, place)), LogisticsJob.Phase.TO_SOURCE, FLOOR, Optional.empty(), 1, Optional.of(use));
        var nextId = new SubjectId("lot:next-planks");
        var nextOrder = new StationSupplyOrder(MILL, 2, old.recipe(), 3, Map.of(LOG, 3), Optional.empty(), nextId);
        var next = new SettlementProductionPlan.Step(nextId, MILL, old.recipe(), SettlementProductionPlan.Phase.SUPPLY, INPUT,
                Optional.empty(), nextOrder.materials(), Optional.of(nextOrder), Map.of(), Optional.empty(), 0, 0, Map.of());
        var done = new SettlementProductionPlan.Step(old.id(), MILL, old.recipe(), SettlementProductionPlan.Phase.DISPATCH, INPUT,
                Optional.empty(), Map.of(), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        var demand = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of(PLANK, 100L));
        var pickups = SettlementProductionPlanning.pickupCommitments(List.of(job));
        var beforeDelivery = stock;
        var steps = ProductionDeliveryContinuations.retain(rules, stock, List.of(done, next), List.of(job), demand, List.of()).stream()
                .map(step -> SettlementProductionPlanning.retainPickups(step, beforeDelivery, pickups)).toList();
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        allocation.retainPickups(steps, pickups);
        var groups = new ArrayList<>(allocation.groups());
        groups.add(new SettlementProductionPlan.Allocation(nextId, true, Map.of(LOG, 3L), Map.of()));
        stock = admit(stock, decision(2, steps, groups));
        assertEquals(5, stock.allocations().available(LOG, Optional.of(use)));
        assertEquals(3, stock.allocations().available(LOG, Optional.of(new EconomicResourceUse(nextId, MILL, INPUT, LOG))));
        assertFalse(stock.allocations().retains(MILL, STEP), "the old delivery cannot authorize its completed production again");
        assertTrue(stock.allocations().retainsDelivery(use));
        assertFalse(stock.allocations().retainsDelivery(new EconomicResourceUse(STEP, MILL, FUEL, LOG)));
        assertFalse(stock.allocations().retainsDelivery(new EconomicResourceUse(STEP, MILL, INPUT, PLANK)));
        stock = stock.apply(borrow(Optional.of(use)));
        var moved = recovered(stock.apply(new ResourceStockColdChange.Transfer(STOCK,
                new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), stock.access().get(COURIER),
                actor(), take, stock.sources().containers().get(STORE))));
        var loaded = new LogisticsJob(job.admission(), MILL, job.request(), job.cargo(), LogisticsJob.Phase.TO_DESTINATION,
                FLOOR, Optional.empty(), 2, job.economicUse());
        var atSource = new LogisticsJob(job.admission(), MILL, job.request(), job.cargo(), LogisticsJob.Phase.TAKE,
                FLOOR, Optional.empty(), 2, job.economicUse());
        assertEquals(SettlementProductionPlanning.deliveryCommitments(List.of(job)), SettlementProductionPlanning.deliveryCommitments(List.of(atSource)),
                "arriving at a source cannot invalidate a preparation's delivery dependencies");
        assertNotEquals(SettlementProductionPlanning.deliveryCommitments(List.of(job)), SettlementProductionPlanning.deliveryCommitments(List.of(loaded)),
                "TAKE changes the remaining withdrawals and must fence an older economic preparation");
        var enRoute = ProductionDeliveryContinuations.retain(rules, moved, List.of(next), List.of(loaded), demand, List.of());
        var travelling = admit(moved, decision(3, enRoute, List.of(new SettlementProductionPlan.Allocation(nextId, true, Map.of(LOG, 3L), Map.of()))));
        assertEquals(0, travelling.allocations().available(LOG, Optional.of(use)), "TAKE consumes the old permission permanently");
        assertTrue(travelling.allocations().retainsDelivery(use), "loaded cargo must keep its intended receiver");
        assertEquals(5, travelling.resources().accounts().get(CARRIED).lotQuantities().get(LOGS));
        assertEquals(5, SettlementProductionPlanning.incoming(List.of(loaded), use.step(), MILL, INPUT, LOG),
                "loaded cargo belongs to its exact original economic step");
        assertEquals(0, SettlementProductionPlanning.incoming(List.of(loaded), nextId, MILL, INPUT, LOG),
                "a later step cannot count cargo still committed to its predecessor");
        assertFalse(travelling.allocations().releasesStationInputs(MILL));
        var delivered = recovered(travelling.apply(new ResourceStockColdChange.Transfer(STOCK,
                new OwnerOperationId(COURIER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 2), travelling.access().get(COURIER),
                actor(), place, travelling.sources().containers().get(INPUT.containerId()), Optional.of(new ColdContainerCapacity(
                        new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                        travelling.sources().containers().get(INPUT.containerId()), station.compartmentLayout(), Set.of())))));
        assertEquals(5, delivered.resources().unclaimedQuantity(ContainerResourceAccounts.id(INPUT), HOME, LOG));
        assertTrue(Optional.ofNullable(delivered.resources().accounts().get(CARRIED)).map(CustodyAccount::lotQuantities).orElse(Map.of()).isEmpty());
        var closed = ProductionDeliveryContinuations.retain(rules, delivered, List.of(next), List.of(), demand, List.of());
        var finished = admit(delivered, decision(4, closed));
        assertFalse(finished.allocations().retainsDelivery(use), "closing the actual job removes the delivery identity");
        assertEquals(8, finished.resources().totalQuantity(HOME, LOG), "continuations cannot create or discard material");
        var noDemand = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        assertTrue(ProductionDeliveryContinuations.retain(rules, travelling, List.of(), List.of(loaded), noDemand, List.of()).isEmpty(),
                "an explicit end of demand may retire delivery; batch identity changes alone may not");

        var selected = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()),
                List.of(new ProductionChainAllocation.PlannedProcess(old.recipe().value(), PLANK, 3, Map.of(LOG, 3L), Map.of())), Map.of(PLANK, 12L));
        var bufferSteps = ProductionDeliveryContinuations.retainBufferedInputs(finished, List.of(), List.of(), selected);
        var buffered = admit(finished, decision(5, bufferSteps, List.of()));
        assertEquals(3, buffered.allocations().plan().orElseThrow().steps().getFirst().materials().get(LOG));
        assertTrue(buffered.allocations().plan().orElseThrow().step(MILL).isEmpty(), "an input buffer cannot authorize another manufacture");
        assertFalse(buffered.allocations().retainsDelivery(use), "a completed manifest must not become a new delivery identity");
        assertEquals(finished.allocations().available(LOG, Optional.empty()), buffered.allocations().available(LOG, Optional.empty()),
                "retaining delivered stock cannot reserve another warehouse load");
        assertEquals(2, buffered.allocations().stationReclaimable(buffered, station, ActorContainerItemOrder.StationPort.INPUT, LOG));
        java.util.function.IntFunction<ActorContainerItemOrder> reclaim = quantity -> new ActorContainerItemOrder(
                new SubjectId("work:reclaim-surplus"), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(INPUT), INPUT, CARRIED, new ResourceCustody.Actor(ACTOR),
                        Optional.empty(), LOG, Map.of(LOGS, quantity)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.INPUT), FLOOR,
                new ActorItemSlot.Pocket(0), 1, 1);
        assertTrue(buffered.allocations().permitsStationPickup(buffered, reclaim.apply(2)), "the actual excess remains available to another consumer");
        assertFalse(buffered.allocations().permitsStationPickup(buffered, reclaim.apply(3)), "a stale reclaim cannot take the useful buffer");
        var kept = ProductionDeliveryContinuations.retainBufferedInputs(buffered, List.of(), List.of(), selected);
        assertEquals(bufferSteps, kept, "closing the courier cannot remove the physical buffer on the next review");
        var other = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:other-mill"));
        var otherInput = new ResourceCustody.Container(new SubjectId("container:other-mill"), INPUT.section());
        var otherOrder = new StationSupplyOrder(other, 1, old.recipe(), 3, Map.of(LOG, 3), Optional.empty(), new SubjectId("lot:other-planks"));
        var current = new SettlementProductionPlan.Step(otherOrder.output(), other, old.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                otherInput, Optional.empty(), otherOrder.materials(), Optional.of(otherOrder), Map.of(), Optional.empty(), 0, 0, Map.of());
        assertEquals(List.of(current), ProductionDeliveryContinuations.retainBufferedInputs(buffered, List.of(current), List.of(), selected),
                "an admitted batch consumes the shared recipe budget before another mill's idle buffer");
        var retired = admit(buffered, decision(6, ProductionDeliveryContinuations.retainBufferedInputs(buffered, List.of(), List.of(), noDemand), List.of()));
        assertEquals(5, retired.allocations().stationReclaimable(retired, station, ActorContainerItemOrder.StationPort.INPUT, LOG),
                "withdrawing the selected recipe releases all input stock");
        assertEquals(8, retired.resources().totalQuantity(HOME, LOG));
    }

    @Test void dryOvenTakesOneBoardAndTheSamePlanCanSupplyTwoWholeStickBatches() {
        var stock = initial(6, false);
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:dry-bread"), OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(FUEL.containerId(), new ContainerSectionId("input")), Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(PLANK, 300L), Optional.of(PLANK), 230, 230, Map.of(PLANK, 1L));
        var recipe = new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:sticks"), ProductionStationSpec.Capability.WOODWORKING,
                new ProductionRecipe.Ingredient(Set.of(PLANK), 2), new ProductionRecipe.Product("minecraft:stick", 4), false,
                ProductionRecipe.ProcessingMode.ATTENDED);
        var order = new StationSupplyOrder(MILL, 1, recipe.id(), 3, Map.of(PLANK, 6), Optional.empty(), STEP);
        var sticks = new SettlementProductionPlan.Step(STEP, MILL, recipe.id(), SettlementProductionPlan.Phase.SUPPLY,
                INPUT, Optional.empty(), order.materials(), Optional.of(order), Map.of(), Optional.empty(), 0, 0, Map.of());
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        assertTrue(allocation.resume(oven));
        assertEquals(2, allocation.prepare(sticks, recipe, 3, List.of(), 0, 0).orElseThrow().batches());
        var confirmed = admit(stock, decision(1, List.of(sticks, oven), allocation.groups()));
        assertEquals(new FuelRequirement(PLANK, 1), confirmed.allocations().fuel(OVEN).orElseThrow());
        assertEquals(4, confirmed.allocations().available(PLANK, Optional.of(new EconomicResourceUse(STEP, MILL, INPUT, PLANK))));
        assertEquals(1, confirmed.allocations().available(PLANK, Optional.empty()));
        assertTrue(confirmed.allocations().acceptsPreparation(order));
    }
    @Test void stockDriftRejectsTheWholeBundleAndDoesNotReserveItsAvailableInput() {
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:unbacked-bread"), OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.SUPPLY,
                new ResourceCustody.Container(FUEL.containerId(), new ContainerSectionId("input")), Optional.of(FUEL), Map.of(LOG, 3), Optional.empty(),
                Map.of(PLANK, 300L), Optional.of(PLANK), 230, 230, Map.of(PLANK, 1L));
        var pair = new SettlementProductionPlan.Allocation(oven.id(), true, Map.of(LOG, 3L), Map.of(PLANK, 1L));
        var prefetch = new SettlementProductionPlan.Allocation(oven.id(), false, Map.of(LOG, 3L), Map.of());
        var confirmed = admit(initial(false), decision(1, List.of(oven), List.of(pair, prefetch)));
        assertEquals(Set.of(oven.id()), confirmed.allocations().shortfalls());
        assertTrue(confirmed.allocations().remaining().isEmpty());
        assertEquals(8, confirmed.allocations().available(LOG, Optional.empty()));
    }
    @Test void retainedProposalDoesNotAuthorizePreparationWhenItsNewPlanStillLacksStock() {
        var step = mill();
        var order = step.preparation().orElseThrow();
        var required = new SettlementProductionPlan.Allocation(STEP, true, Map.of(LOG, 8L), Map.of());
        var prepare = new SettlementProductionPlan.Allocation(STEP, true, Map.of(), Map.of());
        var stock = initial(false);
        var emptyWarehouse = ResourceStockState.fresh(STOCK, FungibleResourceLedger.empty(), stock.controllers(), stock.sources());
        var rejected = admit(emptyWarehouse, decision(1, List.of(step), List.of(required, prepare)));
        assertFalse(rejected.allocations().acceptsPreparation(order));
        var waiting = admit(rejected, decision(2, List.of(step), List.of()));
        assertFalse(waiting.allocations().acceptsPreparation(order), "retained station intention has no executable preparation");
        var approved = admit(stock, decision(1, List.of(step), List.of(required, prepare)));
        assertTrue(approved.allocations().acceptsPreparation(order));
    }
    @Test void obsoleteStepAndMissingSourceDoNotPinFuelOrResurrectCancelledDelivery() {
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:current-bread"), OVEN, BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                new ResourceCustody.Container(FUEL.containerId(), new ContainerSectionId("input")), Optional.of(FUEL), Map.of(), Optional.empty(),
                Map.of(LOG, 300L, PLANK, 300L), Optional.of(PLANK), 600, 300, Map.of(PLANK, 2L));
        var old = new SettlementProductionPlanning.PickupCommitment(new SubjectId("work:old-fuel"),
                new EconomicResourceUse(new SubjectId("lot:old-bread"), OVEN, FUEL, LOG),
                new FungibleResourceCustodySupport.LotSelection(ACCOUNT, Map.of(LOGS, 5)));
        var gone = new SettlementProductionPlanning.PickupCommitment(new SubjectId("work:missing-fuel"),
                new EconomicResourceUse(oven.id(), OVEN, FUEL, LOG),
                new FungibleResourceCustodySupport.LotSelection(ACCOUNT, Map.of(new SubjectId("lot:missing"), 5)));
        assertEquals(oven, SettlementProductionPlanning.retainPickups(oven, initial(true), List.of(old, gone)));
        assertEquals(oven, SettlementProductionPlanning.retainPickups(oven, initial(true), List.of()));
    }
    @Test void finiteChoiceRetainsConversionAndFuelInsteadOfLosingTheRecoveryAlternative() {
        var bake = new SupplyPlanner.Process("bake", "bread", 1, Map.of("wheat", 3), 320, Map.of("log", 300L, "plank", 300L), 0, 320, 320, 64);
        var saw = new SupplyPlanner.Process("saw", "plank", 4, Map.of("log", 1), 0, Map.of(), 0, 40, 40, 64);
        var allocation = new ProductionChainAllocation(List.of(bake, saw), Map.of("bread", 0L, "wheat", 120L, "log", 12L, "plank", 0L), Map.of(), Map.of(), Map.of(),
                Map.of("bread", 5_000_000L, "wheat", 1_000_000L, "log", 2_000_000L, "plank", 1_000_000L));
        var selected = allocation.allocate("bread", 40, Long.MAX_VALUE, Set.of("bake"));
        assertEquals(40, selected.quantity());
        var planned = selected.next().plannedProcesses();
        assertEquals(Map.of("plank", 43L), planned.stream().filter(step -> step.process().equals("bake")).findFirst().orElseThrow().fuels());
        assertEquals(Map.of("log", 11L), planned.stream().filter(step -> step.process().equals("saw")).findFirst().orElseThrow().inputs());
    }
    @Test void idlePortIsCollectedOnlyForARealMaterialShortfall() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var spec = new ProductionStationSpec(MILL.subject(), new SubjectId("facility:idle-mill"), INPUT.containerId(),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.WOODWORKING, new ProductionStationSpec.WorkplaceId("work"),
                FLOOR, FLOOR.offset(0, 0, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.of(2));
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:allocation")), UUID.randomUUID(), 1, "a".repeat(64));
        var idle = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var seed = initial(false);
        var lots = new HashMap<>(seed.resources().lots());
        var local = new SubjectId("lot:idle-input");
        lots.put(local, new ResourceLot(local, HOME, LOG, 66, "previously-delivered", List.of()));
        var accounts = new HashMap<>(seed.resources().accounts());
        var input = ContainerResourceAccounts.id(INPUT);
        accounts.put(input, new CustodyAccount(input, INPUT, Map.of(local, 66), Map.of()));
        var stock = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()),
                seed.controllers(), seed.sources());
        var chain = List.of(new ProductionChainAllocation.PlannedProcess(mill().recipe().value(), PLANK, 8, Map.of(LOG, 8L), Map.of()));
        var noGap = new SettlementProductionPlan(ECONOMY, 1, Set.of(STORE), Set.of(LOG, PLANK), List.of(), Map.of(),
                chain, new SupplyPlanner.Plan(Map.of()), Map.of(PLANK, 32L), List.of());
        var supplied = admit(stock, noGap);
        assertEquals(8, supplied.allocations().available(LOG, Optional.empty()));
        assertTrue(StationDeliveryNeeds.read(rules, idle, supplied, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .noneMatch(need -> need.id().value().contains("reclaim-input")),
                "a future recipe using this material does not justify unloading an idle station when no shortage exists");
        var gap = new SettlementProductionPlan(ECONOMY, 2, Set.of(STORE), Set.of(LOG, PLANK), List.of(), Map.of(LOG, 3L),
                chain, new SupplyPlanner.Plan(Map.of()), Map.of(PLANK, 32L), List.of());
        var shortage = admit(supplied, gap);
        var need = StationDeliveryNeeds.read(rules, idle, shortage, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .filter(value -> value.id().value().contains("reclaim-input")).findFirst().orElseThrow();
        assertEquals(3, ((CargoDeliveryNeed.Material) need.payload()).quantity(), "reclaim only the actual missing amount");
        assertEquals(66, shortage.allocations().stationReclaimable(shortage, spec, ActorContainerItemOrder.StationPort.INPUT, LOG),
                "delivery advice does not alter physical ownership or legal source capacity");
        var other = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:other-mill"));
        var target = new ResourceCustody.Container(new SubjectId("container:other-mill"), INPUT.section());
        var order = new StationSupplyOrder(other, 1, mill().recipe(), 10, Map.of(LOG, 10), Optional.empty(), new SubjectId("lot:other-planks"));
        var step = new SettlementProductionPlan.Step(order.output(), other, order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                target, Optional.empty(), order.materials(), Optional.of(order), Map.of(), Optional.empty(), 0, 0, Map.of());
        var blocked = admit(shortage, decision(3, List.of(step)));
        assertEquals(Set.of(step.id()), blocked.allocations().shortfalls());
        var immediate = StationDeliveryNeeds.read(rules, idle, blocked, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .filter(value -> value.id().value().contains("reclaim-input")).findFirst().orElseThrow();
        assertEquals(2, ((CargoDeliveryNeed.Material) immediate.payload()).quantity(),
                "an unbacked indivisible allocation can need a released local second source even if the forecast has no raw deficit");
        String wheat = "minecraft:wheat";
        var breadOrder = new StationSupplyOrder(OVEN, 1, BakeryRecipes.BREAD, 1, Map.of(wheat, 3), Optional.empty(), new SubjectId("lot:other-bread"));
        var bread = new SettlementProductionPlan.Step(breadOrder.output(), OVEN, breadOrder.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                new ResourceCustody.Container(FUEL.containerId(), INPUT.section()), Optional.of(FUEL), breadOrder.materials(), Optional.of(breadOrder),
                Map.of(LOG, 300L), Optional.of(LOG), 300, 0, Map.of());
        var joint = new SettlementProductionPlan(ECONOMY, 4, Set.of(STORE), Set.of(LOG, PLANK, wheat), List.of(bread), Map.of(wheat, 3L),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of("minecraft:bread", 1L),
                List.of(new SettlementProductionPlan.Allocation(bread.id(), true, Map.of(wheat, 3L), Map.of(LOG, 1L))));
        var oneMissing = admit(blocked, joint);
        assertEquals(Set.of(bread.id()), oneMissing.allocations().shortfalls());
        assertTrue(StationDeliveryNeeds.read(rules, idle, oneMissing, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .noneMatch(value -> value.id().value().contains("reclaim-input")),
                "missing wheat does not justify collecting wood when the warehouse already covers its portion of a joint allocation");
    }

    @Test void unrelatedInputAtAcceptedPreparationCanCoverAnotherStationsShortfall() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var spec = new ProductionStationSpec(MILL.subject(), new SubjectId("facility:mill"), INPUT.containerId(),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.WOODWORKING, new ProductionStationSpec.WorkplaceId("work"),
                FLOOR, FLOOR.offset(0, 0, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.of(2));
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:allocation")), UUID.randomUUID(), 1, "a".repeat(64));
        var idle = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var step = mill();
        var station = idle.prepared(step.preparation().orElseThrow()).apply(idle);
        var seed = initial(false);
        var lots = new HashMap<>(seed.resources().lots());
        var local = new SubjectId("lot:released-planks");
        var input = ContainerResourceAccounts.id(INPUT);
        lots.put(local, new ResourceLot(local, HOME, PLANK, 11, "from-previous-order", List.of()));
        var accounts = new HashMap<>(seed.resources().accounts());
        accounts.put(input, new CustodyAccount(input, INPUT, Map.of(local, 11), Map.of()));
        var stock = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()),
                seed.controllers(), seed.sources());
        var oven = new SettlementProductionPlan.Step(new SubjectId("lot:bread"), OVEN, BakeryRecipes.BREAD,
                SettlementProductionPlan.Phase.WORK, new ResourceCustody.Container(FUEL.containerId(), INPUT.section()),
                Optional.of(FUEL), Map.of(), Optional.empty(), Map.of(PLANK, 2100L), Optional.of(PLANK), 2100, 0, Map.of());
        var groups = List.of(new SettlementProductionPlan.Allocation(step.id(), true, Map.of(LOG, 8L), Map.of()),
                new SettlementProductionPlan.Allocation(oven.id(), true, Map.of(), Map.of(PLANK, 7L)));
        var blocked = admit(stock, decision(1, List.of(step, oven), groups));
        assertEquals(Set.of(oven.id()), blocked.allocations().shortfalls());
        assertEquals(11, blocked.allocations().stationReclaimable(blocked, spec, ActorContainerItemOrder.StationPort.INPUT, PLANK));
        assertEquals(0, blocked.allocations().stationReclaimable(blocked, spec, ActorContainerItemOrder.StationPort.INPUT, LOG));
        var needs = StationDeliveryNeeds.read(rules, station, blocked, List.of(), List.of(), FLOOR, 1000, 0);
        var reclaim = needs.stream().filter(need -> need.id().value().contains("reclaim-input")).findFirst().orElseThrow();
        assertEquals(7, ((CargoDeliveryNeed.Material) reclaim.payload()).quantity());
        assertTrue(reclaim.obligation().isEmpty());
        assertTrue(StationDeliveryNeeds.read(rules, idle, blocked, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .noneMatch(need -> need.id().value().contains("reclaim-input")), "a stale station publication cannot release inputs");
        var settled = admit(blocked, decision(2, List.of(step)));
        assertTrue(StationDeliveryNeeds.read(rules, station, settled, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .noneMatch(need -> need.id().value().contains("reclaim-input")), "unused inventory alone does not justify collection");
        var event = new ProductionMaterialWitness.Event("successor", "make-tool", Optional.of(MILL.subject().value()),
                Optional.empty(), "minecraft:wooden_hoe", 1, 1, 0, 100, 200);
        var witness = new ProductionMaterialWitness("future-tool", List.of(event),
                List.of(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.LOCAL_INPUT, PLANK, 11, 0,
                        Optional.empty(), event.scope())),
                List.of(new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.INPUT, PLANK, 5, 100,
                        Optional.of(event.id()), event.scope())), List.of(new ProductionMaterialWitness.Transfer(0, 0, 5)), List.of());
        var programme = new ProductionMaterialProgramme(STOCK, 0, Optional.empty(), witness,
                Map.of(event.id(), new ProductionMaterialProgramme.Unbound("future-tool")));
        var protectedStock = admit(settled, new SettlementProductionPlan(ECONOMY, 3, Set.of(STORE), Set.of(LOG, PLANK),
                List.of(step, oven), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), groups,
                List.of(), List.of(), List.of(), Optional.of(programme)));
        assertEquals(6, protectedStock.allocations().stationReclaimable(protectedStock, spec, ActorContainerItemOrder.StationPort.INPUT, PLANK));
        var protectedNeed = StationDeliveryNeeds.read(rules, station, protectedStock, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .filter(need -> need.id().value().contains("reclaim-input")).findFirst().orElseThrow();
        assertEquals(6, ((CargoDeliveryNeed.Material) protectedNeed.payload()).quantity());
        var take = new ActorContainerItemOrder(new SubjectId("work:reclaim"), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(input, INPUT, CARRIED, new ResourceCustody.Actor(ACTOR),
                        Optional.empty(), PLANK, Map.of(local, 6)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT),
                FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        assertTrue(protectedStock.allocations().permitsStationPickup(protectedStock, take));
        assertFalse(protectedStock.allocations().permitsStationPickup(protectedStock,
                new ActorContainerItemOrder(take.ownerId(), ACTOR, take.direction(),
                        new ActorContainerItemOrder.Portion.Fungible(input, INPUT, CARRIED, new ResourceCustody.Actor(ACTOR),
                                Optional.empty(), PLANK, Map.of(local, 7)), take.containerEndpoint(), FLOOR, new ActorItemSlot.Pocket(0), 1, 1)));
    }

    @Test void optionalToolBufferLeavesTheNextDatedFuelTrancheAvailableWithoutAPublishedFuelGrant() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var recipe = rules.production().require(new ProductionRecipe.Id("pale_mirror:make_wooden_hoe_oak"));
        String stick = "minecraft:stick";
        var seed = initial(16, false);
        var sticks = new SubjectId("lot:sticks");
        var lots = new HashMap<>(seed.resources().lots());
        lots.put(sticks, new ResourceLot(sticks, HOME, stick, 16, "actual-sticks", List.of()));
        var accounts = new HashMap<>(seed.resources().accounts());
        var storage = new HashMap<>(accounts.get(ACCOUNT).lotQuantities());
        storage.put(sticks, 16);
        accounts.put(ACCOUNT, new CustodyAccount(ACCOUNT, new ResourceCustody.Container(STORE), storage, Map.of()));
        var stock = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()),
                seed.controllers(), seed.sources());
        var order = new StationSupplyOrder(MILL, 1, recipe.id(), 1, Map.of(PLANK, 2, stick, 2), Optional.empty(), STEP);
        var tool = new SettlementProductionPlan.Step(STEP, MILL, recipe.id(), SettlementProductionPlan.Phase.SUPPLY, INPUT,
                Optional.empty(), order.materials(), Optional.of(order), Map.of(), Optional.empty(), 0, 0, Map.of());
        var ovenSpec = new ProductionStationSpec(OVEN.subject(), new SubjectId("facility:oven"), FUEL.containerId(),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bake"),
                FLOOR, FLOOR.offset(0, 0, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.of(2), OptionalInt.empty());
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:allocation")), UUID.randomUUID(), 1, "a".repeat(64));
        var oven = ProductionStationOwnerState.fresh(registration, HOME, ovenSpec);
        var selected = new ProductionWorkplace(OVEN.subject(), BakeryRecipes.BREAD.value(), 17, Map.of("minecraft:wheat", 51L),
                Map.of(PLANK, 17L), List.of(new ProductionWorkplace.Release(8, 1000, 3560, Map.of("minecraft:wheat", 24L), Map.of(PLANK, 8L)),
                new ProductionWorkplace.Release(9, 6000, 8880, Map.of("minecraft:wheat", 27L), Map.of(PLANK, 9L))));
        var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(PLANK, stick), List.of(selected));
        assertTrue(allocation.prepare(tool, recipe, 1, List.of(), 0, 0).isPresent());
        var buffer = allocation.toolInputs(tool, recipe, Map.of(PLANK, 16L, stick, 16L), 8, List.of(), List.of(tool), Map.of(OVEN, oven));
        assertEquals(Map.of(PLANK, 8, stick, 8), buffer.materials());
        assertEquals(tool.preparation(), buffer.preparation(), "the first exact tool remains authorized");
        allocation.replenish(buffer, Set.of());
        var admitted = admit(stock, new SettlementProductionPlan(ECONOMY, 1, Set.of(STORE), Set.of(PLANK, stick), List.of(buffer),
                Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), allocation.groups()));
        assertEquals(8, admitted.allocations().unassigned().get(PLANK));
    }

    @Test void aNecessaryTripBringsTheNextPortionsButLeavesOthersHalfOfTheFreeStock() {
        var recipe = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15").production().require(new ProductionRecipe.Id("pale_mirror:oak_planks"));
        var stock = initial(false);
        var order = new StationSupplyOrder(MILL, 1, recipe.id(), 1, Map.of(LOG, 1), Optional.empty(), STEP);
        var one = new SettlementProductionPlan.Step(STEP, MILL, recipe.id(), SettlementProductionPlan.Phase.SUPPLY, INPUT,
                Optional.empty(), order.materials(), Optional.of(order), Map.of(), Optional.empty(), 0, 0, Map.of());
        var idle = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
        assertSame(one, idle.fillInputTrip(one, 8, List.of(one), Map.of(), List.of()), "nobody goes only to fill a buffer");

        // One log of eight is needed now; half of the other seven may come along.
        for (var expected : Map.of(8, 4, 3, 3, 1, 1).entrySet()) {
            var allocation = new SettlementWorkAllocation(stock, Set.of(STORE), Set.of(LOG, PLANK));
            assertTrue(allocation.prepare(one, recipe, 1, List.of(), 0, 0).isPresent());
            var filled = allocation.fillInputTrip(one, expected.getKey(), List.of(one), Map.of(), List.of());
            assertEquals(Map.of(LOG, expected.getValue()), filled.materials());
            assertEquals(one.preparation(), filled.preparation(), "the order itself stays the same");
            var admitted = admit(stock, decision(1, List.of(filled), allocation.groups()));
            assertEquals(8 - expected.getValue(), admitted.allocations().unassigned().get(LOG));
        }
    }

    @Test void selectedFutureFuelCanRequestReleasedInputEvenBeforeTheOvenHasAnAllocationGroup() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var spec = new ProductionStationSpec(MILL.subject(), new SubjectId("facility:mill"), INPUT.containerId(),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.WOODWORKING, new ProductionStationSpec.WorkplaceId("work"),
                FLOOR, FLOOR.offset(0, 0, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.of(2));
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:allocation")), UUID.randomUUID(), 1, "a".repeat(64));
        var idle = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var current = mill();
        var station = idle.prepared(current.preparation().orElseThrow()).apply(idle);
        var seed = initial(false);
        var lots = new HashMap<>(seed.resources().lots());
        var accounts = new HashMap<>(seed.resources().accounts());
        var planks = new SubjectId("lot:old-boards");
        var grain = new SubjectId("lot:ready-grain");
        String wheat = "minecraft:wheat";
        lots.put(planks, new ResourceLot(planks, HOME, PLANK, 11, "old-order", List.of()));
        lots.put(grain, new ResourceLot(grain, HOME, wheat, 9, "physical-grain", List.of()));
        var input = ContainerResourceAccounts.id(INPUT);
        var ovenInput = new ResourceCustody.Container(FUEL.containerId(), INPUT.section());
        var ovenAccount = ContainerResourceAccounts.id(ovenInput);
        accounts.put(input, new CustodyAccount(input, INPUT, Map.of(planks, 11), Map.of()));
        accounts.put(ovenAccount, new CustodyAccount(ovenAccount, ovenInput, Map.of(grain, 9), Map.of()));
        var stock = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), seed.controllers(), seed.sources());
        var oven = new SettlementProductionPlan.Step(new SubjectId("buffer:bread"), OVEN, BakeryRecipes.BREAD,
                SettlementProductionPlan.Phase.RESTOCK, ovenInput, Optional.of(FUEL), Map.of(wheat, 9), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        var saw = new ProductionMaterialWitness.Event("wood", "saw", Optional.empty(), Optional.empty(), PLANK, 1, 4, 0, 100, 200);
        var bake = new ProductionMaterialWitness.Event("bread", "bake", Optional.of(OVEN.subject().value()), Optional.empty(),
                "minecraft:bread", 3, 3, 1, 500, 1500);
        var witness = new ProductionMaterialWitness("selected-food", List.of(saw, bake),
                List.of(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.PRODUCTION, PLANK, 4, 200, Optional.of(saw.id()), Optional.empty()),
                        new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.LOCAL_INPUT, wheat, 9, 0, Optional.empty(), bake.scope())),
                List.of(new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.INPUT, wheat, 9, 500, Optional.of(bake.id()), bake.scope()),
                        new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.FUEL, PLANK, 3, 500, Optional.of(bake.id()), bake.scope())),
                List.of(new ProductionMaterialWitness.Transfer(0, 1, 3), new ProductionMaterialWitness.Transfer(1, 0, 9)), List.of());
        var programme = new ProductionMaterialProgramme(STOCK, 0, Optional.empty(), witness, Map.of(saw.id(), new ProductionMaterialProgramme.Unbound("wood"),
                bake.id(), new ProductionMaterialProgramme.Station(OVEN.subject(), BakeryRecipes.BREAD.value(), Optional.empty(), Optional.empty())));
        var plan = new SettlementProductionPlan(ECONOMY, 1, Set.of(STORE), Set.of(LOG, PLANK, wheat), List.of(current, oven),
                Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(new SettlementProductionPlan.Allocation(current.id(), true,
                    Map.of(LOG, 8L), Map.of())), List.of(), List.of(), List.of(), Optional.of(programme));
        var admitted = admit(stock, plan);
        assertTrue(admitted.allocations().shortfalls().isEmpty());
        var need = StationDeliveryNeeds.read(rules, station, admitted, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .filter(value -> value.id().value().contains("reclaim-input")).findFirst().orElseThrow();
        assertEquals(3, ((CargoDeliveryNeed.Material) need.payload()).quantity());
        assertTrue(need.obligation().isEmpty());
        accounts.remove(ovenAccount);
        lots.remove(grain);
        var noGrain = ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), seed.controllers(), seed.sources());
        var missing = admit(noGrain, plan);
        assertTrue(StationDeliveryNeeds.read(rules, station, missing, List.of(), List.of(), FLOOR, 1000, 0).stream()
                .noneMatch(value -> value.id().value().contains("reclaim-input")), "fuel is not the physical missing input at the selected consumer");
    }

}
