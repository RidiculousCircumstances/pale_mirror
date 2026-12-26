package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TreeDescriptorTest {
    private static final BlockPosition ROOT = new BlockPosition(4, 74, 9);
    private static final BlockExtraction.Block LOG = new BlockExtraction.Block("minecraft:birch_log", Map.of("axis", "y"));

    private static Map<BlockPosition, BlockExtraction.Block> trunk(int from, int to) {
        var logs = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (int y = from; y <= to; y++) logs.put(ROOT.offset(0, y, 0), LOG);
        return logs;
    }
    private static TreeDescriptor birch(int height) {
        return new TreeDescriptor(new TreeId(new UUID(1, 2)), 1, "minecraft:tree_feature", "minecraft:birch", ROOT,
                TreeBlocks.capture(ROOT, trunk(0, height - 1)));
    }

    @Test void aSecondPlacementOnTheSameTrunkIsTheTopOfTheSameTree() {
        assertEquals(birch(11), birch(8).continuedBy("minecraft:birch", trunk(8, 10)).orElseThrow());
    }

    @Test void aNeighbourAnotherSpeciesAndAnOversizedTrunkStaySeparate() {
        assertTrue(birch(8).continuedBy("minecraft:birch", Map.of(ROOT.offset(1, 3, 0), LOG)).isEmpty());
        assertTrue(birch(8).continuedBy("minecraft:birch", trunk(9, 10)).isEmpty(), "a gap is not one trunk");
        assertTrue(birch(8).continuedBy("minecraft:oak", trunk(8, 10)).isEmpty());
        assertTrue(birch(60).continuedBy("minecraft:birch", trunk(60, 65)).isEmpty(), "one felling must be able to take it whole");
    }
}
