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
}
