package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class NaturalLayoutForecastTest {
    private static NaturalTerrainSearch.Source source(AtomicInteger count,boolean water) {
        return new NaturalTerrainSearch.Source() {
            public NaturalTerrainSearch.Biome biome(int x,int z){return new NaturalTerrainSearch.Biome("test:plain",water,true);}
            public int firstAir(int x,int z){count.incrementAndGet();return water?40:65;}
            public int seaLevel(){return 63;}
        };
    }
    @Test void unknownAndWaterAreNotInterpolatedIntoBuildableLandAndCancellationStopsProbing() {
        var heights=List.of(65,65,81,81);
        var grid=new NaturalLayoutForecast.Grid(new NaturalTerrainSearch.Point(-16,-16),16,2,heights,63);
        assertEquals(72,grid.supportY(-8,-8).orElseThrow());
        assertEquals(64,grid.supportY(-16,-16).orElseThrow());
        assertEquals(80,grid.supportY(0,0).orElseThrow());
        assertTrue(grid.supportY(-17,-16).isEmpty());assertTrue(grid.supportY(1,0).isEmpty());
        var ocean=new NaturalLayoutForecast.Grid(grid.minimum(),16,2,List.of(40,40,40,40),63).estimatedSurvey();
        assertEquals(39,ocean.groundAt(-8,-8).orElseThrow().y());
        assertTrue(ocean.cellAt(new BlockPosition(-8,39,-8)).orElseThrow().dry());
        assertFalse(ocean.cellAt(new BlockPosition(-8,40,-8)).orElseThrow().dry());
        assertTrue(ocean.cellAt(new BlockPosition(-8,63,-8)).orElseThrow().dry());
        var calls=new AtomicInteger();
        assertThrows(CancellationException.class,()->NaturalLayoutForecast.sample(grid.minimum(),192,16,source(calls,false),()->true));
        assertEquals(0,calls.get());
        assertThrows(IllegalArgumentException.class,()->NaturalLayoutForecast.sample(grid.minimum(),512,1,source(calls,false),()->false));
        assertEquals(0,calls.get());
    }
    @Test void forecastUsesTheCompleteRealContentProgramButCannotTurnAnOceanIntoAPlacement() {
        var rules=FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
        var center=rules.worldLayout().settlements().getFirst();var point=new NaturalTerrainSearch.Point(center.x(),center.z());
        var probes=new AtomicInteger();var grid=NaturalLayoutForecast.sample(point,192,16,source(probes,false),()->false);
        assertEquals(625,probes.get());
        var fit=NaturalLayoutForecast.evaluate(140,0,rules,grid);
        assertEquals(NaturalLayoutForecast.Outcome.FIT_ESTIMATE,fit.outcome(),fit.reason().orElse(""));
        assertEquals(fit.requestedBuildings(),fit.buildings().size());assertFalse(fit.placementAuthority());
        assertThrows(CancellationException.class,()->NaturalLayoutForecast.evaluate(140,0,rules,grid,()->true));
        var ocean=NaturalLayoutForecast.evaluate(140,0,rules,NaturalLayoutForecast.sample(point,192,16,source(new AtomicInteger(),true),()->false));
        assertEquals(NaturalLayoutForecast.Outcome.NO_FIT_ESTIMATE,ocean.outcome());
        assertTrue(ocean.layout().isEmpty());assertTrue(ocean.buildings().isEmpty());assertFalse(ocean.placementAuthority());
    }
}
