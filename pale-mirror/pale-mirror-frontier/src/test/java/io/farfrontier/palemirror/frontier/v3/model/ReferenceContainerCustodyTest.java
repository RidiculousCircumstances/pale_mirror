package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;

import static org.junit.jupiter.api.Assertions.*;

class ReferenceContainerCustodyTest {
    @Test void delegatedSlotSurvivesRecoveryAndAnOldReleaseCannotFreeItsSuccessor() {
        var initial=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:independent-slot"),91));
        var home=initial.bootstrap().settlements().getFirst().id();var container=new SubjectId("container:independent-slot");
        var bounds=initial.bootstrap().bounds();var station=SurfaceAnchor.at(bounds.minX()+2,64,bounds.minZ()+2);
        var endpoint=new ShipmentEndpoint.Storage(home,container,station,Optional.empty(),station);
        var record=ContainerRecord.storage(container,home,27,StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
        var declared=new ResourceStorageDeclared(record,station.support().offset(1,1,0)).apply(initial,home);
        var held=ReferenceContainerCustodyFixtures.observedAndHeld(declared,container);
        var state=held.withInventory(held.inventory().withSurfaceStatus(container,ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(container,ContainerSurfaceStatus.ACTIVE));
        var slot=new InventoryCustody.ContainerSlot(container,0);var world=state.bootstrap().worldId();var id=new SubjectId("item:slot-recipient");
        var receiver=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,id);var player=UUID.randomUUID();
        var publisher=EquipmentGroundPickup.publisher(receiver);var operation=new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE,1);
        var lease=state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(container));
        var source=new EquipmentContainerMove.Storage(record,state.inventory().surfaces().get(container),lease,EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER);
        var item=new ExactItemStack(id,home,"minecraft:iron_sword",1,new InventoryCustody.Player(player),new ItemCondition(250,0));
        var stored = new ExactItemStack(id, home, item.itemKind(), 1, slot, item.condition());
        var addressed = new AbstractMap<SubjectId, EquipmentContainerMove.Source>() {
            @Override public EquipmentContainerMove.Source get(Object key) { return container.equals(key) ? source : null; }
            @Override public Set<Entry<SubjectId, EquipmentContainerMove.Source>> entrySet() { throw new AssertionError("known valid source must not enumerate the world's providers"); }
        };
        assertSame(source, EquipmentSourceAccess.returning(addressed, stored).orElseThrow());
        var request=new EquipmentContainerMove.Prepared(receiver,operation,0,item,EquipmentContainerMove.Direction.RETURN,source,1,player,1,
                1,1,new EquipmentContainerMove.PlayerSlot(27,0),new EquipmentContainerMove.ContainerSlot(0,0),0);
        var resource=ExactEquipmentState.fresh(receiver,item,Map.of(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home),
                Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD))).apply(request);
        var grant=IndependentContainerSlot.returned(request);
        var delegated=new IndependentContainerSlotChanged(grant,new IndependentContainerSlotChanged.Delegated(1));
        var codecs=FrontierWorldPayloadCodecs.create();assertEquals(delegated,codecs.decode(delegated.type(),codecs.encode(delegated)));
        var occupied=delegated.apply(state,home);assertSame(occupied,delegated.apply(occupied,home));
        var snapshot=new FrontierWorldStateCodec();var recovered=snapshot.decode(snapshot.encode(occupied));
        assertFalse(recovered.inventory().slotVacant(slot));
        assertEquals(state.inventory().containerCapacity(container,Set.of()).freeCapacitySlots()-1,
                recovered.inventory().containerCapacity(container,Set.of()).freeCapacitySlots());
        assertFalse(ReferenceContainerCustody.expectedFungibleSlots(recovered,container).containsKey(slot.slot()));
        assertThrows(IllegalArgumentException.class,()->new IndependentContainerSlotChanged(grant,new IndependentContainerSlotChanged.Delegated(2)).apply(state,home));
        var nextEpoch=recovered.replicaCustody().release(lease.scopeId(),1,lease.expectedCanonicalRevision(),lease.expectedReplicaRevision())
                .acquire(new PhysicalCustodyLease(lease.scopeId(),container,lease.providerId(),2,lease.expectedCanonicalRevision(),
                        lease.expectedReplicaRevision(),PhysicalCustodyLeaseStatus.ACQUIRED,null));
        var changedEpoch=recovered.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(nextEpoch));
        var observed=new EquipmentContainerMove.Observed(request,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_OUTCOME,9),
                ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID(),"a".repeat(64));
        resource=ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(resource.apply(observed)));
        var release=new IndependentContainerSlotChanged(grant,new IndependentContainerSlotChanged.Released(
                new IndependentContainerSlotChanged.MenuRelease(resource.containerMove().pending().orElseThrow().observed().orElseThrow())));
        assertEquals(release,codecs.decode(release.type(),codecs.encode(release)));
        var released=release.apply(changedEpoch,home);assertTrue(released.inventory().slotVacant(slot));
        var closed=resource.apply(new EquipmentContainerMove.Closed(observed,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED,9)));
        assertTrue(closed.containerMove().pending().isEmpty());assertEquals(item,closed.item());
        var cold=changedEpoch.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(nextEpoch.release(lease.scopeId(),2,
                lease.expectedCanonicalRevision(),lease.expectedReplicaRevision())));
        assertTrue(release.apply(cold,home).inventory().slotVacant(slot),"terminal release must not wait for a COLD provider to load");
        var successor=new IndependentContainerSlot(slot,home,receiver,new IndependentContainerSlot.Move(
                new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE,2)));
        var reused=released.withInventory(released.inventory().delegateSlot(successor));assertThrows(IllegalArgumentException.class,()->release.apply(reused,home));
        var ambiguous=new EquipmentContainerMove.Observed(request,observed.operation(),ExactEquipmentChange.Outcome.AMBIGUOUS,observed.nativeTicket(),observed.nativeFingerprint());
        assertThrows(IllegalArgumentException.class,()->new IndependentContainerSlotChanged(grant,
                new IndependentContainerSlotChanged.Released(new IndependentContainerSlotChanged.MenuRelease(ambiguous))));
        assertThrows(NullPointerException.class,()->new IndependentContainerSlot(slot,home,receiver,null));
    }
    @Test
    void onlyTheReferenceDepotAndNestStoreCanGrantOneCurrentExactLease() {
        FrontierWorldState baseline = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-custody"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        SubjectId store = baseline.bootstrap().hive().organs().stream().flatMap(organ -> organ.containerId().stream()).findFirst().orElseThrow();
        assertTrue(ReferenceContainerCustody.isReferenceContainer(baseline, depot));
        assertTrue(ReferenceContainerCustody.isReferenceContainer(baseline, store));
        assertFalse(ReferenceContainerCustody.isReferenceContainer(baseline, FrontierRouteNetwork.MAINTENANCE_CONTAINER));
        assertFalse(ReferenceContainerCustody.hasLiveCustody(baseline, depot), "legacy surface state alone has no physical authority");

        PhysicalReplicaRecord record = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(baseline, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(baseline, depot), ReferenceContainerCustody.provenance(depot));
        PhysicalReplicaCustodyState custody = PhysicalReplicaCustodyState.empty().declare(record)
                .observe(depot, 7L, 1L, record.fingerprint(), record.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        FrontierWorldState held = baseline.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
        assertTrue(ReferenceContainerCustody.hasLiveCustody(held, depot));
        assertFalse(ReferenceContainerCustody.hasLiveCustody(held, store), "one depot lease cannot grant the hive store authority");
        assertTrue(ReferenceContainerCustody.hasOperationalCustody(held, depot));
        var draining = held.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(
                custody.checkpoint(ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L)));
        assertTrue(ReferenceContainerCustody.hasLiveCustody(draining, depot), "checkpoint still fences COLD access");
        assertFalse(ReferenceContainerCustody.hasOperationalCustody(draining, depot),
                "checkpoint cannot admit new equipment, recipe, meal or shipment effects before release/renewal");
        assertThrows(IllegalArgumentException.class, () -> draining.replicaCustody().observeMutation(
                ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L, 8L, record.fingerprint(), record.provenance()));
    }

    @Test
    void canonicalAndObservedSlotFingerprintsAreDeterministicAndFailClosedOnDrift() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-fingerprint"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        SubjectId account = new SubjectId("custody:container-1-depot");
        SubjectId wheat = new SubjectId("lot:bootstrap-1-wheat");
        int wheatSlot = state.inventory().availableSlots(depot).getFirst();
        FungibleResourceLedger resources = state.inventory().fungibleResources().rebind(account, 1L, java.util.List.of(
                new PhysicalStackBinding(new SubjectId("binding:reference-fingerprint-wheat"), account,
                        new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, wheatSlot)), 1L,
                        "minecraft:wheat", java.util.Map.of(wheat, 64), java.util.Map.of())));
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        String expected = ReferenceContainerCustody.canonicalFingerprint(state, depot);
        ArrayList<ReferenceContainerCustody.ObservedSlot> matching = new ArrayList<>();
        for (int slot = 0; slot < state.inventory().containers().get(depot).slotCount(); slot++) {
            int currentSlot = slot;
            ExactItemStack item = state.inventory().itemAt(depot, slot).orElse(null);
            PhysicalStackBinding binding = state.inventory().fungibleResources().bindings().values().stream()
                    .filter(value -> value.address().equals(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, currentSlot))))
                    .findFirst().orElse(null);
            matching.add(item != null ? new ReferenceContainerCustody.ObservedSlot(slot, item.id().value(), item.itemKind(), item.count())
                    : binding == null ? ReferenceContainerCustody.ObservedSlot.empty(slot)
                    : ReferenceContainerCustody.ObservedSlot.fungible(slot, binding.itemKind(), binding.quantity()));
        }
        assertEquals(expected, ReferenceContainerCustody.observedFingerprint(state, depot, matching));
        matching.set(wheatSlot, ReferenceContainerCustody.ObservedSlot.fungible(wheatSlot, "minecraft:wheat", 63));
        assertNotEquals(expected, ReferenceContainerCustody.observedFingerprint(state, depot, matching));
        FrontierWorldState fingerprintState = state;
        assertThrows(IllegalArgumentException.class, () -> ReferenceContainerCustody.observedFingerprint(fingerprintState, depot, matching.subList(1, matching.size())));
    }

    @Test
    void coldFungibleLotUsesTheSameProjectedSlotsForFirstPhysicalWriteAndReferenceObservation() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-cold-fungible"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        int wheatSlot = state.inventory().availableSlots(depot).getFirst();
        var beforeImage = ReferenceContainerCustody.expectedFungibleSlots(state, depot);
        var account = ReferenceContainerCustody.scopeId(depot);
        var changedResources = state.inventory().fungibleResources().transformCold(account,
                java.util.Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), java.util.Map.of(),
                new ResourceLot(new SubjectId("lot:reference-new-bread"), new SubjectId("settlement:1"),
                        "minecraft:bread", 64, "test", java.util.List.of()));
        var changed = state.withInventory(state.inventory().withFungibleResources(changedResources));
        assertEquals("minecraft:bread", ReferenceContainerCustody.expectedFungibleSlots(changed, depot).get(wheatSlot).itemKind());
        assertEquals("minecraft:wheat", beforeImage.get(wheatSlot).itemKind(), "an old immutable image cannot change or authorize its successor");
        assertEquals(new ReferenceContainerCustody.ProjectedFungibleSlot("minecraft:wheat", 64),
                ReferenceContainerCustody.expectedFungibleSlot(state, depot, wheatSlot).orElseThrow());
        ArrayList<ReferenceContainerCustody.ObservedSlot> matching = new ArrayList<>();
        for (int slot = 0; slot < state.inventory().containers().get(depot).slotCount(); slot++) {
            ExactItemStack item = state.inventory().itemAt(depot, slot).orElse(null);
            ReferenceContainerCustody.ProjectedFungibleSlot fungible = ReferenceContainerCustody.expectedFungibleSlot(state, depot, slot).orElse(null);
            matching.add(item != null ? new ReferenceContainerCustody.ObservedSlot(slot, item.id().value(), item.itemKind(), item.count())
                    : fungible == null ? ReferenceContainerCustody.ObservedSlot.empty(slot)
                    : ReferenceContainerCustody.ObservedSlot.fungible(slot, fungible.itemKind(), fungible.quantity()));
        }
        assertEquals(ReferenceContainerCustody.canonicalFingerprint(state, depot), ReferenceContainerCustody.observedFingerprint(state, depot, matching));
        matching.set(wheatSlot, ReferenceContainerCustody.ObservedSlot.fungible(wheatSlot, "minecraft:wheat", 63));
        assertNotEquals(ReferenceContainerCustody.canonicalFingerprint(state, depot), ReferenceContainerCustody.observedFingerprint(state, depot, matching));
    }

    @Test
    void temporaryFungibleSlotBindingContributesKindAndCountButNeverAStackIdentity() {
        FrontierWorldState baseline = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-fungible"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        SubjectId lotId = new SubjectId("lot:reference-fungible");
        SubjectId accountId = new SubjectId("custody:reference-fungible");
        int breadSlot = baseline.inventory().availableSlots(depot).get(1);
        FungibleResourceLedger resources = FungibleResourceLedger.empty().issue(
                new ResourceLot(lotId, new SubjectId("settlement:1"), "minecraft:bread", 10, "test", java.util.List.of()),
                new CustodyAccount(accountId, new ResourceCustody.Container(depot), java.util.Map.of(lotId, 10), java.util.Map.of()))
                .rebind(accountId, 1L, java.util.List.of(new PhysicalStackBinding(new SubjectId("binding:reference-fungible"), accountId,
                        new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, breadSlot)), 1L,
                        "minecraft:bread", java.util.Map.of(lotId, 10), java.util.Map.of())));
        FrontierWorldState state = baseline.withInventory(baseline.inventory().withFungibleResources(resources));
        ArrayList<ReferenceContainerCustody.ObservedSlot> matching = new ArrayList<>();
        for (int slot = 0; slot < state.inventory().containers().get(depot).slotCount(); slot++) {
            ExactItemStack item = state.inventory().itemAt(depot, slot).orElse(null);
            matching.add(item != null ? new ReferenceContainerCustody.ObservedSlot(slot, item.id().value(), item.itemKind(), item.count())
                    : slot == breadSlot ? ReferenceContainerCustody.ObservedSlot.fungible(slot, "minecraft:bread", 10)
                    : ReferenceContainerCustody.ObservedSlot.empty(slot));
        }

        String expected = ReferenceContainerCustody.canonicalFingerprint(state, depot);
        assertEquals(expected, ReferenceContainerCustody.observedFingerprint(state, depot, matching));
        matching.set(breadSlot, new ReferenceContainerCustody.ObservedSlot(breadSlot, "foreign:minecraft:bread", "minecraft:bread", 10));
        assertNotEquals(expected, ReferenceContainerCustody.observedFingerprint(state, depot, matching));

        var released = ProductionResourceCustody.release(state, accountId, 1L);
        assertTrue(released.inventory().fungibleResources().bindings().isEmpty());
        assertEquals(expected, ReferenceContainerCustody.canonicalFingerprint(released, depot),
                "closing physical authority preserves the confirmed sparse slot layout");
        assertTrue(ReferenceContainerCustody.expectedFungibleSlot(released, depot, 0).isEmpty());
        assertEquals(new ReferenceContainerCustody.ProjectedFungibleSlot("minecraft:bread", 10),
                ReferenceContainerCustody.expectedFungibleSlot(released, depot, breadSlot).orElseThrow());
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(released));
        assertEquals(expected, ReferenceContainerCustody.canonicalFingerprint(restored, depot),
                "restart retains placement without restoring an expired binding or creating stock");
        assertThrows(IllegalArgumentException.class, () -> ProductionResourceCustody.release(state, accountId, 2L));
    }

    @Test
    void unresolvedReferenceEpochBlocksItsObjectWithoutAuthorizingPhysicalMutation() {
        FrontierWorldState baseline = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-unresolved"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        PhysicalReplicaRecord record = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(baseline, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(baseline, depot), ReferenceContainerCustody.provenance(depot));
        PhysicalReplicaCustodyState custody = PhysicalReplicaCustodyState.empty().declare(record)
                .observe(depot, 7L, 1L, record.fingerprint(), record.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null))
                .unresolved(ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L, PhysicalCustodyUnresolvedReason.RESTART_AMBIGUITY,
                        ReplicaCustodyDiagnosticProducer.unresolved(ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L, PhysicalCustodyUnresolvedReason.RESTART_AMBIGUITY).diagnostic());
        FrontierWorldState unresolved = baseline.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
        assertTrue(ReferenceContainerCustody.hasLiveCustody(unresolved, depot), "the retained epoch locally blocks cold reuse");
        assertFalse(ReferenceContainerCustody.hasOperationalCustody(unresolved, depot), "unresolved recovery cannot write the chest");
        assertTrue(ReferenceContainerCustody.blocksCanonicalUse(unresolved, depot),
                "uncertain physical custody must also exclude the old stock/capacity from canonical admission");
        assertFalse(ResourceStorageSelection.containers(unresolved, new SubjectId("settlement:1"), "minecraft:bread",
                java.util.Set.of(ResourceStorageRole.WAREHOUSE)).contains(depot));
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        assertTrue(ReferenceContainerCustody.blocksCanonicalUse(codec.decode(codec.encode(unresolved)), depot));
    }
}
