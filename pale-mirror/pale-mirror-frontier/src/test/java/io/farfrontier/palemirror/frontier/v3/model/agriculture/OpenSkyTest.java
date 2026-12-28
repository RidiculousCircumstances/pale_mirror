package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OpenSkyTest {
    private static final BlockPosition CROP = new BlockPosition(5, 70, 5);
    private static boolean open(Map<BlockPosition, String> known) { return OpenSky.above(CROP, at -> Optional.ofNullable(known.get(at))); }

    @Test void aCrownShadesTheFieldHoweverHighItHangs() {
        for (int rise : new int[] {1, 6, OpenSky.HEIGHT}) assertFalse(open(Map.of(CROP.offset(0, rise, 0), "minecraft:oak_leaves")), "leaves at " + rise);
        assertFalse(open(Map.of(CROP.offset(0, 9, 0), "minecraft:oak_log")));
    }
    @Test void airGrassTopsAndTheTreeNextDoorDoNot() {
        assertTrue(open(Map.of(CROP.offset(0, 1, 0), "minecraft:air", CROP.offset(0, 2, 0), "minecraft:cave_air")));
        assertTrue(open(Map.of(CROP.offset(0, 1, 0), "minecraft:tall_grass")), "the farmer tears both halves out");
        assertTrue(open(Map.of(CROP.offset(1, 4, 0), "minecraft:oak_leaves")));
        assertTrue(open(Map.of()), "an unknown height is no evidence of a tree");
    }
    @Test void onlyTheNewestRulesLookUp() {
        java.util.function.Function<String, CultivationRules> rules = id -> FrontierRulesets.installed(id).fields().cultivation().orElseThrow();
        assertFalse(rules.apply("frontier-v3-natural-solo-30-r18").openSky(), "a running world keeps its rules");
        for (var id : new String[] {"frontier-v3-natural-solo-30-r19", "frontier-v3-independent-scaling-r1-isolated-3-economy-r19"}) {
            assertTrue(rules.apply(id).openSky()); assertTrue(rules.apply(id).keepsFieldSown());
        }
    }
}
