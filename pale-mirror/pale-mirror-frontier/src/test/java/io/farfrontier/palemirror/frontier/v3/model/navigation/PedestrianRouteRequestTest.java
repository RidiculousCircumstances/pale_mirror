package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRouteRequestTest {
    private static final class Version {
        final int id; int hashes;
        Version(int id) { this.id = id; }
        @Override public int hashCode() { hashes++; return 17; }
        @Override public boolean equals(Object other) { return other instanceof Version value && id == value.id; }
    }
    private static PedestrianRouteGeometry ground() {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            @Override public int hashCode() { return 23; }
        };
    }
    @Test void repeatedQueueLookupsDoNotRehashTheImmutableGeometryVersion() {
        var geometry = ground(); var version = new Version(1);
        var targets = new ArrayList<SurfaceAnchor>();
        for (int n = 0; n < PedestrianRouteRequest.MAX_TARGETS; n++) targets.add(SurfaceAnchor.at(n % 64, 63, n / 64));
        var request = new PedestrianRouteRequest(geometry, version, SurfaceAnchor.at(0, 63, 0), targets, PedestrianRouteExtent.ESTIMATE);
        var queue = new HashMap<PedestrianRouteRequest, String>(); queue.put(request, "retained");
        int initialHashes = version.hashes;
        for (int visit = 0; visit < 128; visit++) assertEquals("retained", queue.get(request));
        assertEquals(initialHashes, version.hashes, "admission revisits must reuse a key's hash instead of traversing its version/targets");
        targets.clear();
        assertEquals(PedestrianRouteRequest.MAX_TARGETS, request.targets().size(), "the caller cannot mutate a queued key");
        assertEquals("retained", queue.get(request));
    }
    @Test void repeatedFairnessLookupsDoNotRebuildTheImmutableDemandScope() {
        var scope = new Version(1); var bodyScope = new Version(2);
        var revision = new PedestrianGeometryRevision(scope, bodyScope, new Object(), Map.of());
        var geometry = new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public Object version() { return revision; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var request = PedestrianRouteRequest.of(geometry, SurfaceAnchor.at(0, 63, 0), SurfaceAnchor.at(3, 63, 0));
        var owners = new HashMap<PedestrianDemandKey, String>(); owners.put(PedestrianDemandKey.of(request), "owner");
        int hashes = scope.hashes + bodyScope.hashes;
        for (int visit = 0; visit < 128; visit++) assertEquals("owner", owners.get(PedestrianDemandKey.of(request)));
        assertEquals(hashes, scope.hashes + bodyScope.hashes,
                "fairness must not reconstruct and rehash the scope/targets on each admission choice");
    }
    @Test void collidingHashesRetainAllGeometryVersionAndTargetBoundaries() {
        var geometry = ground(); var otherGeometry = ground(); var a = SurfaceAnchor.at(1, 63, 1); var b = SurfaceAnchor.at(2, 63, 1);
        var start = SurfaceAnchor.at(0, 63, 0);
        var first = new PedestrianRouteRequest(geometry, new Version(1), start, List.of(b, a, b), PedestrianRouteExtent.ESTIMATE);
        var reordered = new PedestrianRouteRequest(geometry, new Version(1), start, List.of(a, b), PedestrianRouteExtent.ESTIMATE);
        var changedVersion = new PedestrianRouteRequest(geometry, new Version(2), start, List.of(a, b), PedestrianRouteExtent.ESTIMATE);
        var changedGeometry = new PedestrianRouteRequest(otherGeometry, new Version(1), start, List.of(a, b), PedestrianRouteExtent.ESTIMATE);
        assertEquals(first.hashCode(), changedVersion.hashCode()); assertEquals(first.hashCode(), changedGeometry.hashCode());
        var queue = new HashMap<PedestrianRouteRequest, String>();
        queue.put(first, "first"); queue.put(changedVersion, "version"); queue.put(changedGeometry, "geometry");
        assertEquals(3, queue.size()); assertEquals("first", queue.get(reordered));
        assertEquals("version", queue.get(changedVersion)); assertEquals("geometry", queue.get(changedGeometry));
        assertNotEquals(first, new PedestrianRouteRequest(geometry, new Version(1), a, List.of(a, b), PedestrianRouteExtent.ESTIMATE));
        assertNotEquals(first, new PedestrianRouteRequest(geometry, new Version(1), start, List.of(a), PedestrianRouteExtent.ESTIMATE));
        assertNotEquals(first, new PedestrianRouteRequest(geometry, new Version(1), start, List.of(a, b), PedestrianRouteExtent.COMPLETE));
    }
}
