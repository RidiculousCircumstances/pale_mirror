package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttachedStockRecoveryTest {
    private static final WorldId WORLD = new WorldId("test:attached");
    private static final SubjectId PACK = new SubjectId("test:pack"), HOME = new SubjectId("test:home"), CHEST = new SubjectId("test:chest");
    private static ActorBodyOwnerState body(long epoch) {
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PACK);
        var state = new ActorBodyOwnerState(new ActorBodyState(owner,
                ActorLocation.standingOn(SurfaceAnchor.at(0, 64, 0), ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY),
                new FencedRecoveryState(Map.of(), Map.of(), epoch - 1)), Optional.empty());
        var bounds = new WorldBounds(-10, -10, 20, 20); var id = new ActorBodyId(PACK, epoch);
        state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Prepared(id)), bounds);
        var at = state.body().location();
        return state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyPresent(id, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
    }
    @Test void mixedMultistackCargoSurvivesNewBodyBindingAndRejectsOlderOrForeignCompartment() {
        var wheat = new ResourceLot(new SubjectId("test:wheat"), HOME, "minecraft:wheat", 80, "field", List.of());
        var bread = new ResourceLot(new SubjectId("test:bread"), HOME, "minecraft:bread", 2, "provisions", List.of());
        var account = new CustodyAccount(new SubjectId("test:carried"), new ResourceCustody.Container(CHEST), Map.of(wheat.id(), 80, bread.id(), 2), Map.of());
        var a = binding(account.id(), 0, wheat, 64); var b = binding(account.id(), 1, wheat, 16); var c = binding(account.id(), 2, bread, 2);
        var ledger = new FungibleResourceLedger(Map.of(wheat.id(), wheat, bread.id(), bread), Map.of(), Map.of(account.id(), account), Map.of(a.id(), a, b.id(), b, c.id(), c));
        var source = new ResourceStockLayout.Attached(new ResourceStockLayout.Actor(new ActorBodyId(PACK, 2), body(2)), new ResourceCustody.Container(CHEST), 15);
        var observed = List.of(observation(0, wheat, 64), observation(1, wheat, 16), observation(2, bread, 2));
        var layout = new ResourceStockLayout(account, List.of(a, b, c), source, observed);
        var stock = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var event = new ResourceStockChange.LayoutObserved(stock, new OwnerOperationId(stock, OwnerOperationId.Kind.RESOURCE_LAYOUT_OBSERVED, 1), layout);
        var restored = (ResourceStockChange.LayoutObserved) ResourceStockCodec.event(ResourceStockCodec.event(event));
        var asset = new TransportAsset(PACK, HOME, TransportAsset.Kind.CHEST_DONKEY, CHEST, 15, SurfaceAnchor.at(0, 64, 0), Optional.empty());
        var transport = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.TRANSPORT, HOME);
        var before = ResourceStockState.fresh(stock, ledger, Map.of(transport, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of()), Map.of(CHEST, asset));
        var after = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(before.apply(restored))).resources();
        assertEquals(ledger.lots(), after.lots()); assertEquals(ledger.accounts(), after.accounts());
        assertEquals(Set.of(2L), after.bindingsAtAccount(account.id()).stream().map(PhysicalStackBinding::authorityEpoch).collect(java.util.stream.Collectors.toSet()));
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout(account, after.bindingsAtAccount(account.id()),
                new ResourceStockLayout.Attached(new ResourceStockLayout.Actor(new ActorBodyId(PACK, 1), body(1)), new ResourceCustody.Container(CHEST), 15), observed).apply(after));
        var declarations = new ResourceStockGenesis(HOME, new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()), List.of(), Map.of(PACK, asset));
        assertTrue(declarations.admits(layout, WORLD));
        var impostor = new ResourceStockLayout.Attached(source.carrier(), new ResourceCustody.Container(new SubjectId("test:foreign")), 15);
        var foreignAccount = new CustodyAccount(account.id(), impostor.custody(), account.lotQuantities(), Map.of());
        var foreignObserved = List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(new SubjectId("test:foreign"), 0)), "minecraft:wheat", 64));
        assertFalse(declarations.admits(new ResourceStockLayout(foreignAccount, List.of(), impostor, foreignObserved), WORLD));
    }
    private static PhysicalStackBinding binding(SubjectId account, int slot, ResourceLot lot, int quantity) {
        return new PhysicalStackBinding(new SubjectId("test:binding-" + slot), account, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(CHEST, slot)),
                1, lot.itemKind(), Map.of(lot.id(), quantity), Map.of());
    }
    private static FungiblePhysicalObservation.Stack observation(int slot, ResourceLot lot, int quantity) {
        return new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(CHEST, slot)), lot.itemKind(), quantity);
    }
}
