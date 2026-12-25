package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KnownBodyObservationTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("frontier:captured-body"), 91);
    private static final SurfaceAnchor START = SurfaceAnchor.at(BOOT.settlements().getFirst().anchor().x(), 64,
            BOOT.settlements().getFirst().anchor().z());
    private static PedestrianRouteGeometry geometry(NavigationCell support, Optional<NavigationCell> head, AtomicInteger reads) {
        return KnownPedestrianNavigation.geometry(BOOT, Set.of(), new BoundedPedestrianApproach.SurveyedSurface() {
            public SurfaceAnchor at(int x, int z) { return SurfaceAnchor.at(x, START.y(), z); }
            public boolean detailedCollisionAt(int x, int z) { return true; }
            public boolean blockKnown(BlockPosition p) { return !p.equals(START.support().offset(0, 2, 0)) || head.isPresent(); }
            public Optional<NavigationCell> collisionAt(BlockPosition p) {
                reads.incrementAndGet();
                if (p.equals(START.support().offset(0, 2, 0))) return head;
                return Optional.of(p.y() == START.y() ? support : NavigationCell.AIR);
            }
        });
    }
    @Test void repeatedKnowledgeAndAdmissionReuseTheSameImmutableBodyResult() {
        var reads = new AtomicInteger();
        var geometry = geometry(NavigationCell.SOLID, Optional.of(NavigationCell.AIR), reads);
        assertTrue(geometry.clearanceKnown(START)); assertTrue(geometry.clearBody(START)); int before = reads.get();
        assertTrue(before > 0);
        assertTrue(geometry.clearanceKnown(START)); assertFalse(geometry.blocked(START));
        assertEquals(before, reads.get(), "admission cannot recalculate a body already evaluated by this capture");
    }
    @Test void unknownCannotBecomeBlockedOrSurviveIntoAnObservedSuccessor() {
        var missing = START.support().offset(0, 2, 0);
        var unknown = geometry(NavigationCell.SOLID, Optional.empty(), new AtomicInteger());
        assertFalse(unknown.clearanceKnown(START)); assertTrue(unknown.blocked(START));
        assertTrue(unknown.missingGeometry(START).contains(missing));
        var known = geometry(NavigationCell.SOLID, Optional.of(NavigationCell.AIR), new AtomicInteger());
        assertTrue(known.clearanceKnown(START)); assertFalse(known.blocked(START));
        assertFalse(unknown.clearanceKnown(START), "the old capture keeps its own missing evidence");
        var blocked = geometry(NavigationCell.SOLID, Optional.of(NavigationCell.SOLID), new AtomicInteger());
        assertTrue(blocked.clearanceKnown(START)); assertTrue(blocked.blocked(START));
        assertFalse(known.blocked(START), "another capture cannot change the accepted body");
    }
    @Test void partialAndUnsafeSupportsRetainExactKnownAndContactSemantics() {
        for (var support : List.of(new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .9375, 1))), true),
                new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.empty(), false), NavigationCell.AIR)) {
            var geometry = geometry(support, Optional.of(NavigationCell.AIR), new AtomicInteger());
            var collision = geometry.collisions().orElseThrow();
            assertEquals(NavigationBodyGeometry.known(collision, START, UnitNavigationProfile.VILLAGER), geometry.clearanceKnown(START));
            assertEquals(!NavigationBodyGeometry.contacts(collision, START, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty(), geometry.clearBody(START));
        }
    }
}
