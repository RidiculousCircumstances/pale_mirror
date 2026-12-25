package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContainerExactImageRecoveryTest {
    private final WorldId world = new WorldId("test:exact-source-image");
    private final SubjectId home = new SubjectId("settlement:one"), container = new SubjectId("container:tools"), tool = new SubjectId("item:hoe");
    private final CanonicalOwnerId stock = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
    private ContainerExactImage image() {
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, tool);
        var item = new ExactItemStack(tool, home, "minecraft:stone_hoe", 1, new InventoryCustody.ContainerSlot(container, 2), new ItemCondition(131, 4));
        return new ContainerExactImage(stock, container, Map.of(2, new ContainerExactImage.Entry(owner, item)));
    }
    @Test void savedExactPredecessorSurvivesOwnerRecoveryAndSourceFreezeWithoutBecomingStock() {
        var source = new ResourceStockSource(stock, container, 0, ResourceStockSource.Phase.HOT, List.of(), ContainerExactImage.empty(stock, container), Optional.empty(), 0, Optional.empty());
        var controller = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var state = ResourceStockState.fresh(stock, FungibleResourceLedger.empty(), Map.of(controller, Set.of(ActorActivityKind.GUARD)), ResourceStockSources.fresh(List.of(source)));
        var publisher = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home);
        var detach = new ResourceStockSourceChange.Detached(source, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_DETACHED, 1), List.of(), image());
        state = state.apply(ResourceStockCodec.event(ResourceStockCodec.event(detach)));
        state = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state));
        var saved = state.sources().containers().get(container);
        assertEquals(image(), saved.savedExactImage()); assertTrue(saved.permitsCold());
        assertTrue(state.resources().accounts().isEmpty()); assertTrue(state.resources().lots().isEmpty(), "a native tool image cannot mint fungible stock");
        var begin = new ResourceStockSourceChange.BeginLoad(saved, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 2), ContainerExactImage.empty(stock, container));
        state = state.apply(ResourceStockCodec.event(ResourceStockCodec.event(begin)));
        state = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state));
        var frozen = state.sources().containers().get(container);
        assertEquals(image(), frozen.savedExactImage(), "a later empty current view must not erase the positively saved old tool");
        assertFalse(frozen.permitsCold());
        state = state.apply(new ResourceStockSourceChange.Loaded(frozen, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, 2), List.of()));
        assertTrue(state.sources().hot(container)); assertTrue(state.sources().containers().get(container).savedExactImage().slots().isEmpty());
        byte[] old = ResourceStockCodec.snapshot(state); old[0] = 13;
        assertThrows(IllegalArgumentException.class, () -> ResourceStockCodec.snapshot(old));
    }
    @Test void foreignOrOverlappingNativeSlotDeclarationsCannotBecomeSavedEvidence() {
        var value = image().slots().get(2); var foreign = new SubjectId("container:other");
        assertThrows(IllegalArgumentException.class, () -> new ContainerExactImage(stock, foreign, image().slots()));
        assertThrows(IllegalArgumentException.class, () -> new ContainerExactImage(stock, container, Map.of(3, value)));
        assertThrows(IllegalArgumentException.class, () -> new ContainerExactImage.Entry(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, tool), value.item()));
        var wrongWorld = new CanonicalOwnerId(new WorldId("test:other-world"), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool);
        assertThrows(IllegalArgumentException.class, () -> new ContainerExactImage(stock, container, Map.of(2, new ContainerExactImage.Entry(wrongWorld, value.item()))));
        var binding = new PhysicalStackBinding(new SubjectId("binding:plain"), new SubjectId("account:plain"),
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, 2)), 1, "minecraft:wheat", Map.of(new SubjectId("lot:plain"), 1), Map.of());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockSource(stock, container, 1, ResourceStockSource.Phase.DETACHED,
                List.of(binding), image(), Optional.empty(), 0, Optional.empty()), "one physical slot cannot witness both grain and an individual tool");
    }
}
