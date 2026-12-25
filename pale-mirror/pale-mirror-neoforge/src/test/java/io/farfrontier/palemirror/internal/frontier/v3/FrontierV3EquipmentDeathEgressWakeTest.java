package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A direct resource reply must wake a waiting corpse even after removing its incoming custody edge. */
class FrontierV3EquipmentDeathEgressWakeTest {
    @Test void publicationRemovalWakesTheDeadPredecessorOnlyAfterItsSuccessorViewIsVisible() {
        var world=new WorldId("test:death-egress-wake");var home=new SubjectId("town:one");var actor=new SubjectId("resident:dead");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,new SubjectId("item:one"));
        var controller=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var item=new ExactItemStack(owner.subject(),home,"minecraft:iron_sword",1,new InventoryCustody.Actor(actor));
        var held=ExactEquipmentState.fresh(owner,item,Map.of(controller,Set.of(ActorActivityKind.GUARD)));
        var dead=new HashSet<SubjectId>();var bindings=new FrontierV3SecurityOwners.Bindings(world,dead::contains);
        var handle=new FrontierV3SecurityOwners.EquipmentHandle(null,owner,null,bindings);
        handle.published(new PersistentExactEquipment.Projection(0,held));assertNull(bindings.pollNativeBodyReady());
        assertEquals(List.of(handle),bindings.actorEquipment(actor));dead.add(actor);
        var outside=new ExactEquipmentState(owner,item.withCustody(new InventoryCustody.WorldCarrier(UUID.randomUUID())),1,
                held.permittedUses(),held.acceptedSequences(),Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty(),
                MeleeEquipmentUse.State.empty(),EquipmentDeath.State.empty(),RangedEquipmentUse.State.empty(),EquipmentGroundPickup.State.empty(),
                EquipmentPlayerToss.State.empty(),EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
        var reply=new PersistentExactEquipment.Projection(1,outside);handle.published(reply);
        assertTrue(bindings.actorEquipment(actor).isEmpty());assertEquals(actor,bindings.pollNativeBodyReady());
        assertEquals(outside,handle.state().orElseThrow());assertTrue(handle.state().orElseThrow().bodyCustodyReleased(actor));
        handle.published(new PersistentExactEquipment.Projection(0,held));handle.published(reply);
        assertNull(bindings.pollNativeBodyReady(),"late or duplicate queued publication cannot reintroduce the old edge or another wake");
    }
}
