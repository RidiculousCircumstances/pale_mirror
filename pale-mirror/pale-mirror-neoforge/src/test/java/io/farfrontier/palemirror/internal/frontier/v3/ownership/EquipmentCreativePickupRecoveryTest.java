package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentCreativePickupRecoveryTest {
    private static ExactEquipmentState persisted(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertEquals(event,decoded);
        assertTrue(rules.admits(state,decoded));var next=state.apply(decoded);assertSame(next,next.apply(decoded));
        return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));
    }
    private static EquipmentGroundPickup.Prepared request(ExactEquipmentState state,UUID player,EquipmentGroundPickup.Disposition disposition) {
        return new EquipmentGroundPickup.Prepared(state.owner(),new OwnerOperationId(EquipmentGroundPickup.publisher(state.owner()),
                OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),state.revision(),state.lastItem(),7,1,2,8,player,9,disposition);
    }
    @Test void onlyTheSameResolvedCreativeDiscardRetiresTheItemAndRecoveryCannotReturnItToAPlayer() {
        var world=new WorldId("test:creative-exact-pickup");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:sword");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var publisher=EquipmentGroundPickup.publisher(owner);
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var original=new ExactItemStack(id,home,"minecraft:iron_sword",1,new InventoryCustody.WorldCarrier(UUID.randomUUID()),new ItemCondition(250,19));
        var state=ExactEquipmentState.fresh(owner,original,Map.of(security,Set.of(ActorActivityKind.GUARD)));var player=UUID.randomUUID();
        try(var rules=new ExactEquipmentRules(1)) {
            var cancelled=request(state,player,EquipmentGroundPickup.Disposition.CREATIVE_DISCARD);
            assertTrue(cancelled.successor().isEmpty());state=persisted(rules,state,cancelled);
            var unused=new EquipmentGroundPickup.Observed(cancelled,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME,71),
                    ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"a".repeat(64));
            state=persisted(rules,state,unused);
            var oldClosure=new EquipmentGroundPickup.Closed(unused,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,71));
            state=persisted(rules,state,oldClosure);assertEquals(Optional.of(original),state.currentItem());
            var discard=request(state,player,EquipmentGroundPickup.Disposition.CREATIVE_DISCARD);
            var redirected=request(state,player,EquipmentGroundPickup.Disposition.INVENTORY);
            assertEquals(new InventoryCustody.Player(player),redirected.successor().orElseThrow().custody());
            state=persisted(rules,state,discard);
            var ambiguous=new EquipmentGroundPickup.Observed(discard,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME,75),
                    ExactEquipmentChange.Outcome.AMBIGUOUS,UUID.randomUUID(),"b".repeat(64));
            state=persisted(rules,state,ambiguous);assertEquals(Optional.of(original),state.currentItem());
            assertThrows(IllegalArgumentException.class,()->new EquipmentGroundPickup.Closed(ambiguous,
                    new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,75)));
            var stolen=new EquipmentGroundPickup.Observed(redirected,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,ambiguous.nativeTicket(),ambiguous.nativeFingerprint());
            assertFalse(rules.admits(state,stolen));var unresolved=state;assertThrows(IllegalArgumentException.class,()->unresolved.apply(stolen));
            var applied=new EquipmentGroundPickup.Observed(discard,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,ambiguous.nativeTicket(),ambiguous.nativeFingerprint());
            state=persisted(rules,state,applied);assertTrue(state.retired());assertTrue(state.currentItem().isEmpty());assertEquals(original,state.lastItem());
            var retired=state;assertThrows(IllegalStateException.class,retired::item);
            var closed=new EquipmentGroundPickup.Closed(applied,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,75));
            state=persisted(rules,state,closed);assertTrue(state.retired());assertTrue(state.currentItem().isEmpty());
            assertTrue(state.groundPickup().pending().isEmpty());assertEquals(original,state.lastItem());
            var finished=state;assertFalse(rules.admits(state,cancelled));assertFalse(rules.admits(state,oldClosure));
            assertThrows(IllegalArgumentException.class,()->finished.apply(oldClosure));
            var retry=request(state,player,EquipmentGroundPickup.Disposition.INVENTORY);
            assertFalse(rules.admits(state,retry));assertThrows(IllegalArgumentException.class,()->finished.apply(retry));
            var old=ExactEquipmentCodec.snapshot(state);old[0]=11;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
            var malformed=ExactEquipmentCodec.event(discard);malformed[malformed.length-1]=127;
            assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.event(malformed));
        }
    }
}
