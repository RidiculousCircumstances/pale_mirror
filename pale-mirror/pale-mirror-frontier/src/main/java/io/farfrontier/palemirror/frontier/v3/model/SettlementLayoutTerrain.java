package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import java.util.*;

/** Inputs to the shared layout algorithm. An estimate never enters TerrainSurfacePlan or bootstrap. */
interface SettlementLayoutTerrain {
    BuildingSiteSurvey survey();
    default Object cacheIdentity(){return this;}
    BuildingSitePlan site(SettlementStructure building);
    Set<BlockPosition> foundation(SettlementStructure building);
    Set<BlockPosition> clearance(Set<BlockPosition> paving,List<SettlementStructure> buildings);
    default OptionalInt knownSupportYAt(int x,int z) {
        var ground=survey().groundAt(x,z);
        return ground.isEmpty()?OptionalInt.empty():OptionalInt.of(ground.orElseThrow().y());
    }
    default int supportYAt(int x,int z) {
        return knownSupportYAt(x,z).orElseThrow(()->new BuildingSitePlan.GeometryPending("layout ground is unavailable at "+x+","+z));
    }
    static SettlementLayoutTerrain observed(TerrainSurfacePlan terrain) {
        return new SettlementLayoutTerrain() {
            private final BuildingSiteSurvey source=BuildingSiteSurvey.terrain(terrain);
            public BuildingSiteSurvey survey(){return source;}
            public Object cacheIdentity(){return terrain;}
            public BuildingSitePlan site(SettlementStructure b){return BuildingSitePlan.compile(terrain,b);}
            public Set<BlockPosition> foundation(SettlementStructure b){return SettlementStructureFootprint.foundationFill(terrain,b);}
            public Set<BlockPosition> clearance(Set<BlockPosition> paving,List<SettlementStructure> buildings){
                return InitialPavingPreparation.clearance(terrain,paving,buildings);
            }
        };
    }
    static SettlementLayoutTerrain estimated(BuildingSiteSurvey source) {
        Objects.requireNonNull(source);
        return new SettlementLayoutTerrain() {
            private final BoundedValueMemo<SettlementStructure,BuildingSitePlan> sites=new BoundedValueMemo<>(128);
            public BuildingSiteSurvey survey(){return source;}
            public BuildingSitePlan site(SettlementStructure b){return sites.get(b,()->BuildingSitePlan.compile(source,b));}
            public Set<BlockPosition> foundation(SettlementStructure b){return SettlementStructureFootprint.foundationFill(source,b);}
            public Set<BlockPosition> clearance(Set<BlockPosition> paving,List<SettlementStructure> buildings){return Set.of();}
        };
    }
}
