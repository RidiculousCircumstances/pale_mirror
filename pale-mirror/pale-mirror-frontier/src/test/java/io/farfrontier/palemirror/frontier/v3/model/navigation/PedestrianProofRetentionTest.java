package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianProofRetentionTest {
    @Test void bothDirectionsOfACompactWorkingSetSurviveWithoutReopeningTerrain() {
        var prohibit = new AtomicBoolean();
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16 * 3000, 16); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public OptionalInt uniformSupport(WorldBounds area) {
                if (prohibit.get()) throw new AssertionError("retained compact working set reopened terrain proof");
                return OptionalInt.of(63);
            }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var cache = new PedestrianRegionCache();
        var regions = new ArrayList<PedestrianRegion>();
        for (int x = 0; x < 3000; x++) {
            var next = cache.topology(geometry, new PedestrianRegion.Tile(x, 0), 128, () -> true);
            assertNotNull(next.region()); regions.add(next.region());
        }
        for (var region : regions) for (boolean reverse : List.of(false, true))
            prepare(cache.frontiers, geometry, region, reverse);
        prohibit.set(true);
        for (var region : regions) for (boolean reverse : List.of(false, true)) {
            var proof = prepare(cache.frontiers, geometry, region, reverse);
            assertTrue(proof.complete()); assertTrue(proof.gaps().isEmpty());
            for (var side : proof.crossings()) for (var hop : side) {
                assertTrue(geometry.bounds().contains(hop.neighbor().support()));
                assertTrue(reverse ? geometry.canTraverse(hop.neighbor(), hop.reached())
                        : geometry.canTraverse(hop.reached(), hop.neighbor()));
            }
        }
    }
    private static PedestrianRegionFrontiers.Result prepare(PedestrianRegionFrontiers cache,
            PedestrianRouteGeometry geometry, PedestrianRegion region, boolean reverse) {
        var cursor = cache.cursor(geometry, region, 0, reverse);
        for (int turn = 0; turn < 1000; turn++) {
            var next = cursor.advance(128, () -> true);
            assertTrue(next.work() <= 128); assertFalse(next.limited());
            if (next.result() != null) return next.result();
        }
        throw new AssertionError("component proof did not finish");
    }
}
