package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.internal.forestry.ForestRegistration;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Initial biological history checked against the final exact post-feature terrain survey. */
final class FrontierV3NaturalForestGenesis {
    // Aggregate source-history budgets for bounded geography, independent of
    // the existing per-region density and per-tree size limits.
    private static final int MAX_TREES=SimulationCapacity.MAX_SPATIAL_REGIONS*4,MAX_LOGS=MAX_TREES*16;
    static ForestState capture(ServerLevel level,FrontierBootstrap bootstrap,Set<BlockPosition> fabric) {
        var survey=bootstrap.terrain().surveyedTerrain().orElseThrow();var coverage=survey.tiles().keySet();
        var candidates=new ArrayList<TreeDescriptor>();
        var regions=coverage.stream().sorted(Comparator.comparingInt(Region::x).thenComparingInt(Region::z)).toList();
        FrontierV3GenesisChunkWindow.visit(level,regions,"forest",region->{
            var chunk=level.getChunkSource().getChunkNow(region.x(),region.z());
            if(chunk==null)throw new IllegalStateException("natural genesis lost a prepared forest chunk");
            var facts=chunk.getData(ForestRegistration.GENERATED).orElse(null);if(facts==null)return;
            FrontierV3GenerationConfiguration.require(bootstrap,facts.seed(),facts.configuration());
            for(var tree:facts.trees()) {
                if(retained(bootstrap,fabric,tree))candidates.add(tree);
                if(candidates.size()>MAX_TREES)throw new IllegalStateException("native initial forest tree budget exceeded");
            }
        });
        return unambiguous(candidates);
    }
    /** Exact shared selection for native capture and read-only saved-input diagnosis. */
    static boolean retained(FrontierBootstrap bootstrap,Set<BlockPosition> fabric,TreeDescriptor tree) {
        var survey=bootstrap.terrain().surveyedTerrain().orElseThrow();
        for(int log=0;log<tree.logs().size();log++) {
            var p=tree.logs().position(tree.origin(),log);
            var observed=survey.cellAt(p).flatMap(cell->cell.observedState());var expected=tree.logs().block(log);
            if(!bootstrap.bounds().contains(p) || !survey.tiles().containsKey(new Region(p.x()>>4,p.z()>>4)) || fabric.contains(p)
                    || observed.isEmpty() || !observed.orElseThrow().kind().equals(expected.kind())
                    || !observed.orElseThrow().properties().equals(expected.properties()))return false;
        }
        return true;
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
