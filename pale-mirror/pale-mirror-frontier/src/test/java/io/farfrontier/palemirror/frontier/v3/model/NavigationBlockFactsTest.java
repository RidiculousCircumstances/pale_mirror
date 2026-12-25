package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationBlockFactsTest {
    private static final BlockPosition POINT = new BlockPosition(4, 7, 9);
    private static BoundedPedestrianApproach.SurveyedSurface base() {
        return new BoundedPedestrianApproach.SurveyedSurface() {
            public SurfaceAnchor at(int x, int z) { return new SurfaceAnchor(POINT); }
            public Optional<NavigationCell> collisionAt(BlockPosition p) { return Optional.of(NavigationCell.SOLID); }
            public boolean excluded(SurfaceAnchor p) { return true; }
        };
    }
    @Test void ObservationWinsOverPristineAirWithoutInheritingItsExcludedSupport() {
        var source = KnownBlockSurfaceOverlay.apply(base(), p -> Optional.of(new KnownBlockSurfaceOverlay.Cell(
                NavigationCell.AIR, KnownBlockSurfaceOverlay.Precedence.OBSERVATION_FIRST)), c -> List.of(POINT));
        var facts = source.blockFacts(POINT);
        assertTrue(facts.known()); assertEquals(Optional.of(NavigationCell.SOLID), facts.collision());
        assertFalse(facts.excluded()); assertTrue(facts.available());
        var restricted = BoundedPedestrianApproach.excluding(source, Set.of(POINT)).blockFacts(POINT);
        assertEquals(facts.collision(), restricted.collision()); assertTrue(restricted.excluded()); assertFalse(restricted.available());
    }
    @Test void DeclarationCanClearCollisionButCannotMakeUnknownEvidenceKnown() {
        var source = KnownBlockSurfaceOverlay.apply(base(), p -> Optional.of(new KnownBlockSurfaceOverlay.Cell(
                NavigationCell.AIR, KnownBlockSurfaceOverlay.Precedence.DECLARATION_FIRST)), c -> List.of(POINT),
                area -> true, p -> false);
        var unknown = source.blockFacts(POINT);
        assertFalse(unknown.known()); assertTrue(unknown.collision().isEmpty());
        assertFalse(unknown.excluded()); // Unavailable is not a known forbidden floor.
        var clear = KnownBlockSurfaceOverlay.apply(base(), p -> Optional.of(new KnownBlockSurfaceOverlay.Cell(
                NavigationCell.AIR, KnownBlockSurfaceOverlay.Precedence.DECLARATION_FIRST)), c -> List.of(POINT)).blockFacts(POINT);
        assertTrue(clear.known()); assertEquals(Optional.of(NavigationCell.AIR), clear.collision());
        assertTrue(clear.excluded()); assertFalse(clear.available());
    }
}
