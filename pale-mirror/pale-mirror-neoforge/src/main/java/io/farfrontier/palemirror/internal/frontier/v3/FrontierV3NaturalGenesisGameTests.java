package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Native pre-admission save/unload, not resident or economic acceptance. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3NaturalGenesisGameTests {
    @GameTest(batch="pm-frontier-v3-scene-local-navigation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=200)
    public static void naturalGenesisBatchesSaveAndReleaseWithoutAdvancingGameplay(GameTestHelper helper) {
        var level=helper.getLevel();long time=level.getGameTime();
        var notified=new java.util.concurrent.atomic.AtomicInteger();
        // Startup notifications use the SERVER task queue, not the chunk queue.
        // Keep the native chunk in the closure, matching ServerLevel's structure callback.
        var regions=new ArrayList<Region>();
        for(int x=512;x<577;x++)regions.add(new Region(x,512));
        var chunky=org.popcraft.chunky.ChunkyProvider.get();
        var world=new org.popcraft.chunky.platform.NeoForgeWorld(level);
        var foreign=new org.popcraft.chunky.GenerationTask(chunky,org.popcraft.chunky.Selection.builder(chunky,world).build());
        chunky.getGenerationTasks().put(world.getName(),foreign);
        try {
            boolean refused=false;
            try {FrontierV3ChunkyPreparation.generate(level,regions.subList(0,1));}
            catch(IllegalStateException expected){refused=true;}
            helper.assertTrue(refused && chunky.getGenerationTasks().get(world.getName())==foreign,"preparation must refuse without cancelling another Chunky task");
        } finally {chunky.getGenerationTasks().remove(world.getName(),foreign);}
        FrontierV3GenesisChunkWindow.generate(level,regions,region->{});
        var positions=new ArrayList<BlockPos>();
        FrontierV3GenesisChunkWindow.visit(level,regions,"native-check-write",region->{
            var position=new BlockPos(region.x()*16+8,level.getMinBuildHeight()+8,region.z()*16+8);
            level.setBlock(position,Blocks.GOLD_BLOCK.defaultBlockState(),2);positions.add(position);
            var chunk=level.getChunk(region.x(),region.z());
            var server=level.getServer();
            server.tell(new net.minecraft.server.TickTask(server.getTickCount(),()->{
                helper.assertTrue(chunk.getBlockState(position).is(Blocks.GOLD_BLOCK),"queued notification retains its exact native chunk");
                notified.incrementAndGet();
            }));
            FrontierV3GenesisChunkWindow.drainStartupTasks(server,System.nanoTime()+java.time.Duration.ofSeconds(30).toNanos());
        });
        helper.assertTrue(notified.get()==regions.size(),"every queued server notification must run before the next window");
        helper.assertTrue(level.getGameTime()==time,"chunk task pumping must not advance world gameplay");
        helper.assertTrue(regions.stream().allMatch(region->FrontierV3StoredTerrainInspection.unloaded(level,new ChunkPos(region.x(),region.z()))),
                "finished windows must release their own native columns, not only their ticket handles");
        FrontierV3GenesisChunkWindow.visit(level,regions,"native-check-reload",region->{
            var position=positions.get(region.x()-512);
            helper.assertTrue(level.getBlockState(position).is(Blocks.GOLD_BLOCK),"unload must retain the actual native write");
        });
        helper.assertTrue(level.getGameTime()==time,"reload must not tick the simulation");
        var asynchronous=new java.util.concurrent.CompletableFuture<Void>();
        Thread.ofVirtual().start(()-> {
            try {
                FrontierV3GenesisChunkWindow.visit(level,regions.subList(0,1),"native-check-coordinator",region->
                        helper.assertTrue(level.getBlockState(positions.getFirst()).is(Blocks.GOLD_BLOCK),"coordinator must read actual saved blocks on the server thread"));
                asynchronous.complete(null);
            }catch(Throwable error){asynchronous.completeExceptionally(error);}
        });
        helper.succeedWhen(()-> {
            helper.assertTrue(asynchronous.isDone(),"waiting for the background coordinator");asynchronous.join();
            helper.assertTrue(level.getGameTime()>time,"ordinary server ticks must continue between coordinator windows");
        });
    }
    private FrontierV3NaturalGenesisGameTests() { }
}
