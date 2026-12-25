package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class GeographicSurfacePassageTest {
    private static TravelCorridor.Point p(double x,double z) { return new TravelCorridor.Point(x,70,z); }
    @Test void aNarrowWaterColumnBetweenDryEndpointsRejectsTheWholePassageAcrossSlices() {
        var cursor=new GeographicSurfacePassage(p(.5,.5),p(128.5,.5),1.5);
        int rounds=0; Optional<Boolean> outcome=Optional.empty();
        var visited=new HashSet<GeographicSurfacePassage.Column>();
        while (outcome.isEmpty() && rounds++<1000) {
            var allowance=new AtomicInteger(3);
            outcome=cursor.advance(column -> {assertTrue(visited.add(column),"continuation must not repeat sampled columns");return column.x()!=63;}, () -> allowance.getAndDecrement()>0);
        }
        assertEquals(Optional.of(false),outcome); assertTrue(rounds>1);
    }
    @Test void footprintAndDiagonalCrossingsIncludeSideColumnsAndAreDirectionIndependent() {
        var a=new GeographicSurfacePassage(p(-4.9,-3.7),p(17.3,24.9),1.5);
        var b=new GeographicSurfacePassage(p(17.3,24.9),p(-4.9,-3.7),1.5);
        assertEquals(new HashSet<>(a.columns()),new HashSet<>(b.columns()));
        var side=new GeographicSurfacePassage(p(.9,.5),p(.9,9.5),1.5);
        assertEquals(Optional.of(false),side.advance(c -> !(c.x()==1 && c.z()==5),()->true));
        assertEquals(Optional.of(true),a.advance(c -> true,()->true));
    }
    @Test void heightRefinementKeepsTheSameOutstandingHorizontalProducer() {
        var memo = new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<GeographicSurfacePassage.Footprint,
                java.util.concurrent.CompletableFuture<Boolean>>(4);
        var calls = new AtomicInteger();
        java.util.function.Supplier<java.util.concurrent.CompletableFuture<Boolean>> produce = () -> {
            calls.incrementAndGet(); return new java.util.concurrent.CompletableFuture<>();
        };
        var lookahead = memo.get(GeographicSurfacePassage.footprint(p(.5,.5),p(128.5,.5),1.5), produce);
        var confirmedFrom = new TravelCorridor.Point(.5,65,.5);
        var confirmedTo = new TravelCorridor.Point(128.5,94,.5);
        var departure = memo.get(GeographicSurfacePassage.footprint(confirmedFrom,confirmedTo,1.5), produce);
        assertSame(lookahead, departure, "a height-only landing must keep the actual pending producer");
        assertEquals(1, calls.get());
        lookahead.complete(false);
        assertFalse(departure.join(), "the completed water refusal survives height refinement too");
        assertSame(lookahead, memo.get(GeographicSurfacePassage.footprint(confirmedTo,confirmedFrom,1.5), produce));
        assertNotSame(lookahead, memo.get(GeographicSurfacePassage.footprint(confirmedFrom,confirmedTo,.5), produce));
        assertNotSame(lookahead, memo.get(GeographicSurfacePassage.footprint(confirmedFrom,p(256.5,.5),1.5), produce));
        assertEquals(3, calls.get());
    }

}
