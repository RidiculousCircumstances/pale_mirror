package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GeographicPassageOrientationTest {
    @Test void reverseSharedFootprintKeepsTheCurveAndUsesCurrentEndpointHeightsAndDirectionCosts() {
        var a=new TravelCorridor.Point(.5,70,.5);var bend=new TravelCorridor.Point(16.5,72,16.5);var b=new TravelCorridor.Point(32.5,74,.5);
        var cached=new TravelCorridor("forecast",List.of(a,bend,b),List.of(30d,30d));
        var currentFrom=new TravelCorridor.Point(b.x(),75,b.z());var currentTo=new TravelCorridor.Point(a.x(),68,a.z());
        var reverse=FrontierV3GeographicTravel.oriented(cached,currentFrom,currentTo);
        assertEquals(List.of(currentFrom,bend,currentTo),reverse.points());
        assertEquals(currentFrom.distance(bend)+1.5,reverse.costs().getFirst(),1e-9);
        assertEquals(bend.distance(currentTo)+2,reverse.costs().getLast(),1e-9);
        assertEquals(List.of(a,bend,b),cached.points(),"one caller cannot replace the shared forecast's endpoints");
    }
}
