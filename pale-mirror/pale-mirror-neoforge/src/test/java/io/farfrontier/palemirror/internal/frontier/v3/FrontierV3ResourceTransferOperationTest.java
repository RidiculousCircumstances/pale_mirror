package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Component evidence for the native boundary's complete account consequence;
 * this does not manufacture native receipts or claim game/restart acceptance. */
class FrontierV3ResourceTransferOperationTest {
    private record Fixture(ResourceStockState pending, ResourceStockChange.Transfer request, List<PhysicalStackBinding> before) { }
    private static Fixture fixture() {
        var world = new WorldId("test:resource-native"); var home = new SubjectId("settlement:resource-native");
        var actor = new SubjectId("resident:resource-native"); var duty = new SubjectId("guard:resource-native");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var security = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.COMBAT, duty);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(security, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, duty, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var access = new ResourceStockChange.Borrow(owner, new OwnerOperationId(security, OwnerOperationId.Kind.RESOURCE_BORROW, 2), client,
                new ResidentAuthorityState.Grant(acquire, acquire.successor()));
        var container = new SubjectId("container:resource-native"); var account = new SubjectId("account:resource-native");
        var arrows = new SubjectId("lot:native-arrows"); var wheat = new SubjectId("lot:native-wheat");
        var first = new PhysicalStackBinding(new SubjectId("binding:native-arrows"), account,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, 3)), 2, "minecraft:arrow", Map.of(arrows, 5), Map.of());
        var second = new PhysicalStackBinding(new SubjectId("binding:native-wheat"), account,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, 8)), 2, "minecraft:wheat", Map.of(wheat, 12), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(arrows, new ResourceLot(arrows, home, "minecraft:arrow", 5, "earned", List.of()),
                wheat, new ResourceLot(wheat, home, "minecraft:wheat", 12, "earned", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, new ResourceCustody.Container(container), Map.of(arrows, 5, wheat, 12), Map.of())),
                Map.of(first.id(), first, second.id(), second));
        var order = new ActorContainerItemOrder(duty, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account, new ResourceCustody.Container(container), new SubjectId("account:native-pocket"),
                        new ResourceCustody.Actor(actor), Optional.empty(), "minecraft:arrow", Map.of(arrows, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(container), new SurfaceAnchor(new BlockPosition(0, 64, 0)),
                new ActorItemSlot.Pocket(7), GuardDuty.Phase.RESUPPLYING.wireTag(), 4);
        var actuation = new ActorActuationId(new ActorBodyId(actor, 1), acquire.successor());
        var request = new ResourceStockChange.Transfer(owner, new OwnerOperationId(security, OwnerOperationId.Kind.RESOURCE_TRANSFER, 3), access, actuation, order,
                new ActorItemTransferStep(new ActorHotObservation(actuation, 5), List.of(new MaterialSourceSelection.Slice(first.address(), 5, 3, 2)), 1));
        var pending = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(owner, ledger, Map.of(security, Set.of(ActorActivityKind.GUARD))).apply(access).apply(request);
        return new Fixture(pending, request, List.of(first, second));
    }
    @Test void partialTakePreservesUntouchedStockAndPublishesOnlyTheDeclaredPocketWithoutMinting() {
        var f = fixture(); var image = FrontierV3ResourceTransferOperation.images(f.request(), f.before(), List.of());
        assertEquals(Set.of(new FungiblePhysicalObservation.Stack(f.before().getFirst().address(), "minecraft:arrow", 2),
                new FungiblePhysicalObservation.Stack(f.before().getLast().address(), "minecraft:wheat", 12)), Set.copyOf(image.source()));
        var address = (PhysicalStackAddress.ActorPocket) image.destination().getFirst().address();
        assertEquals(7, address.slot()); assertEquals(ActorBodyId.entityId(f.request().target().world(), f.request().order().actorId()), address.entityId());
        var physical = new CanonicalOwnerId(f.request().target().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, f.request().order().actorId());
        var observation = new ResourceStockChange.Observed(f.request(), new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_OUTCOME, 12),
                ResourceStockChange.Outcome.APPLIED, image.source(), image.destination(), UUID.randomUUID(), FrontierV3ResourceTransferOperation.fingerprint(f.request()));
        var state = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(f.pending().apply(observation)));
        assertEquals(f.pending().resources().lots(), state.resources().lots(), "transfer changes custody, never global quantity or lineage");
        assertEquals(3, state.resources().accounts().get(new SubjectId("account:native-pocket")).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        assertSame(state, state.apply(observation), "the native consequence cannot transfer the same portion twice");
    }
    @Test void personalTakeAppendsOnlyToItsExactBoundStackAcrossReplay() {
        var f = fixture(); var original = f.pending().resources();
        var oldPart = (ActorContainerItemOrder.Portion.Fungible) f.request().order().portion();
        var before = f.before().getFirst(); var other = f.before().getLast(); var lot = before.lotQuantities().keySet().iterator().next();
        var source = original.accounts().get(oldPart.sourceAccountId()); var actor = f.request().order().actorId();
        var pocket = new CustodyAccount(oldPart.destinationAccountId(), new ResourceCustody.Actor(actor), Map.of(lot, 2), Map.of(), Optional.of(f.request().order().actorSlot()));
        var container = new CustodyAccount(source.id(), source.custody(), Map.of(lot, 3, other.lotQuantities().keySet().iterator().next(), 12), Map.of());
        var stored = new PhysicalStackBinding(before.id(), before.accountId(), before.address(), before.authorityEpoch(), before.itemKind(), Map.of(lot, 3), Map.of());
        var address = new PhysicalStackAddress.ActorPocket(actor, ActorBodyId.entityId(f.pending().owner().world(), actor), 7);
        var carried = new PhysicalStackBinding(new SubjectId("binding:prior-personal-load"), pocket.id(), address, 1, before.itemKind(), Map.of(lot, 2), Map.of());
        var ledger = new FungibleResourceLedger(original.lots(), Map.of(), Map.of(container.id(), container, pocket.id(), pocket),
                Map.of(stored.id(), stored, other.id(), other, carried.id(), carried));
        var order = new ActorContainerItemOrder(f.request().order().ownerId(), actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source.id(), source.custody(), pocket.id(), pocket.custody(), Optional.empty(), before.itemKind(), Map.of(lot, 2)),
                ((ActorContainerItemOrder) f.request().order()).containerEndpoint(), f.request().order().station(), f.request().order().actorSlot(), 2, 1);
        var request = new ResourceStockChange.Transfer(f.pending().owner(), f.request().operation(), f.request().access(), f.request().actuation(), order,
                new ActorItemTransferStep(f.request().step().observation(), List.of(new MaterialSourceSelection.Slice(stored.address(), 3, 2, stored.authorityEpoch())), 1, -1, 2));
        var state = ResourceStockState.fresh(f.pending().owner(), ledger, f.pending().controllers(), f.pending().sources()).apply(request.access()).apply(request);
        var images = FrontierV3ResourceTransferOperation.images(request, List.of(stored, other), List.of(carried));
        assertEquals(List.of(new FungiblePhysicalObservation.Stack(address, before.itemKind(), 4)), images.destination());
        var physical = new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var observed = new ResourceStockChange.Observed(request, new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_OUTCOME, 1),
                ResourceStockChange.Outcome.APPLIED, images.source(), images.destination(), UUID.randomUUID(), FrontierV3ResourceTransferOperation.fingerprint(request));
        var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state.apply(ResourceStockCodec.event(ResourceStockCodec.event(observed)))));
        assertEquals(original.lots(), recovered.resources().lots()); assertEquals(4, recovered.resources().accounts().get(pocket.id()).lotQuantities().get(lot));
        assertEquals(1, recovered.resources().accounts().get(source.id()).lotQuantities().get(lot)); assertSame(recovered, recovered.apply(observed));
        var wrongBefore = new ResourceStockChange.Transfer(request.target(), request.operation(), request.access(), request.actuation(), order,
                new ActorItemTransferStep(request.step().observation(), request.step().source(), 1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(wrongBefore, List.of(stored, other), List.of(carried)));
    }
    @Test void reconstructionRejectsMissingForeignOrDifferentEpochPreimages() {
        var f = fixture();
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(f.before().getLast()), List.of()));
        var old = f.before().getFirst();
        var wrong = new PhysicalStackBinding(old.id(), old.accountId(), old.address(), 3, old.itemKind(), old.lotQuantities(), Map.of());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(wrong, f.before().getLast()), List.of()));
        var foreign = new PhysicalStackBinding(old.id(), new SubjectId("account:foreign"), old.address(), 2, old.itemKind(), old.lotQuantities(), Map.of());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(foreign, f.before().getLast()), List.of()));
    }
    @Test void productionDepositMergesWithoutLosingOtherStockAndCannotBeIssuedByMealActivity() {
        var f = fixture(); var original = f.pending().resources();
        var actor = f.request().order().actorId(); var home = f.pending().owner().subject(); var world = f.pending().owner().world();
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home);
        var acquisition = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(client, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:bread"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var loan = new ResourceStockChange.Borrow(f.pending().owner(), new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_BORROW, 1), client,
                new ResidentAuthorityState.Grant(acquisition, acquisition.successor()));
        var containerAccount = original.accounts().values().iterator().next();
        var arrow = f.before().getFirst(); var wheat = f.before().getLast(); var lot = arrow.lotQuantities().keySet().iterator().next();
        var pocketId = new SubjectId("account:producer-pocket");
        var pocket = new CustodyAccount(pocketId, new ResourceCustody.Actor(actor), Map.of(lot, 3), Map.of(), Optional.of(new ActorItemSlot.Pocket(7)));
        var store = new CustodyAccount(containerAccount.id(), containerAccount.custody(), Map.of(lot, 2, wheat.lotQuantities().keySet().iterator().next(), 12), Map.of());
        var address = new PhysicalStackAddress.ActorPocket(actor, ActorBodyId.entityId(world, actor), 7);
        var carried = new PhysicalStackBinding(new SubjectId("binding:producer-pocket"), pocketId, address, 1, arrow.itemKind(), Map.of(lot, 3), Map.of());
        var stored = new PhysicalStackBinding(arrow.id(), arrow.accountId(), arrow.address(), 2, arrow.itemKind(), Map.of(lot, 2), Map.of());
        var ledger = new FungibleResourceLedger(original.lots(), Map.of(), Map.of(pocket.id(), pocket, store.id(), store),
                Map.of(carried.id(), carried, stored.id(), stored, wheat.id(), wheat));
        var order = new ActorContainerItemOrder(acquisition.successor().activityOwnerId(), actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket.id(), pocket.custody(), store.id(), store.custody(), Optional.empty(), arrow.itemKind(), Map.of(lot, 3)),
                ((ActorContainerItemOrder) f.request().order()).containerEndpoint(), f.request().order().station(), new ActorItemSlot.Pocket(7), 1, 1);
        var actuation = new ActorActuationId(new ActorBodyId(actor, 1), acquisition.successor());
        var request = new ResourceStockChange.Transfer(f.pending().owner(), new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), loan, actuation, order,
                new ActorItemTransferStep(new ActorHotObservation(actuation, 1), List.of(new MaterialSourceSelection.Slice(address, 3, 3, 1)), 2, 3, 2));
        var state = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(f.pending().owner(), ledger, Map.of(client, Set.of(ActorActivityKind.PRODUCTION))).apply(loan).apply(request);
        var images = FrontierV3ResourceTransferOperation.images(request, List.of(carried), List.of(stored, wheat));
        assertTrue(images.source().isEmpty());
        assertEquals(Set.of(new FungiblePhysicalObservation.Stack(stored.address(), arrow.itemKind(), 5),
                new FungiblePhysicalObservation.Stack(wheat.address(), wheat.itemKind(), 12)), Set.copyOf(images.destination()));
        var observation = new ResourceStockChange.Observed(request,
                new OwnerOperationId(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor), OwnerOperationId.Kind.RESOURCE_OUTCOME, 1),
                ResourceStockChange.Outcome.APPLIED, images.source(), images.destination(), UUID.randomUUID(), FrontierV3ResourceTransferOperation.fingerprint(request));
        var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state.apply(ResourceStockCodec.event(ResourceStockCodec.event(observation)))));
        assertFalse(recovered.resources().accounts().containsKey(pocket.id())); assertEquals(original.lots(), recovered.resources().lots());
        assertEquals(5, recovered.resources().accounts().get(store.id()).lotQuantities().get(lot)); assertSame(recovered, recovered.apply(observation));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(request, List.of(carried), List.of(arrow, wheat)));
        var sourceId = order.containerEndpoint().containerId();
        var cold = ResourceStockState.fresh(state.owner(), new FungibleResourceLedger(ledger.lots(), ledger.claims(), ledger.accounts(), Map.of()),
                Map.of(client, Set.of(ActorActivityKind.PRODUCTION)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(state.owner(), sourceId)))).apply(loan);
        var physicalOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyState(physicalOwner, ActorLocation.standingOn(order.station(), ActorKind.RESIDENT,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        var coldActor = new ResourceStockColdChange.Actor(new ActorBodyOwnerState(body, Optional.empty()),
                new ActorColdTravel.Vacancy(physicalOwner, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var deposit = new ResourceStockColdChange.Transfer(cold.owner(), request.operation(), loan, coldActor, order, cold.sources().containers().get(sourceId), Optional.of(new ColdContainerCapacity(
                new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home), cold.sources().containers().get(sourceId), ContainerCompartmentLayout.stock(27), Set.of())));
        var crowdedLots = new HashMap<>(ledger.lots()); crowdedLots.put(lot, crowdedLots.get(lot).withQuantity(66));
        var crowdedStore = new CustodyAccount(store.id(), store.custody(), Map.of(lot, 63, wheat.lotQuantities().keySet().iterator().next(), 12), Map.of());
        var crowded = ResourceStockState.fresh(state.owner(), new FungibleResourceLedger(crowdedLots, Map.of(), Map.of(pocket.id(), pocket, store.id(), crowdedStore), Map.of()),
                Map.of(client, Set.of(ActorActivityKind.PRODUCTION)), cold.sources()).apply(loan);
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home),
                cold.sources().containers().get(sourceId), ContainerCompartmentLayout.stock(2), Set.of());
        capacity.requireFits(crowded.resources());
        var overflow = new ResourceStockColdChange.Transfer(cold.owner(), request.operation(), loan, coldActor, order, capacity.source(), Optional.of(capacity));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> crowded.apply(overflow)).getMessage().contains("capacity"));
        assertEquals(3, crowded.resources().accounts().get(pocket.id()).lotQuantities().get(lot), "a refused full-container deposit leaves actual carried stock intact");
        var coldRecovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(cold.apply(ResourceStockCodec.event(ResourceStockCodec.event(deposit)))));
        assertEquals(recovered.resources().accounts(), coldRecovered.resources().accounts()); assertTrue(coldRecovered.resources().bindings().isEmpty());
        assertSame(coldRecovered, coldRecovered.apply(deposit));
        var sourceOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home);
        var frozen = cold.apply(new ResourceStockSourceChange.BeginLoad(cold.sources().containers().get(sourceId),
                new OwnerOperationId(sourceOwner, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, cold.revision() + 1), ContainerExactImage.empty(cold.owner(), sourceId)));
        assertThrows(IllegalArgumentException.class, () -> frozen.apply(deposit), "source loading fences deposits as well as withdrawals");
        // A current visit must survive the source's loading generation without
        // becoming an admitted effect or waiting for complete native unload.
        var visitCurrent = new java.util.concurrent.atomic.AtomicBoolean(true);
        var demand = new FrontierV3OwnedResourceExecutor.SourceDemand(loan, order, coldActor, visitCurrent::get);
        assertTrue(demand.retainedBy(frozen, true), "loading the requested source must preserve its readiness demand");
        assertFalse(demand.retainedBy(cold, true), "a saved COLD source needs no native chunk demand");
        assertFalse(demand.retainedBy(frozen, false), "a changed body or grant cannot keep a speculative source loaded");
        visitCurrent.set(false);
        assertFalse(demand.retainedBy(frozen, true), "changing the destination retires the exact old visit even under the same loan");
        visitCurrent.set(true);
        var released = frozen.apply(new ResourceStockChange.Release(frozen.owner(),
                new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_RELEASE, loan.operation().sequence() + 1), loan));
        assertFalse(demand.retainedBy(released, true), "closing the loan releases the readiness ticket");
        assertEquals(frozen.resources(), released.resources(), "readiness and loan release cannot transfer cargo");
        var meal = new ResidentAuthorityChange.Acquire(acquisition.target(), acquisition.operation(), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, order.ownerId(), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var mealLoan = new ResourceStockChange.Borrow(loan.target(), loan.operation(), client, new ResidentAuthorityState.Grant(meal, meal.successor()));
        var mealActuation = new ActorActuationId(actuation.body(), meal.successor());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockChange.Transfer(request.target(), request.operation(), mealLoan, mealActuation, order,
                new ActorItemTransferStep(new ActorHotObservation(mealActuation, 1), request.step().source(), 2, 3, 2)));
    }

}
