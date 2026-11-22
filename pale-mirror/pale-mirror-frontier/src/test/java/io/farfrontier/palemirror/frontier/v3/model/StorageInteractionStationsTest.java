package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageInteractionStationsTest {
    @Test void declaredContactCannotExtendReachOrDiscardBlockedContactFallbacks() {
        var container = new BlockPosition(-127, 99, 432);
        var declared = new SurfaceAnchor(container.offset(1, -1, 0));
        var original = StorageInteractionStations.potential(container);
        var preferred = StorageInteractionStations.potential(container, declared);
        assertEquals(declared, preferred.getFirst());
        assertEquals(original.size(), preferred.size());
        assertEquals(Set.copyOf(original), Set.copyOf(preferred), "a blocked declaration must retain every original fallback");
        var remote = new SurfaceAnchor(container.offset(100, 0, 0));
        assertSame(original, StorageInteractionStations.potential(container, remote), "a declared endpoint cannot authorize out-of-reach interaction");
        assertThrows(UnsupportedOperationException.class, preferred::clear);
    }
    @Test void translatedEnvelopePreservesReachHeightOrderingAndImmutableCrossLaneSharing() throws Exception {
        for (var container : List.of(new BlockPosition(-127, 99, 432), new BlockPosition(423, -40, -173))) {
            var stations = StorageInteractionStations.potential(container);
            assertFalse(stations.isEmpty());
            var reach = BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN;
            var expected = new HashSet<SurfaceAnchor>();
            for (int x = -6; x <= 6; x++) for (int y = -10; y <= 10; y++) for (int z = -6; z <= 6; z++) {
                var point = new SurfaceAnchor(container.offset(x,y,z));
                if (reach.contains(point,container)) expected.add(point);
            }
            assertEquals(expected, Set.copyOf(stations));
            assertEquals(stations.size(), expected.size());
            assertEquals(expected, StorageInteractionStations.boundary(container).occupiedSurfaces());
            var ordered = new ArrayList<>(stations);
            ordered.sort(Comparator.comparingLong((SurfaceAnchor point) -> Math.abs((long)point.x()-container.x())+Math.abs((long)point.z()-container.z()))
                    .thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z));
            assertEquals(ordered, stations);
            var boundary = StorageInteractionStations.boundary(container);
            assertSame(boundary, CompletableFuture.supplyAsync(() -> StorageInteractionStations.boundary(container)).get(3,TimeUnit.SECONDS));
            assertThrows(UnsupportedOperationException.class, () -> stations.clear());
        }
    }
}
