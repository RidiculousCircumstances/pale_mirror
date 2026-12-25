package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.LandUseOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.LandSurveyArchive;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.LandUseOwnerState;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class Probe {
 public static void main(String[] args){
 for(var r:List.of(FrontierRulesets.production(),FrontierRulesets.installed("frontier-v3-natural-twelve-r43"))){
 try {
 var s=r.genesis().natural().isPresent()?world(new SurfaceClimate("test:plain",700,700,true,false),false):FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:bakery-admission-access"),41L,r));
 var b=s.bootstrap();
 System.out.println(r.id()+" settlements="+b.settlements().size()+" declared="+b.residentCount()+" legacy="+s.humanPopulation().residents().size());
 var groups=new TreeMap<String,Integer>();
 for(var x:s.inventory().containers().values())x.productionStation().ifPresent(st->groups.merge(st.facilityId().value()+" "+st.capability(),1,Integer::sum));
 System.out.println("multiple="+groups.entrySet().stream().filter(e->e.getValue()>1).limit(4).toList());
 for(var h:b.settlements()){
 System.out.print(h.id().value()+" workers="+SettlementWorkPolicy.permissions(s,h.id()).workers(ResidentWorkKind.PRODUCTION).size());
 try{System.out.println(" batch="+BakeryBatchSelection.available(s,h.id()).isPresent());}catch(Exception e){System.out.println(" "+e);}
 }
 }catch(Exception e){e.printStackTrace();}
 }
 }    private static FrontierWorldState world(SurfaceClimate climate,boolean foliage) {
        var rules=FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var world=new WorldId("frontier:first-field");
        var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),
                rules.genesis().hiveAnchors(),rules.genesis().natural().orElseThrow());
        int bands=foliage?4:3;
        int[] starts=new int[257];short[] ends=new short[256*bands],cells=new short[256*bands],ground=new short[256],climates=new short[256];
        for(int c=0;c<256;c++){
            int offset=c*bands;starts[c]=offset;ends[offset]=63;ends[offset+1]=64;cells[offset+1]=1;ground[c]=63;
            if(foliage){ends[offset+2]=66;cells[offset+2]=3;}
            ends[offset+bands-1]=320;cells[offset+bands-1]=2;
        }
        starts[256]=ends.length;
        var tile=new SurveyedTerrain.Tile(55,320,starts,ends,cells,ground,climates);
        var tiles=new HashMap<Region,SurveyedTerrain.Tile>();for(var area:areas)tiles.put(area,tile);
        var palette=List.of(new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:stone",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:grass_block",Map.of("snowy","false")))),
                new NavigationCell(NavigationShape.EMPTY,true,Optional.of(new NavigationBlockState("minecraft:air",Map.of()))),
                new NavigationCell(NavigationShape.FULL,true,Optional.of(new NavigationBlockState("minecraft:acacia_leaves",Map.of("distance","1","persistent","false","waterlogged","false")))));
        var survey=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),
                new SurveyedTerrain(-64,320,palette,List.of(climate),tiles));
        return FrontierWorldState.initial(FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(survey)));
    }
}