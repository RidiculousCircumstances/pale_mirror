package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3TerrainSearchCommandsTest {
    @Test void searchAcceptsSignedSeedsAndBoundedAbsoluteCoordinatesWithoutAWorldMutationBranch() throws Exception {
        var root=FrontierV3TerrainSearchCommands.branch().build();
        var seed=(ArgumentCommandNode<?,?>)root.getChild("search").getChild("seed");
        assertEquals(Long.MIN_VALUE, seed.getType().parse(new StringReader(Long.toString(Long.MIN_VALUE))));
        var x=(ArgumentCommandNode<?,?>)seed.getChild("x");
        assertEquals(-29000000,x.getType().parse(new StringReader("-29000000")));
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,()->x.getType().parse(new StringReader("29000001")));
        assertNotNull(root.getChild("cancel")); assertNotNull(root.getChild("status"));
        assertEquals(java.util.Set.of("columns", "search", "forecast", "source", "capture", "status", "cancel"),
                root.getChildren().stream().map(node -> node.getName()).collect(java.util.stream.Collectors.toSet()));
        assertNotNull(root.getChild("capture").getChild("draft").getChild("chunkX").getChild("chunkZ"));
    }
}
