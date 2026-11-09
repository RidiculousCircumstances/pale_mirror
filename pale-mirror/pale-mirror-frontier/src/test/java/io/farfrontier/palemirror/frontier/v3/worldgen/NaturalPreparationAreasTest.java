package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalPreparationAreasTest {
    private static final List<BlockPosition> TOWNS=List.of(new BlockPosition(3584,0,2304),new BlockPosition(1024,0,2048));
    private static final List<BlockPosition> HIVES=List.of(new BlockPosition(512,0,512),new BlockPosition(1536,0,512));
    private static final WorldBounds BOUNDS=new WorldBounds(-2048,-2048,8192,8192);
    @Test void deterministicSelectedPatchesAndConnectingKnowledgeFitTheBudgetWithoutWholeWorldCoverage() {
        var policy=new WorldGenesisSpec.NaturalPreparation(140L,192,48,32,2304,8);
        var plan=NaturalPreparationAreas.compile(BOUNDS,TOWNS,HIVES,policy);
        assertEquals(plan,NaturalPreparationAreas.compile(BOUNDS,TOWNS,HIVES,policy));
        for(var town:TOWNS) {
            var patch=NaturalPreparationAreas.settlementPatch(BOUNDS,town,policy);
            assertEquals(625,patch.size());assertTrue(plan.containsAll(patch));
            assertEquals(patch,NaturalPreparationAreas.settlementPatch(BOUNDS,town,policy));
        }
        assertTrue(plan.size()<=2304 && plan.size()>1000);assertEquals(plan.size(),new HashSet<>(plan).size());
        for(var p:plan)assertTrue(BOUNDS.contains(new BlockPosition(p.x()*16,0,p.z()*16)));
        assertTrue(plan.stream().anyMatch(p->p.x()==144 && p.z()==136),"knowledge covers the middle rather than awarding an executable route");
    }
    @Test void exhaustedBudgetAndOutOfBoundsFootprintRefuseInsteadOfSilentlyTruncatingLand() {
        assertThrows(IllegalArgumentException.class,()->NaturalPreparationAreas.compile(BOUNDS,TOWNS,HIVES,
                new WorldGenesisSpec.NaturalPreparation(140L,192,48,32,32,8)));
        assertThrows(IllegalArgumentException.class,()->NaturalPreparationAreas.compile(new WorldBounds(1024,2048,4096,4096),TOWNS,HIVES,
                new WorldGenesisSpec.NaturalPreparation(140L,192,48,32,2304,8)));
    }
}
