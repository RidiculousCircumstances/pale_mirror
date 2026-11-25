package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class PedestrianKnownComponentTest {
    private static PedestrianRouteGeometry geometry(PedestrianGeometryRevision revision, int width, int wall, AtomicInteger reads) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, width, 16); }
            public SurfaceAnchor supportAt(int x, int z) { reads.incrementAndGet(); return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return at.x() == wall; }
            public OptionalInt uniformSupport(WorldBounds area) { return OptionalInt.empty(); }
        };
    }
    @Test void lookupDoesNotBuildAndCannotMergeDisconnectedOrChangedRegionalFacts() {
        var revision = PedestrianGeometryRevision.initial(); var reads = new AtomicInteger();
        var geometry = geometry(revision, 16, 8, reads); var cache = new PedestrianRegionCache();
        var left = SurfaceAnchor.at(1, 63, 1); var near = SurfaceAnchor.at(2, 63, 2); var right = SurfaceAnchor.at(10, 63, 1);
        assertTrue(cache.knownComponent(geometry, left).isEmpty()); assertEquals(0, reads.get());
        assertNotNull(cache.region(geometry, new PedestrianRegion.Tile(0, 0), 100_000).region());
        int builtReads = reads.get(); var component = cache.knownComponent(geometry, left).orElseThrow();
        assertEquals(component, cache.knownComponent(geometry, near).orElseThrow());
        assertNotEquals(component, cache.knownComponent(geometry, right).orElseThrow(), "same chunk does not imply mutual access");
        assertEquals(builtReads, reads.get(), "completed graph lookup must not read terrain again");
        var remote = geometry(revision.changed(Set.of(new PedestrianGeometryRevision.Region(10, 10))), 16, 8, reads);
        assertEquals(component, cache.knownComponent(remote, left).orElseThrow());
        var differentScope = new PedestrianGeometryRevision(new Object(), revision.geometryScope(), revision.baseline(), revision.revisions());
        assertNotEquals(component, cache.knownComponent(geometry(differentScope, 16, 8, reads), left).orElseThrow(), "query permissions cannot borrow a foreign scope's rejection");
        var changed = geometry(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0))), 16, -1, reads);
        assertTrue(cache.knownComponent(changed, left).isEmpty(), "local changes cannot borrow the previous component");
        assertTrue(cache.knownComponent(geometry(revision, 32, 8, reads), left).isEmpty(), "bounds remain part of the proof");
    }
    @Test void detachedPreparationUsesTheCompletedSharedPlannerGraphWithoutAcquiringWork() {
        var geometry = geometry(PedestrianGeometryRevision.initial(), 512, -1, new AtomicInteger());
        var from = SurfaceAnchor.at(1, 63, 1); var near = SurfaceAnchor.at(2, 63, 2); var to = SurfaceAnchor.at(400, 63, 1);
        try (var planner = new CooperativePedestrianPlanner()) {
            assertTrue(planner.readView().knownComponent(geometry, from).isEmpty());
            planner.query(geometry, from, to, PedestrianRouteExtent.ESTIMATE);
            while ((planner.pendingCount() + planner.deferredCount()) > 0 && !Thread.currentThread().isInterrupted()) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()));
            var view = planner.readView(); var component = view.knownComponent(geometry, from).orElseThrow();
            var prepared = PedestrianRoutePlanning.prepare(view, () -> PedestrianRoutePlanning.knownComponent(geometry, near));
            assertEquals(Optional.of(component), prepared.observation().result());
            assertTrue(prepared.observation().requests().isEmpty()); assertEquals(0, (planner.pendingCount() + planner.deferredCount()));
        }
    }
}
