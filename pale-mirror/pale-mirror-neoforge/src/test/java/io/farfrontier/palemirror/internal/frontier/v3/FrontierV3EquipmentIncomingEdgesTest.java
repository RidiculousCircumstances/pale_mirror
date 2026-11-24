package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Tests publication ordering of a derived address index, not canonical admission or a physical handoff. */
class FrontierV3EquipmentIncomingEdgesTest {
    @Test void anotherItemsDepartureWakesTheReceiverAndOwnCompletionPublishesBeforeItsContinuation() {
        var world = new WorldId("test:equipment-capacity-ready"); var home = new SubjectId("settlement:one");
        var client = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, home);
        var box = new SubjectId("container:full"); var actor = new SubjectId("resident:other");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, new SubjectId("item:other-tool"));
        var initial = ExactEquipmentState.fresh(owner, new ExactItemStack(owner.subject(), home, "minecraft:wooden_hoe", 1,
                new InventoryCustody.ContainerSlot(box, 0)), Map.of(client, Set.of(ActorActivityKind.FIELD_HARVEST)));
        var bindings = new FrontierV3SecurityOwners.Bindings(world);
        var item = new FrontierV3SecurityOwners.EquipmentHandle(null, owner, null, bindings);
        item.published(new PersistentExactEquipment.Projection(0, initial));
        var capacityReady = new ArrayList<SubjectId>(); var ownReady = new ArrayList<InventoryCustody>();
        bindings.onEquipmentContainerChange(client, capacityReady::add);
        item.onChange(client, () -> ownReady.add(item.state().orElseThrow().item().custody()));
        var held = projection(initial, new InventoryCustody.Actor(actor), 1);
        item.published(new PersistentExactEquipment.Projection(1, held));
        assertEquals(List.of(box), capacityReady, "a different tool freed space needed by the waiting return");
        assertEquals(List.of(new InventoryCustody.Actor(actor)), ownReady, "the continuation must see the accepted new custody");
        item.published(new PersistentExactEquipment.Projection(0, initial));
        item.published(new PersistentExactEquipment.Projection(1, held));
        assertEquals(1, capacityReady.size(), "late/duplicate publications cannot create a repeated capacity event");
        assertEquals(1, ownReady.size());
    }
    private static ExactEquipmentState projection(ExactEquipmentState basis,InventoryCustody custody,long revision) {
        return new ExactEquipmentState(basis.owner(),basis.item().withCustody(custody),revision,basis.permittedUses(),basis.acceptedSequences(),
                Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty(),MeleeEquipmentUse.State.empty(),EquipmentDeath.State.empty(),
                RangedEquipmentUse.State.empty(),EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
    }
    @Test void directAcknowledgementBeforeQueuedPublicationCannotLoseOrResurrectTheIncomingOwnerAddress() {
        var world=new WorldId("test:equipment-incoming");var home=new SubjectId("settlement:one");var id=new SubjectId("item:one");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);
        var controller=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var first=new SubjectId("resident:first");var second=new SubjectId("resident:second");
        var item=new ExactItemStack(id,home,"minecraft:crossbow",1,new InventoryCustody.ContainerSlot(new SubjectId("container:one"),0));
        var base=ExactEquipmentState.fresh(owner,item,Map.of(controller,Set.of(ActorActivityKind.GUARD)));
        var bindings=new FrontierV3SecurityOwners.Bindings(world);
        // Address-only fixture: no actor command or native outcome is fabricated.
        var handle=new FrontierV3SecurityOwners.EquipmentHandle(null,owner,null,bindings);
        var stored=new PersistentExactEquipment.Projection(0,base);handle.published(stored);
        assertEquals(List.of(handle), bindings.containerEquipment(new SubjectId("container:one")));
        var held=new PersistentExactEquipment.Projection(1,projection(base,new InventoryCustody.Actor(first),1));
        handle.published(held);
        assertTrue(bindings.containerEquipment(new SubjectId("container:one")).isEmpty()); // Direct reply, before the directory sees the same publication.
        assertEquals(List.of(handle),bindings.actorEquipment(first));
        handle.published(stored);handle.published(held);assertEquals(List.of(handle),bindings.actorEquipment(first));
        assertTrue(bindings.containerEquipment(new SubjectId("container:one")).isEmpty(), "a late storage publication cannot restore a transferred tool");
        var picked=new PersistentExactEquipment.Projection(2,projection(base,new InventoryCustody.Player(UUID.randomUUID()),2));
        handle.published(picked);assertTrue(bindings.actorEquipment(first).isEmpty());
        handle.published(held);assertTrue(bindings.actorEquipment(first).isEmpty(),"late borrowed view cannot recapture a dead body's old equipment");
        var successor=new PersistentExactEquipment.Projection(3,projection(base,new InventoryCustody.Actor(second),3));
        handle.published(successor);handle.published(picked);handle.published(successor);
        assertTrue(bindings.actorEquipment(first).isEmpty());assertEquals(List.of(handle),bindings.actorEquipment(second));
        assertEquals(successor.state(),handle.state().orElseThrow());
        assertThrows(IllegalStateException.class,()->handle.published(new PersistentExactEquipment.Projection(3,projection(base,new InventoryCustody.Actor(first),3))));
        assertEquals(List.of(handle),bindings.actorEquipment(second));assertTrue(bindings.actorEquipment(first).isEmpty());
    }
}
