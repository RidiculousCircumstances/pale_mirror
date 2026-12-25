package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceStockOperatorWithdrawalTest {
    private static final SubjectId HOME=new SubjectId("settlement:withdrawal"),BOX=new SubjectId("container:food"),LOT=new SubjectId("lot:bread"),ACCOUNT=new SubjectId("custody:food");
    private static final CanonicalOwnerId OWNER=new CanonicalOwnerId(new WorldId("test:withdrawal"),CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);
    private static ResourceStockState fresh() {
        var account=new CustodyAccount(ACCOUNT,new ResourceCustody.Container(BOX),Map.of(LOT,64),Map.of());
        return ResourceStockState.fresh(OWNER,new FungibleResourceLedger(Map.of(LOT,new ResourceLot(LOT,HOME,FoodCatalog.BREAD,64,"starting stock",List.of())),
                Map.of(),Map.of(ACCOUNT,account),Map.of()),Map.of(new CanonicalOwnerId(OWNER.world(),CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY,HOME),
                    Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL)),ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(OWNER,BOX))));
    }
    private static ResourceStockOperatorWithdrawal withdrawal(ResourceStockState state,int quantity) {
        return new ResourceStockOperatorWithdrawal(OWNER,new OwnerOperationId(OWNER,OwnerOperationId.Kind.RESOURCE_CONSUME,state.revision()+1),
                state.revision(),state.sources().containers().get(BOX),state.resources().accounts().get(ACCOUNT),Map.of(LOT,quantity));
    }
    @Test void completeWithdrawalSurvivesSnapshotAndStaleRepeatCannotDestroyAgain() {
        var state=fresh();var event=ResourceStockOperatorWithdrawal.prepare(state,BOX,FoodCatalog.BREAD,64).orElseThrow();
        var decoded=ResourceStockCodec.event(ResourceStockCodec.event(event));assertEquals(event,decoded);
        var result=ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state.apply(decoded)));
        assertEquals(0,result.resources().totalQuantity(HOME,FoodCatalog.BREAD));
        assertFalse(result.resources().accounts().containsKey(ACCOUNT));assertEquals(state.sources(),result.sources());
        assertThrows(IllegalArgumentException.class,()->result.apply(decoded));
        assertEquals(64,state.resources().totalQuantity(HOME,FoodCatalog.BREAD));
    }
    @Test void partialWithdrawalKeepsRemainderAndLoadingRejectsOldPreparation() {
        var state=fresh();var event=withdrawal(state,63);var result=state.apply(event);
        assertEquals(1,result.resources().totalQuantity(HOME,FoodCatalog.BREAD));
        var physical=new CanonicalOwnerId(OWNER.world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,HOME);
        var loading=state.apply(new ResourceStockSourceChange.BeginLoad(state.sources().containers().get(BOX),
                new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD,1),ContainerExactImage.empty(OWNER,BOX)));
        assertFalse(event.current(loading));assertThrows(IllegalArgumentException.class,()->loading.apply(event));
        assertThrows(IllegalArgumentException.class,()->withdrawal(loading,1));
        assertTrue(ResourceStockOperatorWithdrawal.prepare(loading,BOX,FoodCatalog.BREAD,1).isEmpty());
        assertEquals(64,loading.resources().totalQuantity(HOME,FoodCatalog.BREAD));
        assertThrows(IllegalArgumentException.class,()->withdrawal(state,65));
    }
}
