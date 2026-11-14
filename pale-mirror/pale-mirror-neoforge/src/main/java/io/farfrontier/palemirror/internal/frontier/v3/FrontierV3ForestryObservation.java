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
