package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Creation identity must survive a snapshot by itself, without the bootstrap list or the first journal event. */
class ExactEquipmentOwnerRecoveryTest {
    record Fixture(ExactEquipmentOwnerRecord.Initialized declaration,ExactEquipmentChange.Reserve claim) { }
    static WorldRegistration registration() {
        return new WorldRegistration(new CanonicalOwnerId(new WorldId("test:item-owner-envelope"),CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:root")),UUID.randomUUID(),139,"a".repeat(64));
    }
    static Fixture fixture(WorldRegistration world,String suffix) {
        var home=new SubjectId("settlement:one");var containerId=new SubjectId("container:"+suffix);var itemId=new SubjectId("item:"+suffix);
        var station=SurfaceAnchor.at(4,72,8);var endpoint=new ShipmentEndpoint.Storage(home,containerId,station,Optional.empty(),station);
        var container=ContainerRecord.storage(containerId,home,27,StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
        var source=new ExactEquipmentGenesis(new ExactItemStack(itemId,home,"minecraft:iron_sword",1,new InventoryCustody.ContainerSlot(containerId,3),new ItemCondition(250,17)),
                container,new ContainerSurface(containerId,new BlockPosition(4,73,8),ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId),containerId,ReferenceContainerCustody.PROVIDER_ID,1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null));
        var initial=source.initial(world.owner().world());var security=new CanonicalOwnerId(world.owner().world(),CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var acquire=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(initial.owner().world(),CanonicalOwnerId.Kind.ACTOR_EXECUTION,new SubjectId("resident:one")),
                new OwnerOperationId(security,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,new SubjectId("guard:one"),ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        return new Fixture(new ExactEquipmentOwnerRecord.Initialized(world,source,initial),new ExactEquipmentChange.Reserve(initial.owner(),
                new OwnerOperationId(security,OwnerOperationId.Kind.EQUIPMENT_RESERVE,1),0,initial.item(),acquire,endpoint));
    }
    @Test void snapshotAloneRetainsCreationAndCurrentClaimWithoutReinitializingTheItem() {
        var f=fixture(registration(),"snapshot");var initial=ExactEquipmentOwnerRecord.State.empty().apply(ExactEquipmentOwnerCodec.event(ExactEquipmentOwnerCodec.event(f.declaration())));
        assertEquals(1,initial.journalSequence());assertEquals(0,initial.equipment().orElseThrow().revision());
        var state=initial.apply(ExactEquipmentOwnerCodec.event(ExactEquipmentOwnerCodec.event(new ExactEquipmentOwnerRecord.Changed(f.claim()))));
        var recovered=ExactEquipmentOwnerCodec.snapshot(ExactEquipmentOwnerCodec.snapshot(state));
        assertEquals(f.declaration(),recovered.declaration().orElseThrow());assertEquals(Optional.of(f.claim()),recovered.equipment().orElseThrow().reservation());
        assertEquals(2,recovered.journalSequence());assertEquals(0,recovered.declaration().orElseThrow().initial().revision());
        assertThrows(IllegalArgumentException.class,()->recovered.apply(f.declaration()),"a duplicated creation must not reset an accepted reservation");
        assertThrows(IllegalArgumentException.class,()->ExactEquipmentOwnerRecord.State.empty().apply(new ExactEquipmentOwnerRecord.Changed(f.claim())));
        var released=recovered.apply(new ExactEquipmentOwnerRecord.Changed(new ExactEquipmentChange.Release(f.claim().target(),
                new OwnerOperationId(f.claim().operation().producer(),OwnerOperationId.Kind.EQUIPMENT_RELEASE,2),f.claim().operation())));
        assertEquals(3,released.journalSequence());assertTrue(released.equipment().orElseThrow().reservation().isEmpty());
        assertEquals(f.declaration(),released.declaration().orElseThrow());
    }
    @Test void realRuleIngressAdmitsRepairAndItsMatchingOutcomesButRejectsStaleAndUnrelatedChanges() {
        var world = registration(); var original = fixture(world, "repair-ingress").declaration().initial(); var home = original.item().economicOwnerId();
        var house = new CanonicalOwnerId(world.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home);
        var point = SurfaceAnchor.at(4, 72, 8);
        var spec = new ProductionStationSpec(new SubjectId("station:repair"), new SubjectId("facility:repair"), new SubjectId("container:repair"), ProductionEquipment.FORGE,
                ProductionStationSpec.Capability.FABRICATION, new ProductionStationSpec.WorkplaceId("repair"), point, SurfaceAnchor.at(4, 72, 9), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.of(2), OptionalInt.of(3));
        var before = original.item().withCustody(new InventoryCustody.ContainerSlot(spec.containerId(), 3));
        var item = ExactEquipmentState.fresh(original.owner(), before, original.permittedUses());
        var actor = new CanonicalOwnerId(item.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:repairer"));
        var activity = new ResidentAuthorityChange.Acquire(actor, new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:repair"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var reserve = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, before, activity,
                new ShipmentEndpoint.ProductionPort(home, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, point));
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:repair")), spec.id(), activity.successor().activityOwnerId(),
                new ProductionRecipe.Id("test:repair"), new ProductionOperation.RepairInput(new ProductionOperation.FungibleInput(new SubjectId("custody:input"),
                    Map.of(new SubjectId("lot:material"), 1), Map.of()), before), before.id(), 1, 1,
                Optional.of(WorkProgress.pending(160, 0).resume(0, 1000, 160).pause(160)), false, new ProductionOperation.SettlementInitiator(home), Optional.empty());
        item = item.apply(reserve);
        var prepared = new EquipmentMaintenance.Prepared(item.owner(), new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, 2), item.revision(), reserve, spec,
                operation, before.withCustody(new InventoryCustody.ContainerSlot(spec.containerId(), 1)).withCondition(new ItemCondition(250, 0)));
        try (var rules = new ExactEquipmentRules(1)) {
            assertTrue(rules.admits(item, prepared), "the production continuation must cross the actual Drools ingress");
            var stale = new EquipmentMaintenance.Prepared(prepared.target(), prepared.operation(), prepared.expectedRevision() + 1, reserve, spec, operation, prepared.after());
            assertFalse(rules.admits(item, stale)); item = item.apply(prepared);
            var release = new ExactEquipmentChange.Release(item.owner(), new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 3), reserve.operation());
            assertFalse(rules.admits(item, release), "a pending repair cannot release its exact target");
            var applied = new EquipmentMaintenance.Applied(prepared, new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED, 3), operation.confirmTransformation());
            assertTrue(rules.admits(item, applied));
            var cancelled = new EquipmentMaintenance.Cancelled(prepared, new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED, 3),
                    ProductionStationOwnerState.fresh(world, home, spec), Optional.empty());
            assertTrue(rules.admits(item, cancelled));
            var restored = item.apply(applied); assertEquals(prepared.after(), restored.item());
            assertFalse(rules.admits(restored, cancelled), "late cancellation cannot erase a completed repair");
        }
    }
    @Test void bootstrapSubstitutionForeignStorageAndIncompleteEnvelopesCannotBecomeARecoveredOwner() {
        var world=registration();var first=fixture(world,"first");var second=fixture(world,"second");
        var declaration=first.declaration();var changed=declaration.initial().apply(first.claim());
        assertThrows(IllegalArgumentException.class,()->new ExactEquipmentOwnerRecord.Initialized(world,declaration.source(),changed));
        assertThrows(IllegalArgumentException.class,()->new ExactEquipmentOwnerRecord.State(Optional.of(declaration),Optional.of(second.declaration().initial())));
        var other=new WorldRegistration(new CanonicalOwnerId(new WorldId("test:foreign-world"),CanonicalOwnerId.Kind.WORLD_REGISTRATION,new SubjectId("world:root")),
                world.incarnation(),world.seed(),world.bootstrapSha256());
        assertThrows(IllegalArgumentException.class,()->PersistentExactEquipment.address(other,declaration.initial().owner()));
        var address=PersistentExactEquipment.address(world,second.declaration().initial().owner());
        assertThrows(IllegalArgumentException.class,()->new PersistentExactEquipment.Recovered(address,declaration,new PersistentExactEquipment.Projection(0,declaration.initial())));
        var bytes=ExactEquipmentOwnerCodec.snapshot(ExactEquipmentOwnerRecord.State.empty().apply(declaration));
        assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentOwnerCodec.snapshot(Arrays.copyOf(bytes,bytes.length-1)));
        assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentOwnerCodec.snapshot(Arrays.copyOf(bytes,bytes.length+1)));
        assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentOwnerCodec.snapshot(ExactEquipmentCodec.snapshot(declaration.initial())));
    }
}
