package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeographicPassageDetourTest {
    private static final TravelCorridor.Point A = new TravelCorridor.Point(-31.5,65,.5), B = new TravelCorridor.Point(32.5,65,.5);
    private static Optional<TravelCorridor> finish(GeographicPassageDetour cursor, Predicate<GeographicSurfacePassage.Column> dry, int quantum) {
        return assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            while(true) {
                var budget=PreparationSliceBudget.bounded(quantum);
                var result=cursor.advance(dry,ignored -> 65,budget::tryAcquire);
                if(result.isPresent())return result.orElseThrow();
            }
        });
    }
    @Test void failedStraightRayCanUseACurvedCorridorAndSingleUnitSlicesStillAdvance() {
        Predicate<GeographicSurfacePassage.Column> dry = p -> p.x()<0 || p.x()>16 || p.z() < -8 || p.z()>8;
        assertFalse(new GeographicSurfacePassage(A,B,1.5).advance(dry,() -> true).orElseThrow());
        var route=finish(new GeographicPassageDetour(A,B,1.5),dry,1).orElseThrow();
        assertEquals(A,route.points().getFirst());assertEquals(B,route.points().getLast());
        assertTrue(route.distance()>A.distance(B));
        for(int i=1;i<route.points().size();i++) assertTrue(new GeographicSurfacePassage(route.points().get(i-1),route.points().get(i),1.5)
                .advance(dry,() -> true).orElseThrow(),"every accepted segment covers an actual dry footprint");
    }
    @Test void fundedCrossingCanFindADryWayAroundABarrierOutsideTheOrdinarySurvey() {
        Predicate<GeographicSurfacePassage.Column> dry = p -> p.x() < 0 || p.x() > 16 || Math.abs(p.z()) > 40;
        assertTrue(finish(new GeographicPassageDetour(A, B, 1.5), dry, 8).isEmpty());
        var path = finish(GeographicPassageDetour.forFundedCrossing(A, B, 1.5), dry, 8).orElseThrow();
        for (int i = 1; i < path.points().size(); i++)
            assertTrue(new GeographicSurfacePassage(path.points().get(i - 1), path.points().get(i), 1.5)
                    .advance(dry, () -> true).orElseThrow());
    }
    @Test void aBarrierWithoutAnExitFinishesWithBoundedExhaustionInsteadOfInventingACrossing() {
        assertTrue(finish(new GeographicPassageDetour(A,B,1.5),p -> p.x()<0 || p.x()>16,4).isEmpty());
        assertTrue(finish(new GeographicPassageDetour(A,new TravelCorridor.Point(1000.5,65,1000.5),1.5),ignored -> true,1).isEmpty(),
                "a too-large local image is an explicit bounded failure, not an unbounded search or a global physical claim");
    }
}
