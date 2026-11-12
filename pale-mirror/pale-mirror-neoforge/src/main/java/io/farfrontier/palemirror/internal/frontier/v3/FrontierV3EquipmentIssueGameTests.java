package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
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

    @GameTest(batch = "pm-frontier-v3-equipment-issue", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void movesOnlyTheExactTaggedDepotSwordIntoAnEmptyVillagerHand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel(); BlockPos position = helper.absolutePos(new BlockPos(34, 8, 0));
        level.setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3); level.setBlock(position, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(position); Villager resident = EntityType.VILLAGER.create(level);
        if (resident == null) throw new IllegalStateException("test Villager could not be created");
        resident.setPos(position.getX() + 2.5D, position.getY(), position.getZ() + 0.5D); level.addFreshEntity(resident);
        SubjectId container = new SubjectId("container:equipment-issue-game-test"), itemId = new SubjectId("item:equipment-issue-game-test");
        ExactItemStack sword = new ExactItemStack(itemId, new SubjectId("settlement:northwatch"), "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(container, 0));
        chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(sword));
        FrontierV3EquipmentIssueExecutor.Target target = new FrontierV3EquipmentIssueExecutor.Target(new SubjectId("assault:equipment-issue-game-test"),
                new SubjectId("resident:equipment-issue-game-test"), sword, new InventoryCustody.ContainerSlot(container, 0), position);
        helper.assertTrue(new FrontierV3EquipmentItemTransfer(chest, resident, sword, target.sourceSlot(),
                ActorContainerItemOrder.Direction.TAKE).apply(), "the exact tagged depot stack moves to the empty named hand");
        helper.assertTrue(chest.getItem(0).isEmpty() && FrontierV3ExactItemPresentation.exactMatch(resident.getItemBySlot(EquipmentSlot.MAINHAND), sword),
                "restart inspection can prove one empty source and the same exact hand stack");
        chest.setItem(0, FrontierV3ExactItemPresentation.materializedStack(sword)); resident.setItemSlot(EquipmentSlot.MAINHAND, Items.STICK.getDefaultInstance());
        helper.assertTrue(!new FrontierV3EquipmentItemTransfer(chest, resident, sword, target.sourceSlot(),
                ActorContainerItemOrder.Direction.TAKE).apply(), "a nonempty hand is conflict evidence and is never overwritten");
        helper.assertTrue(FrontierV3EquipmentIssueExecutor.commandId("running", new Revision(9_876L)).value()
                        .equals("executor:equipment-issue-running-r9876"),
                "an executor command stays valid even when the semantic intent ID is long");
        helper.succeed();
    }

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
        var slot = new InventoryCustody.ContainerSlot(container, 0);
        var issue = journalIntent(false, actor, duty, home, container, item.id());
        var returned = journalIntent(true, actor, duty, home, container, item.id());
        var phase = new java.util.concurrent.atomic.AtomicInteger();
        var started = System.nanoTime();
        helper.onEachTick(() -> {
            if (System.nanoTime() - started > java.time.Duration.ofSeconds(20).toNanos()) {
                resident.discard(); helper.fail("equipment native journal made no terminal progress"); return;
            }
            if (level.getEntity(resident.getUUID()) != resident) return;
            if (phase.get() == 0) {
                var transfer = FrontierV3EquipmentTransferOperation.prepare(level, world, issue, item, slot, physical, resident, 1, 1);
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
                var transfer = FrontierV3EquipmentTransferOperation.prepare(level, world, returned,
                        item.withCustody(new InventoryCustody.Actor(actor)), slot, physical, resident, 1, 1);
                var result = transfer.apply(level, () -> true);
                if (result.pending()) return;
                helper.assertTrue(result.complete(), "return must reach a witnessed terminal result: " + result);
                helper.assertValueEqual(transfer.apply(level, () -> true).status(), FrontierV3MinecraftOperation.Status.OBSERVED,
                        "return retry observes the same attempt");
                var changed = FrontierV3EquipmentTransferOperation.prepare(level, world, returned,
                        item.withCustody(new InventoryCustody.Actor(actor)), slot, physical, resident, 1, 2);
                helper.assertValueEqual(changed.apply(level, () -> true).status(), FrontierV3MinecraftOperation.Status.AMBIGUOUS,
                        "a successor storage epoch cannot adopt the earlier operation");
                helper.assertTrue(resident.getMainHandItem().isEmpty() && FrontierV3ExactItemPresentation.exactMatch(chest.getItem(0), item),
                        "one exact returned stack survives duplicate and foreign-epoch requests");
                resident.discard(); helper.succeed();
            }
        });
    }

    private static PhysicalIntent journalIntent(boolean returning, SubjectId actor,
            SubjectId duty, SubjectId home, SubjectId container, SubjectId item) {
        var roles = returning ? PhysicalIntentRoleBinding.guardEquipmentReturn(duty, actor, item, container)
                : PhysicalIntentRoleBinding.guardEquipmentIssue(duty, actor, item, container);
        var service = new EquipmentServiceRequest(
                new ServiceAccessDemand.Identity(
                    ServiceAccessDemand.Kind.GUARD_EQUIPMENT, duty, actor, container), 0);
        var id = new PhysicalIntentId("intent:native-equipment-journal-" + returning);
        var origin = new FixedPosition(FixedScalar.ZERO,
                FixedScalar.ZERO, FixedScalar.ZERO);
        return new PhysicalIntent(id,
                returning ? PhysicalIntentKind.EQUIPMENT_RETURN : PhysicalIntentKind.EQUIPMENT_ISSUE,
                PhysicalIntentStatus.RUNNING, home, roles, origin, 0,
                returning ? PhysicalPostcondition.EQUIPMENT_RETURNED_OBSERVED : PhysicalPostcondition.EQUIPMENT_ISSUED_OBSERVED,
                java.util.Optional.empty(), returning ? java.util.Optional.of(new PhysicalContainerSlot(container, 0)) : java.util.Optional.empty(),
                java.util.Optional.empty(), PhysicalIntentLifecycleOwner.GUARD_DUTY,
                java.util.Optional.empty(), java.util.Optional.of(service));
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
