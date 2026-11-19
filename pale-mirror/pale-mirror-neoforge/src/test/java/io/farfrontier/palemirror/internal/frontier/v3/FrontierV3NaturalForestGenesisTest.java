package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NaturalForestGenesisTest {
    private static TreeDescriptor tree(int id,BlockPosition origin) {
        var log=new BlockExtraction.Block("minecraft:acacia_log",Map.of("axis","y"));
        return new TreeDescriptor(new TreeId(new UUID(0,id)),1,"minecraft:tree_feature","minecraft:acacia",origin,
                TreeBlocks.capture(origin,Map.of(origin,log,origin.offset(0,1,0),log)));
    }
    @Test void overlappingFeaturesCannotSeedDuplicateTimberAndIndependentSourcesRemainPristine() {
        var first=tree(1,new BlockPosition(0,64,0));
        var overlapping=tree(2,new BlockPosition(0,65,0));
        var independent=tree(3,new BlockPosition(100,64,0));
        var result=FrontierV3NaturalForestGenesis.unambiguous(List.of(first,overlapping,independent));
        assertEquals(Set.of(independent.id()),result.treeDirectory().keySet());
        assertEquals(ForestTree.initial(independent),result.require(TreeReference.declaredBy(independent)));
        assertTrue(result.work().isEmpty());assertEquals(1,result.nextWorkOrdinal());
        assertEquals(result,FrontierV3NaturalForestGenesis.unambiguous(List.of(independent,overlapping,first)));
        assertTrue(FrontierV3NaturalForestGenesis.unambiguous(List.of(first,first)).treeDirectory().isEmpty());
    }
    @Test void independentForestSpanningThousandsOfRegionsIsNotTruncatedToTheFormerSmallWorldBudget() {
        var trees=new ArrayList<TreeDescriptor>();
        for(int i=0;i<20_000;i++)trees.add(tree(i+1,new BlockPosition((i/3%100)*16+(i%3)*4,64,(i/300)*16)));
        var result=FrontierV3NaturalForestGenesis.unambiguous(trees);
        assertEquals(20_000,result.treeDirectory().size());assertEquals(6_667,result.regions().size());
        assertEquals(40_000,result.regions().values().stream().flatMap(part->part.values().stream()).mapToInt(ForestTree::remaining).sum());
        assertEquals(ForestTree.initial(trees.getLast()),result.require(TreeReference.declaredBy(trees.getLast())));
    }
}
