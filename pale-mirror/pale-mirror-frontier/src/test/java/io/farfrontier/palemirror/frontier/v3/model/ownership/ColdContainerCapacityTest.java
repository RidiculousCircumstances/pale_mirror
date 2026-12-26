package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A load offered to a store with room is asked about again at the hand-over. */
class ColdContainerCapacityTest {
    private static final WorldId WORLD = new WorldId("test:full-store");
    private static final SubjectId HOME = new SubjectId("test:home"), STORE = new SubjectId("test:store"), CARRIER = new SubjectId("test:carrier");
    private static final SubjectId LOAD = new SubjectId("test:load"), WHEAT = new SubjectId("test:wheat");

    @Test void aLoadIsRefusedOnceAnotherGoodTookTheLastSlot() {
        var custody = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                ResourceStockSource.fresh(custody, STORE), ContainerCompartmentLayout.stock(9), Set.of(0, 1, 2, 3, 4, 5, 6));
        assertTrue(capacity.accepts(stored(Map.of("minecraft:coal", 64)), order(64)));
        assertTrue(capacity.accepts(stored(Map.of("minecraft:coal", 64, "minecraft:wheat", 40)), order(24)));
        assertFalse(capacity.accepts(stored(Map.of("minecraft:coal", 64, "minecraft:wheat", 40)), order(25)));
        assertFalse(capacity.accepts(stored(Map.of("minecraft:coal", 64, "minecraft:raw_iron", 1)), order(1)));
    }

    private static FungibleResourceLedger stored(Map<String, Integer> goods) {
        var lots = new HashMap<SubjectId, ResourceLot>(); var held = new HashMap<SubjectId, Integer>();
        goods.forEach((kind, count) -> {
            var id = new SubjectId("test:lot-" + kind.substring(kind.indexOf(':') + 1));
            lots.put(id, new ResourceLot(id, HOME, kind, count, "test", List.of())); held.put(id, count);
        });
        var container = new ResourceCustody.Container(STORE);
        var account = new CustodyAccount(ContainerResourceAccounts.id(container), container, held, Map.of());
        return new FungibleResourceLedger(lots, Map.of(), Map.of(account.id(), account), Map.of());
    }
    private static ActorContainerItemOrder order(int count) {
        var target = new ResourceCustody.Container(STORE);
        return new ActorContainerItemOrder(new SubjectId("test:job"), CARRIER, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(LOAD, new ResourceCustody.Actor(CARRIER), ContainerResourceAccounts.id(target), target,
                        Optional.empty(), "minecraft:wheat", Map.of(WHEAT, count)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), SurfaceAnchor.at(0, 64, 0), new ActorItemSlot.Pocket(0), 1, 1);
    }
}
