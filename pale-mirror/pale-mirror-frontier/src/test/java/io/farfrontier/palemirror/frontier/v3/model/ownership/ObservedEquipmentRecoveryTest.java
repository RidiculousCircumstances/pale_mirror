package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ObservedEquipmentRecoveryTest {
    @Test void donatedWornItemRetainsItsNativeIdentityConditionAndReservationAcrossSnapshotWithoutBootstrapInput() {
        var world = new WorldId("test:observed-equipment"); var home = new SubjectId("settlement:one"); var containerId = new SubjectId("container:one");
        var registration = new WorldRegistration(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root")),
                UUID.randomUUID(), 140, "a".repeat(64));
        var point = SurfaceAnchor.at(4, 72, 8); var endpoint = new ShipmentEndpoint.Storage(home, containerId, point, Optional.empty(), point);
        var container = ContainerRecord.storage(containerId, home, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var item = new ExactItemStack(new SubjectId("observed-equipment:one"), home, "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(containerId, 3), new ItemCondition(250, 249));
        var storage = new ExactEquipmentGenesis(item, container, new ContainerSurface(containerId, new BlockPosition(4, 73, 8), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId), containerId, ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var origin = new ObservedEquipmentOrigin(registration, storage); var initial = origin.initial(world);
        var declaration = new ExactEquipmentOwnerRecord.Initialized(registration, origin, initial);
        var guard = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var activity = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:one")),
                new OwnerOperationId(guard, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, new SubjectId("guard:one"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var reserve = new ExactEquipmentChange.Reserve(initial.owner(), new OwnerOperationId(guard, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, activity, endpoint);
        var state = ExactEquipmentOwnerRecord.State.empty().apply(ExactEquipmentOwnerCodec.event(ExactEquipmentOwnerCodec.event(declaration)))
                .apply(new ExactEquipmentOwnerRecord.Changed(reserve));
        var recovered = ExactEquipmentOwnerCodec.snapshot(ExactEquipmentOwnerCodec.snapshot(state));
        assertEquals(origin, recovered.declaration().orElseThrow().source());
        assertEquals(item, recovered.equipment().orElseThrow().item(), "recovery cannot replace the donation with pristine manufactured equipment");
        assertEquals(Optional.of(reserve), recovered.equipment().orElseThrow().reservation());
        assertThrows(IllegalArgumentException.class, () -> recovered.apply(declaration), "a repeated birth cannot reset a reserved item");
        var other = new WorldRegistration(registration.owner(), UUID.randomUUID(), registration.seed(), registration.bootstrapSha256());
        assertThrows(IllegalArgumentException.class, () -> new ExactEquipmentOwnerRecord.Initialized(other, origin, initial));
        var broken = new ExactEquipmentGenesis(item.withCondition(new ItemCondition(250, 250)), container, storage.surface(), storage.custody());
        assertThrows(IllegalArgumentException.class, () -> new ObservedEquipmentOrigin(registration, broken));
    }
}
