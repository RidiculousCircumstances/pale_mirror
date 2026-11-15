package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Loaded-world proof for the non-replayable exact depot-to-resident hand-off. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3EquipmentIssueGameTests {
    private FrontierV3EquipmentIssueGameTests() { }

    /** Exercises the active transfer port, not body admission or canonical appointment. */
    @GameTest(batch = "pm-frontier-v3-equipment-issue", templateNamespace = "minecraft", template = "bastion/treasure/big_air_full", timeoutTicks = 1200)
    public static void commonJournalFencesDuplicateIssueAndReturnAndCannotReplayRestoredPreimages(GameTestHelper helper) {
        var level = helper.getLevel();
        var position = helper.absolutePos(new BlockPos(6, 31, 6));
        helper.setBlock(new BlockPos(6, 30, 6), Blocks.STONE);
        helper.setBlock(new BlockPos(5, 30, 6), Blocks.STONE);
        helper.setBlock(new BlockPos(6, 31, 6), Blocks.CHEST);
        var chest = (ChestBlockEntity) level.getBlockEntity(position);
        var world = new WorldId("frontier:native-equipment-journal");
        var actor = new SubjectId("resident:native-equipment-journal");
        var duty = new SubjectId("guard-duty:native-equipment-journal");
        var home = new SubjectId("settlement:native-equipment-journal");
        var container = new SubjectId("container:native-equipment-journal");
        var item = new ExactItemStack(new SubjectId("item:native-equipment-journal"), home, "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(container, 0));
        chest.getPersistentData().putString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY, container.value());
        var physical = FrontierV3PhysicalContainer.declaredChest(container, chest);
        chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(item));
        var resident = EntityType.VILLAGER.create(level);
        if (resident == null) throw new IllegalStateException("native equipment fixture requires a Villager");
        resident.setUUID(ActorBodyId.entityId(world, actor));
        resident.setNoAi(true); resident.setPos(position.getX() - 0.5D, position.getY(), position.getZ() + 0.5D);
        FrontierV3ActorCarrierComposition.stamp(resident, new FrontierV3ActorCarrierComposition.Declaration(actor,
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                resident.getUUID(), FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1));
        level.addFreshEntity(resident);
        var station = SurfaceAnchor.at(position.getX() - 1, position.getY() - 1, position.getZ());
        var issue = transfer(world, false, actor, duty, home, item, station, 1);
        var returned = transfer(world, true, actor, duty, home, item.withCustody(new InventoryCustody.Actor(actor)), station, 1);
        var phase = new java.util.concurrent.atomic.AtomicInteger();
        var started = System.nanoTime();
        helper.onEachTick(() -> {
            if (System.nanoTime() - started > java.time.Duration.ofSeconds(20).toNanos()) {
                resident.discard(); helper.fail("equipment native journal made no terminal progress"); return;
            }
            if (level.getEntity(resident.getUUID()) != resident) return;
            if (phase.get() == 0) {
                var transfer = FrontierV3EquipmentTransferOperation.prepare(level, issue, physical, resident);
                var result = transfer.apply(level, () -> true);
                if (result.pending()) {
                    helper.assertTrue(resident.getMainHandItem().isEmpty() && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), item),
                            "an unfinished prepare cannot mutate either native participant");
                    return;
                }
                helper.assertTrue(result.complete(), "issue must reach a witnessed terminal result: " + result);
                helper.assertValueEqual(transfer.apply(level, () -> false).status(), FrontierV3MinecraftOperation.Status.OBSERVED,
                        "a completed exact outcome is observable after activity permission is withdrawn");
                // Explicit crash-cut injection: both native files may retain older contents.
                // Even identical preimages cannot rehabilitate this already attempted operation.
                resident.setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
                chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(item));
                helper.assertValueEqual(transfer.apply(level, () -> true).status(), FrontierV3MinecraftOperation.Status.SOURCE_CHANGED,
                        "restored preimages do not authorize another issue");
                helper.assertTrue(resident.getMainHandItem().isEmpty() && !chest.getItem(0).isEmpty(), "recovery must not replay native mutation");
                // Arrange the independently tested return's valid initial physical state.
                chest.setItem(0, net.minecraft.world.item.ItemStack.EMPTY);
                resident.setItemSlot(EquipmentSlot.MAINHAND, FrontierV3ExactItemPresentation.materializedStack(item));
                phase.set(1);
            } else {
                var transfer = FrontierV3EquipmentTransferOperation.prepare(level, returned, physical, resident);
                var result = transfer.apply(level, () -> true);
                if (result.pending()) return;
                helper.assertTrue(result.complete(), "return must reach a witnessed terminal result: " + result);
                helper.assertValueEqual(transfer.apply(level, () -> true).status(), FrontierV3MinecraftOperation.Status.OBSERVED,
                        "return retry observes the same attempt");
                var changed = FrontierV3EquipmentTransferOperation.prepare(level, transfer(world, true, actor, duty, home, item.withCustody(new InventoryCustody.Actor(actor)), station, 2), physical, resident);
                helper.assertValueEqual(changed.apply(level, () -> true).status(), FrontierV3MinecraftOperation.Status.AMBIGUOUS,
                        "a successor storage epoch cannot adopt the earlier operation");
                helper.assertTrue(resident.getMainHandItem().isEmpty() && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), item),
                        "one exact returned stack survives duplicate and foreign-epoch requests");
                resident.discard(); helper.succeed();
            }
        });
    }

    private static ExactEquipmentChange.Transfer transfer(WorldId world, boolean returning, SubjectId actor,
            SubjectId duty, SubjectId home, ExactItemStack item, SurfaceAnchor station, long storageEpoch) {
        var container = new SubjectId("container:native-equipment-journal");
        var controller = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var equipment = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id());
        var actuation = new ActorActuationId(new ActorBodyId(actor, 1), new ActorExecutionId(actor, ActorActivityKind.GUARD, duty, 1));
        var service = new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, duty, actor, container), 0);
        var visit = new EquipmentVisit(returning ? ActorContainerItemOrder.Direction.PLACE : ActorContainerItemOrder.Direction.TAKE,
                service, new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO));
        var slot = new InventoryCustody.ContainerSlot(container, 0);
        var endpoint = new ShipmentEndpoint.Storage(home, container, station, java.util.Optional.empty(), station);
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(container), container, ReferenceContainerCustody.PROVIDER_ID,
                storageEpoch, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ExactEquipmentChange.Transfer(equipment, new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, returning ? 3 : 2),
                new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), returning ? 1 : 0, item, actuation, visit, endpoint, slot, custody);
    }

    @GameTest(batch = "pm-frontier-v3-equipment-issue", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void engineeringHandOffRequiresTheNamedServiceStationRatherThanChestDistance(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Villager resident = EntityType.VILLAGER.create(level);
        if (resident == null) throw new IllegalStateException("test Villager could not be created");
        BlockPosition assignedStation = new BlockPosition(41, 8, 0);
        resident.setPos(41.5D, 9.0D, 0.5D);
        helper.assertTrue(FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, assignedStation),
                "an exact HOT body at its compiled station may use the depot service");
        resident.setPos(43.5D, 9.0D, 0.5D);
        helper.assertTrue(!FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, assignedStation),
                "a body beside an incidental chest-radius location may not substitute for its assigned station");
        helper.succeed();
    }
}
