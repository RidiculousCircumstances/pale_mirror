package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.internal.forestry.ForestRegistration;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

/** Coalesced chunk-fact ingress, not a ticking forest or permanent loaded-chunk index. */
final class FrontierV3ForestryObservation {
    private static final Map<ServerLevel, LinkedHashSet<Long>> PENDING = Collections.synchronizedMap(new WeakHashMap<>());
    private FrontierV3ForestryObservation() { }
    static void loaded(ServerLevel level, ChunkPos region) {
        synchronized (PENDING) { PENDING.computeIfAbsent(level, ignored -> new LinkedHashSet<>()).add(region.toLong()); }
    }
    static void unloaded(ServerLevel level, ChunkPos region) {
        synchronized (PENDING) { var pending = PENDING.get(level); if (pending != null) pending.remove(region.toLong()); }
    }
    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        var state = runtime.decodedState().orElse(null); if (state == null || !state.bootstrap().ruleset().forestry().enabled()) return;
        for (int probe = 0; probe < 32; probe++) {
            long key;
            synchronized (PENDING) {
                var pending = PENDING.get(level); if (pending == null || pending.isEmpty()) return;
                key = pending.iterator().next(); pending.remove(key);
            }
            if (inspect(level, runtime, state, key)) return;
        }
    }
    private static boolean inspect(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                   FrontierWorldState state, long key) {
        var region = new ChunkPos(key); var chunk = level.getChunkSource().getChunkNow(region.x, region.z); if (chunk == null) return false;
        var facts = chunk.getData(ForestRegistration.GENERATED).orElse(null); if (facts == null) return false;
        FrontierV3GenerationConfiguration.require(state.bootstrap(), facts.seed(), facts.configuration());
        var authored = GrayboxForestPlan.compile(state.bootstrap()).touching(facts.region());
        var candidates = facts.trees().stream().filter(tree -> state.forest().find(TreeReference.declaredBy(tree)).isEmpty() && !authored.contains(tree))
                .filter(tree -> {
                    for (int i = 0; i < tree.logs().size(); i++) if (!state.bootstrap().bounds().contains(tree.logs().position(tree.origin(), i))) return false;
                    return true;
                }).toList();
        var fresh=new ArrayList<TreeDescriptor>();
        boolean waiting=false;
        for(var tree:candidates) switch(currentTree(level,tree)) {
            case CURRENT -> fresh.add(tree);
            case UNLOADED -> { loaded(level,region);waiting=true; }
            case CHANGED -> { /* Initial fabric or an external edit removed this unadmitted biological source. */ }
        }
        if (fresh.isEmpty()) return waiting; // One unavailable source cannot be retried32 times in this tick.
        // Ordinary block capture retires old projection authority first. A same-looking
        // new log is a new source generation, not proof that the old one regenerated.
        for (var tree : fresh) for (int i = 0; i < tree.logs().size(); i++)
            if (ForestKnowledge.at(state, tree.logs().position(tree.origin(), i)).isPresent()) { loaded(level, region); return true; }
        var result = FrontierV3CommandSubmission.submit(runtime, "forest-generation", "nature:forest", new ForestObservation.Generated(facts.configuration(), fresh));
        runtime.afterCommand(result, () -> { if (!(result instanceof CommandResult.Accepted)) loaded(level, region); });
        return true;
    }
    enum TreeReading { CURRENT, CHANGED, UNLOADED }
    /** Generation metadata is history, not proof that initial building clearance left this source intact. */
    static TreeReading currentTree(ServerLevel level,TreeDescriptor tree) {
        boolean missing=false;
        for(int log=0;log<tree.logs().size();log++) {
            var position=tree.logs().position(tree.origin(),log);
            var chunk=level.getChunkSource().getChunkNow(position.x()>>4,position.z()>>4);
            if(chunk==null){missing=true;continue;}
            var nativePosition=new net.minecraft.core.BlockPos(position.x(),position.y(),position.z());
            // A retained biological feature cannot reclaim an initial building's same-looking timber.
            if(chunk.hasData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES)
                    && chunk.getData(io.farfrontier.palemirror.internal.world.GeologyRegistration.STRUCTURES)
                    .map(fabric->fabric.cells().containsKey(nativePosition)).orElse(false)) return TreeReading.CHANGED;
            if(!FrontierV3MinecraftBlockExtraction.describe(chunk.getBlockState(nativePosition)).equals(tree.logs().block(log)))
                return TreeReading.CHANGED;
        }
        return missing ? TreeReading.UNLOADED : TreeReading.CURRENT;
    }
}
