package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NativePathFrontierTest {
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
