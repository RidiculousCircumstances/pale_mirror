package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Account-wide corpse consequence, not a claim of native horse loot execution. */
class AttachedCargoFatalityTest {
    private static final WorldId WORLD = new WorldId("test:attached-fatality");
    private static final SubjectId HOME = new SubjectId("test:home"), PACK = new SubjectId("test:pack"), CHEST = new SubjectId("test:chest"), ACCOUNT = new SubjectId("test:carried");
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId PHYSICAL = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
    private static final TransportAsset ASSET = new TransportAsset(PACK, HOME, TransportAsset.Kind.CHEST_DONKEY, CHEST, 15, SurfaceAnchor.at(0, 64, 0), Optional.empty());
    private static final ActorBodyDied DEATH = new ActorBodyDied(new ActorBodyId(PACK, 3), new BodyPosition(0, 65, 0), FixedScalar.whole(20), Optional.empty(), Optional.empty(), "ordinary damage");
    private static ResourceStockState stock() {
        var wheat = new ResourceLot(new SubjectId("test:wheat"), HOME, "minecraft:wheat", 80, "harvest", List.of());
        var bread = new ResourceLot(new SubjectId("test:bread"), HOME, "minecraft:bread", 2, "provisions", List.of());
        var account = new CustodyAccount(ACCOUNT, new ResourceCustody.Container(CHEST), Map.of(wheat.id(), 80, bread.id(), 2), Map.of());
        var bindings = List.of(binding(0, wheat, 64), binding(1, wheat, 16), binding(2, bread, 2));
        var ledger = new FungibleResourceLedger(Map.of(wheat.id(), wheat, bread.id(), bread), Map.of(), Map.of(ACCOUNT, account),
                bindings.stream().collect(java.util.stream.Collectors.toMap(PhysicalStackBinding::id, value -> value)));
        var transport = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.TRANSPORT, HOME);
        return ResourceStockState.fresh(STOCK, ledger, Map.of(transport, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of()), Map.of(CHEST, ASSET));
    }
    private static PhysicalStackBinding binding(int slot, ResourceLot lot, int quantity) {
        return new PhysicalStackBinding(new SubjectId("test:binding-" + slot), ACCOUNT, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(CHEST, slot)),
                3, lot.itemKind(), Map.of(lot.id(), quantity), Map.of());
    }
    private static ResourceStockNativeEffect.AttachedCorpseDrop drop(ResourceStockState state) {
        var bindings = state.resources().bindingsAtAccount(ACCOUNT);
        return new ResourceStockNativeEffect.AttachedCorpseDrop(state.resources().accounts().get(ACCOUNT), bindings, ASSET, DEATH, UUID.randomUUID(), 4, 5,
                bindings.stream().map(binding -> new ResourceStockNativeEffect.DropPortion(((PhysicalStackAddress.ContainerSlot) binding.address()).slot().slot(), binding.quantity(), UUID.randomUUID(), 6,
                        new BlockPosition(0, 65, 0))).toList());
    }
    private static ResourceStockState persist(ResourceStockState state, ResourceStockChange event) {
        var decoded = ResourceStockCodec.event(ResourceStockCodec.event(event)); assertEquals(event, decoded);
        var next = state.apply(decoded); var restored = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(next)); assertEquals(next, restored); return restored;
    }
    @Test void mixedMultislotCargoLeavesOnceAfterRetainedFatalityAndRestart() {
        var state = stock(); var effect = drop(state); var intention = UUID.randomUUID();
        var prepared = state.prepareNative(intention, effect, "a".repeat(64), 0);
        state = persist(state, prepared);
        assertEquals(prepared, state.prepareNative(intention, effect, "a".repeat(64), 0));
        assertEquals(82, state.resources().accounts().get(ACCOUNT).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        var observed = new ResourceStockNativeChange.Observed(prepared, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, 1),
                ResourceStockChange.Outcome.APPLIED, UUID.randomUUID(), "a".repeat(64));
        state = persist(state, observed); assertSame(state, state.apply(observed));
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, 1));
        state = persist(state, closed); assertSame(state, state.apply(closed));
        assertFalse(state.resources().accounts().containsKey(ACCOUNT));
        assertEquals(3, state.resources().accounts().size());
        assertEquals(82, state.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum());
        assertEquals(Set.of(64, 16, 2), state.resources().bindings().values().stream().map(PhysicalStackBinding::quantity).collect(java.util.stream.Collectors.toSet()));
        assertTrue(state.resources().accounts().values().stream().allMatch(account -> account.custody() instanceof ResourceCustody.Ground));
        var acknowledged = new ResourceStockNativeChange.Acknowledged(closed, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED, 1));
        state = persist(state, acknowledged); var retired = state;
        assertThrows(IllegalArgumentException.class, () -> retired.apply(prepared));
    }
    @Test void undeclaredCarrierOrOmittedSlotCannotSpendTheAccount() {
        var state = stock(); var effect = drop(state);
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockNativeEffect.AttachedCorpseDrop(effect.expected(), effect.bindings().subList(0, 2), ASSET, DEATH,
                effect.fatalityTicket(), effect.fatalitySequence(), effect.sourceIncarnation(), effect.portions().subList(0, 2)));
        var foreign = new TransportAsset(new SubjectId("test:foreign"), HOME, ASSET.kind(), CHEST, 15, ASSET.homeStation(), Optional.empty());
        var foreignDeath = new ActorBodyDied(new ActorBodyId(foreign.actorId(), 3), DEATH.expectedBody(), DEATH.expectedHealth(), Optional.empty(), Optional.empty(), "ordinary damage");
        var forged = new ResourceStockNativeEffect.AttachedCorpseDrop(effect.expected(), effect.bindings(), foreign, foreignDeath, effect.fatalityTicket(), effect.fatalitySequence(), effect.sourceIncarnation(), effect.portions());
        var request = state.prepareNative(UUID.randomUUID(), forged, "a".repeat(64), 0);
        assertThrows(IllegalArgumentException.class, () -> state.apply(request));
        assertEquals(82, state.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum()); assertEquals(0, state.nativeEffects().admitted());
    }
}
