package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan;
import java.util.*;

/** Exact initial vegetation removals for public paving and admitted building sites.
 * Projection and geometry consume the same bounded plan; no economic harvest is awarded. */
public final class InitialPavingPreparation {
    public static final StructureMaterial AIR=new StructureMaterial.Authored(new NavigationBlockState("minecraft:air",Map.of()),"minecraft:air");
    private record Input(Set<BlockPosition> supports,List<SettlementStructure> buildings) { }
    private static final ImmutableResultView<Input,Set<BlockPosition>> PLANS=new ImmutableResultView<>(64);
    private static final ImmutableResultView<Integer,Set<BlockPosition>> SETTLEMENTS=new ImmutableResultView<>(64);
    private static final ImmutableInputView<Set<BlockPosition>> BOOTSTRAP=new ImmutableInputView<>();
    public static Set<BlockPosition> clearance(TerrainSurfacePlan terrain,Set<BlockPosition> supports) {
        return clearance(terrain,supports,List.of());
    }
    public static Set<BlockPosition> clearance(TerrainSurfacePlan terrain,Set<BlockPosition> supports,List<SettlementStructure> buildings) {
        if(terrain.preparation()==io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE)return Set.of();
        if(supports.size()>32_768)throw new IllegalArgumentException("initial paving preparation exceeds its bounded footprint");
        return PLANS.get(List.of(terrain),new Input(Set.copyOf(supports),List.copyOf(buildings)),()->{
            var result=new LinkedHashSet<BlockPosition>();
            var observed=terrain.surveyedTerrain().orElseThrow();
            for(var support:supports)for(int rise=1;rise<=2;rise++) {
                var position=support.offset(0,rise,0);
                if(observed.cellAt(position).filter(terrain.preparation()::mayRemove).isPresent())result.add(position);
            }
            if(terrain.preparation().removesWholeTrees()) {
                for(var building:buildings) for(var cell:BuildingSitePlan.compile(terrain,building).preparation().values())
                    if(cell.material().emptySpace() && observed.cellAt(cell.position()).filter(terrain.preparation()::naturalLog).isPresent())
                        result.add(cell.position());
                var seeds=List.copyOf(result);
                var expanded=new HashSet<BlockPosition>();
                for(var seed:seeds) if(observed.cellAt(seed).filter(terrain.preparation()::naturalLog).isPresent())
                    if(!expanded.contains(seed))expanded.addAll(clearTree(terrain,seed,result));
            }
            if(result.size()>32_768)throw new IllegalArgumentException("initial vegetation clearance exceeds bounded plan");
            return Set.copyOf(result);
        });
    }
    public static Set<BlockPosition> clearance(FrontierBootstrap bootstrap) {
        if(bootstrap.terrain().preparation()==io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation.NONE)return Set.of();
        return BOOTSTRAP.get(List.of(bootstrap),()->{
            var result=new HashSet<BlockPosition>();
            for(var home:bootstrap.settlements())result.addAll(clearance(bootstrap.terrain(),home));
            // This immutable lookup is shared by all geometry readers. Clustered block
            // coordinates cause long probe chains in the open-addressed set produced by Set.copyOf.
            return Collections.unmodifiableSet(result);
        });
    }
    public static Set<BlockPosition> clearance(TerrainSurfacePlan terrain,Settlement home) {
        return SETTLEMENTS.get(List.of(terrain,home),0,()->clearance(terrain,home.layout().paving(),home.structures()));
    }
    private static Set<BlockPosition> clearTree(TerrainSurfacePlan terrain,BlockPosition seed,Set<BlockPosition> result) {
        var facts=terrain.surveyedTerrain().orElseThrow();var logs=new LinkedHashSet<BlockPosition>();
        var queue=new ArrayDeque<BlockPosition>();logs.add(seed);queue.add(seed);
        while(!queue.isEmpty()) {
            var current=queue.remove();
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++) {
                if(dx==0 && dy==0 && dz==0)continue;
                var next=current.offset(dx,dy,dz);
                var actual=facts.cellAt(next).orElseThrow(()->new BuildingSitePlan.GeometryPending("initial tree boundary is not observed at "+next));
                if(!terrain.preparation().naturalLog(actual) || !logs.add(next))continue;
                if(logs.size()>512 || Math.abs(next.x()-seed.x())>32 || Math.abs(next.y()-seed.y())>32 || Math.abs(next.z()-seed.z())>32)
                    throw new IllegalArgumentException("initial tree clearance exceeds bounded connected source");
                queue.add(next);
            }
        }
        result.addAll(logs);
        if(result.size()>32_768)throw new IllegalArgumentException("initial vegetation clearance exceeds bounded plan");
        // Leaf distance in vanilla is six-connected and at most seven from supporting timber.
        // Remove the observed canopy too: genesis writes do not rely on later random decay.
        var canopy=new HashSet<BlockPosition>(logs);var frontier=new ArrayList<>(logs);
        for(int distance=1;distance<=7 && !frontier.isEmpty();distance++) {
            var nextFrontier=new ArrayList<BlockPosition>();
            for(var current:frontier)for(var delta:NEIGHBOURS) {
                var next=current.offset(delta[0],delta[1],delta[2]);if(!canopy.add(next))continue;
                var actual=facts.cellAt(next).orElseThrow(()->new BuildingSitePlan.GeometryPending("initial canopy boundary is not observed at "+next));
                if(!terrain.preparation().mayRemove(actual) || terrain.preparation().naturalLog(actual))continue;
                result.add(next);nextFrontier.add(next);
                if(result.size()>32_768)throw new IllegalArgumentException("initial vegetation clearance exceeds bounded plan");
            }
            frontier=nextFrontier;
        }
        return logs;
    }
    private static final int[][] NEIGHBOURS={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    public static Optional<NavigationCell> clearedCell(Set<BlockPosition> planned,BlockPosition position) {
        return planned.contains(position)?Optional.of(NavigationCell.AIR):Optional.empty();
    }
    private InitialPavingPreparation() { }
}
