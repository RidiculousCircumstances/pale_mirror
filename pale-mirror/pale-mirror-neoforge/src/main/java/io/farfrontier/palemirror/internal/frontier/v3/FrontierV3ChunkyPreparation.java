package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import net.minecraft.server.level.ServerLevel;
import org.popcraft.chunky.Chunky;
import org.popcraft.chunky.ChunkyProvider;
import org.popcraft.chunky.GenerationTask;
import org.popcraft.chunky.Selection;
import org.popcraft.chunky.platform.NeoForgeWorld;
import org.popcraft.chunky.shape.ShapeFactory;
import org.popcraft.chunky.util.Parameter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Thin native adapter; Chunky owns enumeration, concurrency and native chunk futures. */
final class FrontierV3ChunkyPreparation {
    private static final String SHAPE="pale_mirror_preparation";
    static {
        ShapeFactory.registerCustom(SHAPE,(selection,aligned)-> {
            if(!(selection.world() instanceof PreparationWorld world))throw new IllegalArgumentException("preparation shape requires its exact Chunky world");
            return (x,z)->world.columns.contains(new Region((int)Math.floor(x/16D),(int)Math.floor(z/16D)));
        });
    }
    static void generate(ServerLevel level,List<Region> columns) {
        if(columns.isEmpty())return;
        var chunky=provider(level);var world=new PreparationWorld(level,Set.copyOf(columns));
        if(chunky.getGenerationTasks().containsKey(world.getName()) || chunky.getTaskLoader().loadTask(world).filter(task->!task.isCancelled()).isPresent())
            throw new IllegalStateException("native preparation cannot replace an unfinished Chunky task");
        int minX=columns.stream().mapToInt(Region::x).min().orElseThrow(),maxX=columns.stream().mapToInt(Region::x).max().orElseThrow();
        int minZ=columns.stream().mapToInt(Region::z).min().orElseThrow(),maxZ=columns.stream().mapToInt(Region::z).max().orElseThrow();
        var selection=Selection.builder(chunky,world).shape(SHAPE).center((minX+(double)maxX)*8+8,(minZ+(double)maxZ)*8+8)
                .radiusX((maxX-(double)minX)*8).radiusZ((maxZ-(double)minZ)*8).pattern(Parameter.of("loop")).build();
        var task=new GenerationTask(chunky,selection);var enumerated=new CompletableFuture<Void>();
        var runner=new AtomicReference<Thread>();
        if(chunky.getGenerationTasks().putIfAbsent(world.getName(),task)!=null)throw new IllegalStateException("Chunky world task already owned");
        try {
            chunky.getScheduler().runTask(()-> {
                runner.set(Thread.currentThread());
                try {if(!world.cancelled)task.run();enumerated.complete(null);}catch(Throwable error){enumerated.completeExceptionally(error);}
                finally {runner.set(null);Thread.interrupted();}
            });
            // Chunky's finish event precedes its final in-flight callbacks. Its
            // atomic count advances after each native future, including skipped cells.
            await(level,()->world.failure.isDone() || enumerated.isCompletedExceptionally()
                    || enumerated.isDone() && task.getCount()==task.getChunkIterator().total());
            if(world.failure.isDone())world.failure.join();
            enumerated.join();
        } finally {
            world.cancelled=true;task.stop(true);
            var thread=runner.get();if(!enumerated.isDone() && thread!=null)thread.interrupt();
            try {
                // stop() does not drain Chunky's semaphore or pending native futures.
                // Per-column completion spans isGenerated(false) -> getChunkAtAsync.
                await(level,()->enumerated.isDone() && world.requests.values().stream().allMatch(CompletableFuture::isDone));
            } finally {chunky.getGenerationTasks().remove(world.getName(),task);}
        }
    }
    static void load(ServerLevel level,List<Region> columns) {
        provider(level);
        var world=new NeoForgeWorld(level);
        // Submit the complete bounded window before waiting for any member.
        var pending=columns.stream().map(column->world.getChunkAtAsync(column.x(),column.z())).toArray(CompletableFuture[]::new);
        var complete=CompletableFuture.allOf(pending);await(level,complete::isDone);complete.join();
        for(var column:columns)if(level.getChunkSource().getChunkNow(column.x(),column.z())==null)
            throw new IllegalStateException("Chunky completed without a FULL native chunk at "+column);
    }
    private static Chunky provider(ServerLevel level) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("native preparation outside server thread");
        if(!net.neoforged.fml.ModList.get().isLoaded("chunky"))throw new IllegalStateException("native geography preparation requires Chunky1.4.23");
        var chunky=ChunkyProvider.get();
        if(chunky==null || chunky.getApi().version()!=0)throw new IllegalStateException("supported Chunky API is not initialized");
        return chunky;
    }
    private static void await(ServerLevel level,BooleanSupplier complete) {
        long deadline=System.nanoTime()+java.time.Duration.ofMinutes(5).toNanos();
        level.getServer().managedBlock(()-> {
            if(Thread.currentThread().isInterrupted() || System.nanoTime()>=deadline)throw new IllegalStateException("native Chunky preparation did not finish");
            // Startup has no normal chunk/task tick. Service native task queues,
            // including callbacks posted by worldgen, without advancing gameplay.
            for(int tasks=0;tasks<256 && level.getChunkSource().pollTask();tasks++) { }
            return complete.getAsBoolean();
        });
    }
    private static final class PreparationWorld extends NeoForgeWorld {
        private final Set<Region> columns;
        private final CompletableFuture<Void> failure=new CompletableFuture<>();
        private final Map<Region,CompletableFuture<Void>> requests=new ConcurrentHashMap<>();
        private volatile boolean cancelled;
        PreparationWorld(ServerLevel level,Set<Region> columns){super(level);this.columns=columns;}
        private CompletableFuture<Void> request(int x,int z) {
            var column=new Region(x,z);
            if(!columns.contains(column))throw new IllegalArgumentException("Chunky preparation escaped its selected columns");
            return requests.computeIfAbsent(column,ignored->new CompletableFuture<>());
        }
        private <T> CompletableFuture<T> observe(java.util.function.Supplier<CompletableFuture<T>> action,CompletableFuture<Void> request,java.util.function.Predicate<T> terminal) {
            CompletableFuture<T> future;
            try {future=action.get();}catch(Throwable error){future=CompletableFuture.failedFuture(error);}
            return future.whenComplete((value,error)-> {
                if(error!=null){failure.completeExceptionally(error);request.completeExceptionally(error);}
                else if(terminal.test(value))request.complete(null);
            });
        }
        @Override public CompletableFuture<Boolean> isChunkGenerated(int x,int z) {
            var request=request(x,z);
            if(cancelled){request.complete(null);return CompletableFuture.completedFuture(true);}
            return observe(()->super.isChunkGenerated(x,z).thenApply(generated-> {
                if(cancelled){request.complete(null);return true;}return generated;
            }),request,Boolean.TRUE::equals);
        }
        @Override public CompletableFuture<Void> getChunkAtAsync(int x,int z) {
            var request=request(x,z);
            if(cancelled){request.complete(null);return CompletableFuture.completedFuture(null);}
            return observe(()->super.getChunkAtAsync(x,z),request,ignored->true);
        }
    }
    private FrontierV3ChunkyPreparation() { }
}
