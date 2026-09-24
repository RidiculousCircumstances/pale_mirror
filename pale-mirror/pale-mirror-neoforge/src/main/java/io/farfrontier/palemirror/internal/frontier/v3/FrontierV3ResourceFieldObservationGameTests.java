package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCellTransition;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldPhysicalSurface;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/** Native evidence for the read-only, one-cell loaded-world classification seam. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ResourceFieldObservationGameTests {
    private static final SubjectId SITE = new SubjectId("site:field-observation-test");
    private FrontierV3ResourceFieldObservationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 30)
    public static void loadedCellIsTypedWithoutAdoptingForeignBlocksOrLoadingAnotherChunk(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 0, 4));
        BlockPos crop = soil.above();
        level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 5), 3);
        helper.runAtTickTime(1, () -> {
            var cell = cell(1, soil);
            var observed = FrontierV3ResourceFieldObservation.read(level, cell, "native:loaded-cell");
            helper.assertTrue(observed instanceof FrontierV3ResourceFieldObservation.Owned owned
                            && owned.condition().soil() == ResourceFieldCycle.Soil.FARMLAND
                            && owned.condition().crop() == ResourceFieldCycle.Crop.GROWING
                            && owned.condition().growthStage() == 5,
                    "loaded wheat must retain its exact growth stage without claiming yield");

            level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
            var missing = FrontierV3ResourceFieldObservation.read(level, cell, "native:crop-removed");
            helper.assertTrue(missing instanceof FrontierV3ResourceFieldObservation.Owned owned
                            && owned.condition().crop() == ResourceFieldCycle.Crop.ABSENT,
                    "one missing crop is a local owned-state observation, not field destruction");

            level.setBlock(crop, Blocks.STONE.defaultBlockState(), 3);
            var foreign = FrontierV3ResourceFieldObservation.read(level, cell, "native:foreign-crop");
            helper.assertTrue(foreign instanceof FrontierV3ResourceFieldObservation.Foreign incident
                            && incident.incident().observedCrop().getString("Name").equals("minecraft:stone")
                            && incident.incident().causationId().equals("native:foreign-crop"),
                    "a foreign block retains its exact NBT identity and cause, never an inferred owned crop");
            helper.assertTrue(level.getBlockState(crop).is(Blocks.STONE), "read-only inspection must not repair the foreign block");

            BlockPos far = soil.offset(512, 0, 512);
            helper.assertFalse(level.hasChunkAt(far), "the off-fixture cell must start unloaded");
            var unloaded = FrontierV3ResourceFieldObservation.read(level, cell(2, far), "native:unloaded-cell");
            helper.assertTrue(unloaded == FrontierV3ResourceFieldObservation.Unloaded.INSTANCE
                            && !level.hasChunkAt(far),
                    "unloaded inspection must neither load nor classify the remote cell");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 30)
    public static void onlyActualLoadedWorldStepsAdvanceTheDurableCellCursor(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 0, 4));
        BlockPos crop = soil.above();
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var id = cell.id();
        var dirt = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.DIRT,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var bare = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var planted = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.GROWING, 0);
        level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            var pending = FrontierV3ResourceFieldWitness.claimed(SITE, ResourceFieldPhysicalSurface.restore(
                    layout, Map.of(id, dirt))).begin(ResourceFieldCellTransition.between(1, id, dirt, planted),
                    "farmer:native:till-plant");
            var before = FrontierV3ResourceFieldObservation.observe(level, SITE, pending, layout, id, "native:before-till");
            helper.assertTrue(before.disposition() == FrontierV3ResourceFieldObservation.Disposition.CURRENT
                            && rejects(() -> pending.confirm(id, before)),
                    "unchanged loaded world cannot advance a durable physical cursor");
            level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
            var observedSoil = FrontierV3ResourceFieldObservation.observe(level, SITE, pending, layout, id, "native:tilled");
            helper.assertTrue(observedSoil.disposition() == FrontierV3ResourceFieldObservation.Disposition.NEXT_STEP_APPLIED,
                    "actual tilling must be identified as the next physical step");
            var one = FrontierV3ResourceFieldWitness.read(pending.confirm(id, observedSoil).write());
            helper.assertTrue(one.cell(id).committed().equals(bare)
                            && one.cell(id).pending().orElseThrow().completedSteps() == 1
                            && rejects(() -> one.confirm(id, observedSoil)),
                    "restart retains the soil-only prefix and rejects the stale review");
            level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            var observedCrop = FrontierV3ResourceFieldObservation.observe(level, SITE, one, layout, id, "native:planted");
            var complete = FrontierV3ResourceFieldWitness.read(one.confirm(id, observedCrop).write());
            helper.assertTrue(complete.cell(id).committed().equals(planted)
                            && complete.cell(id).pending().isEmpty(),
                    "the second actual block write closes the exact retained effect without replay");
            helper.succeed();
        });
    }

    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft",
            template = "bastion/mobs/empty", timeoutTicks = 30)
    public static void restartAfterBothPhysicalWritesCanConfirmTheExactLaterPrefix(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos soil = helper.absolutePos(new BlockPos(4, 0, 4));
        BlockPos crop = soil.above();
        var cell = cell(1, soil);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var dirt = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.DIRT,
                ResourceFieldCycle.Crop.ABSENT, 0);
        var planted = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND,
                ResourceFieldCycle.Crop.GROWING, 0);
        level.setBlock(soil, Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(crop, Blocks.AIR.defaultBlockState(), 3);
        helper.runAtTickTime(1, () -> {
            var persistedBeforeEffect = FrontierV3ResourceFieldWitness.read(FrontierV3ResourceFieldWitness.claimed(SITE,
                    ResourceFieldPhysicalSurface.restore(layout, Map.of(cell.id(), dirt)))
                    .begin(ResourceFieldCellTransition.between(1, cell.id(), dirt, planted),
                            "farmer:native:crash-after-both-writes").write());
            level.setBlock(soil, Blocks.FARMLAND.defaultBlockState(), 3);
            level.setBlock(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 0), 3);
            var observed = FrontierV3ResourceFieldObservation.observe(level, SITE, persistedBeforeEffect, layout, cell.id(),
                    "native:crash-recovery");
            helper.assertTrue(observed.disposition() == FrontierV3ResourceFieldObservation.Disposition.LATER_STEP_APPLIED
                            && observed.completedSteps() == 2,
                    "the exact naturally loaded terminal block state must identify the later committed prefix");
            var recovered = FrontierV3ResourceFieldWitness.read(persistedBeforeEffect.confirm(cell.id(), observed).write());
            helper.assertTrue(recovered.cell(cell.id()).committed().equals(planted)
                            && recovered.cell(cell.id()).pending().isEmpty()
                            && rejects(() -> recovered.confirm(cell.id(), observed)),
                    "the crash bridge closes once and cannot replay the same observation");
            helper.succeed();
        });
    }

    private static boolean rejects(Runnable operation) {
        try { operation.run(); return false; }
        catch (IllegalArgumentException expected) { return true; }
    }

    private static ResourceFieldLayout.Cell cell(long id, BlockPos soil) {
        var support = SurfaceAnchor.at(soil.getX(), soil.getY(), soil.getZ());
        BlockPosition crop = support.support().offset(0, 1, 0);
        return new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(id), crop, support, support);
    }
}
