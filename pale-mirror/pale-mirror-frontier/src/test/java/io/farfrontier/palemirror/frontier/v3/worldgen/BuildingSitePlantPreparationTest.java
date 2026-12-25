package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSitePlantPreparationTest {
    private static final SettlementStructure HOUSE=FrontierBootstrapper.create(new WorldId("frontier:plant-site"),139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")).settlements().getFirst().structures().stream()
            .filter(s->s.kind()==StructureKind.HOUSING).findFirst().orElseThrow();
    private static final BuildingVolume BOX=HOUSE.placement().volume(HOUSE.definition().fabric());
    private static final int GRADE=HOUSE.anchor().y()+HOUSE.definition().site().groundY()-HOUSE.definition().origin().y();
    private static final BlockPosition PLANT=new BlockPosition(BOX.min().x()+2,GRADE+1,BOX.min().z()+2);
    private static NavigationCell observed(String kind,NavigationShape shape,Map<String,String> properties) {
        return new NavigationCell(shape,true,Optional.of(new NavigationBlockState(kind,properties)));
    }
    private static TerrainSurfacePlan terrain(List<NavigationCell> plants,boolean unknown) {
        var palette=new ArrayList<>(List.of(observed("minecraft:stone",NavigationShape.FULL,Map.of()),
                observed("minecraft:air",NavigationShape.EMPTY,Map.of())));palette.addAll(plants);
        var tiles=new HashMap<Region,SurveyedTerrain.Tile>();
        for(int cx=BOX.min().x()>>4;cx<=((BOX.max().x()-1)>>4);cx++)for(int cz=BOX.min().z()>>4;cz<=((BOX.max().z()-1)>>4);cz++) {
            var ends=new ArrayList<Short>();var ids=new ArrayList<Short>();var starts=new int[257];var ground=new short[256];Arrays.fill(ground,(short)GRADE);
            for(int c=0;c<256;c++) {
                starts[c]=ends.size();ends.add((short)(GRADE+1));ids.add((short)0);
                if(cx*16+c/16==PLANT.x() && cz*16+c%16==PLANT.z())
                    for(int n=0;n<plants.size();n++){ends.add((short)(GRADE+2+n));ids.add(unknown?SurveyedTerrain.UNKNOWN_CELL:(short)(2+n));}
                ends.add((short)320);ids.add((short)1);
            }
            starts[256]=ends.size();short[] e=new short[ends.size()],v=new short[ids.size()];for(int n=0;n<e.length;n++){e[n]=ends.get(n);v[n]=ids.get(n);}
            tiles.put(new Region(cx,cz),new SurveyedTerrain.Tile(-64,320,starts,e,v,ground));
        }
        return TerrainSurfacePlan.surveyed(new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                new WorldId("frontier:plant-site"),139,"a".repeat(64),new SurveyedTerrain(-64,320,palette,tiles)));
    }
    @Test void collisionlessGrassIsOwnedAirWorkInsteadOfAnUnsupportedRemnantAboveTheNewFloor() {
        var grass=observed("minecraft:short_grass",NavigationShape.EMPTY,Map.of());var raw=terrain(List.of(grass),false);
        assertFalse(BuildingSitePlan.compile(raw.withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V1),HOUSE).preparation().containsKey(PLANT));
        var admitted=raw.withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V2);var plan=BuildingSitePlan.compile(admitted,HOUSE);
        assertTrue(plan.preparation().get(PLANT).material().emptySpace());
        assertEquals(HOUSE.id(),plan.preparation().get(PLANT).semanticTarget().subjectId());
        assertEquals(grass,admitted.surveyedTerrain().orElseThrow().cellAt(PLANT).orElseThrow(),"preparation is a plan, never rewritten source facts");
    }
    @Test void bothTallGrassHalvesAreClearedWithoutTouchingAuthoredOrOutsideVegetation() {
        var lower=observed("minecraft:tall_grass",NavigationShape.EMPTY,Map.of("half","lower"));
        var upper=observed("minecraft:tall_grass",NavigationShape.EMPTY,Map.of("half","upper"));
        var plan=BuildingSitePlan.compile(terrain(List.of(lower,upper),false).withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V2),HOUSE);
        assertTrue(plan.preparation().get(PLANT).material().emptySpace());assertTrue(plan.preparation().get(PLANT.offset(0,1,0)).material().emptySpace());
        assertTrue(plan.preparation().keySet().stream().allMatch(p->p.x()>=BOX.min().x()&&p.x()<BOX.max().x()&&p.z()>=BOX.min().z()&&p.z()<BOX.max().z()));
        assertFalse(InitialSitePreparation.VANILLA_VEGETATION_V2.mayRemove(observed("minecraft:potted_fern",NavigationShape.EMPTY,Map.of())));
    }
    @Test void plantPermissionStillRejectsForeignSolidsFluidsAndUnknownSourceCells() {
        var foreign=observed("minecraft:glass",NavigationShape.FULL,Map.of());
        var wet=new NavigationCell(NavigationShape.EMPTY,false,Optional.of(new NavigationBlockState("minecraft:water",Map.of("level","0"))));
        for(var cell:List.of(foreign,wet))assertThrows(IllegalArgumentException.class,()->BuildingSitePlan.compile(
                terrain(List.of(cell),false).withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V2),HOUSE));
        assertThrows(BuildingSitePlan.GeometryPending.class,()->BuildingSitePlan.compile(terrain(List.of(foreign),true)
                .withPreparation(InitialSitePreparation.VANILLA_VEGETATION_V2),HOUSE));
    }
}
