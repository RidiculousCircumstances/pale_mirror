package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldGenesisSpecTest {
    private static final List<BlockPosition> HIVES=List.of(new BlockPosition(0,0,0),new BlockPosition(128,0,128));
    private static final WorldGenesisSpec.NaturalPreparation PREPARATION=new WorldGenesisSpec.NaturalPreparation(140L,192,48,32,2304,8);
    @Test void producerMustDeclareTheCompleteMatchingOwnerAndPreparationTuple() {
        var natural=new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,HIVES,Optional.of(PREPARATION));
        assertEquals(140L,natural.natural().orElseThrow().seed());
        assertEquals(2,natural.provider().wireTag());assertEquals(2,natural.worksites().wireTag());
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,
                WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,HIVES,Optional.empty()));
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,
                WorldGenesisSpec.Worksites.AUTHORED_GRAYBOX,HIVES,Optional.of(PREPARATION)));
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec(WorldGenesisSpec.Provider.AUTHORED_GRAYBOX,
                WorldGenesisSpec.Worksites.AUTHORED_GRAYBOX,HIVES,Optional.of(PREPARATION)));
        assertThrows(NullPointerException.class,()->new WorldGenesisSpec(null,WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,HIVES,Optional.of(PREPARATION)));
    }
    @Test void invalidBoundsAndMissingDuplicateOrVerticalAnchorsDoNotBecomeGenerationAuthority() {
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec.NaturalPreparation(140L,192,48,32,SurveyedTerrain.MAX_TILES + 1,8));
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,
                WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,List.of(HIVES.getFirst(),HIVES.getFirst()),Optional.of(PREPARATION)));
        assertThrows(IllegalArgumentException.class,()->new WorldGenesisSpec(WorldGenesisSpec.Provider.NATURAL_NOISE,
                WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,List.of(new BlockPosition(0,63,0),HIVES.getLast()),Optional.of(PREPARATION)));
    }
}
