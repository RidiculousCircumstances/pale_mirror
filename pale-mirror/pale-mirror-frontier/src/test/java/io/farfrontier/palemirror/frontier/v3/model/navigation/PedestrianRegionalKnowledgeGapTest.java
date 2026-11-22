package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRegionalKnowledgeGapTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(1, 70, 0), TARGET = SurfaceAnchor.at(46, 70, 0);
    private static PedestrianRouteGeometry corridor(PedestrianGeometryRevision revision, boolean gapKnown, boolean wall) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 1); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) { return !gapKnown && x == 16 ? null : SurfaceAnchor.at(x, 70, z); }
            public boolean blocked(SurfaceAnchor at) { return wall && at.x() == 16; }
        };
    }
    private static PedestrianRouteResult finish(CooperativePedestrianPlanner planner, PedestrianRouteGeometry geometry) {
        PedestrianRouteResult result = null;
        for (int turn = 0; turn < 256; turn++) {
            result = planner.query(geometry, START, TARGET, PedestrianRouteExtent.ESTIMATE);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) return result;
            planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
        }
        fail("the finite three-region corridor must finish its attempt"); return result;
    }
    @Test void exhaustedRegionalFrontierAsksForTheGapAndSurvivesAnUnrelatedEdit() {
        var revision = PedestrianGeometryRevision.initial(); var first = corridor(revision, false, false);
        try (var planner = new CooperativePedestrianPlanner()) {
            var unknown = finish(planner, first);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, unknown.status());
            assertTrue(unknown.awaitable()); assertTrue(unknown.missingGeometry().contains(new BlockPosition(16, 70, 0)));
            var demand = PedestrianDemandKey.of(PedestrianRouteRequest.of(first, START, TARGET, PedestrianRouteExtent.ESTIMATE));
            assertTrue(planner.knowledgeDemands(Set.of(demand)).contains(new BlockPosition(16, 70, 0)), "the native observer must receive the actual bridge column");
            var unrelated = revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)));
            assertSame(unknown, planner.query(corridor(unrelated, false, false), START, TARGET, PedestrianRouteExtent.ESTIMATE),
                    "an addressed knowledge request is not a negative path proof over every explored region");
            var learned = unrelated.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, finish(planner, corridor(learned, true, false)).status());
        }
    }
    @Test void knownWallKeepsItsNegativeProofAndOpeningItRequiresRecalculation() {
        var revision = PedestrianGeometryRevision.initial();
        try (var planner = new CooperativePedestrianPlanner()) {
            var blocked = finish(planner, corridor(revision, true, true));
            assertEquals(PedestrianRouteResult.Status.NO_PATH, blocked.status()); assertFalse(blocked.awaitable());
            assertTrue(planner.knowledgeDemands().isEmpty(), "known obstruction must not request invented missing terrain");
            var opened = revision.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, finish(planner, corridor(opened, true, false)).status());
        }
    }
}
