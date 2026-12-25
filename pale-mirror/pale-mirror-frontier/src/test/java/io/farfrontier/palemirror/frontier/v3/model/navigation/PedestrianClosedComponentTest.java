package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianClosedComponentTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(1, 63, 1);
    private static final SurfaceAnchor TARGET = SurfaceAnchor.at(1215, 70, 1);

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void aDistantIslandWithAnIncomingPortalDoesNotFloodTheMainland(boolean multiple) {
        var geometry = geometry(PedestrianGeometryRevision.initial(), false, false);
        var targets = multiple ? List.of(TARGET, SurfaceAnchor.at(1216, 70, 1)) : List.of(TARGET);
        var search = new HierarchicalPedestrianSearch(PedestrianRouteRequest.toAny(geometry, START, targets,
                PedestrianRouteExtent.ESTIMATE), new PedestrianRegionCache(), null, null);
        var result = search.advance(100_000);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, result.status(),
                "an incoming edge from the other half of an isolated island does not connect it to the mainland");
        assertTrue(result.regions() < 20, "the finite goal island must settle without traversing the whole mainland");
    }
    @Test void aClosedComponentServesOtherContactsButAnOpenedApproachInvalidatesItsProof() {
        var revision = PedestrianGeometryRevision.initial(); var cache = new PedestrianRegionCache();
        var original = geometry(revision, false, false);
        var first = new HierarchicalPedestrianSearch(original, START, TARGET, cache).advance(100_000);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, first.status());
        var otherStart = SurfaceAnchor.at(1198, 63, 1); var otherTarget = SurfaceAnchor.at(1216, 70, 1);
        var reused = new HierarchicalPedestrianSearch(original, otherStart, otherTarget, cache).advance(100_000);
        assertEquals(PedestrianRouteResult.Status.NO_PATH, reused.status());
        assertTrue(reused.workUnits() < first.workUnits(), "another start/contact pair must reuse the component proof");
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(75, 0)));
        var opened = geometry(changed, true, false);
        var path = new HierarchicalPedestrianSearch(opened, otherStart, otherTarget, cache).advance(100_000);
        assertEquals(PedestrianRouteResult.Status.FOUND, path.status(), "a changed ingress must retire the negative proof");
    }
    @Test void missingIngressGeometryNeverBecomesAReusableNoPathVerdict() {
        var cache = new PedestrianRegionCache(); var revision = PedestrianGeometryRevision.initial();
        var unknown = geometry(revision, false, true);
        var result = new HierarchicalPedestrianSearch(unknown, START, TARGET, cache).advance(100_000);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
        assertFalse(result.missingGeometry().isEmpty());
        var another = new HierarchicalPedestrianSearch(unknown, SurfaceAnchor.at(1198, 63, 1), TARGET, cache).advance(100_000);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, another.status());
    }
    private static PedestrianRouteGeometry geometry(PedestrianGeometryRevision revision, boolean bridge, boolean missing) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 2048, 128); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean supportColumnKnown(int x, int z) { return true; }
            public List<SurfaceAnchor> surfacesAt(int x, int z) {
                var floor = supportAt(x, z);
                if (z == 1 && (x == 1215 || x == 1216)) return List.of(floor, SurfaceAnchor.at(x, 70, z));
                if (bridge && z == 1 && x >= 1209 && x <= 1214) return List.of(floor, SurfaceAnchor.at(x, 64 + x - 1209, z));
                return List.of(floor);
            }
            public boolean blocked(SurfaceAnchor at) { return false; }
            public boolean clearanceKnown(SurfaceAnchor at) { return !missing || !at.equals(SurfaceAnchor.at(1216, 70, 1)); }
            public OptionalInt uniformSupport(WorldBounds area) {
                return area.minX() <= 1216 && area.maxXExclusive() > 1209 && area.minZ() <= 1 && area.maxZExclusive() > 1
                        ? OptionalInt.empty() : OptionalInt.of(63);
            }
        };
    }
}
