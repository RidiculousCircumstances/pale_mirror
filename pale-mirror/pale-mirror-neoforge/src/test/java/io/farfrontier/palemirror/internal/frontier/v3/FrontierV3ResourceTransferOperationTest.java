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
        var f = fixture(); var image = FrontierV3ResourceTransferOperation.images(f.request(), f.before());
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
    @Test void reconstructionRejectsMissingForeignOrDifferentEpochPreimages() {
        var f = fixture();
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(f.before().getLast())));
        var old = f.before().getFirst();
        var wrong = new PhysicalStackBinding(old.id(), old.accountId(), old.address(), 3, old.itemKind(), old.lotQuantities(), Map.of());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(wrong, f.before().getLast())));
        var foreign = new PhysicalStackBinding(old.id(), new SubjectId("account:foreign"), old.address(), 2, old.itemKind(), old.lotQuantities(), Map.of());
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ResourceTransferOperation.images(f.request(), List.of(foreign, f.before().getLast())));
    }
}
