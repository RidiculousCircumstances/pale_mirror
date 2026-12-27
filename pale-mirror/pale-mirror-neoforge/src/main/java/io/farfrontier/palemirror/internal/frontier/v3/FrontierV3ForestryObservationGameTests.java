package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ForestryObservationGameTests {
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void initialClearancePreflightRejectsChangedSourcesAndAcceptsOnlyTheExactAppliedPostimage(GameTestHelper helper) {
        var level=helper.getLevel();var at=helper.absolutePos(new BlockPos(1,1,1));
        level.setBlock(at,Blocks.ACACIA_LEAVES.defaultBlockState(),3);
        var before=FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(at));var after=Blocks.AIR.defaultBlockState();
        FrontierV3NaturalGenesis.requirePreimage(at,level.getBlockState(at),after,before);
        for(var changed:List.of(Blocks.STONE.defaultBlockState(),Blocks.CHEST.defaultBlockState())) {
            level.setBlock(at,changed,3);boolean rejected=false;
            try {FrontierV3NaturalGenesis.requirePreimage(at,level.getBlockState(at),after,before);}
            catch(IllegalStateException drift) {rejected=true;}
            helper.assertTrue(rejected && level.getBlockState(at).equals(changed),"changed or block-entity source is rejected without a repair write");
        }
        // This input represents an already applied cell on restart; it is not evidence of applying the plan.
        level.setBlock(at,after,3);
        FrontierV3NaturalGenesis.requirePreimage(at,level.getBlockState(at),after,before);
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void nativeTimberRecipesAndFuelMatchTheInstalledCraftingOwner(GameTestHelper helper) {
        FrontierV3NativeProductionDefinitions.validate(helper.getLevel().getServer(),
                io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets.installed("frontier-v3-natural-world-r39").production());
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void freshTreeNeedsEveryCurrentLogAndNeverLoadsMissingSourceChunks(GameTestHelper helper) {
        var level=helper.getLevel();var at=helper.absolutePos(new BlockPos(1,1,1));
        level.setBlock(at,Blocks.ACACIA_LOG.defaultBlockState(),3);
        level.setBlock(at.above(),Blocks.ACACIA_LOG.defaultBlockState(),3);
        var origin=new BlockPosition(at.getX(),at.getY(),at.getZ());
        var material=FrontierV3MinecraftBlockExtraction.describe(Blocks.ACACIA_LOG.defaultBlockState());
        var tree=new TreeDescriptor(new TreeId(UUID.randomUUID()),1,"minecraft:tree_feature","minecraft:acacia",origin,
                TreeBlocks.capture(origin,Map.of(origin,material,origin.offset(0,1,0),material)));
        helper.assertTrue(FrontierV3ForestryObservation.currentTree(level,tree)==FrontierV3ForestryObservation.TreeReading.CURRENT,
                "an intact captured native tree supplies current physical knowledge");
        var cell=new io.farfrontier.palemirror.frontier.v3.model.GrayboxCell(origin,
                new io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTarget(
                        io.farfrontier.palemirror.frontier.v3.model.PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                        new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:forest-fixture")),
                new io.farfrontier.palemirror.frontier.v3.model.StructureMaterial.Authored(
                        FrontierV3BlockStates.describe(Blocks.ACACIA_LOG.defaultBlockState()),"minecraft:acacia_log"),
                io.farfrontier.palemirror.frontier.v3.model.GrayboxSemanticPart.WALL);
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        chunk.setData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES,Optional.of(
                new FrontierV3GeneratedStructures("pale_mirror:natural_structures_v1","fixture",level.getSeed(),Map.of(at,cell))));
        helper.assertTrue(FrontierV3ForestryObservation.currentTree(level,tree)==FrontierV3ForestryObservation.TreeReading.CHANGED,
                "same-looking authored timber never becomes biological harvest rights from old metadata");
        chunk.setData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES,Optional.empty());
        level.setBlock(at.above(),Blocks.AIR.defaultBlockState(),3);
        helper.assertTrue(FrontierV3ForestryObservation.currentTree(level,tree)==FrontierV3ForestryObservation.TreeReading.CHANGED
                && level.getBlockState(at.above()).isAir(),"old generation metadata cannot invent a log removed by initial fabric or a player");
        var far=origin.offset(1_000_000,0,1_000_000);
        var unknown=new TreeDescriptor(new TreeId(UUID.randomUUID()),1,"minecraft:tree_feature","minecraft:acacia",far,
                TreeBlocks.capture(far,Map.of(far,material)));
        helper.assertTrue(level.getChunkSource().getChunkNow(far.x()>>4,far.z()>>4)==null,"negative fixture starts outside loaded source chunks");
        helper.assertTrue(FrontierV3ForestryObservation.currentTree(level,unknown)==FrontierV3ForestryObservation.TreeReading.UNLOADED
                && level.getChunkSource().getChunkNow(far.x()>>4,far.z()>>4)==null,"missing source stays unknown without loading a chunk");
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void aTreeGrownUnseenAppearsWithItsCrownAndLeavesForeignBlocksAlone(GameTestHelper helper) {
        var air=new net.minecraft.nbt.CompoundTag();air.putString("Name","minecraft:air");
        var palette=new net.minecraft.nbt.ListTag();palette.add(air);
        var states=new net.minecraft.nbt.CompoundTag();states.put("palette",palette);
        var section=new net.minecraft.nbt.CompoundTag();section.putByte("Y",(byte)4);section.put("block_states",states);
        var sections=new net.minecraft.nbt.ListTag();sections.add(section);
        var raw=new net.minecraft.nbt.CompoundTag();raw.putInt("xPos",0);raw.putInt("zPos",0);raw.put("sections",sections);
        var column=new ForestRegion(0,0);var chunk=new net.minecraft.world.level.ChunkPos(0,0);
        var origin=new BlockPosition(8,68,8);var material=FrontierV3MinecraftBlockExtraction.describe(Blocks.OAK_LOG.defaultBlockState());
        var logs=new HashMap<BlockPosition,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        var saved=new HashMap<Integer,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        for(int y=0;y<5;y++){logs.put(origin.offset(0,y,0),material);saved.put(y,io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface.AIR);}
        var first=new TreeDescriptor(new TreeId(UUID.randomUUID()),1,"minecraft:tree_feature","minecraft:oak",origin,TreeBlocks.capture(origin,logs));
        var tree=ForestTree.initial(first.nextGeneration());
        var frozen=new io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface(tree.reference(),2,saved,Set.of(),true).beginLoad(tree,column);
        var stranger=origin.offset(1,4,0);var before=new FrontierV3StoredBlockImage(raw,chunk);
        before.set(stranger,Blocks.GLASS.defaultBlockState());

        var shown=new FrontierV3StoredForestryImage(before.image(),column).project(tree,frozen);
        var after=new FrontierV3StoredBlockImage(shown.raw(),chunk);
        helper.assertTrue(shown.conflicts().isEmpty() && shown.presented().size()==5 && logs.keySet().stream().allMatch(log->after.block(log).is(Blocks.OAK_LOG)),
                "every grown log is shown");
        helper.assertTrue(after.block(stranger).is(Blocks.GLASS),"a stranger's block in the crown stays");
        var leaf=after.block(origin.offset(-1,4,0));
        helper.assertTrue(leaf.is(Blocks.OAK_LEAVES) && !leaf.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT),"the crown is natural foliage");
        helper.assertTrue(after.block(origin.offset(1,0,0)).isAir(),"the trunk foot stays open for the woodcutter");
        helper.assertTrue(frozen.loaded(tree,column,shown.presented(),Set.of()).surface().loading().isEmpty(),"the owner accepts what was shown");
        helper.succeed();
    }
}
