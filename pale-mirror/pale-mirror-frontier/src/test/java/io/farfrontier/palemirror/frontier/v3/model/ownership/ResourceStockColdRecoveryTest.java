package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Conservation and return of a finite COLD source, including a depleted source. */
class ResourceStockColdRecoveryTest {
    @Test void nativeCapacityRefusalIsNotReadinessAndPreviewDoesNotSpendEitherPortion() {
        var loaded = loaded(begin(initial()));
        var workOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.CULTIVATION, HOME);
        var work = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(workOwner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field:capacity"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.FIELD_HARVEST).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var access = new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(workOwner, OwnerOperationId.Kind.RESOURCE_BORROW, 1), workOwner,
                new ResidentAuthorityState.Grant(work, work.successor()));
        var lease = new PhysicalCustodyLease(new SubjectId("scope:food"), SOURCE, new SubjectId("provider:food"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var authority = new ResourceStockLayout.Container(STOCK, new ResourceCustody.Container(SOURCE), lease);
        var occupied = new HashSet<Integer>(); for (int i = 0; i < 27; i++) if (i != 5) occupied.add(i);
        for (String incoming : List.of("minecraft:wheat", FoodCatalog.BREAD)) {
            var cargoLot = new SubjectId("lot:cargo");
            var lots = new HashMap<>(loaded.resources().lots()); lots.put(cargoLot, new ResourceLot(cargoLot, HOME, incoming, 1, "actual-cargo", List.of()));
            var accounts = new HashMap<>(loaded.resources().accounts()); accounts.put(CARRIED,
                    new CustodyAccount(CARRIED, new ResourceCustody.Actor(ACTOR), Map.of(cargoLot, 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
            var resources = new FungibleResourceLedger(lots, loaded.resources().claims(), accounts, loaded.resources().bindings());
            var state = ResourceStockState.fresh(STOCK, resources, Map.of(workOwner, Set.of(ActorActivityKind.FIELD_HARVEST)), loaded.sources()).apply(access);
            var order = new ActorContainerItemOrder(work.successor().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(CARRIED, new ResourceCustody.Actor(ACTOR), ACCOUNT, new ResourceCustody.Container(SOURCE), Optional.empty(), incoming, Map.of(cargoLot, 1)),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), STATION, new ActorItemSlot.Pocket(0), 1, 1);
            var result = ResourceStockSourcePreparation.preview(() -> {
                var request = new ResourceStockSourceTransfer(STOCK, new OwnerOperationId(workOwner, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access, actor(), order,
                        state.sources().containers().get(SOURCE), authority, ContainerCompartmentLayout.stock(27), occupied,
                        Optional.of(resources.accounts().get(ACCOUNT)), Optional.of(resources.accounts().get(CARRIED)), resources.bindingsAtAccount(ACCOUNT));
                request.requirePreimage(resources); return request;
            });
            assertEquals(incoming.equals(FoodCatalog.BREAD) ? ResourceStockSourcePreparation.Status.PREPARED : ResourceStockSourcePreparation.Status.CAPACITY_UNAVAILABLE, result.status());
            assertEquals(16, resources.accounts().get(ACCOUNT).lotQuantities().get(LOT));
            assertEquals(Map.of(cargoLot, 1), resources.accounts().get(CARRIED).lotQuantities());
            assertTrue(state.pending().isEmpty());
        }
        assertThrows(IllegalArgumentException.class, () -> ResourceStockSourcePreparation.preview(() -> { throw new IllegalArgumentException("invalid owner"); }));
    }
    @Test void absentActorCanTakeAndReturnNativeStockAcrossRecoveryWithoutDuplicatingEitherSide() {
        var fieldOwner=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.CULTIVATION,HOME);
        var base=initial();
        var initial=ResourceStockState.fresh(STOCK,base.resources(),Map.of(HOUSEHOLD,Set.of(ActorActivityKind.MEAL),fieldOwner,Set.of(ActorActivityKind.FIELD_HARVEST)),base.sources()).apply(loan());
        var state=loaded(begin(initial));var source=state.sources().containers().get(SOURCE);
        var lease=new PhysicalCustodyLease(new SubjectId("scope:food"),SOURCE,new SubjectId("provider:food"),1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null);
        var authority=new ResourceStockLayout.Container(STOCK,new ResourceCustody.Container(SOURCE),lease);
        var order=take(initial,3,1,initial.sources().containers().get(SOURCE)).order();
        var request=nativeTransfer(state,order,authority,1);
        state=persisted(state,request);
        assertEquals(16,state.resources().accounts().get(ACCOUNT).lotQuantities().get(LOT));assertFalse(state.resources().accounts().containsKey(CARRIED));
        var blocked=state;assertThrows(IllegalArgumentException.class,() -> detached(blocked),"pending native custody cannot become detached mid-transfer");
        var publisher=request.physicalPublisher();
        var observed=new ResourceStockChange.Observed(request,new OwnerOperationId(publisher,OwnerOperationId.Kind.RESOURCE_OUTCOME,1),ResourceStockChange.Outcome.APPLIED,
                request.after(state.resources()),List.of(),UUID.randomUUID(),"b".repeat(64));
        state=persisted(state,observed);state=persisted(state,new ResourceStockChange.Closed(observed,new OwnerOperationId(publisher,OwnerOperationId.Kind.RESOURCE_CLOSED,1)));
        assertEquals(3,state.resources().accounts().get(CARRIED).lotQuantities().get(LOT));assertTrue(state.resources().bindingsAtAccount(CARRIED).isEmpty());
        assertEquals(13,state.resources().bindingsAtAccount(ACCOUNT).stream().mapToInt(PhysicalStackBinding::quantity).sum());assertSame(state,state.apply(observed));
        state=persisted(state,new ResourceStockChange.Release(STOCK,new OwnerOperationId(HOUSEHOLD,OwnerOperationId.Kind.RESOURCE_RELEASE,2),loan()));
        var work=new ResidentAuthorityChange.Acquire(loan().activity().request().target(),new OwnerOperationId(fieldOwner,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST,new SubjectId("field:deposit"),ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.FIELD_HARVEST).interruption()),
                    ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        state=persisted(state,new ResourceStockChange.Borrow(STOCK,new OwnerOperationId(fieldOwner,OwnerOperationId.Kind.RESOURCE_BORROW,1),fieldOwner,new ResidentAuthorityState.Grant(work,work.successor())));
        var returned=new ActorContainerItemOrder(work.successor().activityOwnerId(),ACTOR,ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(CARRIED,new ResourceCustody.Actor(ACTOR),ACCOUNT,new ResourceCustody.Container(SOURCE),Optional.empty(),FoodCatalog.BREAD,Map.of(LOT,3)),
                order.containerEndpoint(),STATION,new ActorItemSlot.Pocket(0),1,2);
        var deposit=nativeTransfer(state,returned,authority,1);state=persisted(state,deposit);
        var placed=new ResourceStockChange.Observed(deposit,new OwnerOperationId(publisher,OwnerOperationId.Kind.RESOURCE_OUTCOME,2),ResourceStockChange.Outcome.APPLIED,List.of(),
                deposit.after(state.resources()),UUID.randomUUID(),"c".repeat(64));
        state=persisted(state,placed);state=persisted(state,new ResourceStockChange.Closed(placed,new OwnerOperationId(publisher,OwnerOperationId.Kind.RESOURCE_CLOSED,2)));
        assertFalse(state.resources().accounts().containsKey(CARRIED));assertEquals(16,state.resources().bindingsAtAccount(ACCOUNT).stream().mapToInt(PhysicalStackBinding::quantity).sum());
        assertSame(state,state.apply(placed));assertEquals(source,state.sources().containers().get(SOURCE));
    }
    private static ResourceStockSourceTransfer nativeTransfer(ResourceStockState state,ActorContainerItemOrder order,ResourceStockLayout.Container authority,long sequence) {
        var ledger=state.resources();
        var access=state.access().values().iterator().next();
        return new ResourceStockSourceTransfer(STOCK,new OwnerOperationId(access.client(),OwnerOperationId.Kind.RESOURCE_TRANSFER,sequence),access,actor(),order,
                state.sources().containers().get(SOURCE),authority,ContainerCompartmentLayout.stock(27),Set.of(),Optional.ofNullable(ledger.accounts().get(ACCOUNT)),
                Optional.ofNullable(ledger.accounts().get(CARRIED)),ledger.bindingsAtAccount(ACCOUNT));
    }
    private static final WorldId WORLD = new WorldId("test:cold-food");
    private static final SubjectId HOME = new SubjectId("settlement:food"), ACTOR = new SubjectId("resident:food"), SOURCE = new SubjectId("container:food");
    private static final SubjectId ACCOUNT = new SubjectId("custody:food"), CARRIED = new SubjectId("custody:carried"), LOT = new SubjectId("lot:food");
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId HOUSEHOLD = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId PHYSICAL = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
    private static final SurfaceAnchor STATION = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static ResourceStockChange.Borrow loan() {
        var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:food"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSEHOLD,
                new ResidentAuthorityState.Grant(request, request.successor()));
    }
    private static ResourceStockColdChange.Actor actor() {
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var state = new ActorBodyState(owner, ActorLocation.standingOn(STATION, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        return new ResourceStockColdChange.Actor(new ActorBodyOwnerState(state, Optional.empty()), new ActorBodyTravel.Vacancy(owner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
    }
    private static ResourceStockState initial() {
        var lots = Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 16, "finite-food-input", List.of()));
        var account = new CustodyAccount(ACCOUNT, new ResourceCustody.Container(SOURCE), Map.of(LOT, 16), Map.of());
        return ResourceStockState.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), Map.of(ACCOUNT, account), Map.of()), Map.of(HOUSEHOLD, Set.of(ActorActivityKind.MEAL)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, SOURCE)))).apply(loan());
    }
    private static ResourceStockColdChange.Transfer take(ResourceStockState state, int count, long sequence, ResourceStockSource source) {
        var access = state.access().get(HOUSEHOLD);
        var order = new ActorContainerItemOrder(access.activity().execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ACCOUNT, new ResourceCustody.Container(SOURCE), CARRIED, new ResourceCustody.Actor(ACTOR), Optional.empty(), FoodCatalog.BREAD, Map.of(LOT, count)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), STATION, new ActorItemSlot.Pocket(0), 1, 1);
        return new ResourceStockColdChange.Transfer(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_TRANSFER, sequence), access, actor(), order, source);
    }
    private static ResourceStockState persisted(ResourceStockState state, ResourceStockChange event) {
        var decoded = ResourceStockCodec.event(ResourceStockCodec.event(event)); assertEquals(event, decoded);
        var next = state.apply(decoded); var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(next)); assertEquals(next, recovered); return recovered;
    }
    private static ResourceStockState begin(ResourceStockState state) {
        return persisted(state, new ResourceStockSourceChange.BeginLoad(state.sources().containers().get(SOURCE),
                new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, state.revision() + 1), ContainerExactImage.empty(STOCK, SOURCE)));
    }
    private static ResourceStockSourceChange.Loaded loadedChange(ResourceStockState state) {
        var source = state.sources().containers().get(SOURCE); var account = state.resources().accounts().get(ACCOUNT);
        var lease = new PhysicalCustodyLease(new SubjectId("scope:food"), SOURCE, new SubjectId("provider:food"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var layouts = account == null ? List.<ResourceStockLayout>of() : List.of(new ResourceStockLayout(account, state.resources().bindingsAtAccount(ACCOUNT),
                new ResourceStockLayout.Container(STOCK, (ResourceCustody.Container) account.custody(), lease), List.of(new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(SOURCE, 5)), FoodCatalog.BREAD, account.lotQuantities().get(LOT)))));
        return new ResourceStockSourceChange.Loaded(source, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, source.generation()), layouts);
    }
    private static ResourceStockState loaded(ResourceStockState state) { return persisted(state, loadedChange(state)); }
    private static ResourceStockState detached(ResourceStockState state) {
        return persisted(state, new ResourceStockSourceChange.Detached(state.sources().containers().get(SOURCE),
                new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_DETACHED, state.revision() + 1), state.resources().bindingsAtAccount(ACCOUNT), ContainerExactImage.empty(STOCK, SOURCE)));
    }
    @Test void coldDebitsSurviveLoadDetachAndReplayWithoutReplenishingOrReusingAnOldGeneration() {
        var state = initial(); var virgin = state.sources().containers().get(SOURCE); var take = take(state, 8, 1, virgin);
        state = persisted(state, take); assertSame(state, state.apply(take)); assertEquals(16, state.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(8, state.resources().accounts().get(ACCOUNT).lotQuantities().get(LOT));
        var freezing = begin(state); var blocked = take(freezing, 1, 2, virgin);
        assertThrows(IllegalArgumentException.class, () -> freezing.apply(blocked));
        state = loaded(freezing); assertEquals(8, state.resources().bindingsAtAccount(ACCOUNT).getFirst().quantity());
        state = detached(state); assertTrue(state.resources().bindingsAtAccount(ACCOUNT).isEmpty());
        var returned = state; assertThrows(IllegalArgumentException.class, () -> returned.apply(blocked), "the old COLD generation cannot spend a returned source");
        var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(HOUSEHOLD, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), loan(), actor(),
                state.resources().accounts().get(CARRIED), Map.of(LOT, 3));
        state = persisted(state, consume); assertSame(state, state.apply(consume)); assertEquals(13, state.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(3L, state.allocations().householdConsumed().get(FoodCatalog.BREAD), "confirmed consumption advances once across recovery and duplicate delivery");
        assertEquals(5, state.resources().accounts().get(CARRIED).lotQuantities().get(LOT));
        state = loaded(begin(state)); assertEquals(8, state.resources().bindingsAtAccount(ACCOUNT).getFirst().quantity());
    }
    @Test void depletedSourcesCanLoadAndDetachWithoutManufacturingAnEmptyAccountOrInitialStock() {
        var state = initial(); state = persisted(state, take(state, 16, 1, state.sources().containers().get(SOURCE)));
        assertFalse(state.resources().accounts().containsKey(ACCOUNT));
        state = detached(loaded(begin(state))); assertTrue(state.sources().cold(SOURCE));
        assertTrue(state.sources().containers().get(SOURCE).savedImage().isEmpty()); assertEquals(16, state.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        state = loaded(begin(state)); assertTrue(state.sources().hot(SOURCE)); assertFalse(state.resources().accounts().containsKey(ACCOUNT));
        var live = actor().state().body().prepare(new ActorBodyId(ACTOR, 1)).running(new ActorBodyId(ACTOR, 1));
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockColdChange.Actor(new ActorBodyOwnerState(live, Optional.empty()), actor().vacancy()));
    }
    @Test void cancelledFirstReadPreservesColdDebitsAndRejectsItsLateExposureReceipt() {
        var state = initial(); state = persisted(state, take(state, 8, 1, state.sources().containers().get(SOURCE)));
        var frozen = begin(state); var late = loadedChange(frozen); var source = frozen.sources().containers().get(SOURCE);
        var cancel = new ResourceStockSourceChange.LoadCancelled(source,
                new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD_CANCELLED, source.generation()));
        state = persisted(frozen, cancel); assertSame(state, state.apply(cancel));
        assertTrue(state.sources().cold(SOURCE)); assertEquals(ResourceStockSource.Phase.NEVER_WRITTEN, state.sources().containers().get(SOURCE).phase());
        assertEquals(source.generation(), state.sources().containers().get(SOURCE).generation());
        assertTrue(state.resources().bindingsAtAccount(ACCOUNT).isEmpty()); assertEquals(8, state.resources().accounts().get(ACCOUNT).lotQuantities().get(LOT));
        var cancelled = state; assertThrows(IllegalArgumentException.class, () -> cancelled.apply(late));
        state = persisted(state, take(state, 3, 2, state.sources().containers().get(SOURCE)));
        var returning = begin(state); assertTrue(returning.sources().containers().get(SOURCE).generation() > source.generation());
        assertThrows(IllegalArgumentException.class, () -> returning.apply(late));
        state = loaded(returning); assertEquals(5, state.resources().bindingsAtAccount(ACCOUNT).getFirst().quantity());
        assertEquals(16, state.resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void cancelledReadRetainsOlderDiskImageAndReleasesAnUnexposedHotPredecessor() {
        var hot = loaded(begin(initial())); var saved = detached(hot);
        var debited = persisted(saved, take(saved, 5, 1, saved.sources().containers().get(SOURCE)));
        for (var before : List.of(hot, debited)) {
            var frozen = begin(before); var source = frozen.sources().containers().get(SOURCE);
            var restored = persisted(frozen, new ResourceStockSourceChange.LoadCancelled(source,
                    new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD_CANCELLED, source.generation())));
            assertTrue(restored.sources().cold(SOURCE)); assertEquals(source.savedImage(), restored.sources().containers().get(SOURCE).savedImage());
            assertTrue(restored.resources().bindingsAtAccount(ACCOUNT).isEmpty());
            assertEquals(before.resources().accounts(), restored.resources().accounts());
            assertEquals(before.resources().totalQuantity(HOME, FoodCatalog.BREAD), restored.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        }
    }
    @Test void storedProjectionClosesDirectlyToColdWithCompleteLayoutsAndNoLiveBinding() {
        var state = initial(); state = persisted(state, take(state, 8, 1, state.sources().containers().get(SOURCE)));
        var frozen = begin(state); var loaded = loadedChange(frozen); var source = loaded.expected();
        var operation = new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_STORED, source.generation());
        var missing = new ResourceStockSourceChange.Stored(source, operation, List.of(), ContainerExactImage.empty(STOCK, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> frozen.apply(missing));
        var stored = new ResourceStockSourceChange.Stored(source, operation, loaded.layouts(), ContainerExactImage.empty(STOCK, SOURCE));
        state = persisted(frozen, stored); assertSame(state, state.apply(stored));
        assertTrue(state.sources().cold(SOURCE)); assertFalse(state.sources().hot(SOURCE));
        assertTrue(state.resources().bindingsAtAccount(ACCOUNT).isEmpty());
        assertEquals(8, state.sources().containers().get(SOURCE).savedImage().getFirst().quantity());
        state = persisted(state, take(state, 3, 2, state.sources().containers().get(SOURCE)));
        var returning = begin(state); assertThrows(IllegalArgumentException.class, () -> returning.apply(stored));
        state = loaded(returning); assertEquals(5, state.resources().bindingsAtAccount(ACCOUNT).getFirst().quantity());
        assertEquals(16, state.resources().totalQuantity(HOME, FoodCatalog.BREAD));

        var coal = new SubjectId("lot:station-coal"); var fuelId = new SubjectId("account:station-fuel");
        var input = new CustodyAccount(ACCOUNT, new ResourceCustody.Container(SOURCE, new ContainerSectionId("input")), Map.of(LOT, 16), Map.of());
        var fuel = new CustodyAccount(fuelId, new ResourceCustody.Container(SOURCE, new ContainerSectionId("fuel")), Map.of(coal, 5), Map.of());
        var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 16, "finite-input", List.of()),
                coal, new ResourceLot(coal, HOME, "minecraft:coal", 5, "finite-fuel", List.of())), Map.of(), Map.of(ACCOUNT, input, fuelId, fuel), Map.of());
        var station = ResourceStockState.fresh(STOCK, resources, initial().controllers(), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(STOCK, SOURCE))));
        var preparing = begin(station); var pending = preparing.sources().containers().get(SOURCE);
        var lease = new PhysicalCustodyLease(new SubjectId("scope:station"), SOURCE, new SubjectId("provider:food"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var layouts = List.of(
                new ResourceStockLayout(input, List.of(), new ResourceStockLayout.Container(STOCK, (ResourceCustody.Container) input.custody(), lease),
                        List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(SOURCE, 5)), FoodCatalog.BREAD, 16))),
                new ResourceStockLayout(fuel, List.of(), new ResourceStockLayout.Container(STOCK, (ResourceCustody.Container) fuel.custody(), lease),
                        List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(SOURCE, 6)), "minecraft:coal", 5))));
        var storedOperation = new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_SOURCE_STORED, pending.generation());
        for (var omitted : layouts) {
            var incomplete = new ResourceStockSourceChange.Stored(pending, storedOperation, List.of(omitted), ContainerExactImage.empty(STOCK, SOURCE));
            assertThrows(IllegalArgumentException.class, () -> preparing.apply(incomplete), "each declared compartment must participate in the same handoff");
        }
        var complete = new ResourceStockSourceChange.Stored(pending, storedOperation, layouts, ContainerExactImage.empty(STOCK, SOURCE));
        var cold = persisted(preparing, complete); assertSame(cold, cold.apply(complete));
        assertTrue(cold.sources().cold(SOURCE)); assertFalse(cold.sources().hot(SOURCE));
        assertEquals(resources, cold.resources(), "one cold publication preserves both compartments and removes both temporary physical bindings");
        assertEquals(Map.of(FoodCatalog.BREAD, 16, "minecraft:coal", 5), cold.sources().containers().get(SOURCE).savedImage().stream()
                .collect(java.util.stream.Collectors.toMap(PhysicalStackBinding::itemKind, PhysicalStackBinding::quantity)));

    }
}
