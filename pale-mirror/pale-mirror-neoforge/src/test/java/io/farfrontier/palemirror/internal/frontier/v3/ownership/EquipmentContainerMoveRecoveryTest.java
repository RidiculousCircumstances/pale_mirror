package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Compiled rule/event/snapshot boundary for cancelled and ambiguous menu operations, not native I/O evidence. */
class EquipmentContainerMoveRecoveryTest {
    private static ExactEquipmentState persisted(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertEquals(event,decoded);assertTrue(rules.admits(state,decoded));
        var next=state.apply(decoded);assertSame(next,next.apply(decoded));
        var recovered=ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));assertEquals(next,recovered);return recovered;
    }
    private static EquipmentContainerMove.Prepared request(ExactEquipmentState state,EquipmentContainerMove.Storage storage,
            UUID player,EquipmentContainerMove.Direction direction,long menuIncarnation,int containerSlot) {
        return new EquipmentContainerMove.Prepared(state.owner(),new OwnerOperationId(EquipmentGroundPickup.publisher(state.owner()),
                OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE,state.revision()+1),state.revision(),state.item(),direction,storage,13,player,12,
                1,menuIncarnation,new EquipmentContainerMove.PlayerSlot(62,8),new EquipmentContainerMove.ContainerSlot(containerSlot,containerSlot),0);
    }
    private static EquipmentContainerMove.Observed observed(EquipmentContainerMove.Prepared request,long sequence,ExactEquipmentChange.Outcome outcome,UUID ticket,String hash) {
        return new EquipmentContainerMove.Observed(request,new OwnerOperationId(EquipmentGroundPickup.publisher(request.target()),
                OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_OUTCOME,sequence),outcome,ticket,hash);
    }
    private static EquipmentContainerMove.Closed closed(EquipmentContainerMove.Observed observed) {
        return new EquipmentContainerMove.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED,observed.operation().sequence()));
    }
    @Test void recoveredCancellationAndReusedMenuIdCannotAuthorizeAnotherNativeEffectOrLoseTheExactSuccessor() {
        var world=new WorldId("test:exact-menu-move");var home=new SubjectId("settlement:owner");var id=new SubjectId("item:sword");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var containerId=new SubjectId("container:warehouse");
        var station=SurfaceAnchor.at(0,63,0);var endpoint=new ShipmentEndpoint.Storage(home,containerId,station,Optional.empty(),station);
        var container=ContainerRecord.storage(containerId,home,27,StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
        var storage=new EquipmentContainerMove.Storage(container,new ContainerSurface(containerId,new BlockPosition(1,64,0),ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId),containerId,ReferenceContainerCustody.PROVIDER_ID,1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null),
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
        var item=new ExactItemStack(id,home,"minecraft:iron_sword",1,new InventoryCustody.ContainerSlot(containerId,0),new ItemCondition(250,17));
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var state=ExactEquipmentState.fresh(owner,item,Map.of(security,Set.of(ActorActivityKind.GUARD)));var player=UUID.randomUUID();
        try(var rules=new ExactEquipmentRules(1)) {
            var first=request(state,storage,player,EquipmentContainerMove.Direction.TAKE,11,0);state=persisted(rules,state,first);
            var otherPlayer=new EquipmentContainerMove.Prepared(owner,first.operation(),0,item,first.direction(),storage,13,UUID.randomUUID(),12,
                    1,11,first.playerSlot(),first.containerSlot(),0);
            assertFalse(rules.admits(state,otherPlayer));var pending=state;assertThrows(IllegalArgumentException.class,()->pending.apply(otherPlayer));
            var unused=observed(first,21,ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"a".repeat(64));
            state=persisted(rules,state,unused);state=persisted(rules,state,closed(unused));assertEquals(item,state.item());
            var late=observed(first,21,ExactEquipmentChange.Outcome.APPLIED,unused.nativeTicket(),unused.nativeFingerprint());
            assertFalse(rules.admits(state,late));var cancelled=state;assertThrows(IllegalArgumentException.class,()->cancelled.apply(late));
            // Same network menu ID, different native menu incarnation: only the retained second request may settle it.
            var second=request(state,storage,player,EquipmentContainerMove.Direction.TAKE,22,0);state=persisted(rules,state,second);
            assertSame(state,state.apply(closed(unused)));assertFalse(rules.admits(state,late));
            var unknown=observed(second,22,ExactEquipmentChange.Outcome.AMBIGUOUS,UUID.randomUUID(),"b".repeat(64));
            state=persisted(rules,state,unknown);assertEquals(item,state.item());assertThrows(IllegalArgumentException.class,()->closed(unknown));
            var substituted=observed(second,22,ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),unknown.nativeFingerprint());
            assertFalse(rules.admits(state,substituted));var ambiguous=state;assertThrows(IllegalArgumentException.class,()->ambiguous.apply(substituted));
            var applied=observed(second,22,ExactEquipmentChange.Outcome.APPLIED,unknown.nativeTicket(),unknown.nativeFingerprint());
            state=persisted(rules,state,applied);state=persisted(rules,state,closed(applied));
            assertEquals(new InventoryCustody.Player(player),state.item().custody());assertEquals(item.condition(),state.item().condition());
            var returning=request(state,storage,player,EquipmentContainerMove.Direction.RETURN,22,1);state=persisted(rules,state,returning);
            assertFalse(rules.admits(state,applied));var returned=observed(returning,23,ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID(),"c".repeat(64));
            state=persisted(rules,state,returned);state=persisted(rules,state,closed(returned));
            assertEquals(new InventoryCustody.ContainerSlot(containerId,1),state.item().custody());assertEquals(id,state.item().id());
            assertFalse(state.retired());assertTrue(state.containerMove().pending().isEmpty());
            var old=ExactEquipmentCodec.snapshot(state);old[0]=10;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
        }
    }
}
