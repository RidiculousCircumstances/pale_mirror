package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/** Pre-admission native I/O window. Pumps chunk tasks, never gameplay or the resident clock. */
final class FrontierV3GenesisChunkWindow {
    private static final int BATCH=64;
    private static final net.minecraft.server.level.TicketType<UUID> TICKET=net.minecraft.server.level.TicketType.create("pale_mirror_preparation",UUID::compareTo);
    static void generate(ServerLevel level,List<Region> regions,Consumer<Region> visitor) {
        visit(level,regions,"generation",visitor,true);
    }
    static void visit(ServerLevel level,List<Region> regions,String phase,Consumer<Region> visitor) {
        visit(level,regions,phase,visitor,false);
    }
    private static int visit(ServerLevel level,List<Region> regions,String phase,Consumer<Region> visitor,boolean generation) {
        if(regions.size()>SurveyedTerrain.MAX_TILES || new HashSet<>(regions).size()!=regions.size())
            throw new IllegalArgumentException("unbounded or duplicate genesis chunk window");
        if(!level.getServer().isSameThread()) {
            long started=System.nanoTime();int peak=0;
            for(int offset=0;offset<regions.size();offset+=BATCH) {
                var batch=List.copyOf(regions.subList(offset,Math.min(offset+BATCH,regions.size())));
                peak=Math.max(peak,onServer(level,()->visit(level,batch,phase+"/window",visitor,generation)));
            }
            PaleMirrorMod.LOGGER.info("PMV3_NATURAL_WINDOW phase={} columns={} peakNativeLoaded={} elapsedMillis={}",phase,regions.size(),peak,(System.nanoTime()-started)/1_000_000);
            return peak;
        }
        if(!level.getServer().getPlayerList().getPlayers().isEmpty())
            throw new IllegalStateException("initial geography must precede player admission");
        long started=System.nanoTime();int peak=0;
        for(int offset=0;offset<regions.size();offset+=BATCH) {
            var batch=regions.subList(offset,Math.min(offset+BATCH,regions.size()));
            var ticket=UUID.randomUUID();
            try {
                for(var region:batch)level.getChunkSource().addRegionTicket(TICKET,new ChunkPos(region.x(),region.z()),0,ticket);
                if(generation)FrontierV3ChunkyPreparation.generate(level,batch);
                FrontierV3ChunkyPreparation.load(level,batch);
                peak=Math.max(peak,level.getChunkSource().getLoadedChunksCount());
                for(var region:batch)visitor.accept(region);
            } finally {
                for(var region:batch)level.getChunkSource().removeRegionTicket(TICKET,new ChunkPos(region.x(),region.z()),0,ticket);
                release(level,batch);
            }
        }
        PaleMirrorMod.LOGGER.info("PMV3_NATURAL_WINDOW phase={} columns={} peakNativeLoaded={} elapsedMillis={}",
                phase,regions.size(),peak,(System.nanoTime()-started)/1_000_000);
        return peak;
    }
    static <T> T onServer(ServerLevel level,java.util.function.Supplier<T> action) {
        if(level.getServer().isSameThread())return action.get();
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("native preparation cancelled");
        var submitted=level.getServer().submit(action);
        try {return submitted.get();}
        catch(InterruptedException interrupted){submitted.cancel(false);Thread.currentThread().interrupt();throw new java.util.concurrent.CancellationException("native preparation cancelled");}
        catch(java.util.concurrent.ExecutionException failure){throw new java.util.concurrent.CompletionException(failure.getCause());}
    }
    private static void release(ServerLevel level,List<Region> batch) {
        var chunks=level.getChunkSource();
        long deadline=System.nanoTime()+java.time.Duration.ofSeconds(30).toNanos();
        drainStartupTasks(level.getServer(),deadline);
        chunks.save(false);
        // UNKNOWN tickets expire strictly after their one-tick lifetime. One
        // purge is insufficient; native futures/unload callbacks may need more.
        do {
            chunks.tick(()->System.nanoTime()<deadline,false);
            for(int tasks=0;tasks<256 && chunks.pollTask();tasks++) { }
            drainStartupTasks(level.getServer(),deadline);
            if(batch.stream().allMatch(region->FrontierV3StoredTerrainInspection.unloaded(level,new ChunkPos(region.x(),region.z()))))return;
            if(System.nanoTime()>=deadline || Thread.currentThread().isInterrupted())
                throw new IllegalStateException("native genesis chunk window did not release its columns: "+batch);
            LockSupport.parkNanos(1_000_000L);
        } while(true);
    }
    /** Chunk generation/unload also posts ServerLevel notifications to the server queue.
     * A pre-admission window can now run inside an ordinary server task; its
     * callbacks still need managed service before that enclosing task returns.
     * This runs no world tick and discards no notification. */
    static void drainStartupTasks(net.minecraft.server.MinecraftServer server,long deadline) {
        var condition=new StartupDrainCondition(server::getPendingTasksCount,System::nanoTime,deadline);
        server.managedBlock(condition);
        if(condition.expired())throw new IllegalStateException("native genesis server notification deadline exceeded");
    }
    /** Retain why this particular task wait ended. Producers remain live after an empty observation. */
    static final class StartupDrainCondition implements java.util.function.BooleanSupplier {
        private final java.util.function.IntSupplier pending;
        private final java.util.function.LongSupplier now;
        private final long deadline;
        private boolean expired;
        StartupDrainCondition(java.util.function.IntSupplier pending,java.util.function.LongSupplier now,long deadline) {
            this.pending=pending;this.now=now;this.deadline=deadline;
        }
        public boolean getAsBoolean() {
            if(pending.getAsInt()==0)return true;
            expired=now.getAsLong()>=deadline;
            return expired;
        }
        boolean expired(){return expired;}
    }
    private FrontierV3GenesisChunkWindow() { }
}
