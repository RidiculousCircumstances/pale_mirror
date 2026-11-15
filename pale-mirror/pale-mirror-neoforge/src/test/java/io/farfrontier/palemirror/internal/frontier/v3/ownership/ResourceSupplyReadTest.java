package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceSupplyReadTest {
    private static final SubjectId HOME=new SubjectId("settlement:supply-read"),LOT=new SubjectId("lot:supply-read"),
            STORE=new SubjectId("account:store-read"),POCKET=new SubjectId("account:pocket-read"),ACTOR=new SubjectId("resident:supply-read");
    private static ResourceStockState stock(int stored,int carried) {
        var source=new CustodyAccount(STORE,new ResourceCustody.Container(new SubjectId("container:supply-read")),Map.of(LOT,stored),Map.of());
        var pocket=new CustodyAccount(POCKET,new ResourceCustody.Actor(ACTOR),Map.of(LOT,carried),Map.of(),Optional.of(new ActorItemSlot.Pocket(7)));
        var world=new WorldId("test:supply-read");var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);
        return io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(owner,new FungibleResourceLedger(Map.of(LOT,new ResourceLot(LOT,HOME,"minecraft:arrow",stored+carried,"earned",List.of())),
                Map.of(),Map.of(STORE,source,POCKET,pocket),Map.of()),
                Map.of(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME),Set.of(ActorActivityKind.GUARD)));
    }
    private static PersistentResourceStock.SupplyView read(ResourceStockState state,Set<SubjectId> busy) {
        return PersistentResourceStock.supply(state,List.copyOf(state.resources().accounts().values()),Map.of(),busy,null);
    }
    @Test void anotherActorsConsumptionDoesNotRestartSourcePreparationButSourceLossAndReservationsDo() {
        var before=read(stock(5,3),Set.of());var spentElsewhere=read(stock(5,2),Set.of(POCKET));
        assertEquals(before,spentElsewhere,"global lot count and another body's pending effect are outside source dependencies");
        assertNotEquals(before,read(stock(4,3),Set.of()),"an actual source quantity change must invalidate its prepared load");
        assertNotEquals(before,read(stock(5,3),Set.of(STORE)),"a competing transfer must block only its exact source account");
    }
}
