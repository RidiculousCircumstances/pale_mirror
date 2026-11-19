package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NativePathFrontierTest {
    @Test void aBoundedBypassMayLeadAwayBeforeItsRetainedEndpointMakesProgress() {
        var origin = new BlockPos(0,70,0); var target = new BlockPos(7,73,0);
        var nodes = new ArrayList<Node>();
        for (int z = 0; z <= 14; z++) nodes.add(new Node(0,70,z));
        for (int x = 1; x <= 7; x++) nodes.add(new Node(x,70,14));
        for (int z = 13; z >= 2; z--) nodes.add(new Node(7,70,z));
        var bypass = new Path(nodes,target,false);
        assertFalse(FrontierV3NativePathFrontier.advances(origin,nodes.get(12).asBlockPos(),target),
                "the ordinary short prefix rejects this reachable shape");
        int last = FrontierV3NativePathFrontier.frontierEnd(bypass,origin,target);
        assertTrue(last > 12 && last < FrontierV3PhysicalPathPolicy.MAX_PATH_NODES);
        assertTrue(FrontierV3NativePathFrontier.advances(origin,nodes.get(last).asBlockPos(),target));
        assertNotEquals(target,nodes.get(last).asBlockPos(),"detour completion is not semantic arrival");

        var outside = new ArrayList<Node>();
        for (int z = 0; z <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES; z++) outside.add(new Node(0,70,z));
        outside.add(new Node(7,73,0));
        assertEquals(-1,FrontierV3NativePathFrontier.frontierEnd(new Path(outside,target,false),origin,target),
                "progress beyond the native bound cannot authorize an away prefix");
        assertEquals(-1,FrontierV3NativePathFrontier.frontierEnd(new Path(java.util.List.of(new Node(0,70,0)),target,false),origin,target));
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
