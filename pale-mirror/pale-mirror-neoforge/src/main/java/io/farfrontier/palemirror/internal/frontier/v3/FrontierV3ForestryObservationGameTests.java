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

    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void aTreeFelledUnseenTakesItsCrownAlong(GameTestHelper helper) {
        var column=new ForestRegion(0,0);var chunk=new net.minecraft.world.level.ChunkPos(0,0);
        var raw=savedAir(chunk);var origin=new BlockPosition(4,68,5);var neighbour=new BlockPosition(12,68,5);
        var material=FrontierV3MinecraftBlockExtraction.describe(Blocks.OAK_LOG.defaultBlockState());
        var logs=new HashMap<BlockPosition,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        var saved=new HashMap<Integer,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        for(int y=0;y<5;y++){logs.put(origin.offset(0,y,0),material);saved.put(y,material);}
        var declared=new TreeDescriptor(new TreeId(UUID.randomUUID()),1,"minecraft:tree_feature","minecraft:oak",origin,TreeBlocks.capture(origin,logs));
        var before=new FrontierV3StoredBlockImage(raw,chunk);
        for(int y=0;y<5;y++){before.set(origin.offset(0,y,0),Blocks.OAK_LOG.defaultBlockState());before.set(neighbour.offset(0,y,0),Blocks.OAK_LOG.defaultBlockState());}
        // Two crowns that touch: each leaf knows its distance from the nearer trunk, as generation leaves it.
        for(int x=1;x<=15;x++)for(int z=1;z<=9;z++){
            int own=Math.abs(x-4)+Math.abs(z-5),other=Math.abs(x-12)+Math.abs(z-5),near=Math.min(own,other);
            if(near>0&&near<=4)before.set(new BlockPosition(x,72,z),leaf(near,false));
        }
        var built=origin.offset(0,5,0);before.set(built,leaf(1,true));

        var tree=felled(ForestTree.initial(declared));
        var frozen=new io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface(tree.reference(),1,saved,Set.of(),true).beginLoad(tree,column);
        var shown=new FrontierV3StoredForestryImage(before.image(),column).project(tree,frozen);
        var after=new FrontierV3StoredBlockImage(shown.raw(),chunk);
        helper.assertTrue(logs.keySet().stream().allMatch(log->after.block(log).isAir()),"the trunk is gone");
        for(var spot:List.of(origin.offset(1,4,0),origin.offset(-1,4,0),origin.offset(0,4,2),origin.offset(-2,4,1)))
            helper.assertTrue(after.block(spot).isAir(),"no leaf hangs where nothing holds it: "+spot);
        for(var spot:List.of(neighbour.offset(1,4,0),neighbour.offset(-1,4,0),neighbour.offset(0,4,-3),neighbour.offset(-3,4,0)))
            helper.assertTrue(after.block(spot).is(Blocks.OAK_LEAVES),"the next tree keeps its crown: "+spot);
        // Six leaf steps from the next trunk is as far as it holds, exactly as in the native game.
        var held=after.block(origin.offset(2,4,0));
        helper.assertTrue(held.is(Blocks.OAK_LEAVES) && held.getValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE)==6,"a leaf within reach of the next trunk hangs on to it");
        helper.assertTrue(after.block(built).is(Blocks.OAK_LEAVES),"leaves somebody placed stay");
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=60)
    public static void leavesLeftByAnUnseenCutLearnThatNothingHoldsThem(GameTestHelper helper) {
        var level=helper.getLevel();var trunk=helper.absolutePos(new BlockPos(1,3,1));var near=trunk.above();var far=near.above();
        level.setBlock(trunk,Blocks.OAK_LOG.defaultBlockState(),2);
        level.setBlock(near,leaf(1,false),2);level.setBlock(far,leaf(2,false),2);
        // The private edit: the log vanishes without telling its neighbours.
        var chunk=level.getChunkAt(trunk);
        chunk.getSection(chunk.getSectionIndex(trunk.getY())).setBlockState(trunk.getX()&15,trunk.getY()&15,trunk.getZ()&15,Blocks.AIR.defaultBlockState());
        var woken=FrontierV3SourceChunkAdmission.wakeFoliage(level.getGameTime(),chunk,
                Map.of(new BlockPosition(trunk.getX(),trunk.getY(),trunk.getZ()),Blocks.AIR.defaultBlockState()));
        helper.assertTrue(woken==1,"only the leaf that touched the log is asked");
        helper.succeedWhen(()->{for(var at:List.of(near,far)) {
            var state=level.getBlockState(at);
            helper.assertTrue(state.isAir() || state.getValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE)==7,"the leaf still counts on a trunk that is gone: "+at);
        }});
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void aFelledTreeShowsASaplingOnLoadingOnlyWhereItCanStand(GameTestHelper helper) {
        var column=new ForestRegion(0,0);var chunk=new net.minecraft.world.level.ChunkPos(0,0);var origin=new BlockPosition(8,68,8);
        for(var soil:List.of(Blocks.DIRT,Blocks.STONE_BRICKS)) {
            var before=new FrontierV3StoredBlockImage(savedAir(chunk),chunk);before.set(origin.offset(0,-1,0),soil.defaultBlockState());
            for(int y=0;y<5;y++)before.set(origin.offset(0,y,0),Blocks.OAK_LOG.defaultBlockState());
            var tree=felled(ForestTree.initial(oak(origin)));var saved=new HashMap<Integer,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
            for(int log=0;log<5;log++)saved.put(log,tree.declaration().logs().block(log));
            var frozen=new io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface(tree.reference(),1,saved,Set.of(),true,true).beginLoad(tree,column);
            var shown=new FrontierV3StoredForestryImage(before.image(),column).project(tree,frozen);
            var after=new FrontierV3StoredBlockImage(shown.raw(),chunk);
            helper.assertTrue(after.block(origin).is(soil==Blocks.DIRT?Blocks.OAK_SAPLING:Blocks.OAK_LOG) && after.block(origin.offset(0,1,0)).isAir(),"root on "+soil+" shows "+after.block(origin));
            helper.assertTrue(shown.conflicts().isEmpty()==(soil==Blocks.DIRT),"a place without soil loses its planting");
            helper.assertTrue(!frozen.loaded(tree,column,shown.presented(),shown.conflicts()).source().felled()==(soil!=Blocks.DIRT),"the owner agrees with the world");
        }
        helper.succeed();
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=40)
    public static void aSaplingInSightIsSetAndGrowsIntoTheSameTreeOnlyWithRoom(GameTestHelper helper) {
        var level=helper.getLevel();var at=helper.absolutePos(new BlockPos(1,12,1));level.setBlock(at.below(),Blocks.DIRT.defaultBlockState(),3);
        var origin=new BlockPosition(at.getX(),at.getY(),at.getZ());var tree=felled(ForestTree.initial(oak(origin)));
        var saved=new HashMap<Integer,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        for(int log=0;log<5;log++)saved.put(log,io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface.AIR);
        var home=new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1");
        var area=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("area:forestry"),
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.FORESTRY,
                new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(origin,origin.offset(0,4,0)),Set.of(home));
        var source=new io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryOwnerState.Source(tree,
                new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(area.kind(),area.id()),area,
                new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant(area.id(),area.kind(),home,1),
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface(tree.reference(),1,saved,Set.of(),false,true)),Optional.of(1L));
        var set=FrontierV3TreeSaplings.plant(level,source);
        helper.assertTrue(level.getBlockState(at).is(Blocks.OAK_SAPLING) && set.orElseThrow() instanceof io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryOwnerState.SaplingsShown,
                "a real sapling stands at the root, not "+level.getBlockState(at)+" on "+level.getBlockState(at.below())+": "+set.orElseThrow().getClass().getSimpleName());
        level.setBlock(at.above(3),Blocks.GLASS.defaultBlockState(),3);
        helper.assertTrue(!FrontierV3TreeSaplings.grow(level,tree.declaration()) && level.getBlockState(at).is(Blocks.OAK_SAPLING),"a covered sapling waits");
        level.setBlock(at.above(3),Blocks.AIR.defaultBlockState(),3);
        helper.assertTrue(FrontierV3TreeSaplings.grow(level,tree.declaration()),"with room it grows");
        for(int y=0;y<5;y++)helper.assertTrue(level.getBlockState(at.above(y)).is(Blocks.OAK_LOG),"log "+y);
        helper.assertTrue(level.getBlockState(at.above(5)).is(Blocks.OAK_LEAVES),"the crown closes over the trunk");
        level.setBlock(at,Blocks.STONE.defaultBlockState(),3);
        helper.assertTrue(FrontierV3TreeSaplings.plant(level,source).orElseThrow() instanceof io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryOwnerState.SaplingLost
                && level.getBlockState(at).is(Blocks.STONE),"a place somebody built on is given up, not overwritten");
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)for(int y=-1;y<=6;y++)level.setBlock(at.offset(x,y,z),Blocks.AIR.defaultBlockState(),2);
        helper.succeed();
    }
    /** Without this the native decay of a crown would hand out saplings the woodcutter was already credited with. */
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=20)
    public static void decayingLeavesAndNativeGrowthPassThroughTheirEvents(GameTestHelper helper) {
        var level=helper.getLevel();var at=helper.absolutePos(new BlockPos(1,2,1));var drops=new int[1];var growth=new int[1];
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockDropsEvent> fallen=event->{if(event.getBreaker()==null && event.getPos().equals(at))drops[0]++;};
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockGrowFeatureEvent> grown=event->{if(event.getPos().equals(at)){growth[0]++;event.setCanceled(true);}};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.BlockDropsEvent.class,fallen);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.BlockGrowFeatureEvent.class,grown);
        try {
            level.setBlock(at,leaf(7,false),2);level.getBlockState(at).randomTick(level,at,level.random);
            level.setBlock(at.below(),Blocks.DIRT.defaultBlockState(),3);
            var sapling=Blocks.OAK_SAPLING.defaultBlockState().setValue(net.minecraft.world.level.block.SaplingBlock.STAGE,1);level.setBlock(at,sapling,2);
            ((net.minecraft.world.level.block.SaplingBlock)Blocks.OAK_SAPLING).advanceTree(level,at,sapling,level.random);
            helper.assertTrue(drops[0]==1,"a decaying leaf announces its drops");
            helper.assertTrue(growth[0]==1 && level.getBlockState(at).is(Blocks.OAK_SAPLING),"native growth can be held back");
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(fallen);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(grown);
            level.setBlock(at,Blocks.AIR.defaultBlockState(),2);
        }
        helper.succeed();
    }
    private static TreeDescriptor oak(BlockPosition origin) {
        var material=FrontierV3MinecraftBlockExtraction.describe(Blocks.OAK_LOG.defaultBlockState());
        var logs=new HashMap<BlockPosition,io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block>();
        for(int y=0;y<5;y++)logs.put(origin.offset(0,y,0),material);
        return new TreeDescriptor(new TreeId(UUID.randomUUID()),1,"minecraft:tree_feature","minecraft:oak",origin,TreeBlocks.capture(origin,logs));
    }
    private static ForestTree felled(ForestTree tree) {
        for(int log=0;log<tree.declaration().logs().size();log++)tree=tree.extract(log,"test-cut:"+log);
        return tree;
    }
    private static net.minecraft.world.level.block.state.BlockState leaf(int distance,boolean placed) {
        return Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE,distance)
                .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,placed);
    }
    private static net.minecraft.nbt.CompoundTag savedAir(net.minecraft.world.level.ChunkPos chunk) {
        var air=new net.minecraft.nbt.CompoundTag();air.putString("Name","minecraft:air");
        var palette=new net.minecraft.nbt.ListTag();palette.add(air);
        var states=new net.minecraft.nbt.CompoundTag();states.put("palette",palette);
        var section=new net.minecraft.nbt.CompoundTag();section.putByte("Y",(byte)4);section.put("block_states",states);
        var sections=new net.minecraft.nbt.ListTag();sections.add(section);
        var raw=new net.minecraft.nbt.CompoundTag();raw.putInt("xPos",chunk.x);raw.putInt("zPos",chunk.z);raw.put("sections",sections);
        return raw;
    }
}
