package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Canonical/drop recovery fences through real compiled rules; no claim about a native spawn. */
class EquipmentPlayerTossRecoveryTest {
    private static ExactEquipmentState persisted(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange change) {
        var event=ExactEquipmentCodec.event(ExactEquipmentCodec.event(change));assertEquals(change,event);
        assertTrue(rules.admits(state,event));var next=state.apply(event);assertSame(next,next.apply(event));
        var recovered=ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));assertEquals(next,recovered);return recovered;
    }
    @Test void refusalKeepsPlayerCustodyAndUnclosedOrAmbiguousDropCannotAuthorizePickup() {
        var world=new WorldId("test:exact-player-toss");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:crossbow");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var publisher=EquipmentPlayerToss.publisher(owner);
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);var player=UUID.randomUUID();
        var item=new ExactItemStack(id,home,"minecraft:crossbow",1,new InventoryCustody.Player(player),new ItemCondition(465,5));
        var state=ExactEquipmentState.fresh(owner,item,Map.of(security,Set.of(ActorActivityKind.GUARD)));
        try(var rules=new ExactEquipmentRules(1)) {
            var first=new EquipmentPlayerToss.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_PREPARE,1),
                    0,item,player,9,new EquipmentPlayerToss.SelectedSlot(2),UUID.randomUUID(),7,1,2,8);
            state=persisted(rules,state,first);
            var competing=new EquipmentPlayerToss.Prepared(owner,first.operation(),0,item,player,9,new EquipmentPlayerToss.SelectedSlot(2),UUID.randomUUID(),7,1,2,8);
            assertFalse(rules.admits(state,competing));var pending=state;assertThrows(IllegalArgumentException.class,()->pending.apply(competing));
            var unused=new EquipmentPlayerToss.Observed(first,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_OUTCOME,71),
                    ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"a".repeat(64));
            state=persisted(rules,state,unused);assertEquals(item,state.item());
            var closed=new EquipmentPlayerToss.Closed(unused,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_CLOSED,71));
            state=persisted(rules,state,closed);assertEquals(item,state.item());
            var next=new EquipmentPlayerToss.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_PREPARE,state.revision()+1),
                    state.revision(),item,player,9,new EquipmentPlayerToss.SelectedSlot(2),UUID.randomUUID(),7,1,2,8);
            state=persisted(rules,state,next);assertSame(state,state.apply(closed));
            var ambiguous=new EquipmentPlayerToss.Observed(next,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_OUTCOME,75),
                    ExactEquipmentChange.Outcome.AMBIGUOUS,UUID.randomUUID(),"b".repeat(64));
            state=persisted(rules,state,ambiguous);assertEquals(item,state.item());
            assertThrows(IllegalArgumentException.class,()->new EquipmentPlayerToss.Closed(ambiguous,
                    new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_CLOSED,75)));
            var forged=new EquipmentPlayerToss.Observed(next,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),"b".repeat(64));
            assertFalse(rules.admits(state,forged));var unresolved=state;assertThrows(IllegalArgumentException.class,()->unresolved.apply(forged));
            var applied=new EquipmentPlayerToss.Observed(next,ambiguous.operation(),ExactEquipmentChange.Outcome.APPLIED,
                    ambiguous.nativeTicket(),ambiguous.nativeFingerprint());
            state=persisted(rules,state,applied);assertEquals(next.successor(),state.item());
            var earlyPickup=new EquipmentGroundPickup.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),
                    state.revision(),state.item(),7,1,2,8,player,9,EquipmentGroundPickup.Disposition.INVENTORY);
            assertFalse(rules.admits(state,earlyPickup));var unclosed=state;assertThrows(IllegalArgumentException.class,()->unclosed.apply(earlyPickup));
            var terminal=new EquipmentPlayerToss.Closed(applied,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_CLOSED,75));
            state=persisted(rules,state,terminal);
            var pickup=new EquipmentGroundPickup.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),
                    state.revision(),state.item(),7,1,2,8,player,9,EquipmentGroundPickup.Disposition.INVENTORY);
            state=persisted(rules,state,pickup);assertSame(state,state.apply(terminal));assertEquals(item.condition(),state.item().condition());
            assertEquals(item.economicOwnerId(),state.item().economicOwnerId());assertEquals(1,state.item().count());
            var old=ExactEquipmentCodec.snapshot(state);old[0]=9;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
            assertThrows(IllegalArgumentException.class,()->new EquipmentPlayerToss.Prepared(owner,first.operation(),0,item,UUID.randomUUID(),9,new EquipmentPlayerToss.SelectedSlot(2),first.carrier(),7,1,2,8));
        }
    }
    @Test void pendingMenuSourceRetainsLifetimeSlotAndClickAcrossRecoveryWithoutSubstitution() {
        var world=new WorldId("test:exact-menu-source");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:sword");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var publisher=EquipmentPlayerToss.publisher(owner);
        var player=UUID.randomUUID();var carrier=UUID.randomUUID();
        var item=new ExactItemStack(id,home,"minecraft:iron_sword",1,new InventoryCustody.Player(player),new ItemCondition(250,7));
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var initial=ExactEquipmentState.fresh(owner,item,Map.of(security,Set.of(ActorActivityKind.GUARD)));
        var slot=new EquipmentPlayerToss.MenuSlot(0,17,12,3,EquipmentPlayerToss.Button.SECONDARY);
        List<EquipmentPlayerToss.Source> sources=new ArrayList<>();sources.add(slot);
        for(var action:EquipmentPlayerToss.CursorAction.values())for(var button:EquipmentPlayerToss.Button.values())
            sources.add(new EquipmentPlayerToss.MenuCursor(0,17,action,button));
        try(var rules=new ExactEquipmentRules(1)) {
            for(var source:sources) {
                var request=new EquipmentPlayerToss.Prepared(owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_PREPARE,1),
                        0,item,player,9,source,carrier,7,1,2,8);
                var recovered=persisted(rules,initial,request);
                assertEquals(source,recovered.playerToss().pending().orElseThrow().request().source());
                var anotherMenu=new EquipmentPlayerToss.Prepared(owner,request.operation(),0,item,player,9,
                        new EquipmentPlayerToss.MenuSlot(0,18,12,3,EquipmentPlayerToss.Button.SECONDARY),carrier,7,1,2,8);
                assertFalse(rules.admits(recovered,anotherMenu));
                assertThrows(IllegalArgumentException.class,()->recovered.apply(anotherMenu));
            }
        }
        assertThrows(IllegalArgumentException.class,()->new EquipmentPlayerToss.MenuSlot(0,0,12,3,EquipmentPlayerToss.Button.PRIMARY));
        assertThrows(IllegalArgumentException.class,()->new EquipmentPlayerToss.MenuCursor(0,0,EquipmentPlayerToss.CursorAction.PICKUP,EquipmentPlayerToss.Button.PRIMARY));
    }
}
