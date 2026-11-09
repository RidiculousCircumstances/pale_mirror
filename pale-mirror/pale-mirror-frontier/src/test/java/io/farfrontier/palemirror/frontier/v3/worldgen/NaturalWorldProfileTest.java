package io.farfrontier.palemirror.frontier.v3.worldgen;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NaturalWorldProfileTest {
    @Test void sterileProfileVersionsPlantPreparationWithoutChangingEarlierProfiles() {
        var old=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        var fixed=FrontierRulesets.installed("frontier-v3-natural-world-r40");
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V1,old.genesis().sitePreparation());
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V2,fixed.genesis().sitePreparation());
        assertEquals(old.worldLayout(),fixed.worldLayout());
        assertEquals(old.production(),fixed.production());assertEquals(old.initialSettlementStocks(),fixed.initialSettlementStocks());
        assertNotEquals(old.contentSha256(),fixed.contentSha256());
        assertEquals(InitialSitePreparation.VANILLA_VEGETATION_V2,InitialSitePreparation.require(4));
    }

    @Test void initialNaturalWorldHasNoInventedReadyFieldsQuarriesOrAuthoredTrees() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        var areas=NaturalPreparationAreas.compile(rules.worldLayout().bounds(),rules.worldLayout().settlements(),
                rules.genesis().hiveAnchors(),rules.genesis().natural().orElseThrow());
        int[] starts=new int[257];short[] ends=new short[512],ids=new short[512],ground=new short[256];
        for(int c=0;c<256;c++){starts[c]=c*2;ends[c*2]=64;ends[c*2+1]=320;ids[c*2+1]=1;ground[c]=63;}
        starts[256]=512;
        var tile=new SurveyedTerrain.Tile(55,320,starts,ends,ids,ground);
        var tiles=new java.util.HashMap<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,SurveyedTerrain.Tile>();
        for(var area:areas)tiles.put(area,tile);
        var palette=List.of(
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.FULL,true,
                        Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState("minecraft:stone",Map.of()))),
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY,true,
                        Optional.of(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState("minecraft:air",Map.of()))));
        var world=new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:natural-test");
        var survey=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),
                new SurveyedTerrain(-64,320,palette,tiles));
        var bootstrap=FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(survey));
        var state=FrontierWorldState.initial(bootstrap);
        assertTrue(FrontierResourceSitePlan.compile(bootstrap).isEmpty());
        assertTrue(state.resourceSites().declarations().isEmpty());
        assertTrue(GrayboxQuarryPlan.producerSettlements(bootstrap).isEmpty());
        assertTrue(GrayboxNaturalGeology.compile(bootstrap).isEmpty());
        // One unknown cell invalidates a parcel, not the remaining geography.
        var building=bootstrap.settlements().getFirst().structures().getFirst();
        var volume=building.placement().volume(building.definition().fabric());
        var unknown=new BlockPosition(volume.min().x()+2,65,volume.min().z()+2);
        int column=Math.floorMod(unknown.x(),16)*16+Math.floorMod(unknown.z(),16);
        var runEnds=new ArrayList<Short>();var runCells=new ArrayList<Short>();var offsets=new int[257];
        for(int c=0;c<256;c++) {
            offsets[c]=runEnds.size();runEnds.add((short)64);runCells.add((short)0);
            if(c==column) {
                runEnds.add((short)65);runCells.add((short)1);
                runEnds.add((short)66);runCells.add(SurveyedTerrain.UNKNOWN_CELL);
            }
            runEnds.add((short)320);runCells.add((short)1);
        }
        offsets[256]=runEnds.size();short[] changedEnds=new short[runEnds.size()],changedCells=new short[runCells.size()];
        for(int n=0;n<changedEnds.length;n++){changedEnds[n]=runEnds.get(n);changedCells[n]=runCells.get(n);}
        var region=new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(unknown.x()>>4,unknown.z()>>4);
        tiles.put(region,new SurveyedTerrain.Tile(55,320,offsets,changedEnds,changedCells,ground));
        var changed=new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,world,140,"a".repeat(64),new SurveyedTerrain(-64,320,palette,tiles));
        var alternative=assertDoesNotThrow(()->FrontierBootstrapper.create(world,140,rules,TerrainSurfacePlan.surveyed(changed)));
        assertNotEquals(bootstrap.settlements().getFirst().layout(),alternative.settlements().getFirst().layout());
        for(var home:alternative.settlements())for(var placed:home.structures())
            assertFalse(placed.placement().volume(placed.definition().fabric()).contains(unknown));

    }
    @Test void expandedNativeTimberCatalogRetainsAFiniteMarketBound() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-world-r39").goodsTrade();
        var sample=rules.policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).getFirst();
        var goods=java.util.stream.IntStream.range(0,GoodsTradeRules.MAX_COMMODITIES).mapToObj(index->
                new GoodsTradeRules.Commodity("test:bounded-"+index,0,0,sample.minimumSellPrice(),sample.maximumBuyPrice())).toList();
        assertDoesNotThrow(()->new GoodsTradeRules(rules.reviewInterval(),rules.orderLifetime(),rules.maximumBatch(),rules.maximumPairReviews(),
                Map.of(GoodsPolicyKind.PUBLIC_SETTLEMENT,goods,GoodsPolicyKind.OWN_ACCOUNT_COMPANY,goods),
                io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules.disabled(),rules.pricing()));
        var excessive=new ArrayList<>(goods);excessive.add(new GoodsTradeRules.Commodity("test:excessive",0,0,sample.minimumSellPrice(),sample.maximumBuyPrice()));
        assertThrows(IllegalArgumentException.class,()->new GoodsTradeRules(rules.reviewInterval(),rules.orderLifetime(),rules.maximumBatch(),rules.maximumPairReviews(),
                Map.of(GoodsPolicyKind.PUBLIC_SETTLEMENT,excessive,GoodsPolicyKind.OWN_ACCOUNT_COMPANY,goods),
                io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules.disabled(),rules.pricing()));
    }
    @Test void nativeProfileDeclaresGeographyWithoutSyntheticDepositsGroveOrFarmRoles() {
        var base=FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38");
        var natural=FrontierRulesets.installed("frontier-v3-natural-world-r39");
        assertEquals(WorldGenesisSpec.Provider.NATURAL_NOISE,natural.genesis().provider());
        assertEquals(WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,natural.genesis().worksites());
        assertEquals(2,natural.worldLayout().settlements().size());assertEquals(Optional.of(Set.of()),natural.worldLayout().extractionProducers());
        assertTrue(natural.extraction().geology().isEmpty());assertTrue(natural.extraction().terraces().isEmpty());
        assertTrue(natural.extraction().surfaceCut().isEmpty());assertTrue(natural.extraction().rockRise().isEmpty());assertTrue(natural.extraction().pocket().isEmpty());
        assertTrue(natural.extraction().additionalPockets().isEmpty());
        assertEquals(ForestryRules.Source.NATIVE_TREES,natural.forestry().source());assertTrue(natural.forestry().enabled());assertTrue(natural.forestry().patches().isEmpty());
        assertEquals(base.initialSettlementStocks().stream().filter(stock->Set.of("settlement:1","settlement:2").contains(stock.settlementId().value())).toList(),natural.initialSettlementStocks());
        assertEquals(base.goodsTrade().pricing(),natural.goodsTrade().pricing());
        assertEquals(base.production().require(BakeryRecipes.BREAD),natural.production().require(BakeryRecipes.BREAD));
        assertEquals(base.production().automaticPolicies(),natural.production().automaticPolicies());assertEquals(base.labour(),natural.labour());
        assertEquals(base.forestry().reserveItems(),natural.forestry().reserveItems());
        for(var species:List.of("oak","spruce","birch","acacia","dark_oak","cherry","jungle")) {
            String log="minecraft:"+species+"_log",plank="minecraft:"+species+"_planks";
            assertEquals(300,natural.production().requireFuel(log).burnTicks());
            assertEquals(4,natural.production().require(new ProductionRecipe.Id("pale_mirror:"+species+"_planks")).outputForInput(1));
            assertTrue(natural.production().recipes().stream().filter(recipe->recipe.product().itemKind().equals("minecraft:stick"))
                    .anyMatch(recipe->recipe.singleIngredient().accepts(plank) && recipe.outputForInput(2)==4));
            assertTrue(natural.goodsTrade().supplyPlanning().commodities().containsKey(log));
            assertTrue(natural.goodsTrade().supplyPlanning().commodities().containsKey(plank));
            assertEquals(0,natural.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                    .filter(goods->goods.itemKind().equals(log) || goods.itemKind().equals(plank)).mapToInt(goods->goods.targetFixed()+goods.targetPerResident()).sum());
        }
        assertEquals(36,natural.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).size());
        assertEquals(ForestryRules.Source.NATIVE_TREES,natural.forestry().withReserve(512,256).source());
        assertThrows(IllegalArgumentException.class,()->FrontierBootstrapper.create(new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:natural-test"),140,natural));
        assertEquals("82324e96c1064addd97de789d731700260527ed95081cc73367ecfa9019a9205",base.contentSha256());
    }
}
