package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NativePathFrontierTest {
    @Test void boundedBypassRetainsItsWholeOrderedTrajectoryWithoutAwardingSemanticArrival() {
        var origin = new BlockPos(0,70,0); var target = new BlockPos(7,73,0);
        var nodes = new ArrayList<Node>();
        for (int z = 0; z <= 14; z++) nodes.add(new Node(0,70,z));
        for (int x = 1; x <= 7; x++) nodes.add(new Node(x,70,14));
        for (int z = 13; z >= 2; z--) nodes.add(new Node(7,70,z));
        var candidate = new Path(nodes,target,false);
        var ready = FrontierV3NativePathFrontier.boundedPrefix(candidate);
        assertFalse(FrontierV3NativePathFrontier.advances(origin,nodes.get(12).asBlockPos(),target));
        assertEquals(nodes.size(),ready.getNodeCount(),"a bypass may temporarily lead away without losing its tail");
        for (int i = 0; i < nodes.size(); i++) assertSame(nodes.get(i),ready.getNode(i));
        assertEquals(nodes.getLast().asBlockPos(),ready.getTarget());
        assertNotEquals(target,ready.getTarget(),"only the local endpoint is reachable");
        assertFalse(candidate.canReach(),"the original incomplete search cannot become semantic arrival");
        assertTrue(FrontierV3NativePathFrontier.advances(origin,ready.getEndNode().asBlockPos(),target));
        ready.advance();
        assertEquals(0,candidate.getNextNodeIndex(),"the ready path owns its execution cursor");

        var outside = new ArrayList<Node>();
        for (int z = 0; z <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES; z++) outside.add(new Node(0,70,z));
        outside.add(new Node(7,73,0));
        var bounded = FrontierV3NativePathFrontier.boundedPrefix(new Path(outside,target,false));
        assertEquals(FrontierV3PhysicalPathPolicy.MAX_PATH_NODES,bounded.getNodeCount());
        assertFalse(FrontierV3NativePathFrontier.advances(origin,bounded.getEndNode().asBlockPos(),target),
                "an improving point outside the physical bound cannot authorize this prefix");
    }
    @Test void theObservedHillsideDetourAdvancesWithoutAllowingAnAwayOrStationaryPrefix() {
        var origin = new BlockPos(3619,72,2393);
        var target = new BlockPos(3631,75,2393);
        // Native R130: a verified seven-node partial goes around the slope.
        var detour = new BlockPos(3623,72,2388);
        assertTrue(FrontierV3NativePathFrontier.advances(origin,detour,target));
        assertFalse(FrontierV3NativePathFrontier.advances(detour,origin,target));
        assertFalse(FrontierV3NativePathFrontier.advances(origin,origin,target));
        assertFalse(FrontierV3NativePathFrontier.advances(origin,new BlockPos(3619,72,2370),target));
    }
}
