package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRegionalKnowledgeGapTest {
    private static final SurfaceAnchor START = SurfaceAnchor.at(1, 70, 0), TARGET = SurfaceAnchor.at(46, 70, 0);
    private static PedestrianRouteGeometry corridor(PedestrianGeometryRevision revision, boolean gapKnown, boolean wall) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 2); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public SurfaceAnchor supportAt(int x, int z) { return z==1 || !gapKnown && x == 16 ? null : SurfaceAnchor.at(x, 70, z); }
            public boolean supportColumnKnown(int x,int z) { return z==1 || gapKnown || x!=16; }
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
    @Test void exhaustedRegionalFrontierAsksForTheGapRatherThanKnownEmptyColumns() {
        var revision = PedestrianGeometryRevision.initial(); var first = corridor(revision, false, false);
        try (var planner = new CooperativePedestrianPlanner()) {
            var unknown = finish(planner, first);
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, unknown.status());
            assertTrue(unknown.awaitable()); assertTrue(unknown.missingGeometry().contains(new BlockPosition(16, 70, 0)));
            var demand = PedestrianDemandKey.of(PedestrianRouteRequest.of(first, START, TARGET, PedestrianRouteExtent.ESTIMATE));
            assertTrue(planner.knowledgeDemands(Set.of(demand)).contains(new BlockPosition(16, 70, 0)), "the native observer must receive the actual bridge column");
            assertEquals(Set.of(new BlockPosition(16,70,0)),unknown.missingGeometry(),
                    "fully known empty columns must not become permanent knowledge waits");
            var learned = revision.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, finish(planner, corridor(learned, true, false)).status());
        }
    }
    @Test void surveyedDetourCanResolveOneOfTwoRealFrontierGaps() {
        var revision = PedestrianGeometryRevision.initial();
        var firstGap = new BlockPosition(16, 70, 0);
        var alternateGap = new BlockPosition(16, 70, 16);
        try (var planner = new CooperativePedestrianPlanner()) {
            var unknown = finish(planner, parallelCrossings(revision, false));
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, unknown.status());
            assertEquals(Set.of(firstGap, alternateGap), unknown.missingGeometry());
            var observed = revision.changed(Set.of(PedestrianGeometryRevision.Region.at(alternateGap)));
            var connected = finish(planner, parallelCrossings(observed, true));
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, connected.status());
            assertTrue(connected.estimate().orElseThrow().estimatedEdges() > START.manhattanDistance(TARGET));
        }
    }

    private static PedestrianRouteGeometry parallelCrossings(PedestrianGeometryRevision revision, boolean alternateKnown) {
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 48, 17); }
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public boolean blocked(SurfaceAnchor anchor) { return false; }
            public boolean supportColumnKnown(int x, int z) {
                return x != 16 || z != 0 && (z != 16 || alternateKnown);
            }
            public SurfaceAnchor supportAt(int x, int z) {
                if (x == 16 && (z != 16 || !alternateKnown)) return null;
                return SurfaceAnchor.at(x, 70, z);
            }
        };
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
