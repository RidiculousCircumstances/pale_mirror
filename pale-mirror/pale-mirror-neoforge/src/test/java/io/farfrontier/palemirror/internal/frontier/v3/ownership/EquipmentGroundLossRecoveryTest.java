package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Causal loss/availability and recovery boundaries through compiled rules; not a native-removal claim. */
class EquipmentGroundLossRecoveryTest {
    private record Fixture(ExactEquipmentState initial,EquipmentGroundLoss.Prepared loss) { }
    private static Fixture fixture() {
        var world=new WorldId("test:exact-ground-loss");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:crossbow");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var item=new ExactItemStack(id,home,"minecraft:crossbow",1,new InventoryCustody.WorldCarrier(UUID.randomUUID()),new ItemCondition(465,7));
        var initial=ExactEquipmentState.fresh(owner,item,Map.of(security,Set.of(ActorActivityKind.GUARD)));
        var operation=new OwnerOperationId(EquipmentPlayerToss.publisher(owner),OwnerOperationId.Kind.EQUIPMENT_LOSS_PREPARE,1);
        return new Fixture(initial,new EquipmentGroundLoss.Prepared(owner,operation,0,item,operation,7,-100,-90,8,EquipmentGroundLoss.Removal.KILLED));
    }
    private static ExactEquipmentState persisted(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertEquals(event,decoded);assertTrue(rules.admits(state,decoded));
        var next=state.apply(decoded);assertSame(next,next.apply(decoded));
        var recovered=ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));assertEquals(next,recovered);return recovered;
    }
    private static EquipmentGroundPickup.Prepared pickup(ExactEquipmentState state,ExactItemStack source) {
        return new EquipmentGroundPickup.Prepared(state.owner(),new OwnerOperationId(EquipmentGroundPickup.publisher(state.owner()),
                OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),state.revision(),source,7,-100,-90,8,UUID.randomUUID(),9,EquipmentGroundPickup.Disposition.INVENTORY);
    }
    @Test void ambiguityCannotDestroyAnItemAndProvenRetirementCannotBecomeAUsableRecoveredStack() {
        var f=fixture();var initial=f.initial();var request=f.loss();var image=initial.item();
        var publisher=request.operation().producer();
        try(var rules=new ExactEquipmentRules(1)) {
            var state=persisted(rules,initial,request);
            var premature=pickup(state,image);assertFalse(rules.admits(state,premature));
            var waiting=state;assertThrows(IllegalArgumentException.class,()->waiting.apply(premature));
            var unknown=new EquipmentGroundLoss.Observed(request,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_OUTCOME,51),
                    ExactEquipmentChange.Outcome.AMBIGUOUS,UUID.randomUUID(),"a".repeat(64));
            state=persisted(rules,state,unknown);assertEquals(Optional.of(image),state.currentItem());assertFalse(state.retired());
            assertThrows(IllegalArgumentException.class,()->new EquipmentGroundLoss.Closed(unknown,
                    new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED,51)));
            var forged=new EquipmentGroundLoss.Observed(request,unknown.operation(),ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),unknown.nativeFingerprint());
            assertFalse(rules.admits(state,forged));var unresolved=state;assertThrows(IllegalArgumentException.class,()->unresolved.apply(forged));
            var applied=new EquipmentGroundLoss.Observed(request,unknown.operation(),ExactEquipmentChange.Outcome.APPLIED,unknown.nativeTicket(),unknown.nativeFingerprint());
            state=persisted(rules,state,applied);assertTrue(state.retired());assertTrue(state.currentItem().isEmpty());assertEquals(image,state.lastItem());
            assertThrows(IllegalStateException.class,state::item);
            var closure=new EquipmentGroundLoss.Closed(applied,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED,51));
            state=persisted(rules,state,closure);assertTrue(state.retired());assertSame(state,state.apply(request));
            var resurrect=pickup(state,image);assertFalse(resurrect.matches(state));assertFalse(rules.admits(state,resurrect));
            var retired=state;assertThrows(IllegalArgumentException.class,()->retired.apply(resurrect));
            var old=ExactEquipmentCodec.snapshot(state);old[0]=9;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
        }
    }
    @Test void positiveUnusedClosureKeepsTheExactSourceAndLateSuccessCannotRewriteIt() {
        var f=fixture();var publisher=f.loss().operation().producer();
        try(var rules=new ExactEquipmentRules(1)) {
            var state=persisted(rules,f.initial(),f.loss());
            var unused=new EquipmentGroundLoss.Observed(f.loss(),new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_OUTCOME,17),
                    ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"b".repeat(64));
            state=persisted(rules,state,unused);
            var closed=new EquipmentGroundLoss.Closed(unused,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED,17));
            state=persisted(rules,state,closed);assertFalse(state.retired());assertEquals(f.initial().currentItem(),state.currentItem());
            var late=new EquipmentGroundLoss.Observed(f.loss(),unused.operation(),ExactEquipmentChange.Outcome.APPLIED,unused.nativeTicket(),unused.nativeFingerprint());
            assertFalse(rules.admits(state,late));var restored=state;assertThrows(IllegalArgumentException.class,()->restored.apply(late));
            // Recovery between cancellation and rebinding must retain the original removal, excluding pickup.
            assertTrue(state.groundLoss().active());assertEquals(Optional.of(f.loss()),state.groundLoss().continuation());
            assertFalse(rules.admits(state,pickup(state,state.item())));
            var reboundOperation=new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_PREPARE,state.revision()+1);
            var forged=new EquipmentGroundLoss.Prepared(state.owner(),reboundOperation,state.revision(),state.item(),reboundOperation,
                    7,-99,-90,18,EquipmentGroundLoss.Removal.KILLED);
            assertFalse(rules.admits(state,forged));
            var rebound=new EquipmentGroundLoss.Prepared(state.owner(),reboundOperation,state.revision(),state.item(),f.loss().intention(),
                    7,-99,-90,18,EquipmentGroundLoss.Removal.KILLED);
            state=persisted(rules,state,rebound);assertEquals(rebound,state.groundLoss().pending().orElseThrow().request());
            assertFalse(rules.admits(state,late));
            var applied=new EquipmentGroundLoss.Observed(rebound,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_OUTCOME,18),
                    ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),"c".repeat(64));
            state=persisted(rules,state,applied);
            state=persisted(rules,state,new EquipmentGroundLoss.Closed(applied,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED,18)));
            assertTrue(state.retired());assertFalse(state.groundLoss().active());assertTrue(state.currentItem().isEmpty());
        }
    }
}
