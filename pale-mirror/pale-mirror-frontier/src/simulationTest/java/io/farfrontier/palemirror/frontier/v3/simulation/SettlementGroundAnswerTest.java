package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SettlementGroundAnswerTest {
    @Test void aBlockInsideTheGroundIsLookedAtOnceAndReadAsItStands() {
        var world = AuthoredTerrain.plain(FrontierRulesets.installed("frontier-v3-natural-solo-30-r15"), false);
        var state = new SettlementFoundation(new FrontierGenesisCodec.Image(world, FrontierWorldState.initial(world).forest()));
        var tile = world.terrain().surveyedTerrain().orElseThrow().data().tiles().keySet().iterator().next();
        int x = (tile.x() << 4) + 3, z = (tile.z() << 4) + 3;
        int ground = world.terrain().surveyedTerrain().orElseThrow().data().groundAt(x, z).orElseThrow();
        var inside = new BlockPosition(x, ground - 1, z);
        var before = KnownPedestrianGround.forFrontier(state.geography()).collisionAt(inside);
        long revision = state.geography().navigationGeometry().revision();

        assertTrue(state.answer(Set.of(inside), 10));
        assertEquals(before, state.geography().navigationGeometry().cells().get(inside).cell());
        assertTrue(state.geography().navigationGeometry().revision() > revision);
        assertFalse(state.answer(Set.of(inside), 11), "a repeated question has no new answer");
    }
}
