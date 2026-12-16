package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.storage.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3OperationStorageGameTests {
    private FrontierV3OperationStorageGameTests() { }
    @GameTest(batch = "pm-frontier-v3-shared-storage", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void mealDepartureFindsAttemptedFoodByItsNativeKey(GameTestHelper helper) {
        var level = helper.getLevel(); var point = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(point, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(point); chest.setItem(0, new ItemStack(Items.BREAD, 7));
        var port = FrontierV3OperationBlockEntityParticipant.current(chest);
        var ledger = FrontierV3OperationLedger.get(level);
        for (var phase : List.of(io.farfrontier.palemirror.frontier.v3.model.ResidentMeal.Phase.TAKE,
                io.farfrontier.palemirror.frontier.v3.model.ResidentMeal.Phase.CONSUME)) {
            var owner = new SubjectId("test:meal-departure-" + phase.name().toLowerCase(Locale.ROOT));
            var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(owner,
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, new SubjectId("claim:meal-departure"), 1);
            var step = new io.farfrontier.palemirror.frontier.v3.model.ResidentMealPhysicalStep(phase,
                    phase == io.farfrontier.palemirror.frontier.v3.model.ResidentMeal.Phase.TAKE ? 0 : -1, 1,
                    2, phase == io.farfrontier.palemirror.frontier.v3.model.ResidentMeal.Phase.TAKE ? 3 : 0, 1, execution);
            var protocol = phase == io.farfrontier.palemirror.frontier.v3.model.ResidentMeal.Phase.TAKE
                    ? FrontierV3OperationReceipt.Protocol.MEAL_TAKE : FrontierV3OperationReceipt.Protocol.MEAL_CONSUME;
            var key = FrontierV3ResidentMealNativeOperation.key(owner, step);
            var prepared = new io.farfrontier.palemirror.frontier.v3.model.ResidentMealHotEffectPrepared(owner, step);
            helper.assertFalse(key.equals(FrontierV3OperationConfirmation.fingerprint(prepared)),
                    "the food operation has its own declared identity, independent of the joint pose payload");
            var declaration = new FrontierV3OperationReceipt.Declaration(protocol, owner, key, "exact-food", Set.of(port.identity()));
            var operation = ledger.prepare(declaration); ledger.setDirty();
            helper.assertTrue(ledger.beginAttempt(operation.ticket()), "consume the one admitted attempt");
            helper.assertTrue(FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, owner, key).isEmpty(),
                    "an attempted food operation is retained, never mistaken for an unissued preparation");
            helper.assertFalse(ledger.require(operation.ticket()).cancelled(), "departure cannot erase an attempted effect");
            // This test issued no mutation: the still-live callback can positively refuse.
            helper.assertTrue(ledger.rejectCurrentAttempt(operation.ticket()), "the known no-op callback refuses its own attempt");
            ledger.finishAttempt(operation.ticket()); ledger.acknowledgeOwner(operation.ticket());
        }
        helper.assertTrue(chest.getItem(0).getCount() == 7, "recovery never replays or fabricates consumption");
        helper.succeed();
    }
    @GameTest(batch = "pm-frontier-v3-shared-storage", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void ownerPreparationCanDrainOnlyBeforeItsNativeAttempt(GameTestHelper helper) {
        var level = helper.getLevel(); var point = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(point, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(point); chest.setItem(0, new ItemStack(Items.STONE_HOE));
        var port = FrontierV3OperationBlockEntityParticipant.current(chest);
        var owner = new SubjectId("test:unused-equipment");
        var operationKey = UUID.randomUUID().toString();
        var protocol = FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER;
        var unissued = FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, owner, operationKey);
        helper.assertTrue(unissued.isPresent() && unissued.orElseThrow().cancelledTicket().isEmpty(),
                "a domain-only preparation has no issued physical action to replay or discard");
        var ledger = FrontierV3OperationLedger.get(level);
        var declaration = new FrontierV3OperationReceipt.Declaration(protocol, owner, operationKey, "fixture:unchanged-tool", Set.of(port.identity()));
        var operation = ledger.prepare(declaration); ledger.setDirty();
        var cancelled = FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, owner, operationKey);
        helper.assertTrue(cancelled.isPresent() && cancelled.orElseThrow().cancelledTicket().equals(Optional.of(operation.ticket()))
                        && ledger.require(operation.ticket()).cancelled(), "an issued unused action retains its exact cancellation ticket");
        var attemptedOwner = new SubjectId("test:attempted-equipment");
        var attempted = ledger.prepare(new FrontierV3OperationReceipt.Declaration(protocol, attemptedOwner, operationKey, "fixture:unchanged-tool", Set.of(port.identity())));
        ledger.setDirty(); helper.assertTrue(ledger.beginAttempt(attempted.ticket()), "consume the one physical attempt");
        helper.assertTrue(FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, attemptedOwner, operationKey).isEmpty(),
                "matching original inventory is never evidence that a recovered/attempted effect did not happen");
        helper.assertTrue(chest.getItem(0).is(Items.STONE_HOE) && !ledger.require(attempted.ticket()).cancelled(),
                "negative recovery neither mutates inventory nor forgets an ambiguous operation");
        // No inventory callback ran in this fixture. Finish that known live refusal;
        // recovery is never allowed to invent the same evidence after a crash.
        helper.assertTrue(ledger.rejectCurrentAttempt(attempted.ticket()), "the live no-op attempt supplies its positive refusal");
        ledger.finishAttempt(attempted.ticket());
        ledger.acknowledgeOwner(attempted.ticket()); ledger.acknowledgeOwner(operation.ticket());
        helper.assertTrue(ledger.pendingCount() == 0, "both exact fixture operations reach terminal acknowledgement");
        helper.succeed();
    }
    @GameTest(batch = "pm-frontier-v3-player-withdrawal", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 40)
    public static void sealedCancellationNeverRunsTheNativeCallbackOrPretendsItWasApplied(GameTestHelper helper) {
        var level = helper.getLevel(); var point = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(point, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(point); chest.setItem(0, new ItemStack(Items.BREAD, 7));
        var port = FrontierV3OperationBlockEntityParticipant.current(chest);
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MEAL_TAKE,
                new SubjectId("test:cancelled-take"), UUID.randomUUID().toString(), "seven-bread", Set.of(port.identity()));
        var operations = FrontierV3OperationLedger.get(level); var operation = operations.prepare(declaration);
        helper.assertTrue(operations.sealUnattemptedCancellation(operation.ticket()), "cancel only the positively unattempted native effect");
        operations.setDirty(); var calls = new java.util.concurrent.atomic.AtomicInteger();
        var result = FrontierV3MinecraftOperation.apply(level, declaration, List.of(port), () -> chest.getItem(0).getCount() == 7,
                FrontierV3NativeEffect.observed(() -> { calls.incrementAndGet(); chest.getItem(0).shrink(1); return true; }), () -> chest.getItem(0).getCount() == 6);
        helper.assertTrue(result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && calls.get() == 0
                && chest.getItem(0).getCount() == 7 && operations.require(operation.ticket()).applied().isEmpty(),
                "same matching before-image cannot execute a sealed cancellation");
        helper.assertTrue(FrontierV3MinecraftOperation.observe(level, declaration, List.of(port), () -> true).orElseThrow().status()
                == FrontierV3MinecraftOperation.Status.NOT_APPLIED, "even a permissive after predicate cannot turn cancellation into an applied receipt");
        helper.succeed();
    }
}
