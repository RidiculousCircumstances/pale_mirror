package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianShortcutSearchTest {
    private static final PedestrianGeometryRevision.Region FIRST = new PedestrianGeometryRevision.Region(1, 0);
    private static final PedestrianGeometryRevision.Region SECOND = new PedestrianGeometryRevision.Region(2, 0);

    @Test void exploresTheNextReachableChunkAndAdoptsOnlyTheCurrentUsefulSuffix() {
        var original = PedestrianGeometryRevision.initial();
        var detour = detour();
        var first = assertInstanceOf(PedestrianShortcutSearch.Survey.class, search(geometry(original, 0, false), detour, 0));
        assertEquals(FIRST.x(), first.column().x() >> 4);

        var afterFirst = original.changed(Set.of(FIRST));
        var second = assertInstanceOf(PedestrianShortcutSearch.Survey.class, search(geometry(afterFirst, 1, false), detour, 1));
        assertEquals(SECOND.x(), second.column().x() >> 4);

        var afterBoth = afterFirst.changed(Set.of(SECOND));
        var open = geometry(afterBoth, 2, false);
        var shortcut = assertInstanceOf(PedestrianShortcutSearch.Route.class, search(open, detour, 2));
        var current = at(12, 4);
        var path = shortcut.improvement(current);
        assertEquals(current, path.getFirst());
        assertEquals(detour.getLast(), path.getLast());
        assertEquals(40, path.size() - 1);
        assertTrue(PedestrianPathValidation.supportsRoute(open, path));
        assertTrue(shortcut.current(open));
        assertTrue(shortcut.improvement(at(13, 8)).isEmpty(), "the body already took the other fork");
        assertFalse(shortcut.current(geometry(afterBoth.changed(Set.of(FIRST)), 2, true)));
    }

    @Test void anImpassableFirstChunkDoesNotLeadToMoreSurveying() {
        var geometry = geometry(PedestrianGeometryRevision.initial(), 1, true);
        assertTrue(PedestrianPathValidation.supportsRoute(geometry, detour()));
        assertSame(PedestrianShortcutSearch.Unavailable.INSTANCE, search(geometry, detour(), 1));
    }

    private static PedestrianShortcutSearch.Outcome search(PedestrianRouteGeometry geometry, List<SurfaceAnchor> route, int surveyed) {
        var search = new PedestrianShortcutSearch(geometry, route, surveyed);
        for (int slice = 0; slice < 50; slice++) {
            var result = search.advance();
            if (result.isPresent()) return result.orElseThrow();
        }
        throw new AssertionError("bounded attempt failed to finish");
    }

    private static PedestrianRouteGeometry geometry(PedestrianGeometryRevision revision, int surveyed, boolean wall) {
        var bounds = new WorldBounds(0, 0, 64, 32);
        var regions = new java.util.HashSet<PedestrianGeometryRevision.Region>();
        for (int x = 0; x < 4; x++) {
            regions.add(new PedestrianGeometryRevision.Region(x, 1));
            if (x == 0 || x == 3 || x <= surveyed) regions.add(new PedestrianGeometryRevision.Region(x, 0));
        }
        var coverage = new PedestrianKnownRegionCoverage(regions);
        return new PedestrianRouteGeometry() {
            public Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return Optional.of(coverage); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return bounds; }
            public boolean supportColumnKnown(int x, int z) {
                return regions.contains(new PedestrianGeometryRevision.Region(x >> 4, z >> 4));
            }
            public SurfaceAnchor supportAt(int x, int z) { return supportColumnKnown(x, z) ? at(x,z) : null; }
            public boolean blocked(SurfaceAnchor surface) {
                return !supportColumnKnown(surface.x(), surface.z())
                        || wall && surface.x() >= 16 && surface.x() < 32 && surface.z() < 16;
            }
        };
    }

    private static List<SurfaceAnchor> detour() {
        var points = new ArrayList<SurfaceAnchor>();
        for (int x = 10; x <= 13; x++) points.add(at(x, 4));
        for (int z = 5; z <= 22; z++) points.add(at(13, z));
        for (int x = 14; x <= 52; x++) points.add(at(x, 22));
        for (int z = 21; z >= 4; z--) points.add(at(52, z));
        return points;
    }

    private static SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
}
