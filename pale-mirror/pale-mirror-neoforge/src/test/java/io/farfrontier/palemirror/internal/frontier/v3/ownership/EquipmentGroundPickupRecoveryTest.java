package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual compiled rules and persisted sequences; no assertion of a native pickup from matching counts. */
class EquipmentGroundPickupRecoveryTest {
    private static ExactEquipmentState persisted(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertEquals(event,decoded);
        assertTrue(rules.admits(state,decoded));var next=state.apply(decoded);
        assertSame(next,next.apply(decoded));
        var recovered=ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));assertEquals(next,recovered);return recovered;
    }
    @Test void cancellationCannotBecomeAPickupAndAmbiguityCannotSpendOrStealTheSuccessor() {
        var world=new WorldId("test:exact-ground-pickup");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:crossbow");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var publisher=EquipmentGroundPickup.publisher(owner);
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var item=new ExactItemStack(id,home,"minecraft:crossbow",1,new InventoryCustody.WorldCarrier(UUID.randomUUID()),new ItemCondition(465,5));
        var state=ExactEquipmentState.fresh(owner,item,Map.of(security,Set.of(ActorActivityKind.GUARD)));
        var player=UUID.randomUUID();
        try(var rules=new ExactEquipmentRules(1)) {
            var first=new EquipmentGroundPickup.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,1),
                    0,item,7,1,2,8,player,9,EquipmentGroundPickup.Disposition.INVENTORY);
            state=persisted(rules,state,first);
            var competing=new EquipmentGroundPickup.Prepared(owner,first.operation(),0,item,7,1,2,8,UUID.randomUUID(),9,EquipmentGroundPickup.Disposition.INVENTORY);
            assertFalse(rules.admits(state,competing));var pending=state;assertThrows(IllegalArgumentException.class,()->pending.apply(competing));
            var unused=new EquipmentGroundPickup.Observed(first,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME,71),
                    ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"a".repeat(64));
            state=persisted(rules,state,unused);assertEquals(item,state.item());
            var closed=new EquipmentGroundPickup.Closed(unused,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,71));
            state=persisted(rules,state,closed);assertEquals(item,state.item());
            var second=new EquipmentGroundPickup.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),
                    state.revision(),item,7,1,2,8,player,9,EquipmentGroundPickup.Disposition.INVENTORY);
            state=persisted(rules,state,second);assertSame(state,state.apply(closed));
            var ambiguous=new EquipmentGroundPickup.Observed(second,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME,75),
                    ExactEquipmentChange.Outcome.AMBIGUOUS,UUID.randomUUID(),"b".repeat(64));
            state=persisted(rules,state,ambiguous);assertEquals(item,state.item());
            assertThrows(IllegalArgumentException.class,()->new EquipmentGroundPickup.Closed(ambiguous,
                    new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,75)));
            var replaced=new EquipmentGroundPickup.Observed(second,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),"b".repeat(64));
            assertFalse(rules.admits(state,replaced));var unresolved=state;assertThrows(IllegalArgumentException.class,()->unresolved.apply(replaced));
            var applied=new EquipmentGroundPickup.Observed(second,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,ambiguous.nativeTicket(),ambiguous.nativeFingerprint());
            state=persisted(rules,state,applied);assertEquals(new InventoryCustody.Player(player),state.item().custody());assertEquals(item.condition(),state.item().condition());
            var terminal=new EquipmentGroundPickup.Closed(applied,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,75));
            state=persisted(rules,state,terminal);assertTrue(state.groundPickup().pending().isEmpty());
            var finished=state;assertThrows(IllegalArgumentException.class,()->finished.apply(unused));assertFalse(rules.admits(state,first));
            var old=ExactEquipmentCodec.snapshot(state);old[0]=6;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
            assertThrows(IllegalArgumentException.class,()->new EquipmentGroundPickup.Prepared(owner,
                    new OwnerOperationId(security,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,4),3,item,7,1,2,8,player,9,EquipmentGroundPickup.Disposition.INVENTORY));
        }
    }
}
