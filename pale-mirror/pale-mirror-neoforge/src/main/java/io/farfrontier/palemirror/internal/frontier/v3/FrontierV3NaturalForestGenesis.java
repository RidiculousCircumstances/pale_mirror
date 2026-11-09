package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.internal.forestry.ForestRegistration;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Initial biological knowledge captured while the finite genesis areas are still loaded. */
final class FrontierV3NaturalForestGenesis {
    private static final int MAX_TREES=16_384,MAX_LOGS=262_144;
    static ForestState capture(ServerLevel level,FrontierBootstrap bootstrap,Set<BlockPosition> fabric) {
        var coverage=bootstrap.terrain().surveyedTerrain().orElseThrow().tiles().keySet();
        var candidates=new ArrayList<TreeDescriptor>();
        for(var region:coverage.stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList()) {
            var chunk=level.getChunkSource().getChunkNow(region.x(),region.z());
            if(chunk==null)throw new IllegalStateException("natural genesis lost a prepared forest chunk");
            var facts=chunk.getData(ForestRegistration.GENERATED).orElse(null);if(facts==null)continue;
            FrontierV3GenerationConfiguration.require(bootstrap,facts.seed(),facts.configuration());
            for(var tree:facts.trees()) {
                boolean retained=true;
                for(int log=0;log<tree.logs().size();log++) {
                    var p=tree.logs().position(tree.origin(),log);
                    if(!bootstrap.bounds().contains(p) || !coverage.contains(new Region(p.x()>>4,p.z()>>4)) || fabric.contains(p)) {retained=false;break;}
                }
                if(retained && FrontierV3ForestryObservation.currentTree(level,tree)==FrontierV3ForestryObservation.TreeReading.CURRENT)
                    candidates.add(tree);
                if(candidates.size()>MAX_TREES)throw new IllegalStateException("native initial forest tree budget exceeded");
            }
        }
        return unambiguous(candidates);
    }
    /** Overlapping successful features cannot award the same native log to two biological sources. */
    static ForestState unambiguous(List<TreeDescriptor> candidates) {
        if(candidates.size()>MAX_TREES)throw new IllegalArgumentException("native initial forest tree budget exceeded");
        var occupied=new HashMap<BlockPosition,TreeId>();var ambiguous=new HashSet<TreeId>();int logs=0;
        for(var tree:candidates)for(int log=0;log<tree.logs().size();log++) {
            if(++logs>MAX_LOGS)throw new IllegalArgumentException("native initial forest log budget exceeded");
            var prior=occupied.putIfAbsent(tree.logs().position(tree.origin(),log),tree.id());
            if(prior!=null){ambiguous.add(prior);ambiguous.add(tree.id());}
        }
        var regions=new HashMap<ForestRegion,Map<TreeId,ForestTree>>();
        for(var tree:candidates)if(!ambiguous.contains(tree.id()))
            regions.computeIfAbsent(tree.owningRegion(),ignored->new HashMap<>()).put(tree.id(),ForestTree.initial(tree));
        return new ForestState(regions);
    }
    private FrontierV3NaturalForestGenesis() { }
}
