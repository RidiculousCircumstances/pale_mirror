package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationTerrainObservationLeaseTest {
    @Test void queuedAndDeferredPointsKeepTheirLeaseUntilActualBoundedCapture() {
        var first=new BlockPosition(0,63,0);var second=new BlockPosition(1,63,0);
        var lease=new FrontierV3NavigationTerrain.Pending(CompletableFuture.completedFuture(null),Set.of(),List.of(first,second,first));
        var queued=new LinkedHashSet<BlockPosition>();
        assertFalse(lease.observe(queued::add,1),"enqueueing must not release the chunk before the observer runs");
        assertEquals(Set.of(first),queued);
        var deferred=FrontierV3NavigationObservation.captureAvailable(List.copyOf(queued),p->true,p->false,p->{fail("unfinished fabric cannot be read");return null;});
        lease.observed(deferred.keySet());
        assertFalse(lease.observe(queued::add,1),"a deferred read must keep its native ticket");
        var captured=FrontierV3NavigationObservation.captureAvailable(List.copyOf(queued),p->true,p->true,p->NavigationObservation.known(NavigationCell.SOLID));
        lease.observed(captured.keySet());queued.clear();
        assertFalse(lease.observe(queued::add,1),"a result for one point does not acknowledge the remaining batch");
        assertEquals(Set.of(second),queued);
        lease.observed(Set.of(first));
        assertFalse(lease.observe(queued::add,1),"duplicate acknowledgement cannot consume a different point");
        lease.observed(Set.of(second));
        assertTrue(lease.observe(queued::add,1),"only actual completion makes the native lease releasable");
    }
}
