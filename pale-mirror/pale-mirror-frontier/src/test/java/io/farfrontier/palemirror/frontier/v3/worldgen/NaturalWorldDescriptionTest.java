package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalWorldDescriptionTest {
    private static String description() {
        return """
                format=1
                seed=140
                bounds=-1024,-1024,4096,4096
                settlements=3
                settlement.1.name=Northwatch
                settlement.1.position=0,0
                settlement.1.style=pale_mirror:medieval_spruce_furnished
                settlement.2.name=Stonefield
                settlement.2.position=512,0
                settlement.2.style=pale_mirror:medieval_spruce_furnished
                settlement.3.name=Dawnbridge
                settlement.3.position=512,512
                settlement.3.style=pale_mirror:medieval_spruce_furnished
                connections=1-2,2-3
                hive.1=768,768
                hive.2=896,768
                survey.radius=64
                survey.hiveRadius=32
                survey.corridorHalfWidth=16
                survey.maximumChunks=1024
                survey.depth=8
                survey.landParcelChunks=4
                streetExtent=112
                """;
    }
    private static NaturalWorldDescription decode(String value) {
        return NaturalWorldDescription.decode(value.getBytes(StandardCharsets.UTF_8));
    }
    @Test void explicitNetworkSurveysEveryTownAndItsConnectingSeamsWithoutAnAllPairsWorldFill() {
        var selected=decode(description()); var policy=selected.genesis().natural().orElseThrow();
        var areas=NaturalPreparationAreas.compile(selected.layout().bounds(),selected.layout().settlements(),selected.genesis().hiveAnchors(),policy);
        for(var site:selected.layout().settlements())
            assertTrue(areas.containsAll(NaturalPreparationAreas.settlementPatch(selected.layout().bounds(),site,policy)));
        assertTrue(areas.contains(new Region(16,0)),"first connection must be known");
        assertTrue(areas.contains(new Region(32,16)),"third town must actually join the second");
        assertFalse(areas.contains(new Region(16,16)),"a triangle's undeclared diagonal is not a survey grant");
        assertEquals(areas,NaturalPreparationAreas.compile(selected.layout().bounds(),selected.layout().settlements(),selected.genesis().hiveAnchors(),policy));
        assertNotEquals(policy.canonicalText(),decode(description().replace("1-2,2-3","1-3,2-3"))
                .genesis().natural().orElseThrow().canonicalText(),"recovery must distinguish a changed survey network");
    }
    @Test void isolatedTownsAreAdmittedWithoutInventingSurveyConnections() {
        var selected=decode(description().replace("1-2,2-3","1-2"));
        var policy=selected.genesis().natural().orElseThrow();
        var areas=NaturalPreparationAreas.compile(selected.layout().bounds(),selected.layout().settlements(),selected.genesis().hiveAnchors(),policy);
        assertTrue(areas.containsAll(NaturalPreparationAreas.settlementPatch(selected.layout().bounds(),selected.layout().settlements().getLast(),policy)));
        assertFalse(areas.contains(new Region(32,16)),"isolation must not silently acquire an undeclared corridor");
        var isolated=decode(description().replace("1-2,2-3",""));
        assertTrue(isolated.genesis().natural().orElseThrow().connections(3).isEmpty());
        assertTrue(isolated.genesis().natural().orElseThrow().connections(2).isEmpty(),"two settlements also require an explicit survey link");
    }
    @Test void ambiguousSelectionsAndInsufficientBudgetsFailBeforeNativeGeneration() {
        assertThrows(IllegalArgumentException.class,()->decode(description().replace("1-2,2-3","1-2,2-1,2-3")));
        assertThrows(IllegalArgumentException.class,()->decode(description().replace("1-2,2-3","1-2,2-4")));
        assertThrows(IllegalArgumentException.class,()->decode(description().replace("maximumChunks=1024","maximumChunks=32")));
        assertThrows(IllegalArgumentException.class,()->decode(description()+"seed=141\n"));
        assertThrows(IllegalArgumentException.class,()->decode(description()+"settlement.4.position=1024,0\n"));
    }
}
