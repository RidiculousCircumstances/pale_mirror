package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.agriculture.ArableGround;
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
    /** Ground a farmer could open: known soil under free space in a climate that ripens crops. An estimate knows neither. */
    default boolean arable(int x,int z,Optional<io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules> rainfed) {
        return knownSupportYAt(x,z).isPresent();
    }
    /** The same with the trees seen: soil under a crown is field land once the tree is felled. */
    default ArableGround land(int x,int z,Optional<io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules> rainfed) {
        return arable(x,z,rainfed)?ArableGround.OPEN:ArableGround.NONE;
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
            public boolean arable(int x,int z,Optional<io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules> rainfed) {
                var ground=source.groundAt(x,z);if(ground.isEmpty())return false;
                var support=ground.orElseThrow().support();
                if(terrain.surveyedTerrain().isEmpty())return true;
                return source.cellAt(support).flatMap(cell->cell.observedState()).filter(state->ResourceFieldCycle.Soil.fromBlock(state.kind())!=null).isPresent()
                        && source.cellAt(support.offset(0,1,0)).filter(cell->cell.dry()
                                && cell.shape().equals(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY)).isPresent()
                        && rainfed.map(rules->terrain.surveyedTerrain().orElseThrow().climateAt(ground.orElseThrow()).filter(rules::suitable).isPresent()).orElse(true);
            }
            public ArableGround land(int x,int z,Optional<io.farfrontier.palemirror.frontier.v3.worldgen.RainfedAgronomyRules> rainfed) {
                return terrain.surveyedTerrain().map(survey->ArableGround.read(survey,x,z,rainfed)).orElse(ArableGround.OPEN);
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
